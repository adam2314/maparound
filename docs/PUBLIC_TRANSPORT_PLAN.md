# Public transport in the data layers (plan)

Status (2026-12-17):
- **Step 1:** committed and pushed in my-pipeline (c8f14cb; the map writer's fixes, colours and
  number-like text, in 19ccaf5). The maps get the lines at the next monthly run (2027-01-16), or
  sooner if the Maps workflow is run by hand.
- **Step 2:** committed in the app (5674c18), not pushed yet.
- **Step 3:** committed in the app, not pushed yet. A line's live buses moved to step 4.
- **Step 4:** the daily job is committed and pushed in my-pipeline (560fa50); run by hand on
  2026-12-17, it worked and published the file. The app's part is committed (1fd2d58), not pushed
  yet: it reads the job's file and draws Israel's buses from it. "Changed today", closed stops and live buses per line are next.
- **Step 5:** not started.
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

Why (seen on a phone, 2026-12-17): OpenStreetMap has 1,203 bus routes in Israel, about 570
lines. The Ministry's feed has about 3,100 lines running in the next 14 days. In central Tel Aviv,
OSM has no bus on Pinkas Street, and 11 numbers on Namir Road, where the feed has 70 to 84.

- **The daily job** — built in my-pipeline: transit_il.py and .github/workflows/transit.yml.
  - **The feed:** https://gtfs.mot.gov.il/gtfsfiles/israel-public-transportation.zip (145 MB,
    made each evening, 30 days ahead), every night at 01:15 UTC. `--feed` takes another address
    or a zip. Open Bus's copy wasn't confirmed as a fallback (its address isn't published where I
    could find it).
  - **Only buses and share taxis** (route types 3, 715, 8). Trains and light rail stay from the
    maps: OSM has them all with numbers and colours, and the feed's trains have no numbers.
  - **The streets:** the feed's lines on the same street share its points exactly (7.15 million
    segments, 798,000 different). So the streets are cut into ways where the routes along them
    change, each way once with its routes, like the maps' OSM copies: 153,718 ways, 500,000
    points after a 1.5 m simplification.
  - **A line** is a number on the bus. In the Ministry's own form it's the office line id plus
    the number (its line 56002 holds both 2 and 2א, which stay two lines). Each line has its
    routes (directions and alternatives) with from → to and their towns, the days each runs in
    the 14 (a bit a day), its trips, and its GTFS route_id (for the live buses).
  - **Stops:** code, name, English name (the feed's translations), place, and the routes stopping
    there.
  - **Output:** `israel.transit.json.gz` (3.5 MB) and `manifest.json` (feed date, first day,
    sha256, the stops' bbox). They go on the `transit` branch (one commit, replaced nightly),
    which raw.githubusercontent.com serves with CORS, so the web can read it too. The format is
    at the top of transit_il.py.
  - **The Ministry's new form** (Gtfs_10_days.zip now, to take the main name "with advance
    notice") is read too:
    - It has a service a day (calendar_dates), GTFS translations, a 1.7 GB stop_times (skimmed by
      trip id), new long names ("town: stop - town: stop"), and no office line ids.
    - Without them, an operator's routes with the same number are one line where one starts near
      another's end (1 km), or two share a start or an end (300 m).
    - Checked against the office ids: 13 of 3,099 lines split, 4 joined. RouteNetworksByDate.zip,
      which the developer document says maps routes to office ids, wasn't on the server (404).
  - About a minute a run, standard library only. Tests: test_transit_il.py, on a tiny feed in
    both forms.
- **The app** — built (shared code, phones and web: stats/TransitFeed.kt, TransitFeeds.kt):
  - **Fetching:** with public transport on and the map looking at Israel (the live buses' box),
    the app reads the kept file, else fetches manifest.json and the file it names (checked by its
    sha256). It looks for a newer one every 6 hours; offline, the last one is used. The panel says
    "Getting Israel's bus lines (3.5 MB)…" meanwhile. The file is kept in the app's files
    (`transit/`), Documents/transit on iOS, and the browser's saved files on the web.
  - **Reading:** a streaming JSON reader (shared/util/JsonBytes.kt), no tree of objects: the 14 MB
    file reads in about a quarter of a second on a PC. The ways and stops go into a grid of 0.01°
    cells.
  - **The tiles:** where the file reaches a transit tile, its ways and stops go in as the maps'
    (`pt=bus`, `pt_stop=bus`, `pt_name`, `pt_code`, `label`, `map` = `gtfs:israel`). Instead of
    `pt_ids`, each has `pt_set`, its set of routes in the file: a street in Tel Aviv has 80 lines,
    and listing them on every piece doubled the tiles. The tap (Transit.placeFrom) and the picked
    line (TransitStyle: a `match` on its sets) look the lines up in the file. Numbers only from
    zoom 14, where they're shown; a street with more than 8 shows 7 and "+N". At Namir Road the
    tiles are 230 KB at zoom 12, 85 KB at 14, 17 KB at 15.
  - **OSM's buses give way** where the file has buses: a map's bus way or stop is left out when
    its middle point is in a cell the file's ways pass through or its stops are in. Trains, light
    rail and the Palestinian areas' buses stay from the maps.
  - **Today only:** the routes running today (Israel's day, UTC+2) are drawn, and listed on the
    line's card. A line not running today keeps all its routes on the card. Outside the file's 14
    days (offline for two weeks) all routes are drawn. The tiles' address has the file and the
    day, so they're made anew at midnight.
  - **Cards:** the headline has the line's operator after its number ("Bus 570 · Metropoline"),
    for the maps' lines too. A line's directions with their towns when it goes from one to another
    ("Ayalon Mall, Bnei Brak → Binyanei HaUma, Jerusalem"); a line within one town is named after
    it. The routes keep their GTFS route_id for the live buses.
  - **A picked line at any zoom:** the tiles have buses only from zoom 12, so below it the picked
    bus (or tram) line's ways and stops are GeoJSON (`mr-data-transit-pick`, stats/TransitShape.kt),
    drawn up to zoom 12 (stops and their names to 14), where the tiles take over. A timetable's
    line comes from its file (TransitFeed.lineGeoJson, today's routes); a map's line is read from
    its map over the line's box by the tile service (`/transitline/<map>/<id>/<box>`, the way the
    line of sight and the road names are, so phones and the web alike): one read at zoom 15 has
    its ways (zoom 13) and stops (15), both in the maps' 12–21 part. On a PC Haifa–Eilat (1,408
    ways, 70 stops, 184 KB) reads in 0.28 s, a city line in 0.02 s. A streamed map is read only
    for a box up to 0.01 square degrees (about 10 × 10 km): every block in the box is downloaded.
    The card fits the whole line: a small one (8 km) right away, a bigger one once it's drawn
    (otherwise it stays closer in, where the tiles have it).
  - **The web:** the page reads the file the same way and hands its JSON to the tile worker, as
    it does the elevation files. The browser unpacks it (DecompressionStream).
  - **Credit:** "buses in Israel: Ministry of Transport" in the map's credits line while shown.
- **Construction and closures that are planned:**
  - The map shows each line as it runs today.
  - A line running unlike its usual way (its most common variant over the 14 days) is marked
    "Changed today", with the usual way faint.
  - A stop no line serves today shows as closed.
- **Licence:** free to use, copy and pass on. The user confirmed this on 2026-12-17, with lawyer
  Yehonatan Klinger's explanation:
  - data.gov.il says "המידע פתוח לשימוש חופשי ולא נדרש כל אישור מיוחד" (the data is open for
    free use, no special permission needed).
  - Israel's Copyright Act, section 5, gives no copyright in a "fact or data". Courts have allowed
    copying data collections (Maariv v. All You Need; Kavei Meida v. Bell Communications).
  - We still credit the Ministry where the buses are shown.
- **Open:** whether GitHub's runners (abroad) can download from gtfs.mot.gov.il. The first run of
  the workflow will show it. Until the job has published, the app finds no file (404) and keeps
  OSM's buses.

### 5. Live disruptions (Israel; access to be confirmed)

- **The source:** the Ministry's Service Alerts feed. Find its address and terms first.
- **If it needs a key:** a relay holds the key, since a key can't ship in the app (the tile
  worker, or maparound-server).
- **In the app:**
  - Detours, closed stops and strikes appear on the lines and stops they touch, with the alert's
    text.
  - Refreshed every few minutes while the layer is on.
- **Outside Israel:** OpenStreetMap's lines only for now, with no timetables or alerts.
