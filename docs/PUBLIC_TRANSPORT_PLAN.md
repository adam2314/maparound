# Public transport in the data layers (plan)

Status (2026-12-17):
- **Step 1:** committed and pushed in my-pipeline (c8f14cb; the map writer's fixes, colours and
  number-like text, in 19ccaf5). The maps get the lines at the next monthly run (2027-01-16), or
  sooner if the Maps workflow is run by hand.
- **Step 2:** committed in the app (5674c18), not pushed yet.
- **Step 3:** committed in the app, not pushed yet. A line's live buses moved to step 4.
- **Steps 4–5:** not started.
- **Chosen:**
  - Lines and stops come from MapAround's maps: OpenStreetMap's routes, built in by the map
    pipeline, as the marked trails are.
  - In Israel they're kept current from the Ministry of Transport's daily GTFS feed.
- **Asked for:** closures and construction (steps 4 and 5).

## Goal

A **Public transport** data layer (Layers → Data), on the web and the phones:
- **Lines on the map:** trains, light rail, metro, trams, buses and ferries, each line in its
  colour with its number on it.
- **Stops and stations:** each with its name.
- **Tap anything:**
  - a line shows the line and its whole route
  - a stop shows the lines that stop there
- **Israel:** every line, as it runs today (planned detours included), and later live
  disruptions.

## What we found

- **OpenStreetMap has the lines** as route relations, with the number (`ref`), colour
  (`colour`), name, operator, network, from and to, and ordered stops.
  - In a box from Tel Aviv to Jerusalem (2026-12-16): 662 bus routes and 27 rail routes.
  - Israel's mappers compare them with the GTFS feed (OpenStreetMap wiki, PTNA).
- **Overpass, as the cameras layer uses it, isn't reliable enough for this.** On 2026-12-16, three
  of the four public servers failed (full, or a broken database).
- **The pipeline already does nearly this for marked trails.**
  - `trail_lines` in my-pipeline's maps.py puts a route relation's name, ref and colour on its
    ways, one copy per colour (at most 4), with `trail_offset` so they're drawn side by side.
  - The maps already keep bus stops (from zoom 17), stations (14) and tram stops (16).
- **Israel's GTFS feed:**
  - Address: `https://gtfs.mot.gov.il/gtfsfiles/israel-public-transportation.zip`, 145 MB,
    updated daily.
  - Contents: shapes and route colours (MobilityData's catalogue).
  - Planned changes are in it as dated trips and line variants: construction detours, moved
    stops, holiday timetables.
  - Open Bus (Hasadna), already the live buses' source, keeps a daily copy:
    `https://openbus-stride-public.s3.eu-west-1.amazonaws.com/gtfs_archive/YYYY/MM/DD/israel-public-transportation.zip`.
    That's a fallback if the Ministry's site refuses GitHub's runners, which are abroad.
- **Live disruptions in Israel:**
  - The Ministry documents a GTFS-Realtime Service Alerts feed (its spec, "ICD SM", on gov.il).
    Its address and terms are still to be found; its SIRI feed needs registration and a key.
  - Israel Railways' own API is unofficial, and the company has sent an app a warning letter over
    it: don't use it. Trains' changes come through the Ministry's feeds.

## Steps

### 1. The lines in MapAround's maps (my-pipeline) — built

`transit_data` and `transit_lines` in maps.py; tests in test_maps.py (`PublicTransport`).
- **Route relations read:** `route` = train, subway, light_rail, monorail, tram, ferry, bus,
  trolleybus, share_taxi. Monorail counts as light rail; trolleybus and share taxi as buses.
- **A line:** a `route_master`'s routes; without one, the routes with the same mode, number and
  network (both directions of a bus become one line). Lines are numbered in order (trains first,
  then by number, natural order: 9 before S4), in base 36.
- **Rail-type lines and ferries:** one copy of a way per colour (at most 4, as trails), with tags:
  - `pt` = train, subway, light_rail, tram or ferry
  - `pt_colour` (only when the relation has one; the app picks the mode's colour otherwise).
    The map writer stores a "#rrggbb" value of a key with "colour" in it only as a number (its
    ARGB) and drops it when the key is listed as `%s`. So tag-mapping.xml lists it as `%f`, and
    the app's reader turns it back into "#rrggbb". The first test maps (2026-12-16) had no
    colours for that reason; fixed before any map with lines was published.
  - **Text that looks like a number:** the writer also takes a value for a number when, with
    its "m"s left out and "," read as ".", it matches `-?\d+(\.\d+)?`, and drops it from a `%s`
    key. That hit a lone line number ("174"), stop codes ("21512") and the first ten lines' ids
    ("0" to "9": the trains, so a tap on a railway found no train). maps.py's `as_text` puts a
    ";" after such a value ("174;"), and the app leaves it out when it makes the tiles.
  - `pt_offset`: as `trail_offset`
  - `pt_ref`: that copy's line numbers, ";"-joined
- **Buses:** one copy of a way, not one per line (a main street has dozens), with tags:
  - `pt=bus`
  - `pt_ref`: the numbers, sorted, "+n" past 12
  - `pt_colour`, only when every line on the way shares it
- **Stops** (the routes' `platform` members, else their `stop` members: the pole where people
  wait rather than its place on the road): points with `pt_stop` (the most important mode
  there), `pt_name`, `pt_code` (the stop's number) and `pt_ref`.
- **Zooms** (tag-mapping.xml): lines from 8 (train), 9 (ferry), 10 (metro, light rail),
  12 (tram), 13 (bus); stops from 12 (stations), 13 (metro, light rail, ferry), 14 (tram),
  15 (bus).
- **Ids for tapping:** ways and stops carry their lines' ids (`pt_ids`). Next to each map there's
  a side file, `<map>.transit.json`, with each line's details: id, mode, number, name, colour,
  operator, network, its routes (OSM id, name, from, to) and its extent (`bbox`: its stops and
  its ways' ends). It's published with the map and listed in the catalogue
  (`"transit": {url, size, sha256}`). Mapsforge maps have no relations, so the details can't go
  in the map itself.
- **Marker:** the maps' comment now says "MapAround maps 2". The app checks only for
  "MapAround maps" today, so step 2 reads the number.
- **Size, measured 2026-12-16** (Geofabrik extracts, both maps built without land):

  | | lines | stops | map | side file |
  |---|---|---|---|---|
  | Israel and Palestine | 588 (12 train, 5 light rail, 1 tram, 570 bus) | 11,795 | 93.2 → 96.1 MB (+3.1%) | 262 KB |
  | Utrecht | 247 (39 train, 3 light rail, 13 ferry, 192 bus) | 3,174 | 66.5 → 67.5 MB (+1.6%) | 108 KB |

  - **City tiles** (TileCostTest with `TILE_BOX`): +2–5% (Tel Aviv z12 +4.7%, z16 +3.1%; Utrecht
    z12 +5.3%, z16 +2.3%). Under the +10% aim, so bus lines stay from zoom 13.
  - **Apps from before step 2:** the copies go into the plain "line" layer with no style, so
    nothing new is drawn. They only cost those bytes.
- **What OpenStreetMap lacks in Israel:** only 17 of the 588 lines have a colour (most bus lines
  have none, and few have a name). 21 bus lines have no number. Step 4's GTFS fills these in.

### 2. The layer (shared code, web and phones) — built

- **The layer:** `DataKind.TRANSIT`, Layers → Data → Movement → "Public transport", on the
  phones as well (`DataKind.PHONES`). No web-only layer. In the web address: `data=transit`.
- **Source:** the tile service serves `/transit/<maps' version>-p2/{z}/{x}/{y}.pbf`
  (`MapTiles.transit`, `MapsforgeToMvt.fill` with `transit`), with layers `lines` and `stops`.
  - **Separate from the map's tiles:** the reader keeps `pt` and `pt_stop` before it decodes
    coordinates (`MfSelector.TRANSIT`). The map's own tiles leave them out (`MfSelector.BASE`),
    so they don't change or grow.
  - **With an online base map:** the tile service is handed the installed and streamed maps.
  - **`TRANSIT_MAKING` (`p2`)** retires MapLibre's cached transit tiles when they're made
    differently, without the map's tiles (`MAKING`).
- **Drawing** (`TransitStyle.kt`; MapLibre's zooms, one below the maps'):
  - **Lines:** under the base map's labels.
    - Rail lines in their colours, side by side (`pt_offset`), with a white casing and number
      badges from 9. Ferries are dashed.
    - Buses from 12, thin, with "5 · 18 · 61" along them from 14.
  - **Stations:** from 11, white circles ringed in their colour, names from 13.
  - **Bus stops:** from 14, names from 16.
  - **Each name once:** a stop's name shows once where a stop on each track (or each side of the
    road) shares it, within about 200 m in the same mode. The tile marks the others `repeat`.
  - **Legend by mode:** a tap hides a mode. It wraps onto a second line when needed (Hebrew).
  - **Note:** where the lines come from, and below bus zoom "zoom in for buses". Credits:
    "public transport: © OpenStreetMap contributors".
- **Old maps:** the app reads the marker's number (`MapAroundMaps.version`). If an installed map
  is below 2 and the layer is on, the Update card offers the region's map. It does so only once
  the catalogue lists that map's `transit`, so not before the maps are rebuilt.
- **Where there's no map here:** streamed maps fill in, as for the map itself.
- **Checked:**
  - Android emulator, in English and in Hebrew.
  - The web app.
  - Both with a map of Israel built by step 1.
- **What OpenStreetMap lacks:** some bus routes in Tel Aviv have their stops but no ways, so their
  stops show and their line doesn't. Step 4's GTFS fills these in.

### 3. Tapping — built

- **The side file** (moved here from step 2: only tapping needs it):
  - Downloaded with its map, and on demand for streamed maps.
  - Checked against the catalogue's sha256.
  - Kept next to the map as `<map>.<map's size>.transit.json`. Line places change from build to
    build, so a side file is only fetched when the catalogue's map has the installed map's size.
    Side files of replaced or deleted maps are removed (`TransitFiles.sync`, a few seconds after
    the maps change).
  - Not on the web yet: GitHub's release downloads have no CORS. The card there says line details
    are in the app. A copy on a CORS-readable branch (like the weather data's) would fix that.
- **How a tap finds them:** the transit tiles carry each feature's map name (`map`) and a `tap`
  key. A tap opens `data:t:@lat,lon`, and the card reads the features under that point
  (`featuresAt`). A line's card is `data:t:l:<map>:<id>`, so a link can open it.

- **A line on a street:** a card with the lines on it (colour and number chips).
- **A chip or a line's badge:**
  - The line's card: number, name, from → to, operator and network, mode.
  - On the map: its whole route is highlighted with its stops, and the other lines are dimmed.
- **A stop:** its name, code and the lines that stop there; a chip highlights that line.
- **Closing a line's card** goes back to the stop or street it was opened from. A street with one
  line opens that line's card straight away.
- **The camera** fits the whole line, but only for a bus line under ~8 km across: further out,
  the maps have no buses.
- **Without a side file** (an older map, no signal yet, the web): the card shows the numbers the
  map draws and says where the details come from.
- **Moved to step 4:** a line's live buses (Israel). Open Bus needs the GTFS route ids, which the
  OSM side file doesn't have.

### 4. Israel from the Ministry's GTFS (daily)

- **The daily job** (a my-pipeline workflow):
  - It fetches the feed, from the Ministry or else Open Bus's copy.
  - It builds a compact Israel transit file covering the next 14 days:
    - for each line variant: number, colour, operator, from → to, its shape (simplified), its
      stops, and the days it runs
    - for each stop: code, name, place, lines
  - It publishes the file where the maps are.
- **The app:**
  - In Israel the app prefers that file to the map's OpenStreetMap lines, since it's complete
    and current.
  - It's fetched on demand with progress and refreshed daily when online; offline, the last one
    is used.
- **Construction and closures that are planned:**
  - The map shows each line as it runs today.
  - A line running unlike its usual way (its most common variant over the 14 days) is marked
    "Changed today", with the usual way faint.
  - A stop no line serves today shows as closed.
- **Licence:** check the Ministry's terms for the feed, and show its attribution.

### 5. Live disruptions (Israel; access to be confirmed)

- **The source:** the Ministry's Service Alerts feed. Find its address and terms first.
- **If it needs a key:** a relay holds the key, since a key can't ship in the app (the tile
  worker, or maparound-server).
- **In the app:**
  - Detours, closed stops and strikes appear on the lines and stops they touch, with the alert's
    text.
  - Refreshed every few minutes while the layer is on.
- **Outside Israel:** OpenStreetMap's lines only for now, with no timetables or alerts.
