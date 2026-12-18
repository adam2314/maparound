<p align="center"><img src="docs/store/icon-512.png" width="128" alt="MapAround icon"></p>

# MapAround

An Android map browser built around OpenStreetMap data. You can download maps per country and use
them with no internet connection. It also plans routes and guides you along them turn by turn,
records tracks, shows marked hiking trails,
shares your group's live positions (online and off-grid over LoRa radios), and includes a compass,
a barometer and a GNSS satellite-reception view.

MapAround was born from a love of mapping and of the data behind maps. Maps guide us, and they
should be freely available to all: MapAround is free and will stay free (no ads, no account, no
tracking), and so are its maps. [Supporting it](https://maparound.app/support) pays
for a better web experience and for building the offline maps.

Licence: **GPL-3.0** (see [LICENSE](LICENSE)); bundled components keep their own licences (below).

## Features

| Tab | What it does |
|---|---|
| **Map** | Pan/zoom map, my-location dot with accuracy circle and follow mode, long-press to drop a pin (coordinates, DMS, distance/bearing from you, copy, open in another app). Tap a peak, spring, hut, viewpoint or any place the map labels to pin it with what it is (its name in your language and where it is, its height); **What's here?** lists the places the map shows around it (offline) and Wikipedia articles about places nearby (online), and a place with its own article opens it, in your language when there is one, and shows its picture. *What's here?* also shows photos taken around the point (Wikimedia Commons); a photo opens over the whole screen with its author and licence, and shows where it was taken. Buttons for **search**, layers, the **route planner**, **map tools**, the **3D view** and **track recording**; zoom with pinch or double-tap. **Layers → Legend** explains the map on screen: an offline style's legend is made from the style itself (its roads, track grades, paths, marked trails, water, land, terrain and symbols, as it draws them), an online map's links to its makers' legend. |
| **Search** (on the map, magnifier) | Your saved places, coordinates in any format and map links, and names in the **offline maps** (towns, peaks, springs, streets, paths, hotels…, works without internet) as you type: with MapAround's maps from January 2027 the whole region, addresses ("Herzl 12 Haifa") and a word one letter off, from the search index that comes with the map; with other maps within 25 km of the map centre; **online** search of OpenStreetMap anywhere (Photon, with Nominatim as a fallback) when you press search. **Categories** under the field (fuel, water, food, parking, camping, toilets, viewpoints) list those places from the offline maps nearby, nearest first, or, with a route planned or being followed, **along the route** ahead, in order, with how far off it they are. Picking a result drops a labelled pin there. |
| **Map tools** (on the map, ruler button) | **Azimuth & range** between two points (true and magnetic bearing, mils, back bearing, height difference, slope, place B by bearing + distance). **Line of sight** from A to B with a terrain profile and where the view is blocked, counting the offline map's **buildings, woods, orchards, scrub and trees** (heights from the map, or usual ones) and drawing them in the side view, which has height and distance scales, zooms in to about 100 m across, and lets you drag A's or B's end up or down to set its height; as a **radio link**, with antenna heights at both ends and a frequency (LoRa 433/868/915 MHz, 2.4 and 5.8 GHz, VHF, PMR446, FRS/GMRS or any), it draws the first Fresnel zone on the profile and gives its clearance (60% rule) and the path loss (free space + terrain). **Viewshed**: a circle (250 m–25 km) showing ground in sight (green) and hidden (red). **Coordinate converter**: one point (yours until you set one) in decimal degrees, deg-min, deg-min-sec, UTM, MGRS, Israeli ITM, Plus Code, Maidenhead, Geohash, GEOREF, Web Mercator, ECEF X Y Z and the national grids of Britain, Ireland, Switzerland, the Netherlands and France; type or paste any of them to jump there (**Read as** picks the format where plain numbers could be several grids), find a format by name, and pick the one used on pins. **Coordinate grid** (Layers, or the converter's grid button): the chosen format's grid over the map, closer lines as you zoom in (metric grids in km, degrees, minutes or seconds, or a code's cells with their codes). Line of sight and viewshed fetch the terrain they need themselves when it's missing (a few 1° tiles at most, as the Wi‑Fi-only setting allows). Tap **A** or **B** on the map to pick it (a yellow ring shows which one taps move), press on a point and drag to move it; the panel folds away to one line with the result (on a phone, while it's open, the zoom, record and 3D buttons step aside). |
| **Route planner** (on the map) | Tap points (start, stops, end); tap a numbered point to remove it. Hold a stop and drag it to move it, or hold the line and drag to add a stop there; the line follows your finger and the route is calculated again when you let go. Profiles **Hike / Bike / Car / Jeep** follow paths and roads (**Jeep**: a 4×4 that prefers dirt roads and tracks); **Line** draws straight lines to measure. Shows distance, climb/descent, estimated time and an elevation profile, **Turns** (the route's turns as a list), and **route B** when another way is worth taking; undo, reverse, save to the library. **Start** navigates: a tilted view with the way ahead up that zooms out the faster you go, your speed, the next turn and its distance (driving: the lanes for it, and exits by number and where they lead, "Take exit 21 towards Netanya", from MapAround's maps), the turns ahead as a list, time left and arrival, voice prompts (switchable), a new route when you leave it, and it keeps going with the screen off. The panel folds away to one line (the route's length, time and climb, **Start**). |
| **3D view** (on the map, cube button) | The map in 3D on the whole globe, streamed as you move: terrain relief with the map draped on it (drawn by MapLibre like the 2D map: your offline style, or the online layer, or satellite), detailed near you and coarser to the horizon, a sky with haze, names standing up over the terrain (places, peaks with their heights, huts; hidden behind ridges), and buildings extruded from the offline map close up (heights from OSM `height` / `building:levels`). Zoom out and it's the Earth in space. One finger pans and flings, pinch zooms, two fingers turn and tilt; relief exaggeration ×1–4, buildings on/off, face north. Opening it waits until the relief and the first view's tiles are in, the 2D map showing meanwhile, then tilts in one move. |
| **Places** (Library → Places) | Your own points of interest: save from any pin or your location with a name, category (⭐ favourite, ⛺ camp, 💧 water, 🔭 viewpoint, 🅿️ parking, ⛽ fuel, 🍴 food, ⚠️ danger, 📍 other) and a note. Shown on the map (Layers → Saved places); tap one for route here, share, viewshed, edit, delete. The list searches names and notes, filters by category and sorts by distance, name or date. Import waypoints from any GPX file, share or export places as GPX. |
| **Library** | Routes & tracks, and Places. Library of saved routes and tracks (GPX files): show/hide on the map, elevation profile & stats, share as GPX, rename, delete, **import GPX** from other apps. **Record** a track with GPS; it keeps recording with the screen off. **Embed in a website** copies the code that puts a track on a map in any web page (see the web app). |
| **Party** | Live location sharing for a group (hiking, convoys). Create a party and invite with a QR code or link; be in up to 4 **parties at once**, each its own layers on the map (members, their trails over the last half hour, the meeting point and marks) in its own colour, and each connection (a server, the radio) a layer too ([guide](https://maparound.app/guide/party)); members appear on the map with name, their chosen icon (initial; walker, hiker, runner, Nordic walker, skier, kayaker; cyclist, bicycle, e-bike, motorcycle, moped; car, 4×4, van, truck, caravan) on their colour (16 presets or any mix), age and how their update arrived. Works **online** (MQTT: public servers, or your own `wss://` server, which the invite carries; see the [guide](https://maparound.app/guide/party-server)) and **off-grid over LoRa** through Meshtastic radios paired by Bluetooth; a phone with both acts as a **gateway** between them. SOS alerts, meeting point, route to a member, short messages, "hidden" mode. Each member's speed and heading, height, accuracy, battery and the time of their position; only a real GPS fix (±20 m or better) is put on the map, a rougher one shows as "no GPS fix" with when they were last heard; messages in the order they were written, each with its time; **History** replays a member's way so far on the map (time slider, play ×10–×1200). End-to-end encrypted. Members can also join from a **browser** (the web app), sharing their position while the page is open, online and, in Chrome or Edge, over a Meshtastic radio by Bluetooth too. |
| **Sharing** | Share any point (long-press pin, your location dot, party members, meeting point) as a **link** (Google Maps, OpenStreetMap, and MapAround's web app in OpenStreetMap's pinpoint form), a **GPX waypoint**, or open it in another app. Share routes as **GPX + links** (BRouter-Web rebuilds the route in any browser; Google Maps directions). MapAround also **opens** what others send: `geo:` links, Google/OSM/Apple/Waze/BRouter links, text with coordinates (also degrees-minutes-seconds), GPX files, mapsforge `.map` files, and party invites. |
| **Offline** | Browse MapAround's own map catalog (continents → countries → regions): OpenStreetMap as mapsforge maps with the marked trails, cliffs, path and track grades, surfaces and 4×4-only tracks built in, rebuilt every month by [my-pipeline](https://github.com/adam2314/my-pipeline). While it fills up, regions it hasn't built (yet), and the whole countries too big for its free build machines, are offered from mapsforge.org as basic maps (no marked trails), and a switch shows the whole mapsforge.org list; it's also the list when MapAround's can't be read. An installed mapsforge.org map is offered MapAround's version as an update. Download with the system DownloadManager (background, resumable, Wi‑Fi-only option, storage check), update when the server has a newer file, delete, or **import a map file**: any mapsforge `.map` (e.g. one downloaded in the web app, or OpenAndroMaps) and, on Android, raster maps, from one button. Each section explains itself, with a link to its data's source and to its [guide](https://maparound.app/guide/) (English and Hebrew); the elevation data's source can be changed (your own server). A built-in world map (coastlines, lakes, rivers, borders and names from Natural Earth) is drawn when zoomed out and around the downloaded maps, so the map is never blank; the iPhone app still uses mapsforge's 3 MB world overview download. Looking at a place no installed map covers (zoom 7 and closer), the map says **No offline map here** with the region whose map is made for it (a state of a big country, else the country: "Bayern, Germany"); **Get map** opens this list at that region (Android and the web; the regions' outlines, simplified, are built in: `map/MapRegions.kt`, `assets/regions.bin` by `tools/regions/make_regions.py`). Each map's **⋮** menu adds extras for its area: **contours & hill shading**, **offline routing** and **marked trails**; they keep downloading with the app in the background, with their progress in a notification. **Raster maps**: add **GeoTIFF** scans and orthophotos (`raster/Tiff.kt`, `GeoTiff.kt`: classic and BigTIFF, LZW / Deflate / PackBits / JPEG / WebP, placed by their EPSG code or the projection they describe; big ones without overviews get them built once, `TiffOverviews.kt`), TwoNav / CompeGPS **`.rmap`** files (e.g. scanned 1:50,000 topo sheets) and tile databases, **MBTiles** (from QGIS, GDAL, MOBAC, MapTiler…) and **SQLiteDB** (Locus, OsmAnd, RMaps); big files are read where they are, not copied. ECW can't be read (closed decoder): the app says how to convert it. Where no map is downloaded the vector map is **streamed** from MapAround's or mapsforge.org's map files by HTTP range requests (`shared/stream/MapStream.kt`), in the same style. |
| **Layers** (on the map) | *Offline vector* (all installed maps rendered together) in a **style**: Topo v2 (the default: Topo in Tracestrack Topo's look), Topo, Classic, Osmarender, Biker, Motorider or one you **import** (a mapsforge render theme, `.xml` or `.zip`), each with its own **options** to show or hide parts of the map (Topo: land cover, buildings, boundaries, railways and lifts, names, peaks and springs, points of interest); switches for **contour lines** and **hill shading**; a **marked hiking trails** overlay. Or **online** raster sources: OpenStreetMap France and Germany, OpenTopoMap, CyclOSM, Humanitarian, Esri World Topo and Street, **Satellite** (Esri World Imagery), and national maps (swisstopo, basemap.at, Kartverket, IGN plan and aerial, USGS Topo), plus your own XYZ URL templates (`{s} {z} {x} {y} {-y}`); **import and export** the list of your own. Online tiles are cached on disk. See [docs/map-styles.md](docs/map-styles.md). **Background of the offline map**: its own colours, **satellite imagery**, or one of your **raster maps**, with the vector map's roads, trails, contours and labels drawn on top (switchable). |
| **Android Auto** | The map on the car screen: the same offline/online map, contours, hill shading and trails as the phone, your position (follow mode), the planned route, shown tracks, the recording and party members. Speed, altitude, heading and party status at the top; **Satellite** toggle, re-centre, pan and zoom. "Navigate to" a place from the car routes there and starts **turn-by-turn navigation**: the next maneuver (with its lanes), time and distance left, voice through the car's speakers, and the trip on the car's own displays; Start / Stop / Mute on the car screen. Navigation started on the phone shows on the car as a card with the next turn, also while another app is on the car screen; a tap opens MapAround there. |
| **Wear OS watch** (first version) | The watch app (`wear/`) follows the phone: the next turn with its arrow and distance, the instruction, distance left and arrival, and Stop; or the recording's time, distance and climb, with Stop & save; or Record. Over Google's watch link, in the phone's language. Any watch that shows the phone's notifications also buzzes at each turn ("Turn alerts"). Plan: [docs/WATCH_PLAN.md](docs/WATCH_PLAN.md). |
| **Sensors** | **Compass:** rotation-vector heading with smoothing, magnetic or true north (declination from your position), calibration warning (tilt is in Motion). **Speed:** GPS ground speed (km/h, mph, knots, m/s) with its accuracy, heading of travel, walking pace, a trip counter (distance, max, average while moving, moving/total time) and a 10-minute chart; keeps the screen on. **Motion:** inclinometer for vehicles (pitch and roll drawn as a car from the side and behind, amber at 15°, red at 25°, **Set as level** for a phone in a holder); accelerometer (total g, x/y/z, movement without gravity, peak, a G-meter for braking/accelerating and cornering, 10-second chart); gyroscope (turn rate left/right, x/y/z °/s, chart); sensor model and range. **Barometer:** pressure (hPa / inHg / mmHg), barometric altitude, calibration by known elevation, GPS altitude or QNH, live trend chart with hPa/h. **Satellites:** live GNSS reception — fix state, satellites in use / in view, sky plot, per-satellite C/N₀ signal bars, constellation and band, TTFF, accuracy, speed, course. |

Map extras per area (all optional):

| Extra | Source | Size | Notes |
|---|---|---|---|
| Contours & hill shading | AWS Terrain Tiles | 30 m: ~26 MB per 1°×1°; 90 m: ~3 MB | Contour lines are generated on the phone. |
| Offline routing | brouter.de (BRouter) | 5°×5° blocks, 2–300 MB each | Without it, routes are calculated online by brouter.de. |

Missing sensors (no barometer, no GPS, and so on) show an explanation instead of crashing.

## Supporting MapAround

MapAround is free and will stay free. Donations through
[GitHub Sponsors](https://github.com/sponsors/adam2314) pay for a better web experience (the maps
hosted where a browser may read them, a domain), for building the offline maps (the biggest
countries need bigger machines than the free ones) and for the app stores. The
[support page](https://maparound.app/support) (also in Hebrew; `docs/support.md`)
lists the costs and other ways to help: testing, improving OpenStreetMap, translating.

## Build

Requirements: Android Studio (Ladybug or newer) **or** JDK 17 + Android SDK 35.

```bash
./gradlew :app:assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew :shared:testDebugUnitTest # shared logic on the JVM: catalog, contours, elevation, GPX, routing
                                    # geometry & navigation, trails, party, links, map tools & coordinates, tilt & trip
                                    # stats, places, search, RMAP, 3D tiles & buildings, mapsforge reader
./gradlew :app:testDebugUnitTest    # Android-side: map layers & theme, trail rendering, BRouter, MQTT
# optional live tests: MQTT_LIVE=1 (public broker), BROUTER_SEGMENTS=<dir with E35_N30.rd5>,
# VIEWSHED_DEM=<dir with N47E009.hgt> (viewshed on real terrain; PNGs to VIEWSHED_OUT),
# MAP_FILE=<a mapsforge .map> (reader vs mapsforge, offline name search on a real map)
./gradlew :app:installDebug         # install on a connected phone
```

**Web app** (Kotlin/Wasm; needs Node.js on the PATH, as the build doesn't download one):

```bash
./gradlew :webApp:wasmJsBrowserDevelopmentRun        # builds it and opens it in the browser
./gradlew :webApp:wasmJsBrowserDistribution          # the files to host: webApp/build/dist/wasmJs/productionExecutable
```

On Windows the production build's optimiser (Binaryen's wasm-opt) can crash; the development build
(`:webApp:wasmJsBrowserDevelopmentExecutableDistribution`) works there, and GitHub Actions builds
the production one (`.github/workflows/pages.yml`, which publishes the website and the app). Both
include the tile worker (`webTiles/`, put in `tiles/`), which is always a production build: it is
small enough for wasm-opt, and only that build drops the UI code the worker can't load.

The shared tests also run on the iOS simulator in GitHub Actions (`.github/workflows/ios.yml`,
macOS runners); its latest log is on the `ci-ios-shared` branch and a simulator screenshot of the
iOS app on `ci-screenshots`.

minSdk 26 (Android 8.0), targetSdk 36 (Android 16, as Google Play requires). Uses Kotlin, Jetpack Compose (Material 3) and
[mapsforge](https://github.com/mapsforge/mapsforge) 0.25 for map rendering. It has no Google Play
services dependency, so it also works on de-Googled phones.

## Topo style, contours & hill shading

The Topo style (`app/src/main/assets/themes/topo.xml`) is a hiking map:
- cream base, soft land cover;
- brown contours with elevation labels on the major lines;
- brown trails with a white casing, double-line tracks by grade;
- colour-coded roads, and peaks with their elevation.

The point-of-interest sections come from the mapsforge default theme. `topo.xml` is the only source
for the style: edit it directly, then check the result with the preview tool below. Sample renders
are in [`docs/topo-preview/`](docs/topo-preview/).

Its `<stylemenu>` makes it modular: land cover, buildings, boundaries, railways & lifts, names,
peaks & springs and points of interest are options in Layers, and each one switches a category of
rules (`cat="…"`). The same works for any style with a menu, built in or imported (Android). The
shared `StyleMenu` turns the choices into categories for mapsforge on Android and for the MapLibre
conversion on iOS. How to write or import a style, and the extra map data MapAround gives it
(contours, marked trails), is in [docs/map-styles.md](docs/map-styles.md).

How the terrain works (`app/src/main/java/app/maparound/terrain/`, plain Kotlin with no Android
dependencies):
- **`ContourDataStore`** is a virtual mapsforge data source. For each tile it samples the
  elevation grid, traces contours with marching squares (`Contours`) and returns them as ways
  tagged `contour=minor|major` + `ele`. The renderer then styles, smooths (`curve="cubic"`) and
  labels them like any other map feature.
  - Intervals adapt to zoom: 100/500 m at z11, 50/250 m at z12, 20/100 m at z13–14, 10/50 m from z15.
  - Contours are cut at the maps' coastline.
- **Hill shading** is mapsforge's own (`AdaptiveClasyHillShading`) on the same `.hgt` files.
- **`HgtProcessor` and `CoastMask`** run once per downloaded tile:
  - optionally reduce the tile to 90 m;
  - flatten the sea floor and the blocky land data that spills past the OSM coastline to 0 m,
    which mapsforge's sea rendering can't hide;
  - keep real below-sea-level land (Dead Sea and Jordan rift, Death Valley and similar basins).

### Previewing the style on a PC

`tools/topo-preview` renders PNGs with the same engine, theme and contour code, with no phone needed:

```bash
./gradlew :shared:compileDebugKotlinAndroid   # the shared code it uses (again after changing it)
./gradlew -p tools/topo-preview run --args="prep raw-hgt/ dem/ high maps/"
./gradlew -p tools/topo-preview run --args="app/src/main/assets/themes/topo.xml maps/ dem/ out/ alps:47.13:9.58:15"
```

Get the raw `.hgt` files from `https://elevation-tiles-prod.s3.amazonaws.com/skadi/N47/N47E009.hgt.gz` and unzip them. In Git Bash
on Windows, prefix the commands with `MSYS_NO_PATHCONV=1`.

## Routes, tracks & trails

- **Route planner** (`routing/`): `PlannerSession` holds the waypoints and recalculates shortly after
  each change. A long press within 24 dp of a stop, or 16 dp of the line, picks that stop or a new
  one on that leg up (`RouteEdit`); while it's dragged, the legs next to it are drawn straight and
  the route is calculated once it's let go (one undo step). `RoutePlanner` uses the embedded **BRouter** engine (`OfflineRouter`, vendored in
  [`brouter/`](brouter/README.md), MIT) when the routisong data for every point is downloaded,
  otherwise the public brouter.de server; if an offline route runs off the downloaded area, it
  falls back to the server when online. Profiles: `hiking-mountain`, `trekking` (bike), `car-vario`.
  Hiking times use the DIN 33466 rule (4 km/h, 300 m/h up, 500 m/h down); bike and car times come
  from BRouter. **Line** mode measures straight lines, with heights sampled from the terrain data.
- **Navigation** (`routing/Navigator`, `NavigationSession`, `Guidance`): the turns come from
  BRouter's turn hints (`turnInstructionMode` 2 offline, `timode=2` online), plus each stop and the
  arrival; straight lines get turns from their shape at the stops. Each GPS fix is matched to the
  route near where you were (the direction of travel tells apart the two legs of an out-and-back),
  then the next maneuver is announced up to three times: far ahead, near ("In 300 metres, turn
  right", with "then …" if the next one follows closely) and at the turn. The distances depend on the
  profile and grow with speed. After 3–4 fixes 30–60 m off the route, a new route is calculated from
  where you are to the stops still ahead (offline, or online without routing data), at most every
  15 s. A foreground service (`NavigationService`) keeps the fixes coming with the screen off and
  shows the next turn in its notification; the voice is Android's TextToSpeech, as navigation
  guidance (music ducks). Navigation ends two minutes after you arrive.
  **On a watch:** every instruction (`NavigationSession.announcements`, also with the voice off) is
  posted as a short notification of its own, "Turn alerts", while MapAround isn't on screen: watches
  show the phone's notifications but not ongoing ones such as the next-turn one, so this makes any
  watch that mirrors notifications (Wear OS, Galaxy Watch, Garmin, Suunto, Amazfit…) buzz at each
  turn, on leaving the route and on arriving. It vibrates (no sound), replaces the one before, goes
  after a minute, and is turned off like any notification category in Android's settings.
  **Navigate** on a route in Library: a planned route is calculated again along its stops (its
  turns); a recorded or imported track (or a route that can't be calculated) is followed as it is
  (`NavigationSession.follow`): its bends of 60° or more after smoothing to 12 m
  (`Guidance.shapeTurns`) are the turns, and off it, the way back goes to its nearest point ahead
  (by the router, else straight up to 2 km; further, it waits until you're near it).
- **Tracks** (`tracks/`): every route and track is a GPX 1.1 file in `files/tracks/`.
  `RecordingService` is a location foreground service; each fix (accuracy ≤ 40 m, ≥ 3 m from the
  last) is appended to `recording.journal` first. If Android restarts the service after killing
  the app, the same track continues; a cut-off recording is saved as a "(recovered)" track. Climb
  uses a 4 m hysteresis to ignore GPS noise.
- **Marked trails**: built into MapAround's own maps (their "trails" layer, one line per waymark
  colour, side by side where routes share a path); the Topo styles draw them. Other maps get the
  online overlay from waymarkedtrails.org. (The per-area download from the Overpass API is gone;
  its old files in `files/trails/` are deleted at start.)
- **Party = 16-byte id + 32-byte secret**, shared as the web link
  `https://maparound.app/party#<code>?n=<name>` (QR code or link; `&s=<server>` for each of the
  party's own servers), so messaging apps make it tappable and a phone camera opens it. The page
  (`docs/party.html`) opens the app with `maparound://party/<code>?n=<name>`, or the way to get it
  (the Android beta page); the code stays after the `#`, which browsers never send to the site.
  From the secret come the party's AES key and its 2-byte tag (HMAC-SHA256).
- **Packets** (`LinkEnvelope`, `LinkMessage`): a 14-byte header that relays read without the key
  (type, hops, tag, sender, time, seq), then the body, sealed with **AES-256-GCM** and an 8-byte
  tag; the nonce is the sender, time and seq, so it never repeats. A position is 32 bytes (54 in
  the first versions), 45–56 with the way you went since the last one. Types: POS, HELLO (name,
  colour, icon, radio node, mode, the marks' summary), SOS and ACK, TEXT, LEAVE, MARK, LIVE, and
  DIGEST and WANT for catching up on the radio. A member's icon and colour are drawn from
  `party/PartyLook.kt`, the same shapes in the list, on Android's map and on iOS's.
- **When positions go** (`LinkParty`, `Positions.kt`, `AutoMode.kt`): from your speed and heading
  the others' phones carry your marker on; yours sends a position when that guess is off (15 m
  online), when you stop or start, and at least every minute (on the radio, every 10), each with
  the way you went since. The pace follows a mode chosen by itself: **Live** near another member
  or the meeting point, in an SOS, or moving while charging; **Saver** on a low battery, standing
  still for 10 minutes, or with no one heard for half an hour; **Normal** otherwise, a step down
  when the radio's channel is busy (spec §3).
- **Marks** (`Marks.kt`, `MarkBook.kt`): points, lines, areas and circles that anyone in the party
  can add, edit and delete. Each mark is four registers with versions, so every phone ends up with
  the same; on the radio, phones compare summaries (DIGEST) and ask for what they lack (WANT). The
  meeting point is one. They're drawn on the map; making and editing them in the app comes later.
- **Connections** (`LinkHub`): any number of MQTT servers and radios at once, each a stream.
  - **Online** (`LinkMqtt`, `MqttWire`): MQTT 3.1.1 over secure WebSockets, the same on Android
    (OkHttp) and in the browser. Topics are `maparound/link1/<tag>/<sender>/<kind>`; each member's
    latest position, hello and SOS, the marks' full states and the party's Live are kept
    (*retained*), so whoever joins sees everyone at once. A party uses the free public servers
    (broker.emqx.io, test.mosquitto.org, broker.hivemq.com) unless its invite names its own
    `wss://` server. Servers only see ciphertext, but also the party's tag, member ids, timing and
    IP addresses ([guide](https://maparound.app/guide/party-server)).
  - **Private servers:** on a party's own server, the app logs in with each party's
    `tag.sender.token` (a secret made when joining), so only your phone can send as you.
    [maparound-server](https://github.com/adam2314/maparound-server) uses it for verified ids,
    approval, bans, mutes and a message log.
  - **LoRa** (`MeshRadio`, shared; the Bluetooth is Android's `MeshtasticTransport` or the
    browser's `WebRadio.kt`): a Meshtastic radio over Bluetooth LE with its official phone API.
    Party packets are `PRIVATE_APP` (port 256) broadcasts on its primary channel, at most 200
    bytes, within an airtime budget (on average one every 20 s; SOS and ACK outside it, SOS first).
    Positions broadcast by other Meshtastic radios (say a tracker in another vehicle) show as grey
    "radio" markers.
  - **Relaying:** a **gateway** phone (radio and online, or two servers) passes each party's
    packets between its connections unchanged but for the hop count (at most 3). Onto the radio:
    a member's position at most once a minute, nothing stale, and of a server's log only the last
    30 minutes.
- **Several parties at once** (`LinkSession`): up to 4, each with its own id, token, sequence
  numbers and switches (kept as `p<n>.*`), over one hub that shares the connections: one MQTT
  connection to a server, one radio. Your name and look, the radio, the online switch and the
  gateway are the same for all; an SOS goes to every party that's on.
- **On the map** (`ui/PartyMapLayers.kt`, `ui/PartyLayersUi.kt`): in **Map layers → Overlays**,
  each party's members, their trails (the last 30 minutes), its meeting point and marks, and each
  connection are layers. A member sits at their newest position from a connection that's shown; an
  SOS always shows. With several parties, each one's markers have its colour round them and its
  name after theirs ([guide](https://maparound.app/guide/party)).
- **History** (`LinkHistory`): every position received, and the trails they carry, in time order,
  at most 5,000 a member, kept while the party runs (not yet across restarts). **History**
  replays a member's way on the map (`ui/PartyHistoryUi.kt`): the way in their colour, the marker
  moving between positions, long stops skipped.
- **In the browser** (`webApp/.../WebParty.kt`, `WebRadio.kt`): the invite page's *Join in your
  browser* opens the web app with `app/#party=<code>?n=<name>`; the app takes the code out of the
  address and asks for a name before joining. A full member, on the same `LinkSession` as the app:
  it sends its position (the browser's), hellos, SOS, the meeting point and messages. Where the
  browser has Web Bluetooth (Chrome, Edge; not Safari, so not on iPhone, nor Firefox), a
  Meshtastic radio too. The position goes only while the page is open (phones stop pages in the
  background). SOS alerts and messages show as notifications while the page is hidden; the
  invite's QR code is drawn with qrcode-generator (MIT). The browser's Web Crypto is asynchronous
  only, so AES and HMAC are plain Kotlin (`PureCrypto`, checked against the platforms' in the
  tests).
- **Battery** (`LinkSession`): the party wakes only when something is due (a fix, a packet, a
  timer, at most 30 s apart), takes a GPS fix as often as the busiest party's mode needs (2 s in
  Live or an SOS, up to 10 s moving, 20 s standing still, none while hidden), and pings a server
  only after 50 s of sending nothing.
- **Background**: `PartyService` (Android) is a location foreground service with one notification
  for every party that's on; it keeps sharing with the screen off and resumes after a restart. An
  SOS, a message and a new meeting point raise notifications, with the party's name when you're
  in several.

### Setting up Meshtastic radios

1. Flash/configure each board with the official Meshtastic app or web flasher: same **region**
   (your country's band) and the same **primary channel** on every radio. The default channel
   works; party content is encrypted with the party key anyway.
2. Close the official Meshtastic app (only one phone app can be connected to a radio).
3. In MapAround: Party → Connections → **Pair** → pick the radio. Android asks for the radio's
   Bluetooth PIN: shown on its screen, or `123456` on boards without one.
4. Keep **Gateway** on for at least one phone that has mobile data, so radio-only members and
   online members see each other.

## Map tools

Open them with the ruler button on the map. Tap the map to place **A**, then **B**; further taps
move the picked point. Tap A or B on the map (or its chip) to pick it, ringed in yellow; press on a
point and drag to move it at once (Android and the web: `MapListener.onPress`; on iPhone a long
press, then drag). The panel's handle folds it to one line (`ui/MapDrawer.kt`, also the route
planner's and a replayed history's). The tools use the downloaded terrain (contours & hill
shading extra); azimuth and the converter work without it.

- **Azimuth & range** (`tools/Sight.kt` → `Geodesy`): great-circle distance and initial bearing
  (true north), magnetic bearing from Android's World Magnetic Model (`GeomagneticField`), NATO mils
  (6400), back bearing, and with terrain the heights at A and B, height difference, vertical angle and
  slant range. The compass button places B from A by a bearing (degrees or mils, true or magnetic) and
  a distance (`2.5 km`, `800 m`, `3 mi`, `2 nm`).
- **Line of sight** (`LineOfSight`): samples the terrain along A→B at the terrain's own resolution
  (about 30 m), lowers far ground for Earth curvature with standard refraction
  (drop = d²/2R × (1 − 0.13), about 7 m at 10 km), and checks the sight line from the eye at A
  (default 1.7 m) to the target at B (default 1.7 m). It reports in sight / hidden, the blocking
  point and by how much, or the clearance. The map line is green where A sees the ground and red where
  it doesn't; the panel draws the profile with the sight line.
- **Buildings and trees on the line** (`tools/Surface.kt` → `SurfaceAlong`; the Sight tool's
  "Buildings and trees" switch, on by default): the map blocks the line crosses are read at zoom 17
  from the offline maps (and streamed ones where they reach), by the shared tile service
  (`/surface/<lat>,<lon>/<lat>,<lon>`: on Android a tile worker, on the iPhone a tile service of its
  own, in the web app the tile worker). Where the line runs inside a building, woods
  (`landuse=forest`, `natural=wood`), an orchard or scrub, or past a tree (`natural=tree`, within
  its crown) or through a row of them, that stretch gets a height: the map's (`height`, floors × 3 m)
  or a usual one (house 7 m, woods 15 m, orchard 4 m, scrub 2 m, tree 8 m), said as "about". Their
  tops block the view like the ground, and each is also looked at where it begins and ends, as a
  house is narrower than the terrain's step. The building A or B stands on doesn't count (give the
  eye's height on it), nor woods within 20 m of either end. Lines over 100 km get none. The verdict
  names what's in the way when the ground under it is below the line, and says when bare terrain
  would have let A see B; for a radio link they count in the Fresnel zone too.
- **Radio link** (the Sight tool's switch; `LineOfSight.Fresnel`): the heights become antenna heights
  and the line runs antenna to antenna, with radio's effective Earth radius (k = 4/3, about 6 m drop
  at 10 km). Along the path it computes the first Fresnel zone, r = √(λ·d₁·d₂ / d), and how much of
  it the ground leaves clear; the verdict is clear (60% or more of the zone clear), partly blocked or
  blocked. Path loss is free space (32.44 + 20 log d[km] + 20 log f[MHz]) plus the tightest point as a
  single knife edge, J(v) of ITU-R P.526. The profile shows the zone as a lens, its 60% line dashed,
  and the ground green / amber / red by how far it reaches into it. Antenna gain and cable loss
  aren't included.
- **Terrain on demand** (`TerrainData.ensure`): line of sight, the viewshed and the 3D view fetch
  the 1° elevation tiles their area lacks without asking (at most 6, at the detail last chosen, not
  on mobile data when Wi‑Fi only is on), show the download's progress and carry on when it's in;
  tiles that didn't come (no connection) wait for *Try again*. So does the map for its contour
  lines and hill shading: from zoom 10, the tiles under the screen within your offline maps' areas
  (a note at the top shows the progress; tiles with no data, the sea, aren't asked for again). The
  web app fetches the same tiles with the browser (`WebTerrain`: its gzip, every third sample, so
  standard detail), keeps them with its files and hands them to its tile worker, which draws the
  contours and hill shading from them.
- **Viewshed** (`Viewshed`): radial sweep from A, one ray to every edge cell of a grid of up to
  601×601 cells laid out in Web Mercator (so it lines up with map pixels). Each ray samples terrain at
  the same spacing as the line of sight, so both tools agree (checked against brute-force sight lines
  on real Alpine terrain: 98–99.8 % of cells match). Target height 0 = the ground itself; set it to
  e.g. 2 m to see where a person or a car would be visible. Typical time on a PC: 0.1–0.3 s.
- **Summits**: terrain data rounds peaks off (Säntis is 2449 m in the 1″ data vs 2502 m), and a
  point tapped on a summit often sits just below a nearby crest that hides half the view. When ground
  within 100 m of A is 3 m+ higher, the panel says so and offers **Move A up**.
- **Coordinate converter** (`tools/Coords.kt`): writes and reads
  - decimal degrees, degrees + minutes, degrees + minutes + seconds (N/S/E/W before or after, °′″ or
    plain spaces, `lat/lon` labels);
  - **UTM** and **MGRS** (WGS 84, 80°S–84°N with the Norway/Svalbard zone exceptions; MGRS at 1 m to
    100 km precision, with or without spaces). Krüger series: within 5 mm of PROJ;
  - **Israeli Transverse Mercator** (ITM, EPSG:2039) with EPSG's "Israel 1993 to WGS 84 (2)"
    7-parameter transformation (±0.5 m; the old 3-parameter shift is ~10 m off), around Israel only;
  - **Plus Codes** (Open Location Code, full or short codes near the map centre, e.g. `GM+MR Jerusalem`);
  - **Maidenhead** locators (amateur radio, 4–8 characters);
  - (`tools/Grids.kt`) **Geohash**, **GEOREF** (to 0.01′), **Web Mercator** (EPSG:3857), **ECEF**
    X Y Z (on the ellipsoid), the **British National Grid** (OSGB36 by the OS Helmert, about 5 m;
    letters or numbers), **Irish ITM** (EPSG:2157), **Swiss LV95** (and LV03) and **Dutch RD** by
    their agencies' approximate formulas (about 1 m), **Lambert 93** (EPSG:2154). Plain pairs that
    could be several grids (RD, Irish ITM, Web Mercator) are read when named ("RD 155000 463000",
    "EPSG:2157 …") or chosen in **Read as**; the others are told apart by their ranges.

  Reference values in `CoordsTest` come from pyproj (EPSG), the `mgrs` library and Google's
  `openlocationcode`. The chosen format is shown on pins and copied by their copy button. Grid
  references shared to MapAround as text (e.g. an MGRS string in a message) open as a pin.

## The map on the GPU (MapLibre)

The 2D map, on the phone and in the car, is drawn by **MapLibre Native** (the OpenGL ES build),
like on the iPhone, and driven by the same shared code (`map/maplibre/MapLibreSurface.kt`):

- **Offline maps become vector tiles on the phone.** The shared `TileService` reads the mapsforge
  `.map` files with its own Kotlin reader and writes Mapbox vector tiles (`shared/mvt/`), with the
  built-in world (Natural Earth) where no map is installed and below zoom 8 (its country borders
  only below zoom 8: from there the maps' own, so the two never run side by side); contours and
  Terrarium elevation tiles for hill shading come from the elevation files. MapLibre asks for them
  over HTTP from a host that never resolves (`tiles.maparound.invalid`): an interceptor in its OkHttp
  client (`map/gl/GlTiles.kt`) answers on the phone, a few tiles at a time on a small pool of
  readers. URLs carry a key of the data, so MapLibre may cache tiles for good. MapLibre holds back
  every HTTP request while the phone has no network, these too, so the app tells it it's always
  connected (`MapLibre.setConnected(true)`) and tells it again when a network comes up, which
  makes it retry the online tiles at once; without that, the offline map, contours and trails
  didn't draw with no signal.
- **Styles** are the same mapsforge themes, turned into MapLibre layers by the shared `ThemeStyle`
  (Topo, Topo v2, Classic, Osmarender, Biker, Motorider and imported ones; their options draw fewer rule
  categories). Theme symbols are drawn from their SVGs when MapLibre first needs them, marker
  images (places, party, waypoints, the pin) from their names (`map/gl/MarkerBitmaps.kt`, the same
  look as the iPhone's).
- **Android only**: raster maps (`raster/…`, drawn by the RMAP/MBTiles/SQLiteDB readers), the
  downloaded marked trails (`trails/…`, their cliffs and ridges inside the map's own tiles) and
  the viewshed image (`viewshed/…`) come from the same tile server.
- **Label fonts** are in the app (`assets/fonts`, Noto Sans glyph ranges from
  `tools/fonts/fetch-fonts.sh`, the iPhone's set); Chinese, Japanese and Korean come from the
  phone's own fonts.

## Android Auto

MapAround is a **navigation-category car app** built with the Android for Cars App Library
(`car/`). Android Auto hands the app a drawing surface; `CarMapRenderer` puts a private virtual
display on it and shows the same MapLibre map as the phone there (in a `Presentation`), with text
and symbols scaled for the car screen and centred in the part the car's own controls leave free. It follows the same live data as the phone (base map
and style, planned route, tracks, recording, party). Pan, pinch and double-tap come from the car's
touch screen; the template has zoom buttons, re-centre and a satellite toggle. While navigating
(`CarNavigation`), the template's routing card shows the next maneuver (arrows drawn from the same
shapes as the phone's, `TurnGlyph`), `NavigationManager` gets the trip for the car's cluster or
head-up display, and stopping navigation from the car stops it on the phone too. Android Auto lets
no app take the car screen by itself: while navigation runs on the phone, its notification carries
a `CarAppExtender`, so the car shows the next turn as a card (a pop-up once) while another app is in
front, and a tap opens MapAround's car app in navigation (`CarPendingIntent`).

**Using it with a sideloaded build** (Android Auto only lists Play Store apps unless you allow others):

1. On the phone open **Android Auto settings** (Settings → Connected devices → Connection
   preferences → Android Auto, or search for "Android Auto").
2. Scroll to **Version** and tap it about 10 times until it offers developer settings; accept.
3. ⋮ menu → **Developer settings** → enable **Unknown sources**.
4. Connect to the car (cable or wireless). MapAround appears in the car's app launcher.

**Testing on a PC without a car** (Desktop Head Unit, SDK package `extras;google;auto`):

1. Steps 1–2 above, then ⋮ menu → **Start head unit server**.
2. `adb forward tcp:5277 tcp:5277`
3. Run `<sdk>/extras/google/auto/desktop-head-unit.exe` (e.g. `-c config/default_720p.ini`).

The car map uses the phone's location permission (grant it once in the phone app). Release builds
only accept known Android Auto hosts (`hosts_allowlist_sample`); debug builds accept any host,
including the desktop head unit. Navigation has been tried in a car with Android Auto connected.

## Places and the 3D view

- **Places** (`places/`) are stored as GPX waypoints in `files/places.gpx` (name, `<desc>` note,
  `<ele>`, `<time>`, a Garmin-style `<sym>`, and `<type>maparound:camp` etc. for the exact
  category), so the file opens in other apps as it is. Imported waypoints from other apps get a
  category guessed from their `<sym>`/`<type>` (Campground → camp, Drinking Water → water, Summit →
  viewpoint…); duplicates (same name within 10 m) are skipped. A GPX shared to MapAround adds its
  waypoints to Places (a single waypoint just opens as a pin).
- **3D view** (`three/`) is the whole globe, streamed around the camera: from a hiking path up
  to the planet in space.
  - **On the globe**: every tile is placed on the WGS84 ellipsoid in Earth-centred coordinates
    (shared `three/Globe.kt`) and drawn relative to the eye, so floats stay exact up close. The
    camera orbits a point on the ground; drawing back past ~300 km it turns to look straight
    down, and from far enough away the Earth hangs in space.
  - **Which tiles**: a quadtree over Web Mercator tiles from zoom 2 (`GlobeTileSelector`). A tile
    is split while the eye is closer than 1.6× its size, so ground near you gets zoom 15–17
    tiles and the horizon coarse ones; tiles beyond the horizon (seen from every corner, also
    lifted by the highest ground) or outside the view are skipped (≤150 tiles). While a tile's
    children load, the tile itself (or an ancestor) is drawn, so there are no holes; coarse tiles
    load first, then the nearest detail, and what appears where nothing was fades in.
  - **Each tile**: the map picture is drawn by **MapLibre** (`three/TileTextures.kt`, snapshots
    of 512 px centred on the tile) in the same style as the 2D map: offline maps, the built-in
    world, contours, trails, the background (satellite, raster map) or the online layer, without
    labels and hill shading (the light shades the relief). The terrain is a grid (33×33 near you
    and for the big curved tiles, else 17×17) from the elevation data, with a "skirt" around the
    edge that hides cracks between tiles of different detail.
  - **Names stand up** over the terrain (`LabelOverlay`): places, peaks with their heights,
    passes, huts and lakes from the offline maps, and the world's countries, seas and cities from
    farther away. Each sits on a short stick above its spot; it's hidden behind ridges (the line
    of sight is checked against the elevation data) or beyond the horizon, the most important
    first where they'd overlap. They're drawn as text over the 3D picture, sharp at any angle.
  - **Buildings** load for zoom-16 tiles within ~2.5 km: ways tagged `building` from the offline
    `.map` files, triangulated by ear clipping and extruded from the lowest ground under their
    corners to `height`, or `building:levels` × 3 m (+ `roof:levels`), or a typical height for the
    building type.
  - **Sky and atmosphere**: a sky from the horizon's haze to blue overhead; from high up, space
    with a thin glowing band above the Earth's rim, and the atmosphere's tint at the globe's edge.
    Haze thickens with distance near the ground and thins with height. Light from the north-west.
  - **Opening it** (Android, `prepareIntro` in `three/Scene3DView.kt`): the 2D map stays while
    the relief's elevation data comes (if it's missing) and the tiles that decide how the first
    view looks load (straight down all in, the turned view at most a level coarser); then the view
    appears straight down, as the map was, and turns into 3D in one eased move. Without a
    connection it goes ahead after a few seconds.
  - OpenGL ES 3 with 4× multisampling and anisotropic filtering; GPU memory is bounded (oldest
    unused tiles are dropped). One finger pans (a flick keeps it gliding), pinch zooms, two
    fingers twist to turn and slide up/down to tilt, double-tap zooms in smoothly.

## Backgrounds, raster maps & search

- **Hybrid map** (shared `map/maplibre/MapStyle.kt`): with a background chosen in Layers, the offline vector map is drawn on top
  of it without its area fills (land use, water, buildings) and background, so only roads, paths,
  marked trails, contours, symbols and labels remain. "Roads, trails & labels on top" can be switched off to see the
  background alone. The 3D view and the Android Auto map use the same background.
- **Raster maps** (`raster/`): TwoNav / CompeGPS `.rmap` files (a JPEG tile pyramid plus the
  CompeGPS calibration text), read as laid out by QMapShack's reader: little-endian header,
  64-bit offsets, per-level tile tables. Picked files are opened in place with persistent
  read access (nothing is copied). The calibration's projection is taken from the text: UTM
  (`0,UTM,<zone>,<N|S>`), latitude/longitude (`1`), Mercator (`2`), German Gauss-Krüger zones
  (`114`, `117`, DHDN), and the **Israeli grid (ITM)** by name or when the points are in its
  range; an unknown projection with longitude/latitude points is placed approximately. The
  pixel-to-map transform is a least-squares affine fit through all calibration points (they
  don't have to be the corners). Tiles are reprojected to Web Mercator on worker threads: exact
  on a 16×16 grid per tile, interpolated in between, from the file's level that best matches the
  zoom, smoothed when zoomed in past the scan's resolution.
- **Tile databases** (`raster/TileDatabase`, `SqliteFile`): raster MBTiles (`tiles` table in TMS
  rows, or mbutil's `map` + `images` behind a `tiles` view) and SQLiteDB (`tiles` with x, y, z = 17 −
  zoom unless its `info` says `simple`, rows from the north unless `inverted_y`). They're read with
  MapAround's own read-only SQLite reader (schema, b-trees, overflow pages, index lookups) through
  the same positional reads as RMAP: Android's SQLite can't open a file picked through the system's
  file picker, and this way nothing is copied and the code can serve iOS later. Names, zooms and
  bounds come from the metadata, else from the tiles. Past the most detailed level, tiles are
  enlarged; up to two levels above the least detailed one, put together from smaller tiles. Vector
  MBTiles and elliptical-Mercator (Yandex) SQLiteDB files are refused with a message.
- **Search** (`search/`): as you type, saved places and coordinates (any format) appear at once,
  and the offline maps are searched: a map with its search index (`SearchIndex.kt`, my-pipeline's
  SEARCH_INDEX.md; fetched next to MapAround's maps from version 3 by `SearchIndexFiles`) whole,
  with house numbers and words one letter off; another map is read around the map centre (25 km;
  names in every language the map stores, accents and Hebrew vowel points ignored; pieces of the
  same river or street merged).
  Online search (Photon by komoot, results near the map first; Nominatim if Photon fails) runs
  only when you press search, as those free services ask.
  The categories (`Categories.kt`) are read where the tile service reads the maps
  (`/category/<id>/<boxes>`: Android's tile workers, the iPhone's line-of-sight service, the
  web's tile worker), streamed maps too; along a route, in pieces of 5 km, 8 a request.
- **Points of interest** (`map/MapPoi.kt`, `search/Wikipedia.kt`, `ui/WhatsHere.kt`): a tap the map
  tools don't take asks the platform's map for the labelled points under the finger (the vector
  tiles' `poi` layer with all their OSM tags; MapLibre's rendered-feature query on Android, iOS and
  the web) and pins the nearest, with its kind in words ("Mountain pass", "Alpine hut"). *What's
  here?* lists the map's places within 140 dp and asks Wikipedia's geosearch for articles within
  10 km, in the device's language and in English for places that one misses. A place's own article
  comes from its `wikipedia` and `wikidata` tags (MapAround's maps keep them), in the device's
  language through Wikidata when there is one, else its tag's; failing those, an article with
  exactly its name within 500 m.
- **Pictures** (`search/Commons.kt`, `ui/RemoteImage.kt`, `ui/PhotoViewer.kt`): a place's own
  article brings its main picture (Wikipedia's `pageimages`, freely licensed ones only), the
  nearby articles their small pictures, and *What's here?* asks Wikimedia Commons for the photos
  taken within 10 km (its geosearch of files with coordinates). A photo opens big with its
  description, author and licence (Commons' `extmetadata`). Pictures are fetched without holding
  anything up (`httpGetAsync`: a background thread on the phones, the browser's fetch on the web),
  decoded by the platform, and the last 80 kept in memory.

## Sharing & opening links and files

- **Out** (`share/Sharing.kt`): points as text (name, coordinates, Google Maps and OpenStreetMap
  links), as a GPX `<wpt>` file, or as a `geo:` link to another app; routes and tracks as their
  GPX file plus text. Planned routes save their stops as a GPX `<rte>`, so the text can include a
  **BRouter-Web link** (`brouter.de/brouter-web/#…&lonlats=lon,lat;…&profile=…`) that rebuilds the
  same route in any browser, and a Google Maps directions link (up to 9 stops).
- **In** (`share/IncomingShare.kt`, `share/SharedLinks.kt`): `MainActivity` takes
  - `VIEW` of `geo:` URIs, map links (Google, OSM, Apple, BRouter-Web) and GPX files;
  - `SEND` of text (links, coordinates, the "name + short link" text Google Maps and WhatsApp send)
    and of GPX / `.map` files.

  Points open on the map as a labelled pin, shared routes open in the planner, GPX tracks are added
  to Routes and shown, a GPX with only waypoints shows its first point, `.map` files become offline
  maps. Google short links (`maps.app.goo.gl`) are resolved over the internet first.
- Map links are not verified App Links, so Android opens them in the browser by default. To open
  them straight in MapAround, enable *Settings → Apps → MapAround → Open by default → Open supported
  links*; sharing a link **to** MapAround always works.

## Languages: English and Hebrew

The app speaks English and **Hebrew (עברית)**, right to left. It follows the device's language
when it speaks it (Android's per-app language setting too); **Settings** (the gear at the top of
every screen but the map: Library, Party, Offline, Sensors) chooses: the device's language,
English or עברית. The language changes at once.

**Settings** is the one place for the rest too:

- **Units & formats**: distance (km, mi or nautical miles), height (m or ft), speed, direction
  (compass points, degrees, both, or mils), time (24 h or 12 h), date order, and coordinates.
  *Automatic*, the default, follows the device: its region (only where the time zone agrees, so an
  "English (US)" phone in Israel stays metric) and its clock. Navigation speaks in the units chosen.
- **Screen**: how long the screen stays on after the last touch, with the app open and while
  navigating (the phone's setting, 2–30 minutes, or always on; by default the phone's setting, and
  always on while navigating). Android counts every touch in the activity, the web app every touch on
  the page (it holds a screen wake lock), iOS turns the idle timer off.
- **Party**: your name and look (the same in all your parties, and the next), the server parties meet on (invites
  carry it), the online switch and the radio gateway.
- **Sources**: every online service the app uses (the map list, online map, satellite, marked trails,
  Overpass, elevation, routing and its data, search, Wikipedia and photos, the party's server). Each
  one can use the default, your own address (with **Check**, one test request), or be off where the
  app can do without it. The defaults are regional: the online map is *Automatic*, a country's
  national map where there is one (swisstopo, basemap.at, Kartverket, Plan IGN, USGS Topo) from
  zoom 8, and OpenStreetMap France elsewhere; IGN's aerial photos are France's satellite.

- **Texts** (`shared/.../i18n/`): every text is in a Kotlin class per part of the app (`MapTexts`,
  `OfflineTexts`, `PartyTexts`, `ToolsTexts`, `LibraryTexts`, `SensorTexts`, `NavTexts`,
  `PoiTexts`, `LegendTexts`, `CommonTexts`): the English as `open` properties and functions, and
  below it an object per translation overriding them (`MapTextsHe`). What a translation lacks
  stays English; texts with values are functions, so each language orders them its own way and
  counts get their plural forms (Hebrew's dual: שעתיים, יומיים). Screens read `T.map.whatsHere`;
  `I18n.language` is snapshot state, so they redraw in a new language. Hebrew is gender-neutral
  (actions as nouns and infinitives).
- **Right to left**: the app root sets Compose's layout direction from the language, so screens
  mirror on every platform (the map's buttons, + and − among them, go left, its scale line and compass right).
  Coordinates and other runs that must read left to right are wrapped in Unicode isolates
  (`ltr()`) where they're shown, never in what's copied or shared. Units, dates and directions
  are translated (ק״מ, דק׳, 3 בנוב׳, צפון־מזרח).
- **Elsewhere**: Wikipedia, place names and online search use the chosen language
  (`I18n.contentLanguage`); navigation speaks it when the phone has a voice for it; the web's
  loading screen too, and in Hebrew the web app loads its Hebrew font before the first frame.
- **Another language**: a `Language` entry, an object for it in each texts file, a `Texts` in
  `Texts.kt`, and the code in `app/src/main/res/xml/locales_config.xml`.

## In the browser (web app)

The same app at [maparound.app/app](https://maparound.app/app/):
the shared Compose screens compiled to WebAssembly (Kotlin/Wasm), the map drawn by MapLibre GL JS.
It installs like an app ("Add to Home screen" / "Install") and opens without internet (its service
worker keeps its files). So far it has the map (online maps, the built-in world map and
downloaded maps), search, the route planner with online routes (brouter.de), the library (routes
and places, GPX import and export), the map tools, your position on the map, and the **party**
(join or start one, share your position, SOS, meeting point and messages; online only, while the
page is open). It has no
Sensors tab. The **3D view** is MapLibre's own: the same map on the relief and as a globe in space
(see below). The offline maps have **contour lines and hill shading** too, from terrain the app
fetches as you look closer (or a whole map's from **Offline → ⋮**, standard detail). Offline
routing and recording come next; the browser can't record with the screen off.

Downloading a map takes two steps in the browser: **Offline → ⤓** has the browser download the
`.map` file (GitHub's download servers don't let a web page fetch it itself), then the file
button at the top adds it to the app. MapAround's maps have the marked trails built in. Showing
MapAround's vector map online, as Android does, needs the maps hosted where a browser may read
them ([Supporting MapAround](#supporting-maparound)); until then the web's online maps are raster.

The page's address follows the map, as openstreetmap.org's does (`…/app/#map=15/35.8985/14.5125`:
zoom, latitude, longitude, with OpenStreetMap's zoom levels), so a reload, a bookmark or a link
opens the same view. A pin is in the address too, in OpenStreetMap's pinpoint form
(`…/app/?mlat=35.8985&mlon=14.5125#map=16/35.8985/14.5125`): a shared point opens with its pin, and
any openstreetmap.org pinpoint link works with `www.openstreetmap.org/` changed to
`maparound.app/app/`.

**In other websites** (`?embed`): the address with `?embed` is the map alone, for an iframe in any
web page ([guide](https://maparound.app/guide/embed)): a place (`#map=`), a pin
(`mlat`/`mlon`), a track from a MapAround link (`#track=…`) or a GPX file on a site that allows it
(`gpx=`), with `layer=`, `trails=0` and `lang=`. It keeps nothing: its files and settings stay in
memory (`WebFiles.load(keep = false)`, `MemoryStore`), and **Open in MapAround** opens the full web
app in a new tab with the same view, pin and track. **Embed in a website** in a track's menu copies
the iframe code.

How it fits together (`webApp/`, `shared/src/wasmJsMain/`):
- **The map behind the screens.** MapLibre GL JS draws into `#map` under the Compose canvas; the map
  composable clears its part of the canvas, so the map shows through and buttons and sheets draw
  over it. Compose gets the touches first; a press that reaches the map "claims" it, and
  `mapview.js` moves the map from the browser's own pointer events (Compose's web input reports
  one finger, so pinch and twist are done there). Taps, double taps and long presses come back
  through Compose. The view in the address (`#map=…`) is `mapview.js`'s too; the map screen makes a new map each time it's shown, which replaces the old
  one.
- **Tiles from the shared code, in a worker.** The offline map's tiles (`maparound://…`) are made
  by the shared `TileService`, as Android's interceptor and iOS's local server do, in a Web Worker
  (`webTiles/`: the shared code without the UI, and `tiles-worker.js`). Downloaded maps are kept in
  the browser's file storage (OPFS, folder `maps`), which only a worker can read synchronously, as
  the map reader needs; an import copies the picked file there in pieces and checks it's whole
  (the size in its header). The page sends tile requests and imports by `postMessage` and gets the
  tiles and the list of maps back; the screens get a copy of each map's header (its area, whether
  it has trails) under `/maps`. Marker images are drawn by `mapview.js` (as `MarkerBitmaps` on
  Android), the style's symbols are mapsforge's SVGs.
- **The 3D view** turns the map itself 3D (`mapview.js`, `WebScene3DView` in `WebMap.kt`):
  MapLibre's terrain from online elevation tiles (Mapzen's terrarium tiles on Amazon's servers,
  the source Android's terrain downloads use), the globe projection with sky and atmosphere when zoomed out (flat from zoom 9, where MapLibre's
  own globe-to-flat turn drew steep tilts as walls of streaks), the
  relief shaded, buildings extruded from the downloaded maps (`height`, `building:levels`), and
  Esri imagery for satellite, under the names. When it closes (also with Esc), the 2D map shows
  where it was looking, flat and north up (`MapLibreSurface.zoomFor`, the way back from
  `camera3D`); it eases in from the 2D map's look (straight down) and back out when it closes, as
  on Android. Two fingers moving up or down tilt it; a right-button (or ctrl + drag) mouse drag
  turns and tilts it around the place it starts on, which stays under the pointer (a ring marks it
  while turning; started on the sky, it turns around the middle). Esc is the web app's back key: it also closes the search and goes up a
  level in the map list.
- **Files and settings.** The browser has no file system for the shared code: files live in memory
  (Okio's FakeFileSystem) and everything under `/data` is saved to IndexedDB and read back at
  start (`WebFiles`); settings are in localStorage. Downloaded maps are in OPFS (above).
- **Network.** The shared code's blocking HTTP calls are synchronous XMLHttpRequests; the services
  must allow other sites (CORS). Map tiles, Photon, Nominatim, brouter.de and
  raw.githubusercontent.com (the map list, from my-pipeline's `catalog` branch) do; GitHub's
  release downloads and download.mapsforge.org don't, so the browser downloads the maps itself and
  the mapsforge.org maps aren't offered on the web.
- **Fonts.** Compose draws its own text: Noto fallback fonts for symbols, Hebrew and Arabic are
  loaded at start (emoji aren't yet).

## Code layout

Everything that doesn't need Android — the logic and all the Compose screens — lives in `shared/`
(Kotlin Multiplatform, Android + iOS) under the same package names. The app module keeps what only
Android can do (the MapLibre view and its tile server, the OpenGL 3D view, services, DownloadManager, sensors, BLE, MQTT, BRouter, Android Auto) and plugs it into the shared screens through small interfaces (`MapSurface`,
`DeviceSensors`, `OfflineData`, `PartyController`…; see `docs/IOS_PLAN.md`, which also describes
the iOS version this is for).

```
shared/src/
  commonMain/kotlin/app/maparound/
    ui/                    all Compose screens and the app frame (MapAroundRoot), theme, formatting
    i18n/                  the app's texts in English and Hebrew, by part of the app (see Languages)
    map/                   MapSurface (the map as the screens drive it), BaseMap, markers, tile sources
                           and their import/export (SourceList), styles and their options (StyleMenu),
                           the download list's regions (MapRegions: which map is made for a place)
    map/legend/            the map legend made from a style's own rules, and the online maps' legends
    map/maplibre/          the map on MapLibre (iOS): MapLibreSurface, the style made from topo.xml
                           (ThemeStyle), GeoJSON overlays, the in-app tile service (vector tiles,
                           contours, Terrarium elevation, fonts)
    tools/ sensors/ three/ search/ routing/ terrain/ raster/ places/ tracks/ trails/ share/ party/ data/
                           the shared parts of the app packages below: geodesy, sight & viewshed,
                           coordinates, tilt & trip, sensor interfaces, 3D tiles & meshes, search
                           engine, routing geometry, planner (dragging stops: RouteEdit) & navigation, turn arrows, contours, elevation tiles
                           (memory-mapped), HGT processing, RMAP, places, GPX & track library, trail
                           cells, links, the party (Link v1: packets, marks, connections, the session; its map layers), Meshtastic codec, map
                           catalog, settings (Prefs) and the offline-data interfaces
    shared/mapsforge/      a Kotlin port of the mapsforge map reader (no rendering)
    shared/mvt/            mapsforge data → vector tiles (for MapLibre on iOS)
    shared/util/           what Java has and iOS doesn't: number formatting, ISO times, URL coding,
                           byte buffers, a streaming XML reader, Unicode NFD, a bit set
    shared/crypto/         HMAC-SHA-256, AES-GCM, secure random (javax.crypto / CommonCrypto)
    shared/net/            HTTP GET and downloads (HttpURLConnection / NSURLSession)
  androidMain/             the Android halves (files, memory mapping, crypto, NFD, HTTP, zlib)
  wasmJsMain/              the browser's halves: files in memory saved to IndexedDB (WebFiles),
                           localStorage settings, synchronous XMLHttpRequest, file chooser, wake lock
  iosMain/                 the iOS halves, and the iOS app's services: IosApp (its objects), Core
                           Location & Core Motion sensors, URLSession map downloads, share sheet,
                           Files picker, MainViewController (the Compose app for Swift)
  commonTest/              tests that run on the JVM and the iOS simulator
webApp/                    the web app (Kotlin/Wasm): WebApp (its objects), the MapLibre GL JS map
                           behind the Compose canvas (WebMap.kt, mapview.js: tiles from the shared
                           tile service, marker images, multi-touch gestures), browser sensors,
                           sharing and online routing, index.html, the service worker (offline)
webTiles/                  the web app's tile worker (Kotlin/Wasm, no UI): the shared tile service on
                           the downloaded maps in the browser's file storage (tiles-worker.js)
iosApp/                    the iOS app shell (Swift, XcodeGen project): MLNMapView wrapper, marker
                           images, the local tile server; fetch-fonts.sh / fetch-symbols.sh get the
                           label fonts and map symbols before a build. Built and run in CI
app/src/main/java/app/maparound/
  MapAroundApp.kt          app init + tiny service locator (AppGraph)
  data/                    prefs, installed maps, remote catalog, map/terrain/trail downloaders, the
                           download service that keeps terrain & trail downloads going
  map/                     the map screen's MapSurface on MapLibre (AndroidMapSurface), the styles
                           (AndroidMapThemes: built in and imported), the 3D view's mapsforge data
    gl/                    MapLibre on Android: the MapView wrapper, marker images, the
                           tile server (GlTiles: shared TileService plus raster maps) and
                           the styles made from the mapsforge themes (GlStyles)
  terrain/                 elevation tiles, contour tracing, contour data source, coast mask
  routing/                 BRouter wrapper, online router, routing data, navigation service & voice
  tracks/                  GPX read/write, track library, GPS recording service
  share/                   link parsing/building, sharing out, handling what other apps send in
  tools/                   map tools: geodesy, line of sight, viewshed, coordinate formats, tools session
  places/                  saved places (POIs): categories, GPX read/write, search, repository
  raster/                  raster maps: RMAP reader & calibration (projections, least-squares fit), reprojecting tile renderer,
                           tile databases (MBTiles, SQLiteDB) on a small SQLite file reader
  search/                  place search: name matching & ranking, offline map names, online (Photon / Nominatim)
  three/                   3D view on the globe: tile loader (meshes, buildings, names), MapLibre snapshot
                           textures, OpenGL ES 3 renderer with sky and haze, standing names (LabelOverlay)
  car/                     Android Auto: car app service, session, map renderer on the car surface, template screen, navigation
  party/                   the party on Android: the session with its Meshtastic radio (Bluetooth), WebSockets (OkHttp), foreground service, notifications
  sensors/                 location, GNSS status, compass, motion (tilt, accelerometer, gyro), speed & trip, barometer
  ui/                      Android root (permissions, start-up), platform actions, Satellites tab, 3D view host
brouter/                   vendored BRouter routing engine (Java, MIT)
tools/topo-preview/        renders map previews on a PC (see Topo style, above)
tools/icon/                draws the app icon for the stores and iOS (docs/store/, the iOS assets)
```

Maps are stored in the app's external files folder (`Android/data/app.maparound/files/maps`) as
`<continent>__<country>[__<region>].map`. Downloads land as `*.map.part` and are renamed only after
they finish and pass a header check, so the renderer never opens a half-written file.

Terrain is stored next to the maps in `files/dem/` as processed `N46E007.hgt`-style tiles. One tile
is shared by every map that overlaps it. Tiles are prepared in `files/dem-tmp/`, which is cleared on
start-up. Routing data is in `files/brouter/segments4/` (the BRouter profiles are copied from the APK
to internal storage), marked trails in `files/trails/`, and routes & tracks as GPX in `files/tracks/`.
Online tiles are cached in the app's cache folder, one cache per source.

## Privacy & permissions

The app's privacy policy (also for the stores) is [docs/privacy.md](docs/privacy.md).

- **Location** (fine/coarse): used for the position dot, true-north declination, GPS altitude for
  barometer calibration, the Speed and Satellites tabs, the map tools, track recording, navigation
  and the Android Auto map. It stays on the device, except when navigation recalculates a route
  online (below).
- **Foreground service (location) & notifications**: while you record a track, navigate or the party
  is on; a notification is shown the whole time. No background location access is requested.
- **Foreground service (data sync) & wake lock**: while terrain or trails download, so they go on
  with the app in the background and the screen off; the notification shows their progress.
- **Voice**: navigation prompts use the phone's own text-to-speech engine.
- **Bluetooth** (scan & connect): only to find and talk to your Meshtastic radio.
- **Camera**: only to scan a party QR code.
- **Android Auto** (`androidx.car.app.NAVIGATION_TEMPLATES`, `androidx.car.app.ACCESS_SURFACE`): lets
  the app show its map on a car screen as a navigation app. Nothing is sent to the car maker or
  Google beyond what Android Auto itself handles.
- **Party sharing**: your position goes only to the parties you share it in (encrypted with each
  one's key), and you have a different id in each. Anyone you give an invite link or QR code to can
  join and see that party's positions; "Share my location" off hides you there. The others'
  positions this device receives are kept on it for their history and trails while the party runs,
  until you leave it.
- **The map embedded in other websites** (the web app's `?embed`) reads and saves nothing in the
  visitor's browser and doesn't ask for their location.
- **Internet**: used for map, terrain, routing-data and trail downloads, online tiles (2D and 3D),
  online route calculation, and online search (the search text and the map centre go to
  photon.komoot.io, or nominatim.openstreetmap.org as a fallback; offline search sends nothing),
  *What's here?* (the point's coordinates go to wikipedia.org; the places around it on the map
  are read offline; photos taken around it come from commons.wikimedia.org with the point's
  coordinates, their pictures from upload.wikimedia.org) and a tapped place with its own article
  (its Wikidata id goes to wikidata.org and its article's name to wikipedia.org, for the article
  and its picture).
  For online routes the tapped points are sent to brouter.de, and so is your position when
  navigation recalculates a route without offline routing data. There are no analytics, accounts
  or tracking.

## Known limitations

- **On iPhone, keep MapAround open while terrain downloads** (Android goes on in the background),
  and the offline maps have the Topo style only (importing styles is Android-only).
  Restarting a download from the map's ⋮ menu fetches only the missing areas.
- **Terrain coastlines follow the maps installed when it was downloaded**; after adding a
  neighbouring coastal map, re-download that area's terrain.
- **Contours and offline trails need the Topo style** or an imported style that draws them (the
  others show hill shading and the online trail overlay). Contours start at zoom 11.
- **Navigation has no street names or lanes**: BRouter's data has neither.
- **English and Hebrew only.** Hebrew voice prompts need a Hebrew text-to-speech voice on the
  phone; without one the English voice reads them, badly.
- **Map labels are in each place's own language** (the names on the map don't follow the app's
  language; *What's here?* and search do).
- **The legend on iPhone has no symbols yet** (lines, areas and dots only).
- **Hill shading ends with a dark line where the downloaded elevation data ends**, seen when
  zoomed out.
- **Line of sight, radio links and viewsheds use bare ~30 m terrain**: no trees or buildings, and
  rounded peaks; radio loss is a single-obstacle estimate. Treat them as a guide.
- **Off-grid party sharing needs Meshtastic radios**; there is no phone-to-phone Bluetooth yet.
- **Not yet tried for real**: the LoRa transport with real radios, and a MapAround party server on
  a real host.
- **A party member's history is what this device received** while the party ran (the servers keep
  only each member's latest position), with gaps while it was off or the web page closed; it isn't
  kept when the app closes yet.
- **Marks show on the map, but can't be made or edited in the app yet.**
- **The web app shows MapAround's vector map only where a map is downloaded**: a browser can't read
  GitHub's release files, so online it uses raster maps until the maps are hosted elsewhere.
- **Raster maps: GeoTIFF, `.rmap`, MBTiles and SQLiteDB** (no OziExplorer, KMZ or ECW yet), with no
  rotated, Lambert or Cassini `.rmap` maps or old Israeli grid;
  datums other than DHDN and Israel 1993 are treated as WGS 84.
- **Overpass, brouter.de and public MQTT brokers are free community servers**: they can be slow,
  busy or down, and a published app with many users needs its own.

## Data sources & licences

- **Offline maps**: © OpenStreetMap contributors (ODbL), extracts from [Geofabrik](https://download.geofabrik.de) and land polygons from [osmdata.openstreetmap.de](https://osmdata.openstreetmap.de), written as mapsforge maps by MapAround's monthly build in its own repository, [my-pipeline](https://github.com/adam2314/my-pipeline) (Osmosis, public domain; the mapsforge map writer and the tag mapping and transform it's based on, LGPL-3.0), hosted as GitHub releases there. Maps from download.mapsforge.org (the fallback) are converted by the mapsforge project.
- **The data layers** (Layers → Data; [docs/data-view.md](docs/data-view.md): what they show, how to add data,
  what's next): the countries' outlines are Natural Earth's 1:50m countries (public
  domain), simplified to about 1.5 km by `tools/stats/make_countries.py` into
  `webApp/.../resources/countries.json`, with each country's area, capitals, official languages and
  Wikipedia articles from [Wikidata](https://www.wikidata.org) (CC0), and its flag from
  [Wikimedia Commons](https://commons.wikimedia.org) (public domain or CC0, one CC BY 2.5; each
  credited in `webApp/.../resources/flags/LICENCES.md`); the countries' figures come from
  [Our World in Data](https://ourworldindata.org) (CC BY 4.0, and their sources' terms), Israel's
  localities from [data.gov.il](https://data.gov.il): the Central Bureau of Statistics' list of
  localities and the 2019 socio-economic clusters (open licence), and the Population and
  Immigration Authority's residents by age group (no licence stated on the portal), and Israel's
  cell sites from the Ministry of Environmental Protection's register of active antennas
  (data.gov.il's `antennaactive`; no licence stated on the portal, credited on the map). Downloaded
  when the view is first used and kept for a week (`shared/.../stats/`). The time zones are
  [timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder)'s, with the
  seas' (from OpenStreetMap data, © OpenStreetMap contributors, ODbL), simplified to about 2 km and
  packed into `webApp/.../resources/timezones.bin` by `tools/timezones/make_timezones.py`; the GPS
  traces are OpenStreetMap's public ones (gps.tile.openstreetmap.org, © OpenStreetMap
  contributors). Live layers, read when shown and not kept: the rain radar from
  [RainViewer](https://www.rainviewer.com) (with credit), the weather from
  [Open-Meteo](https://open-meteo.com) (CC BY 4.0; its free API is for non-commercial use), the
  weather maps from NOAA's [GFS](https://www.nco.ncep.noaa.gov/pmb/products/gfs/) forecast (public
  domain), made into pictures every six hours by MapAround's pipeline and drawn with a technique
  after [webgl-wind](https://github.com/mapbox/webgl-wind) (ISC), street
  photos from [Panoramax](https://panoramax.fr) (each photo's own licence, mostly CC BY-SA 4.0), and
  Israel's buses from the Ministry of Transport's real-time feed via the Public Knowledge
  Workshop's [Open Bus](https://open-bus-stride-api.hasadna.org.il/docs); the cameras are
  OpenStreetMap's (© OpenStreetMap contributors, ODbL), read through Overpass.
- **Built-in world map** (Android), drawn at the overview zooms and outside the downloaded maps: [Natural Earth](https://www.naturalearthdata.com) (public domain) at 1:10m: land, minor islands, lakes, rivers, populated places, marine area names and land boundary lines, and the 1:50m countries for country names. Packed into `app/src/main/assets/world.bin` by `tools/world/make_world.py` and `borders.bin` by `tools/borders/make_borders.py`.
- **Map regions** (which map is made for a place): the outlines of [Geofabrik](https://download.geofabrik.de)'s download regions (from OpenStreetMap data, © OpenStreetMap contributors, ODbL), simplified to about a kilometre and packed into `app/src/main/assets/regions.bin` by `tools/regions/make_regions.py`.
- **Map names in Hebrew**: Hebrew Wikipedia's names for the regions (its articles' titles, found through [Wikidata](https://www.wikidata.org), CC0, by ISO 3166 code or through English Wikipedia's language links), and some written for MapAround: Geofabrik's own groupings, and where Wikipedia's is too formal for a list of maps. `shared/.../data/RegionNamesHe.kt`, made by `tools/regions/make_region_names.py`.
- **Terrain**: [Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) on AWS Open Data, © Mapzen and its sources (SRTM, GMTED, ETOPO1 and others; see the dataset's attribution page).
- **Online tiles** (list and placeholders in [docs/map-styles.md](docs/map-styles.md)). The app sends an identifying User-Agent and never bulk-prefetches; the 3D view with an online layer loads the tiles it shows (more than a flat map does) and caches them for a month. For a published app with many users, switch to your own or a commercial tile provider.
  - **OpenStreetMap France / Germany, CyclOSM, Humanitarian** (OSM France), **OpenTopoMap** (CC-BY-SA): community servers with fair-use limits. The standard tile.openstreetmap.org server isn't used: it refuses this app under its [tile usage policy](https://operations.osmfoundation.org/policies/tiles/), which asks for contact details in the User-Agent.
  - **Esri World Topo, World Street, World Imagery**: check Esri's terms before any commercial or large-scale use.
  - **National open data**: swisstopo (© swisstopo, free use with attribution), basemap.at (CC BY 4.0), Kartverket (CC BY 4.0), IGN Géoplateforme (Etalab open licence 2.0), USGS The National Map (public domain).
- **Map styles**: Topo's point-of-interest sections and the Classic, Osmarender, Biker and Motorider styles come from [mapsforge](https://github.com/mapsforge/mapsforge) (LGPL-3.0). Topo v2's colours, road widths and its peak and saddle icons come from [Tracestrack Topo's stylesheet](https://github.com/tracestrack/tracestrack-topo-map) (CC0-1.0). Imported styles keep their authors' licences.
- **Map rendering**: [MapLibre Native](https://github.com/maplibre/maplibre-native) (BSD-2-Clause) on Android and iOS; on Android with [OkHttp](https://square.github.io/okhttp/) (Apache-2.0). Label fonts: Noto Sans (SIL Open Font License 1.1), as glyph ranges from the [OpenMapTiles fonts](https://github.com/openmaptiles/fonts) release. In the web app, [MapLibre GL JS](https://github.com/maplibre/maplibre-gl-js) (BSD-3-Clause) with the [right-to-left text plugin](https://github.com/mapbox/mapbox-gl-rtl-text) (BSD-2-Clause) for Hebrew and Arabic names.
- **Party**: Meshtastic phone API and protocol definitions ([meshtastic/protobufs](https://github.com/meshtastic/protobufs), GPL-3.0; a minimal encoder for the messages used is in `party/MeshProto.kt`). MQTT is MapAround's own small client over WebSockets (`party/MqttWire.kt`); [Eclipse Paho](https://github.com/eclipse-paho/paho.mqtt.java) (EPL-2.0 / EDL-1.0) is still in the Android build for the old transport. QR codes via [ZXing Android Embedded](https://github.com/journeyapps/zxing-android-embedded) (Apache-2.0).
- **Android Auto**: [Android for Cars App Library](https://developer.android.com/training/cars/apps) (`androidx.car.app`, Apache-2.0).
- **Magnetic declination**: the World Magnetic Model built into Android (`GeomagneticField`).
- **Online search**: [Photon](https://photon.komoot.io) by komoot and [Nominatim](https://nominatim.org) (OpenStreetMap data, ODbL; fair-use policies: no bulk queries, a request at a time).
- **Wikipedia**: *What's here?* uses the [MediaWiki API](https://www.mediawiki.org/wiki/API:Geosearch) of wikipedia.org and the [Wikidata API](https://www.wikidata.org/wiki/Wikidata:Data_access) (articles CC BY-SA 4.0, opened in the browser; nothing is copied into the app). Photos from [Wikimedia Commons](https://commons.wikimedia.org), under their authors' free licences, credited in the app with each photo's author and licence and linked to its page.
- **RMAP format**: as read by [QMapShack](https://github.com/Maproom/qmapshack)'s `CMapRMAP` (GPL-3.0); MapAround's reader is its own Kotlin implementation.
- **Routing**: [BRouter](https://github.com/abrensch/brouter) (MIT) and its data and server at brouter.de, from OpenStreetMap (ODbL).
- **Marked trails**: © OpenStreetMap contributors (ODbL), built into MapAround's maps. The online overlay is from [Waymarked Trails](https://waymarkedtrails.org); I couldn't find written tile-usage terms, so check with them before any large-scale use.
