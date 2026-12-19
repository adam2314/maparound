# Importing a finer elevation file (plan)

Status (2026-12-19): steps 1–4 built (Android); trying omap's file on a phone is next, then
iOS (step 5) and the web (step 6).
- **First file:** omap.org.il's 10 m model of Israel ("מפה לעם").
- **How it gets in:** the user downloads it in a browser and imports it in the app, once.
  MapAround doesn't download it, host it, or ship it (see "Rights").
- **Works for:** any one-band elevation GeoTIFF in a projection the app already reads, so it isn't
  only for Israel.

## Goal

Where the user has imported a finer elevation file, the app uses it instead of the 30 m tiles.
That covers hill shading, contour lines, the 3D view, line of sight and the viewshed, height at a
point, and route and track profiles. Elsewhere nothing changes.

For Israel this means 10 m cells instead of SRTM's 30 m. The change is clearest in narrow
canyons and on cliffs: Nahal Amud, the Judean Desert's gorges, the walls of the makhteshim.

## What we found

### omap.org.il ("מפה לעם")

It's a free 3D topographic map of Israel in the browser, open source under MIT at
`github.com/zomer-g/topo-il`. Its help page (`/help#dem`) and its scripts
(`pipeline/01_rasterize.bat`, `03_tin_interpolate.py` and `08_geotiff.py`) say how the
model was made:

- **Source:** the Survey of Israel's (המרכז למיפוי ישראל) contour lines, every 5 m of height, for
  the whole country. They're GovMap layer 52, as copied by over.org.il ("גרסאות לעם"), dataset
  `45197489-1ecf-4698-846f-2cbe2c010889`.
- **Making:**
  1. The contour lines were burnt into a 10 m grid in ITM.
  2. Triangles were built between the lines' points (TIN), with light smoothing of one cell.
  3. The heights were rounded to 0.25 m.
- **Against the SRTM tiles we use now,** it's better both across and in height:
  - **Across:** a height every 10 m instead of every 30 m. SRTM blurs anything narrower than
    about 30 m: a narrow wadi, a cliff band, a ridge.
  - **In height:** the model comes from contour lines every 5 m, so only rises under 5 m between
    two lines are smoothed out. SRTM's heights are several metres off anywhere, so it doesn't
    show those either.
  - **The bare ground:** no buildings or trees. SRTM's radar partly measured treetops and roofs,
    which puts forests and towns too high. For line of sight, bare ground is the right base: it
    adds buildings and trees from our own surface data.
- **The download:** the link "להורדת המודל" on `omap.org.il/help#dem`, at
  `/download/israel-dem-10m-itm.tif`, 188 MB:
  - one GeoTIFF, little-endian, not BigTIFF;
  - EPSG:2039 (ITM), 10 m cells;
  - Float32 metres above sea level;
  - 512×512 tiles, Deflate with the floating-point predictor (3);
  - NaN at sea, on lakes and outside the survey (GDAL_NODATA "nan");
  - overviews at 1/4, 1/16 and 1/64.
- **Their tiles:** Terrarium WebP, zooms 5–13, from their own server at `/dem/{version}/…`.
  Their `robots.txt` disallows `/dem/`, `/download/` and `/tiles/` to scripts. Their server
  isn't ours to lean on.

### Rights

- omap's **code** is MIT. Its README says that covers the code only, and that the data keeps its
  own terms.
- The **data** is the Survey of Israel's. The Survey doesn't publish its elevation data openly:
  - None of its 117 datasets on data.gov.il is elevation. The open ones are "Other (Open)" and one
    is CC BY.
  - The contours came from GovMap, whose terms apply.
  - over.org.il republished them, saying the state's data should be free. omap asks only that
    you credit the source.
- **So:**
  - MapAround doesn't host, bundle or auto-download this file, or tiles made from it, until the
    rights are clear.
  - A user importing a file they downloaded themselves is like importing a raster map: it stays
    on their device.
- **To unblock hosting** (a later choice, not part of this plan):
  - ask the Survey of Israel whether the contours may be redistributed, and on what terms;
  - or wait for it to publish them on data.gov.il.

### What the app has now

- **The data:** SRTM 1″ (about 30 m) from Terrain Tiles on AWS, as 1° `.hgt` files in `dem/`.
  Downloaded on demand; about 25 MB a tile, about 10 tiles for Israel.
- **One reader:** every use goes through `DemIndex(dir)` (terrain/DemIndex.kt):
  - TileService, then TerrainTiles: contour lines up to zoom 15; terrain-RGB tiles up to zoom 12
    for shading and MapLibre's 3D;
  - Android's TerrainEngine and iOS's TerrainTileMesh (the 3D view);
  - RoutePlanner (profiles);
  - ToolsSession (line of sight, the viewshed);
  - Basins, and DemGrid's fast path through `HgtTile.sample`.
- **A TIFF reader** already exists, for imported raster maps (raster/Tiff.kt and GeoTiff.kt). It
  handles striped or tiled files, BigTIFF, Deflate and LZW, and EPSG:2039, UTM and 4326. It turns
  down float samples ("not an image"), since it reads pictures.
- **zlib:** `zlibInflate` exists on Android and iOS. On the web it throws.

## Design

### Reading the file (raster/Tiff.kt)

A new `TiffImage.samples(col, row, codecs): FloatArray` reads one block of a one-band image as
heights:
- **Sample types:** Float32, Int16 or Int32 (SampleFormat 3, 2 or 1).
- **Predictors:**
  - 1: none;
  - 2: horizontal differencing;
  - 3: floating point. Undo the byte differencing along the row, then put the 4 byte planes back
    together in big-endian order.
- **No data:** GDAL_NODATA (tag 42113) and NaN become NaN.

`block()` for pictures stays as it is.

### A fine model (terrain/ImportedDem.kt)

`ImportedDem.open(path)` opens one such GeoTIFF:
- **Projection:** from `GeoTiff`'s own projection.
- **Bounds:** in lat/lon, from the projected corners plus a margin.
- **Cell size:** in metres and in degrees.
- **The overviews:** with their cell sizes.

`elevation(lat, lon, step)`:
1. Project the point into the file's grid.
2. Pick the coarsest level whose cell is no bigger than `step`. A point query (step 0) uses the
   full grid.
3. Interpolate the 4 cells around the point (bilinear). If the nearest of them is NaN, return
   NaN, so the 30 m tiles take over there; if another is, average the ones with heights (as
   omap's own file was made).

Why the overviews: a zoom-9 terrain tile spans about 60 km, so reading it at 10 m would decode
hundreds of 512×512 blocks. With the right level it decodes about 4–9.

**One cache for the whole app:**
- Decoded blocks (1 MB each) go in a cache shared by every `ImportedDem`.
- It's bounded at about 24 MB, oldest out first.
- Android runs several TileService workers, each with its own DemIndex. Their own caches would
  multiply the memory, and December's search crash was an out-of-memory one.
- Safe for several threads, like DemIndex.

### DemIndex

As built, the class is `ImportedDem` and the folder `dem/imported/` ("fine" already means the 1″
tiles in TerrainStore).

- **Lists:** `dem/imported/*.tif` beside the `.hgt` files.
- **`elevation(lat, lon, step = 0.0)`:**
  1. try the fine models whose bounds hold the point, newest import first;
  2. else the `.hgt` tile.
- **`finestStep`:** the finest of all, so contour tiles get more cells. They're already capped at
  384 a side.
- **`fingerprint`:** includes the fine files, so tile caches and styles refresh after an import
  or a removal.
- **Unchanged:** `tile()` and DemGrid's fast path stay on the `.hgt` files. Basins and watersheds
  work on grids of hundreds of metres, so 10 m adds nothing there.

### Callers

- **Passing `step`:**
  - TerrainTiles, which knows its cell step;
  - the 3D meshes: Android's TerrainEngine and iOS's TileMesh;
  - the viewshed's grid.
- **No `step` (full grid):** point queries, such as the height under the cursor, route and track
  profiles, and line of sight.
- **Shading:** the terrain-RGB source stops at zoom 12, about 30 m a pixel in Israel. With a fine
  model present, its `maxzoom` goes to 14 (about 8 m). Outside the model, zooms 13–14 come from
  the 30 m tiles; that costs CPU, not looks. Check how long a zoom-14 tile takes on the phone.
- **Contour lines:** they go to zoom 15 already, with up to 384 cells a side (about 3 m at zoom
  15), so they gain detail as they are.

### Importing

**Where:** Offline maps → the Elevation card → **Import an elevation file (GeoTIFF)**.

**Steps:**
1. Pick a file: Android's OpenDocument; on iOS, the existing DocumentPicker.
2. Copy it into `dem/imported/`, with progress.
3. Check it before keeping it:
   - one band, of heights;
   - a projection the app reads;
   - a cell size between about 1 m and 100 m;
   - heights in a sane range.

   If any check fails, say why in plain words, as raster map imports do.
4. List the file with:
   - its area, drawn on the map and named ("Israel");
   - its cell size ("10 m") and its size on the device;
   - **Remove**.

**Credit:**
- Each imported file has a credit, added to the map's terrain credit where it's shown.
- It's the TIFF's own Copyright or ImageDescription tag, else the file's name. omap's file has
  neither tag, so its name shows ("israel-dem-10m-itm"). (Editing it is left for later.)

**Where to get files:** a short help line naming omap.org.il as the example for Israel, in plain
text: no link to it in the app (the user's choice). The app never fetches it itself.

**Space:** the copy takes 188 MB, on top of the `.hgt` tiles. The 30 m tiles stay, because the
file has gaps (sea, lakes, outside the survey) and its neighbours need them.

### Seams and other things to check

- **Seams at the edge:** where the model ends (borders, coast, lakes), its heights and SRTM's can
  differ by several metres. SRTM measured a surface by radar, with its own errors; the
  Survey's heights are above the Israeli datum. That could show as a step in shading or a jog in
  a contour line along the edge. First see how it looks. If it's bad, blend the two over the
  last few hundred metres.
- **Terraces:** a model made from contour lines can look stepped where the land is flat (the
  coastal plain), because some triangles lie flat between points of the same line. Look at
  shading at zoom 13–14 there.
- **The Dead Sea and the Kinneret** are NaN in the file, so SRTM's lake surfaces (from 2000)
  show there, as now.

## Steps

1. **Heights from TIFF blocks.** `samples()`, predictors 2 and 3, no data. Tests make a small
   tiled Float32 GeoTIFF in ITM, Deflate with predictor 3, and read it back.
2. **ImportedDem** with overviews and the shared cache. Tests check heights at points against the
   test file, the choice of level by `step`, NaN edges, and the cache's limit.
3. **DemIndex and callers.** `elevation(…, step)`, `finestStep`, `fingerprint`, terrain-RGB
   `maxzoom` 14 with a fine model, and the 3D meshes passing their step. Keep MapScreen's size
   in mind; none of this should touch it.
4. **Importing on Android.** Offline maps → Elevation: import, check, list, remove, credit. Try
   omap's file on the phone:
   - Makhtesh Ramon's walls, Nahal Amud, Ein Avdat and the gorges above Ein Gedi;
   - the edge at the coast and the borders;
   - the coastal plain for terraces;
   - the time for a zoom-14 terrain tile, and memory with 4 tile workers.
5. **Importing on iOS.** The same card through the DocumentPicker.
6. **The web.** Import into the browser's own storage (OPFS), read it in the tiles worker. This
   needs a synchronous inflate in Wasm, which `zlibInflate` lacks there: a small Kotlin inflater
   in commonMain, or the worker reading blocks through DecompressionStream. The web's 3D uses
   AWS's Terrarium tiles directly, so it also needs a way to use the worker's tiles where a fine
   model exists.

## Not in this plan

- **Hosting the model** (pipeline, catalog, automatic download): only once the rights are clear.
- **Using omap's tiles from their server.** Their robots.txt says no, and it's their server.
- **Other projections:** those the raster map reader doesn't have yet, like Swiss LV95. They come
  with that reader, for both uses.
- **10 m basins and watersheds:** their grids are much coarser.

## Also found

over.org.il keeps more of the Survey's GovMap layers. One fits hikers and jeepers well: **צווי
שטחי אש** (live-fire training zones), a possible data layer. Its rights are the same as above.
