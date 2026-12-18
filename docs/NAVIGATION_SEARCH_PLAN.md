# Road names, lanes and better search (plan)

Status (2026-12-18):
- Step 1 (road names at turns) is done and pushed (5fb01c2).
- Step 2 (online search: language, as you type, one ranked list) is done and pushed (8ba1a82).
- Step 4 (the pipeline's lanes, signposts and search index) is done and pushed (my-pipeline
  c85a27e). The maps get them at the next monthly run.
- Step 5 (lanes and signposts in the app) is done and pushed (6b04701).
- Step 6 (offline search from the index) is done and pushed (964f132).
- Step 3 (categories near you or along the route) is built and tested, not yet committed.

## Goal

- **Navigation says where to turn:** "Turn left onto Herzl", "Take the exit towards Netanya", and
  which lanes to be in before a junction.
- **Search finds more, and faster:** addresses and places anywhere in an installed region,
  offline; categories near you or along the route; and better online results.

## What we found

- **BRouter is already the newest release** (1.7.10, 2026-07-17). An "upgrade" brings nothing here.
- **BRouter's data has no names.** Its routing data (rd5) keeps the tags in `lookups.dat` and no
  names. For lanes it has only how many there are (`lanes`), with no `turn:lanes` and no
  `destination`. Its turn hints give the turn type, plus the exit number at roundabouts. No BRouter
  setting or version gives names or lanes.
- **Our maps have the names.** The offline maps keep each road's name (local, plus en, nl, fr, de,
  it, es) and its number (`ref`). `MapsforgeReader` already reads them.
- **The maps can keep lanes.** Map format 5 stores free-text tag values (`value="%s"` in
  tag-mapping, as building heights are kept now), and our reader reads them. Turn lanes and
  signposts need only a pipeline change, not a new format.
- **Search today:**
  - Offline, it scans the maps within 25 km of the middle of the screen, names only. There are no
    addresses: the maps keep house numbers but not `addr:street`.
  - Online (Photon, then Nominatim), it runs only on pressing search. It sends your position but
    not your language.

## Decided (2026-12-12)

- **Keep BRouter** for every profile. Names and lanes come from the maps and work with any engine
  (offline BRouter, brouter.de online, followed tracks).
- **Valhalla is parked** (see [Not now](#not-now)). We revisit it only if steps 1 and 4 aren't
  good enough.
- **Road names first:** app only, no new data.

## Steps

### 1. Road names at turns (built)

For each turn, a **probe** is laid along the route just after it: points every 8 m, up to 64 m, or
up to the next turn if that comes sooner. At roundabouts it's every 10 m, up to 160 m, so it
reaches the road out. The probe is matched to the map's roads:

- the road must be within 15 m of most of the probe's legs, and within 35° of their direction;
- the nearest such road wins, so a pavement or a parallel service road loses to the street;
- roads without names count too, so a route on an unnamed road doesn't get its neighbour's name;
- at roundabouts, closed rings are left out, so the road out is found and not the ring.

- **Where it runs:** the in-app tile service answers `/roads/<probe>;<probe>…` with a line per
  probe (`name␟ref␟highway`). It reads the installed maps, or the streamed ones where none are
  installed (`MapTiles.roads`), with the new `MfSelector.ROADS`, which reads roads and skips
  points.
  - This works the same on Android (a tile worker), iPhone (the line of sight's service) and the
    web (the tile worker).
  - The platforms set `NavigationSession.roadSource`.
- **When:** after each new route, including recalculated ones. The first 4 turns are read at once,
  then the rest in batches of 24 (`NavigationSession.readRoads`). The names go into
  `State.roads`, keyed by the route point of each turn.
- **Words:**
  - `RoadNames.label` gives the name in the content language, else the local one.
  - Motorways and trunk roads show their number first ("Route 6" / "כביש 6"). A road with no name
    shows its number.
  - `RoadNames.spoken` gives the same text, but only when the voice can read it (Hebrew letters
    for the Hebrew voice, Latin letters for the others). Otherwise it's just "Turn left".
  - Texts: `T.nav.onto` ("Turn left onto X" / "פנייה שמאלה אל X") and `T.nav.routeNumber`.
- **Shown in:** the turn card, the voice, the Android notification, the watch, and Android Auto.
  In Android Auto it goes in the step text and in `Step.setRoad`.
- **Tests:**
  - `RoadNamesTest`: matching, probes, the request and answer formats, labels, the voice, the
    texts in English and Hebrew, and a navigation session that reads and says a name.
  - `RoadNamesRealMapTest` (with `MAP_FILE`): with the Israel map, 150 of 150 streets were found
    around Haifa, Tel Aviv and Jerusalem, about 100 ms per 150 on a PC.
  - With `ROUTE_FILE` too (a brouter.de GeoJSON), it prints every turn of a real route with its
    road. On a 25 km car route across Haifa:
    - city turns got their streets ("At the roundabout, take the 3rd exit onto Mivtsa Yonatan");
    - roads with only a number got it ("Turn left onto Route 721");
    - the slip roads with neither got no name, which is right.
  - On the emulator, the turn card read "Continue straight onto Ruppin".
- **Limits:**
  - A turn onto an unnamed slip road gets no name (the turn after it does). Step 5's
    `destination` fixes that.
  - A name that changes with no turn isn't announced.
  - There's no "current road" line yet.

### 2. Online search: language, as you type, ranking (built)

Checked against komoot's server on 2026-12-12:

- **Language.** It has names only in `default` (each place's own), `en`, `de` and `fr`. Any other
  `lang` is refused with HTTP 400. The header the iPhone and web sent (`he,en;q=0.8`) got Hebrew
  users English names.
  - `SearchEngine.photonLanguage` picks: the app's language when it's one of those; else the
    places' own names when the query is in a non-Latin script (חיפה); else English.
  - Only komoot's server gets `lang`. Another Photon server goes by the Accept-Language header,
    which it falls back from quietly.
- **Location bias.** With only `lat`/`lon` (Photon's default bias), "jerusalem" searched from Haifa
  found five Jerusalem Streets and not the city. `zoom=12&location_bias_scale=0.5` puts the city
  first and still finds nearby places ("rami levy": Haifa's first). The "ein gedi" nature reserve
  came up too.
- **As you type.** `SearchEngine.suggest`, via `Searcher.suggest`:
  - Photon only, and only when it's the first search server. A user's own Nominatim isn't swapped
    for komoot.
  - From 3 letters, 700 ms after the last key, at most one request every 1.5 s, and each query
    only once while the search is open.
  - Errors are quiet; pressing search still runs the full chain, Nominatim included.
  - Quick repeated requests got non-JSON answers (throttling), hence the gap.
  - The web uses the browser's non-blocking fetch, so typing doesn't stall.
- **One list** (`SearchMerge.merge`, also used by the car). Typed coordinates come first, then:
  1. how well the name matches, in steps ("Tel Aviv" for the city named "Tel Aviv-Yafo" is as good
     as a street named just "Tel Aviv");
  2. what it is: your places, towns and regions; then villages, peaks, springs, rivers, parks and
     sights; then streets, shops and the rest;
  3. distance from the middle of the map.

  The same place from two sources appears once. A street in pieces appears once (same name and
  kind within 3 km). Online results are scored by their names like the others; the server's looser
  matches (spelling mistakes, other languages' names) come after the closer ones. Results carry
  their OSM kind (`SearchResult.kind`) for this. The rows already show the kind and the distance.

### 3. Categories near you or along the route (app only) (built)

- Chips under the search field: fuel, water, parking, camping, food, toilets, viewpoints. Each
  maps to tags the maps already keep (they're drawn).
- **Near you:** the offline map around you, nearest first.
- **Along the route** while navigating or planning: the map read along the route's line, within
  about 1 km (bike/hike) or 2 km (car). Results are sorted by distance along the route and say how
  far off it they are. "Water along the route" matters for hiking and jeep trips.
- The web reads them through the tile worker, as for road names.

**As built (2026-12-18):**
- **What's in each** (`SearchCategory.kindOf`), from the tags MapAround's maps keep (my-pipeline's
  tag-mapping.xml; mapsforge.org maps keep the same ones):
  - fuel: `amenity=fuel`;
  - water: `amenity=drinking_water`, `water_point`, `natural=spring` unless `drinking_water=no`,
    and anything with `drinking_water=yes` (a well, toilets);
  - food: restaurants, cafés, fast food, pubs, food courts, supermarkets, bakeries, convenience
    shops;
  - parking: `amenity=parking`; camping: `tourism=camp_site`, `caravan_site`;
  - toilets: `amenity=toilets`; viewpoints: `tourism=viewpoint` (with its height).
- **Reading** (`Categories.read`): the map's blocks at zoom 17's level (toilets appear at 17), each
  once, with a new tag filter in `MapsforgeFile.readArea` (`keep`): other ways are left out
  before their points are read.
  - Areas are listed at their label, else their middle. The map writer cuts areas at its blocks'
    edges, so touching pieces of the same kind and name are one area. A point of the same kind
    and name inside an area is that place: the point is kept.
  - Others of the same kind and name within 60 m count once.
- **Where:** the tile service answers `/category/<id>/<south,west,north,east;…>` (up to 16
  boxes, 2,000 places), reading the installed maps and the streamed ones where they reach. All
  three platforms ask it through the hook road names use (`NavigationSession.roadSource`), so the
  web has categories though it has no offline name search.
- **Nearby** (`Categories.near`): within 2 km of you (or of the map's middle when it's 20 km or
  more from you), then 6 and 20 km while fewer than 12 are found; nearest first, 150 at most.
- **Along the route** (`Categories.along`): the route ahead of you (navigating) or all of it
  (planning), in pieces of 5 km, each piece's box widened by 2 km (car, jeep) or 1 km. Eight
  pieces a request; each request's places show as it comes, nearest first.
  - Each place is placed on the route where it's nearest (its distance along it and off it), and
    kept within the buffer and no more than 50 m behind you. A place in two pieces' boxes counts
    once, where it's nearest. In order along the route, up to 400.
  - The rows say "in 12 km · 300 m off the route" ("on the route" within 60 m). Places beside you
    (or the start) say only how far off they are, nearest first.
  - With a route there, the screen offers "Along the route" (the default) and "Nearby".
- **The search screen:** picking a chip clears the text and closes the keyboard; typing clears
  the chip. A place picked is pinned as other results are.
- **Checked on Israel's map** (`CategoriesTest.aRealMap`, on a PC):
  - Around Tel Aviv: 15 fuel stations, 72 water, 150 food, 120 parking, 36 toilets, 29
    viewpoints, 4 campsites (out to 20 km), each in under 0.12 s. Around Mitzpe Ramon, 22
    campsites and 12 viewpoints.
  - Along a 109 km car route from Tel Aviv to Beersheba: 100 fuel stations within 2 km (39
    within 1 km), the whole route read in under 0.1 s, the first of 3 requests in under 0.06 s.
  - On the emulator (Hebrew): the chips, fuel near Tel Aviv, and water along a planned line, with
    "Nearby" next to it.
- **Also fixed:** a name the map keeps only in other languages ("en\bPizzeria") showed the
  language's code; `SearchEngine.display` now takes its first name (offline search too).
- **Not done:** the car (Android Auto) has no categories yet.

### 4. Pipeline: lanes, signposts and a search index (my-pipeline; one map rebuild) (built)

Both go into the same monthly build, so the maps are rebuilt once.

**As built (2026-12-17)**, measured on Israel and Palestine:
- **Lanes and signposts:** the eight keys below are kept as text on the roads.
  - A motorway exit's number goes from the junction node's `ref` to `junction:ref` (a bus stop's
    `ref` stays out).
  - The map writer drops a value it reads as a number (`destination:ref=1`, exit 21), so
    tag-transform.xml puts a `;` after such a value ("1;"). The app leaves the `;` out, as it does
    for `pt_*`.
  - The map grows by 225 KB (+0.22%, 101 MB). The most tags on a road with them is 9 (the format
    allows 15).
  - The maps' comment says `MapAround maps 3`.
  - Read back with the app's reader: 885 roads with `turn:lanes`, 2,391 with `destination`, 1,573
    with `destination:ref`, and the exit numbers on the junctions.
- **The search index:** `<map>.search`, a separate release asset (map-only downloads stay as they
  are). The catalog has `search: {url, size, sha256, format}`. The format, the words'
  normalising and how to search it are in my-pipeline's SEARCH_INDEX.md.
  - Israel: 148,840 entries and 164,767 house numbers on 13,530 streets.
  - 12.2 MB (6.1 MB gzipped), next to the 101 MB map. Names are half of it; bus stops are a
    quarter.
  - Building it takes 25 s, in a process of its own (2.2 GB at most).
  - "Herzl 12 Haifa" (or "הרצל 12 חיפה") finds the house; Arabic and Russian names find
    Jerusalem.

- **Tag-mapping** (ways, `renderable="false"`, `value="%s"`): `turn:lanes`, `turn:lanes:forward`,
  `turn:lanes:backward`, `destination`, `destination:ref`, `destination:forward`,
  `destination:backward`, `junction:ref`. For nodes: `ref` on `highway=motorway_junction` (exit
  numbers), if it isn't kept already.
- **Measure the size on Israel first.** Only roads with these tags grow, mostly motorways and major
  roads.
- **A search index per region**, built from the same OSM extract (pyosmium). It's published
  next to the `.map` in the same release, and the catalog gets its address.
  - **Entries:** every named place, POI, street and area, in all the kept languages plus the
    local one. Each has its kind, a point, and an importance (place rank, population, road class).
  - **Addresses:** nodes and buildings with `addr:housenumber`, `addr:street` and `addr:city`. If
    the city is missing, the nearest place node's name is used.
  - **Format:** a compact binary file the shared code reads with okio:
    - a string table;
    - entries;
    - a sorted token list (normalised words) pointing at entries, for prefix search by binary search.
  - **Normalising:** lower case, no accents, no Hebrew niqqud, final letters folded (ם→מ…),
    gershayim and hyphens dropped.
  - **Measure its size on Israel** before deciding on the format.

### 5. Lanes and signposts in the app (built)

- The `/roads` answer gets the approaching road's lanes and destination. The probe is also laid
  backwards from the turn (50 to 150 m before it).
  - `turn:lanes:forward` or `:backward` is chosen by whether the route goes with the way's drawing
    or against it.
- **Lanes:** split on `|`, then the values in each lane on `;` (left, slight_left, through,
  slight_right, right, merge_to_…). Mark the lanes whose values match the turn.
  - Show the lanes as a strip under the turn card.
  - Android Auto: `Step.addLane` plus a lanes image.
  - Voice, for motorways only: "keep in the left two lanes".
- **Signposts:** "Take exit 21 towards Netanya" (`junction:ref` or the junction node's `ref`, plus
  `destination`/`destination:ref` of the link).
- **Older maps** have no lanes and nothing changes. The maps' Update card already handles maps
  without MapAround's trails, and the same works here.

**As built (2026-12-17):**
- **The answer** (`RoadNames`): each road gets four more fields, `lanes`, `destination`,
  `destinationRef` and `junctionRef`, for the way the route goes along it.
  - `turn:lanes:forward`/`:backward` by the route's direction against the way's drawing. Plain
    `turn:lanes` counts only on one-way roads (`oneway`, motorways, roundabouts).
  - `destination` the same way, plain `destination` also on a two-way road the route goes along
    as drawn.
  - The ";" the pipeline puts after numbers is dropped. An answer with only the first three
    fields (an older service) still reads.
- **Probes:** a driven route (car, jeep) gets a second probe per turn, 30 m to 2 m before it
  (`b`), matched with the legs nearest the turn counting most: where a road is cut in two
  before a junction, its last piece is the one with the turn lanes.
  - Turns that may leave a motorway are marked (`x`). When their road is a `*_link` without its
    own `junction:ref`, the exit's number comes from the map's `motorway_junction` point within
    60 m (read with `MfSelector.POIS`, only there).
  - The turn list reads the signs too, not the lanes.
- **Lanes** (`LaneGuide`): the lanes for a turn are those with its arrows, else the nearest
  arrows (a left turn from a `slight_left` lane, a keep-right from `right`). Shown when there
  are two lanes or more, some for the turn and some not.
  - The strip sits under the banner within 2 km of the turn, drawn left to right in Hebrew too.
  - The voice says them on motorways and trunk roads only, and only when the lanes are at one
    side ("use the right two lanes"; lanes in the middle aren't said).
  - Android Auto: `Step.addLane` with `LaneDirection` shapes and a lanes image.
- **Signs** (`RoadNames.sign`, `Guidance.Sign`): "Take exit 21 towards Netanya, Hadera" (two
  places at most), "Keep right towards Route 4" from `destination:ref`. The road's name is left
  out when the sign says where it goes. A sign the voice can't read (Hebrew places for an
  English voice) is shown but not said.
- **Checked on Israel's map** built with step 4, with car routes from brouter.de:
  - Lanes in Israel are sparse: 67 of the 19,136 road ways around Tel Aviv have `turn:lanes`,
    133 have `destination`. Of the 874 `motorway_junction` points, nearly all have a name
    only; exit numbers come mostly from `junction:ref` on the links ("Take exit 17").
  - Ten routes through lane-tagged junctions: the lanes found and marked as expected. A left turn
    onto Shai Agnon gave `left* | left;through* | through`; a slight right towards Namir gave
    `left | left | right* | right*`. No strip where every lane fits, or for a U-turn.
  - Reading is fast: 28 probes, half of them before-turn ones, in 45 ms.
  - On the emulator, the strip shows under the banner, left to right in Hebrew.

### 6. Offline search from the index (built)

- With a region's index installed, offline search uses it: instant, the whole region, addresses
  ("Herzl 12 Haifa"), and small typos (one letter off in words of 5 or more letters). The 25 km
  map scan stays for maps without an index (imported or mapsforge.org maps).
- The index is downloaded with the map. Existing maps get it through the Update card, or quietly
  with the next map update.

**As built (2026-12-17):**
- **Reading** (`SearchIndex`, common code, okio): opens the file, checks the magic and format 1,
  and reads only the section table, the kinds and the word blocks' first words. Entries, names,
  postings and house numbers are read from the file when needed.
  - A word is found by binary search over the blocks, then a walk through one block of 32. A
    prefix's posting lists sit together in the file, so they're read in one piece (up to 4 MB),
    else list by list.
  - Every word of the query must be in the entry's own words, in its settlement's, or be one of
    its house numbers. A word of 5 letters or more that matches nothing is tried one letter off
    (changed, added or dropped; the same first letter; at most 64 such words), and the results
    count as loose.
  - Normalising is the pipeline's (SEARCH_INDEX.md): lower case, no accents or niqqud, final
    letters folded, apostrophes and gershayim dropped.
- **Results** (`SearchEngine.offline`): a map with an index is searched with it; one without is
  scanned within 25 km as before.
  - A house shows as "Herzl 12" with its settlement under it ("הרצל 12 · חיפה").
  - Other results show their kind (and height, for peaks) and their settlement.
  - Scores: against the whole query, then the entry's own words, else loose
    (`SearchResult.LOOSE`), so the merged list ranks them like the online ones.
- **Downloading** (`SearchIndexFiles`): a moment after the maps change, next to the transit
  details. For each installed map from MapAround's maps of version 3 or newer whose size is the
  catalog's, the index is fetched to `<map>.<map size>.search`.
  - The size and SHA-256 are checked, and the file is opened once before it replaces anything.
  - With "Wi‑Fi only" on and a metered network (Android), it waits for the next time. iPhone
    reports no metered network yet, as for the terrain.
  - A failed download is tried again after 10 minutes. Indexes for maps no longer installed, or
    for an older build of the map, are removed, and so are half-downloaded `.part` files.
  - The web has no side files yet (`sideFiles = false`), so it keeps the 25 km scan.
- **Older maps** have no index in the catalog and nothing changes; the Update card already
  offers newer maps.
- **Tests:**
  - `SearchIndexTest` (8): an index written by my-pipeline's `search_index.write`, embedded as
    base64. It covers normalising, reading, "Herzl 12 Haifa" in English and Hebrew, every kept
    language, prefixes, loose words, and `SearchEngine.offline` with an index next to a map.
  - `SearchIndexFilesTest` (3, Android unit tests): a local HTTP server and a fake catalog. It
    covers a fetch only for the catalog's build and not on a metered network, removal with the
    map, a wrong SHA-256 with an older build's index, and no fetch for an older map.
  - `aRealIndex` (with `SEARCH_FILE`) on Israel's 12.2 MB index (148,840 entries, 88,498 words):
    the same results as the Python reader, 0 to 18 ms a query on a PC.
    - "herzl 12 haifa" finds הרצל 12 in Haifa, and "dizengoff 50 tel aviv" finds number 50.
    - "jerusalm" finds ירושלים.
  - On the emulator, with the step-4 Israel map and its index, "Herzl 12 Haifa" from Eilat put
    "הרצל 12 · חיפה" first, then the online results.
- **Limits:**
  - A change of the "Wi‑Fi only" switch or the network is noticed only at the next maps change
    or start.
  - The index has no streets' house ranges: only numbers that are mapped.

## Not now

- **Valhalla for cars** ([valhalla-mobile](https://github.com/Rallista/valhalla-mobile)). It gives
  names, lanes, signposts and exit numbers directly. Costs:
  - a native library per ABI, plus an iOS build;
  - per-region routing tiles built in the pipeline;
  - no offline routing on the web;
  - two routing engines to maintain, since BRouter stays for hike, bike and off-road.
- **GraphHopper.** Its offline Android support was dropped, and it gives lanes only in its
  navigate endpoint ([PR #2997](https://github.com/graphhopper/graphhopper/pull/2997)).

## Open questions

- ~~The size of the lane tags and of the search index~~: measured on Israel (step 4).
- ~~The same release asset as the `.map` or a separate one~~: a separate one.
- How much as-you-type searching komoot's public Photon tolerates. Our own Photon is a later
  option.

## Sources

- BRouter releases: https://github.com/abrensch/brouter/releases
- BRouter voice hints: https://zod.github.io/brouter/features/voicehints.html
- Kurviger on BRouter's turn instructions: https://forum.kurviger.com/t/app-improve-brouter-turn-instructions/3143
- Valhalla turn-by-turn API: https://valhalla.github.io/valhalla/api/turn-by-turn/api-reference
- Ferrostar route providers: https://stadiamaps.github.io/ferrostar/route-providers.html
- OSRM lanes: https://github.com/Project-OSRM/osrm-backend/issues/2935
- OSM `turn:lanes`: https://wiki.openstreetmap.org/wiki/Key:turn:lanes:forward
- Photon: https://github.com/komoot/photon
- Our maps' pipeline: https://github.com/adam2314/my-pipeline
