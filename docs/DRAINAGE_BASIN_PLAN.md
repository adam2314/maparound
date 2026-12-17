# Drainage basins in the data view (plan)

Status (2026-12-01): all six steps are built and tested (see [Steps](#steps)), on branch
`drainage-basins`: the basin, where its water goes, the rain over it, and sharing it. First in the
web app's data view ([data-view.md](data-view.md)); since 2026-12-10 on Android and the iPhone
too, as the first layer of their data view (see [On phones](#on-phones)). Since 2026-12-17 it's a
map tool, not a data layer (see [A map tool](#a-map-tool)).

## Goal

Tap a stream bed and see its **drainage basin**: all the ground whose rain runs to that point,
outlined on the map, with its area, its highest point, its longest stream, and the rain falling and
forecast over it. Then follow the water **downstream**, to the sea or to the lake or salt flat it
ends in.

Why it fits MapAround: in the desert a dry stream bed floods from rain that fell far upstream,
often out of sight and under a clear sky where you stand. *How big is the land above me, and is it
raining there?* is the question to ask in a wadi. The basin is also simply a good way to read the
land: which valleys join, and where the divides run.

## Choices (proposed)

- **Worked out in the browser, from the elevation data the app already has**: Terrain Tiles, the
  1° tiles the map tools fetch. No new source and nothing bundled; it works anywhere in the world,
  and offline once the tiles are kept.
- **No ready-made basins for now.** The usual world dataset, HydroSHEDS' HydroBASINS v1, is under
  WWF's licence agreement (Appendix A of the HydroSHEDS technical documentation, v1.4). It allows
  distribution only inside derivative works, to end users under an agreement "for such party's use
  and not for redistribution". Licensees must "protect against unauthorized copying", and WWF can
  end the licence "in the sole discretion of WWF". That doesn't fit a GPL app whose data anyone can
  read. [Later, maybe](#later-maybe) lists sources to check.
- **No flood timing.** The app won't say "the water reaches you in two hours". The usual formulas
  (Kirpich's and the like) are fitted to particular regions, and a wrong time in a stream bed is
  dangerous. The app shows the basin and the rain over it; warnings stay with the authorities.

## Decided (2026-11-30)

- **A Land branch in the explorer** (שטח), with each layer its own: Drainage basins now, and
  later Slope and Aspect. Basins is a check box (it goes over the others). Slope and Aspect would
  each be a round button, one at a time, since both colour the same ground.
- **Rain over the basin comes after the basin and downstream** (step 5). No rush.
- **30 m in the web app** (step 2): it keeps the 1″ tiles it already downloads. See
  [30 m in the web app](#30-m-in-the-web-app).

## What there is to build on

- **Elevation:** `terrain/DemIndex.kt` (`DemIndex`, `HgtTile`) reads 1° `.hgt` tiles. The web app
  (`WebTerrain.kt`) keeps them at 3″ with its files, in memory: 1201 × 1201 samples, about 93 m
  north–south and 79 m east–west in Israel, about 136 cells to the km², 2.9 MB a tile. Since step
  2 it also keeps them at 1″ (30 m, 25 MB a tile) in the browser's file storage. A tile is about
  12 MB to download either way.
- **Fetching:** `TerrainData.ensure` gets up to six missing tiles without asking, with progress.
  `ToolsSession` shows how a tool waits for them and tries again (`fetchTerrain`, `triedCells`).
  The web app sets `ToolsSession.terrainSource` and `terrainData` (`WebApp.kt`).
- **A tool over the elevation, end to end:** the viewshed (`tools/Sight.kt`,
  `ToolsSession.compute`, drawn through `MapStyle` and `TileService`).
- **Taps in the data view:** the weather map's tap sets `dataSelected` to a key holding the position
  (`MapScreen`'s `onTap`). The key also goes into the page's address (`sel=`, `MapAddress.kt`).
- **Rain:** Open-Meteo for many points in one request (`stats/Weather.kt`), RainViewer's radar
  (`RainRadar`), and the GFS pictures (`stats/WeatherMap.kt`).

## How it works

### The grid

`DemGrid` holds the heights of a rectangle. They're read from the tiles one sample at a time, with
no interpolation, in rows from north to south. Neighbouring tiles share their edge row and column;
each is read once. Each row's cells are a little narrower than the row south of it (by the cosine of
the latitude), and areas and lengths take that into account. Voids, and tiles that aren't there
(the open sea: Terrain Tiles has none), are *no data*. The sea inside a tile is flattened to 0 m
when the tile is kept (`HgtProcessor`), except in the tiles that keep heights below sea level (the
Dead Sea's, Death Valley's…).

### Where each cell drains: Priority-Flood

One pass gives every cell a direction toward one of its eight neighbours (D8), with pits and flats
handled. This is Priority-Flood (Barnes, Lehman & Mulla, *Computers & Geosciences*, 2014):
1. The window's edge cells, and cells next to no data, go into a queue by height. They're the
   outlets.
2. Take out the lowest cell. Each neighbour not yet reached drains to it, and goes into the queue at
   its own height, or at the taken cell's height if its own is lower. That fills a pit up to its
   spill point.
3. Repeat until every cell has been reached, recording the order in which they're taken.
4. Wherever the filled ground falls away, the cell drains down its steepest slope instead (a
   diagonal step counts √2 cells). Only pits and flats keep the flood's direction.

The heights are whole metres, so the queue can be one first-in, first-out queue per metre: about
9,300 of them, from the Dead Sea to Everest. That makes the pass linear in the number of cells, and
water crosses a flat toward the place it leaves it. The order taken runs from downstream to
upstream, and the next steps use it. The lists the queue is made of are that order once the flood
is done, so it costs no array of its own.

### Upstream area, and where the tap lands

Each cell's upstream area comes from going through the order backwards: each cell adds its area to
the cell it drains to. A tap rarely lands exactly on the stream line in the data. So the outlet
snaps to the **nearest** cell within 150 m (at least 2½ cells) that drains at least a fifth of what
the biggest stream within reach drains, and the map shows where it went. Tapping the stream itself
leaves it there, rather than sliding it down to where more water has gathered: past a tributary's
mouth, that would add the tributary. On a slope (upstream area under about 0.05 km²), the card
says so: the basin there is only the slope above.

### The basin

From the outlet, walk upstream: each neighbour that drains into a basin cell joins the basin. The
result is a mask of cells.

### Is it whole?

The window starts 0.2° north to south around the tap, and as far east to west: about 22 × 22 km,
600,000 cells at 30 m in Israel (67,000 at 90 m). If the basin comes within 4 cells of the window's edge (or 1 % of its size),
or touches a tile that didn't come, the edge may have cut it. Then the window doubles toward those
sides, the missing tiles are fetched, and it runs again.

The margin also covers a subtler case. The window's edge is a false outlet, so a pit near it whose
real spill runs into the basin may drain out through the edge instead.

The cap is about 4 million cells: about 0.55° square at 30 m, 1.6° at 90 m. Past six tiles, the
panel offers to get the rest and shows their size, as the map tools do. At the cap the card says
"at least N km²", and the cut edge is drawn dashed.

### Figures

- **Area**, from the cells' areas, row by row.
- **The outlet's height, the highest point** (with **Pin it**), and the difference between them.
- **The longest flow path.** Going through the order forwards gives each cell's distance to the
  outlet along its directions: √2 cells for a diagonal step, and east–west steps scaled by latitude.
  The farthest cell's path is drawn.
- **Average slope**, from each cell's neighbours.
- **How much of the basin has no data:** voids, or tiles that didn't come.

### Drawing

- **The outline** follows the cells' edges: every ring, including holes. It's simplified
  (Douglas–Peucker, to half a cell) so it doesn't look like stairs, then drawn as a GeoJSON polygon.
- **The streams inside** are the cells whose upstream area is over a threshold: about 0.5 km², more
  for big basins. They're joined into lines between junctions, and drawn wider downstream (by the
  log of the upstream area). They come from the elevation data, so they can sit a cell away from the
  map's own streams, which stay as they are.
- **The outlet, the highest point and the longest flow path.**

### Downstream: where the water goes

From the outlet, follow the directions. Near the window's edge, start a new window centred on the
path's end, and carry on. The path ends in one of three places:
- **At the sea:** 0 m in a tile that flattens the sea, or no data where there's no tile. In the
  tiles that keep heights below sea level, the sea floor goes on down: the path needs to know the
  coast there (the installed maps' sea mask, or the sea's flat surface).
- **In a closed basin.** The pass keeps each cell's filled level. A filled pit that is deep and wide
  (say, over 5 m deep and over 1 km²) is real: a lake, a playa, the Dead Sea. The path stops at its
  lowest point. Shallower fills come from noise in the data, bridges and road embankments, and the
  water goes on over them.
- **At the cap** (say 300 km, or six tiles fetched without asking): "and on…".

A tap inside such a closed basin gives the basin of the whole depression: everything that drains
into it.

### Rain over the basin

- **Forecast:** Open-Meteo's hourly precipitation for up to nine points spread over the basin, in
  one request as the weather points are: the past day and the next two. The card shows the past 24
  hours and the next 48, hour by hour: the basin's average and its wettest point, and when the most
  falls.
- **Now:** RainViewer's newest radar picture over the basin, read in the browser. The map already
  draws these pictures with WebGL, so the browser may read them. The card shows the share of the
  basin under rain, and how hard it's raining. The pictures go to zoom 7 only: about 1 km a pixel in
  Israel. That's enough for a basin of tens of km², and coarse for a small one. The pictures are
  coloured. Check whether RainViewer still serves its dBZ scheme; otherwise map the colours back to
  rain rates.
- **The note under it, always:** "Floods come from rain upstream, even under a clear sky. This is a
  guide, not a warning: follow the official flash-flood warnings, and keep out of stream beds when
  rain is forecast over the basin." In Hebrew too.

### Speed and memory

Kotlin/Wasm runs on the page's one thread. So the passes are suspending functions that yield
every 65,536 cells, and the map keeps moving; a new tap cancels the work. A cell costs 13 bytes
while the flood runs (height 2, direction 1, filled level 2, the queue's link 4, upstream area 4)
and 9 after: about 52 MB at the cap. Each window's arrays are dropped when the next one starts.

Measured on the JVM (step 1's tests, 30 m): 160–450 ms for basins of 100–300 km², 0.6–2 s for
600 km² with three or four windows, the last one near the cap. The browser will be slower: check
in step 3. Windows end up about five times the basin's cells, since each growth doubles them; a
smaller growth would mean more windows. To look at if the browser is slow.

### Accuracy

- **Small basins.** At 90 m, a basin under about 1 km² (some 136 cells) is rough; at 30 m, under
  about 0.1 km².
- **Near a confluence.** At 90 m, a point within a cell of a tributary's mouth can't be told from
  the other stream: West Fork Oak Creek's gauge came out as Oak Creek's, three times too big. At
  30 m it was right.
- **Flat land** (the coastal plain, the Arava's floor). Channels, roads and culverts the elevation
  data doesn't see decide where the water goes.
- **Towns.** The data shows roofs, not the drains under the streets.

The card marks a basin "rough" when it's under that size or has an average slope under about 1°.

## In the data view

- **The explorer:** a new branch, **Land**, with **Drainage basins** as its first layer. It's a
  check box, since it goes over the other layers. Its search words: basin, watershed, catchment, drainage, divide,
  flood, wadi, stream, אגן ניקוז, אגן היקוות, קו פרשת מים, נחל, ואדי, שיטפון.
- **Tapping:** while the layer is on, a tap on the map works out the basin there, unless it's on
  another data feature. It comes before the weather map's tap. The panel says what to do ("Tap a
  stream bed to see the area that drains to it"), and shows progress (terrain *n* of *m*, then
  "Working it out").
- **The address:** the key is `data:b:<lat>,<lon>` in `dataSelected`, so it goes into the page's
  address (`sel=b:31.4567,35.3456`). A shared link opens the same basin.
- **The card:**
  - area, in the units chosen in Settings → Units & formats
  - the outlet's height, the highest point (**Pin it**) and the relief
  - the longest flow path and the average slope
  - **Where the water goes**, **Rain over the basin**, **Share** and **Clear**
  - **Share** sends the outline as GeoJSON, GPX or KML, through the app's sharing.
- **Credits:** "terrain: Mapzen, AWS Terrain Tiles" while the layer is on; Open-Meteo's and
  RainViewer's when rain is shown.

## Where the code goes

| Part | Where | What |
|---|---|---|
| Grid | `shared/.../terrain/DemGrid.kt` (built) | The heights of a rectangle from `DemIndex`'s tiles, one sample at a time (`DemIndex.tile`, `HgtTile.sample`); `DemGrid.from` makes one from a function, for tests. |
| Engine | `shared/.../tools/Drainage.kt` (built) | Plain Kotlin like `Sight.kt`. `FlowGrid`: Priority-Flood, upstream areas, `snap`, `pathFrom`, `basin`. `Basin`: the figures, the outline, the streams. `Drainage`: the growing window (`firstWindow`, `grow`, `delineate`). `GridLines`: tracing and simplifying. |
| Session | `shared/.../stats/Basins.kt` (new) | The tapped basin: the growing window, getting the terrain (downloads through `ToolsSession.terrainData`; the heights through `WebTerrain.readGrid`, handed in by `WebApp.kt`), working in slices, cancelling, the GeoJSON. |
| Rain | `shared/.../stats/BasinRain.kt`, `BasinRadar.kt` (built) | Open-Meteo's hourly precipitation at points spread inside the basin; RainViewer's newest picture read back to rain over the outline (`RadarColorTable`). |
| Files | `shared/.../stats/BasinFiles.kt` (built) | The basin as GeoJSON, GPX or KML, for **Share**. |
| Map | `MapStyle.overlayLayers` | The source `data-basin`: the fill, the outline (dashed where cut), the streams, the outlet and the highest point, the paths. Tapped through `tap-basin`. |
| Screen | `ui/DataBasinUi.kt` (new), `ui/DataViewUi.kt` | The card and the panel's notes; the Land branch and `DataLayers.basins`. Only the tap's line goes into `MapScreen.kt`, which has to stay small for Android's verifier. |
| Texts | `i18n/BasinTexts.kt` (new) | English and Hebrew. |
| Web | `WebApp.kt` | Offers the layer (it has the terrain already). |

## Steps

Each step is useful on its own.

1. **The engine, with no screen: done (2026-11-30).** `DemGrid`, `Drainage.kt` and their tests.
   Against published areas, at 30 m (see [Tests](#tests)): six USGS gauges with exact positions
   within 0.0–1.3 %, except West Fork Oak Creek (+7.8 %); two with rough positions within 1 %; and
   the Dead Sea's Darga and Teqoa within 3 %, their tops within 8 m. Compiles for the web app.
   Downstream's end (sea, closed basins) waits for step 4.
2. **30 m in the web app: done (2026-11-30).** See [below](#30-m-in-the-web-app).
3. **The basin in the data view: done (2026-12-01).** The branch, the tap, the growing window,
   the outline, the streams, the card, the address, the texts, and the section in `data-view.md`.
   - **Code:** `stats/Basins.kt` (`BasinTerrain`, `BasinState`, `Basins.work`, the GeoJSON),
     `ui/DataBasinUi.kt` (`rememberBasin`, `BasinCard`), the `mr-data-basin` layers in `MapStyle`,
     `DataLayers.basins`, `basins` in `data=`. `MapScreen` gained the tap, one line to remember the
     basin, and one for the card.
   - **Tests:** `BasinsTest` (keys, the terrain fetched first, 30 m then 90 m from the same outlet,
     90 m only without file storage, no data, the GeoJSON's roles).
   - **Headless Chrome, opened from the address** (`data=basins&sel=b:…`), terrain downloaded
     on the way:
     - Darga: 75 km², −21 to 821 m, in about 30 s with its 12 MB tile.
     - Teqoa: 140 km², −18 to 996 m.
     - A tap on a side gully: its 1.2 km² basin in under 2 s.
   - **Hebrew:** the card and the explorer's Land branch (שטח, אגני ניקוז) checked. Inside `ltr()`
     the heights read with the unit first ("עד מ׳ 996"), so they use a left-to-right mark instead:
     "עד 996 מ׳", "מ־-18 מ׳".
   - **`MapScreen` on Android** (dexdump of the debug APK): 8,419 code units, under the 10,000
     where ART stops compiling it (8,288 on 2026-11-27); `Cards`: 4,607.
4. **Downstream, and closed basins: done (2026-12-01).**
   - **Where the water goes** on the basin's card. It's followed at 90 m (standard tiles), in
     windows 0.25° each way: each starts where the last one's path came within a tenth of its edge,
     from the stream there that drains at least as much. Up to 300 km, or until a window needs more
     than six tiles.
   - **Where it ends**, said on the card, with the path on the map:
     - **The sea:** a level surface at 0 m, or running out of data at 2 m or lower.
     - **A lake:** a level surface of 3 km² or more, exactly one height. A metre's slack made
       gentle slopes (1 m a cell) look like water, so there's none.
     - **A closed basin:** into a filled pit 10 m deep and 1 km² or more, then down the ground as far
       as it goes.
     - **Where the elevation data ends**, or **on beyond** the cap.
   - **Taps on water:** a tap on the sea says so; a tap on a lake shows the basin of the whole lake,
     worked out with the lake as a sink (`FlowGrid.compute(…, sinks)`). Elsewhere lakes are flats
     water crosses, as most do.
   - **Automatic fetches don't change the saved detail.** `TerrainData.download(…, remember)` keeps
     the user's choice for the dialog only, so the 90 m fetches no longer switch it to Standard (a
     step 3 bug).
   - **Real data:** from Darga and Teqoa the water runs about 10 km down to the Dead Sea's shore
     and ends in its closed basin at −456 m. In Terrain Tiles the shore there is lower than the
     lake's surface (−415 m, an older level), so it doesn't reach the lake's flat. The card says
     "a closed basin at −456 m", which is true, rather than naming a lowest point it can't know.
5. **Rain over the basin: done (2026-12-01).** **Rain over the basin** on the card gets both at
   once:
   - **The forecast:** Open-Meteo's hourly precipitation at up to nine points spread inside the
     basin, no closer than 2 km (its models' finest grid); a small basin gets one. One request,
     `past_hours=24&forecast_hours=48`. The card gives:
     - the past 24 hours: the basin's average and its wettest point's
     - the next 48 hours: the same, and the three hours with the most
     - a bar an hour: the past day grey, the next two in the streams' blue, a tick at now, scaled to the
       wettest hour or 2 mm
   - **The radar:** RainViewer's newest picture, its zoom-7 tiles (about 1 km a pixel) decoded
     with the platform's image decoder (`decodeImage`, `readPixels`). Each pixel's colour is read
     back as dBZ through the Universal Blue table (`RadarColorTable`, generated from RainViewer's
     CSV: rain and snow). The card gives the share of the basin under rain (15 dBZ, about 0.3 mm
     an hour, or more) and the heaviest, as mm an hour (Marshall–Palmer) and light to violent.
   - **Always under it:** the note that floods come from rain upstream, that this is a guide and
     not a warning, and to follow the official warnings.
   - **Credits:** the card names Open-Meteo and RainViewer. `privacy.md` says what each gets.
6. **Sharing the basin: done (2026-12-01).** **Share** on the card offers three files, written by
   `stats/BasinFiles.kt` and handed to `PlatformActions.shareTextFile` (on the web, a download).
   Each is named by the outlet (`drainage_basin_31.5975_35.3664.geojson`), in ASCII, so every
   platform keeps the name. Each carries the card's lines in the user's language, that it's a guide
   and not a survey, and the terrain's credit.
   - **GeoJSON:** the outline as a Polygon (outer ring anticlockwise, as RFC 7946 asks), its
     figures as properties, the streams, the longest flow path, the way downstream when followed,
     and the outlet, the highest point and the end. Coordinates to six decimals. Each feature has a
     `role`, as on the map.
   - **GPX 1.1:** the three points as waypoints (with `<ele>`); the outline as a closed track, a
     segment a ring; then the longest flow path and the way downstream as tracks. Not the
     streams: GPS units take only so many tracks.
   - **KML 2.2:** a polygon with its holes, the lines and the points, the streams in a folder,
     coloured as on the map (the streams in four widths by what they drain). The points'
     descriptions are their heights; in Hebrew a right-to-left mark and then a left-to-right mark
     go first, so "-456 מ׳" doesn't show as "456- מ׳".
   - **Checked:** `BasinFilesTest` (each format's parts, rings closed, rounding, escaping, the
     streams' widths). Darga in headless Chrome, with the way down followed: the three downloads
     (76, 100 and 74 KB). The GeoJSON's polygon measures 74.997 km² on the sphere, as the card
     says. The GPX passes the GPX 1.1 schema and the KML the OGC KML 2.2 schema. In Hebrew, the
     menu and the KML's texts were checked.
   - **MapAround's own GPX import** reads a file's tracks as one line, so importing the GPX back
     joins the outline and the paths.

## Tests

- **Made-up grids** (`commonTest`: `DrainageTest.kt`, 11 tests; `terrain/DemGridTest.kt`, 2):
  - a tilted plane
  - a valley, where a point's basin is everything above it, with its longest flow path and its
    one stream
  - a pit, which drains over its lowest rim
  - a flat: every cell is reached, and it drains toward its exit
  - two valleys with a ridge between them: the basin stops at the ridge
  - no data (the sea) as an outlet
  - the window grows until the basin is whole, and stops short at a cap, saying so
  - a tap beside a stream snaps onto it, and one on it stays put
  - areas by latitude: a cell at 60° covers half as much as one at the equator
  - tracing outlines: a square, an L, a ring with a hole, cells touching at a corner
  - simplifying lines and rings
  - reading tiles: across two tiles' shared edge, a missing tile, a finer grid than the tiles'
  - still to come (step 4): the downstream path ends at the sea, and in a closed basin
- **Real data** (`androidUnitTest`: `DrainageRealDemTest.kt`, run with `DRAINAGE_DEM=<folder>`
  holding Terrain Tiles' 1″ `N34W112`, `N35W112` and `N31E035`):
  - USGS stream gauges in Arizona's Verde basin, their positions and drainage areas from the USGS
    site service. At 30 m the worst is +7.8 % (the test holds it to 10 %):

    | Gauge | Published | 30 m | 90 m |
    |---|---|---|---|
    | Oak Creek near Sedona | 603.5 km² | 611.4 | 611.9 |
    | Oak Creek below Grasshopper Point | 575.0 | 575.8 | 576.3 |
    | Oak Creek at Slide Rock | 369.6 | 369.7 | 371.3 |
    | West Fork Oak Creek | 110.9 | 119.4 | 345.7 (Oak Creek's) |
    | Ellison Creek near Payson | 106.2 | 106.0 | 106.1 |
    | East Verde River at Flowing Springs | 336.7 | 335.7 | 336.3 |
    | Wet Beaver Creek (position ±30″) | 287.5 | 286.0 | 285.3 |
    | West Clear Creek (position ±30″) | 624.2 | 628.4 | 630.6 |

  - The Dead Sea's Darga (73 km², −19 to 813 m) and Teqoa (140 km², −20 to 992 m), gauged
    side by side (Belachsen et al., *HESS* 21, 5165, 2017, table 1). The paper doesn't give the
    gauges' places. Of the streams that cross those heights, two side by side come out at 75.0 km²
    (to 821 m) and 139.6 km² (to 996 m). The test holds those places to the published figures.
- **In the browser** (headless Chrome, as the other web checks): turn the layer on and tap a wadi.
  Check the time and memory for the first window and at the cap, and that the map keeps moving
  while it works.

## Docs, once built

- `data-view.md`: a section on what it shows, a row in the sources table ("computed in the browser
  from the elevation data"), and the parts in the code table.
- `privacy.md`: Open-Meteo gets the positions of points in the basin when rain over it is shown.
- `CHANGELOG.md`.

## Later, maybe

- **Ready-made world basins,** for the big rivers past the cap. Only from an open source. Sources to
  check:
  - HydroSHEDS v2, said to be CC BY 4.0; its basins were in beta.
  - MERIT Hydro under its ODbL option. Its authors ask that the data not be redistributed as it is,
    so it would have to be basins derived from it, after asking them.
  - MapAround's own, made by the pipeline from Terrain Tiles. GitHub's free machines limit how much
    that can cover.
- **Israel's drainage authorities' boundaries,** if data.gov.il has them under an open licence.
- **On phones:** done (2026-12-10), as the phones' first data layer (Layers → Data): see
  [On phones](#on-phones).
- **Divides on screen:** planned (2026-12-01) as a layer of its own: see
  [WATERSHEDS_PLAN.md](WATERSHEDS_PLAN.md).

## On phones

Asked for on 2026-12-10: the data view on Android and the iPhone, drainage basins first. The
screens and the engine were shared already; what the phones needed:

- **`LocalStats`:** a `StatsData` in `AppGraph` (Android) and `IosApp` (iPhone), offering only
  `DataKind.BASINS`. The explorer shows the branches of the kinds a platform offers, so the phones'
  explorer has Land → Drainage basins alone, and the countries and localities aren't fetched when
  the view opens. The Layers switch's subtitle names the layers offered ("Drainage basins").
- **The terrain:** `StoreBasinTerrain` over the phones' `TerrainStore` (`files/dem`, `.hgt` tiles
  cut at the installed maps' coastline). 30 m when the user keeps High detail (Offline maps →
  Terrain, the phones' default), else 90 m. At 30 m the window's tiles kept at 3″ count as missing
  and are fetched again at 1″ (`TerrainStore.downloadFine`), so the grid has no 90 m patches. The
  tiles are read through `DemIndex` (memory-mapped), a new one when the store's version changes.
- **Downloads that can't start:** the phones' store refuses on mobile data with Wi‑Fi only, or
  without room. `Basins.work` then stops growing, as past six tiles, and the card says why
  (`BasinState.NoData.why`, `Done.why`) instead of working on with holes and saying nothing.
- **The clock:** the rain's hours need the device's offset from UTC; the phones give
  `systemZoneOffset` (kotlinx-datetime, the system's rules), the web app the browser's.
- **Sharing:** `PlatformActions.shareTextFile`, the share sheet on both.
- **`MapScreen` on Android:** 8,431 code units (dexdump of the debug APK), under the 10,000 where ART
  stops compiling it.
- **Two things the phone showed:**
  - The phones' `TerrainStore` set a download's progress only once its job ran, so the basin
    didn't wait for its tile and said "No elevation data here". It's now set before `download`
    returns, as the web's store does (and cleared if the job is cancelled before it runs).
  - With the rain shown, the card was taller than a phone's map and **Share** was out of reach. Its
    body now scrolls past 400 dp, as the forecast's card does (on the web too).
- **Checked on the Android emulator** (API 34, the debug APK): Layers → Data view ("Drainage
  basins"), the explorer with Land → Drainage basins alone, a tap on Darga's outlet downloading
  `N31E035` (25.9 MB, 1″) with its progress on the card. Darga came out as on the web: 75 km², −21
  to 821 m, longest flow path 31.1 km, slope 11°, from 30 m. Where the water goes: a closed basin at
  −456 m after 10.3 km. The radar at the phone's local time, and the forecast. **Share → KML** wrote
  the 73.6 KB file and opened Android's share sheet (that emulator has no app that takes it).
- **Not checked yet:** the iPhone (its builds are CI only), and a real phone.
- **The data view became data layers** (asked for on 2026-12-10: "data mode should be streamlined
  into layers"). No mode any more: the layers are in the Layers sheet's **Data** tab, on every
  platform, each on and off like the other layers; `DataView.on` is just whether any is. The
  explorer's drawer, its tab on the map's edge, the "Data view" switch and its subtitle
  (`dataViewSubtitle`), and the side rail's Data view button are gone. The legend over the map
  stays while a data layer is on (Land · Drainage basins, "Tap a stream bed…"), with **Data
  layers** (the tab) and ✕ (all off). On a phone the tab is Land → Drainage basins alone, with no
  search box (that comes past eight layers, as on the web). `MapScreen`: 8,220 code units.
  Checked on the emulator: Layers → Data → Drainage basins, a tap on a stream bed (a 1.1 km²
  basin in Jerusalem), Back closing the card with the layer staying on, the legend's buttons.
- **On a phone, a drawer** (asked for the same day: "data mode bubbles and tools should act on
  mobile the same… foldable… show sum or name only; hide zoom, record and 3D"): the legend and the
  cards are in the tools' `MapDrawer`, folded to "Drainage basin 1.1 km²" or "Drainage basins";
  the zoom, record and 3D buttons step aside while any drawer is up, and the button column keeps
  only the buttons that fit above the location button (`FitColumn`). `MapScreen`: 8,456 code units.

## 30 m in the web app

Decided 2026-11-30; step 2, done the same day. Before it, the web app worked at 90 m only. `WebTerrain` already downloads each
tile at 1″ (30 m, about 12 MB gzipped), then keeps only every third height in each direction: a
ninth of them. Keeping all of them:

- **Download:** none extra.
- **Storage:** about 25 MB a tile in the browser instead of 2.9 MB.
- **Area:** nine times the cells for the same ground. At the same cap (4 million cells), a basin
  can be about 3,300 km² instead of 29,000 km² in Israel.
- **Gains:** small side wadis, and points near a confluence, come out right (the West Fork test
  above).

**As built.** The web app's files live in memory and are all loaded at every visit (`WebFiles`,
saved to IndexedDB), and `mapFile` copies a tile again. That suits a 2.9 MB tile, not a 25 MB one.
So the 1″ tiles go to the browser's file storage instead (OPFS, folder `dem`, beside the tile
worker's `maps`), and are read a window at a time:
- **`dem.js`** (`MapAroundDem`): `available`, `list`, `write` (flattening the sea floor as
  `HgtProcessor` does), `readBlock` (only the samples a window needs, every third for 90 m),
  `remove`, `clear`. It writes from the page, so it needs `createWritable`; without it the web app
  stays at 3″ only, as before.
- **`WebTerrain`**:
  - At high detail (the setting phones have, High by default), the tile it downloads anyway is
    kept whole in `dem`, beside its 3″ copy. The download dialog now offers High detail or
    Standard on the web too, with what each keeps.
  - **`readGrid(bounds, perDegree)`** is the basin's reader: 1″ blocks where they're kept,
    else the 3″ tiles.
  - The Terrain section counts both copies, and **Delete all terrain data** empties both.
  - A write that fails (no room) stops 1″ for the rest of the visit, so the app doesn't
    download again and again for nothing.
- **Shared:** `HeightTile` (what `HgtTile` and a `SampleBlock` both are). `DemGrid.read` takes any
  of them, and `DemGrid.spans` names the samples a window needs from each tile, for the loader.
- **Unchanged:** contours, hill shading, line of sight and the viewshed still work from the 3″
  copies, in memory. Giving them 30 m would need them to read through `readGrid` (async). Later,
  if wanted.

Checked:
- **Unit test:** a grid from blocks equals the grid from whole tiles, across four tiles' corner, at
  30 m and 90 m.
- **Headless Chrome, a made-up tile:** written in 0.5 s, listed at its size, 11,753 samples read
  back right (blocks at step 1 and 3, the sea floor flattened, a void kept), a quarter-tile block
  read in 0.12 s, cleared. The quota there: 10.8 GB.
- **Headless Chrome, through the app:** a viewshed west of the Dead Sea downloaded `N31E035`; the
  30 m copy landed in `dem` (25,934,402 bytes). Offline maps → Terrain showed 1 tile, 29 MB, and
  deleting emptied `dem`. No errors in the console.
- **Still to check in step 3,** when something calls it: `readGrid`'s path from `dem.js` into
  Kotlin.

For step 3: the basin works at 30 m up to its cap, then at 90 m for basins bigger than that.
`readGrid` at 1200 takes every third sample. The 90 m windows keep the 30 m outlet: the cell
there that drains at least what the 30 m basin did, nearest to it. That way a big river's basin
doesn't jump to a tributary, or the other way round.

The other way would have been the 3D view's Terrarium image tiles at zoom 12, about 33 m a pixel
in Israel (`three/Relief.kt` decodes them): small downloads for just the window, but online only,
and a second source of heights to keep consistent.

## A map tool

Asked for on 2026-12-17 ("drainage basins to tools section"), on every platform: the basin is a
mode of the map tools, **Basin**, after Azimuth, Sight, Viewshed and Coords (`ToolsSession.Mode.BASIN`),
no longer a data layer. With it open, a tap on the map is the tool's first point, as for the
others, and the basin of the stream there is worked out and drawn as before (`rememberBasin`, keyed
by the point). The tool's panel holds what the card held (`BasinContent`: the progress, the
figures, where the water goes, the rain over it, Share); folded, its line is the basin's gist.

- **Gone:** `DataLayers.basins`, the Land branch of the Data tab (the watersheds went to Layers →
  Terrain the same day: [WATERSHEDS_PLAN.md](WATERSHEDS_PLAN.md)), `BasinCard`, the basin's tap in
  the map's listener and its legend line.
- **Old links:** `data=basins&sel=b:<lat>,<lon>` opens the tool on that point (web, `Main.kt`).
- **Offered** where it was (`DataOffers.basins`: `DataKind.BASINS` and the terrain); elsewhere the
  tool says there's no elevation data.
