# Watersheds in the data view (plan)

Status (2026-12-01): steps 1 (the engine) and 2 (heights from the relief tiles) are built and
tested, on branch `watersheds`; no layer yet. It builds on the drainage basins ([DRAINAGE_BASIN_PLAN.md](DRAINAGE_BASIN_PLAN.md)), which are
done.

## Goal

A map layer of the land's watersheds for whatever is on screen: the **divides**, and the **basins**
between them. Zoomed out, it shows the big basins and the main divide between the seas. Zoomed in,
it shows the valleys inside them. Tap a basin and the existing basin card opens for it: its area,
where its water goes, the rain over it, and Share.

## Decided (2026-12-01)

- **Worked out in the browser** for the area on screen, in WebAssembly like the tapped basin. It
  works anywhere in the world, with no server and no ready-made dataset (for the licences, see the
  basin plan).
- **The size follows the zoom:** about 20 to 60 basins on screen. Zoom in for smaller ones.
- **An addition only.** A layer of its own, **Land → Watersheds**: a check box beside Drainage
  basins, off by default, and nothing runs while it's off. The tapped basin's layer and card, and
  the engine's existing functions, stay as they are.

## How it works

### Heights: the relief tiles, at the view's scale

The 3D view's image tiles (Terrarium from Terrain Tiles by default, or the source in Settings →
Sources), read by `ReliefTiles.decode`:

- **Small:** about 100 KB a tile, kept by the browser's cache. There's no 12 MB download as for
  30 m, so it costs little to turn on.
- **At the view's scale:** one zoom below the map's, so a cell is about two screen pixels. The
  finest is zoom 12, about 33 m in Israel; zoomed in further, the cells stay at that size.
- **The sea is already solved:** `decode` turns the sea's depths into 0 m, except in the 1° cells
  where land is below sea level (the Dead Sea, the Caspian…). So the sea is a level surface at
  0 m, which the engine already treats as the sea (3 km² or more, exactly level), and the Dead Sea
  stays land.
- **The area:** the view plus a quarter of its size on each side, so basins at the screen's edge
  are more often whole. That's about 1.3 million cells and 20 tiles at most.
- The heights are resampled onto a latitude–longitude grid (`DemGrid.from`), which the engine
  takes as it is.

### Basins between stream junctions

The new part of the engine, `Watersheds.of` (as built, with what real data added: see step 1):

1. **Where the water goes:** as for the tapped basin (`FlowGrid.compute`, Priority-Flood), with the
   sea and lakes as sinks.
2. **The streams:** cells that drain at least *A*. *A* is set by the zoom from fixed steps (0.1,
   0.3, 1, 3, 10… km²), so panning at one zoom gives the same basins.
3. **The outlets:**
   - every junction of two streams that both drain *A* or more
   - where a stream reaches the sea, a lake, the bottom of a closed basin, or the area's edge
4. **The basins:** each cell belongs to the first outlet down its way. That covers all the ground:
   slopes between junctions belong to the stretch of stream they drain into. Slivers under a
   twentieth of *A* join the basin below them.
5. **They nest.** The outlets of a bigger *A* are also outlets of a smaller one. So zooming in
   splits a basin and never moves its edges, apart from small shifts as the heights get finer.

### Divides, by how much they part

Each boundary between two neighbouring basins is drawn once, as a line. Its weight depends on where
the two basins' waters meet:

- **Never within the area** (different seas, or a closed basin): the main divide, boldest. Israel's
  main divide, between the Mediterranean on one side and the Dead Sea and the Arava on the other,
  comes out this way by itself.
- **Otherwise,** by the area that drains to the point where they meet, in three widths.

The outlines come from `GridLines.trace`, as the tapped basin's do, simplified to half a cell. The
divides are traced along the boundaries between basins.

### On the map

- **A source of its own,** `mr-data-watersheds`, drawn under the tapped basin's layers so both can
  be on.
- **The fills:** soft fills in about six colours, with neighbours always different (a greedy
  colouring).
- **The lines:** the divides by weight.
- **Cut basins:** basins cut by the area's edge have no fill and a dashed edge.

### When it's worked out

- **Like the live layers** (`DataLiveUi`): once the view has stopped for 0.4 s.
- **No new work** while the view stays inside the area already worked out, at the same zoom step.
- **Moving on** cancels the work.
- **The panel** says "Working out the watersheds…" while it works.
- **Target:** under 2 s a view on a laptop. It's measured in step 1, and the area shrinks if needed.

### The tap

A tap on a basin opens the existing basin card for its outlet: the whole basin above that point,
with where the water goes, the rain, and Share. It reuses the `data:b:` key, so the address and
Share work as they do now. The polygon's outlet is a real stream junction, so the card's snapping
lands on it.

## Where the code goes

| Part | Where | What |
|---|---|---|
| Engine | `shared/.../tools/Watersheds.kt` (built) | `Watersheds.of(grid, streamM2)`: the ends, the outlets, each cell's part, the outlines, the divides and their weights, the colours. Built on `FlowGrid`'s public functions; `Drainage.kt` unchanged. |
| Heights | `shared/.../stats/WatershedArea.kt` (built) | The area, the tiles' zoom and the streams' size for a view, the relief tiles it needs, a `DemGrid` from them. |
| Session | `shared/.../stats/WatershedLayer.kt` (new) | Working an area out, in slices, cancelled when the view moves; the decoded tiles kept a while; the GeoJSON (basins with their colour and outlet, divides with their weight). |
| Screen | `ui/DataWatershedUi.kt` (new), `ui/DataViewUi.kt` | The view loop, the panel's note, the Land branch's new check box. In `MapScreen`, only the tap. |
| Map | `MapStyle.overlayLayers` | `mr-data-watersheds`: the fills, the divides, and the dashed cut edges. |
| Texts | `i18n/StatsTexts.kt` | English and Hebrew (קווי פרשת מים, אגנים). |
| Web | `WebApp.kt` | Nothing new: the relief tiles come through `httpGetAsync` and `decodeImage`, as the radar's do. |

## Steps

Each step is useful on its own, on a branch of its own until it's merged.

1. **The engine: done (2026-12-01).** `tools/Watersheds.kt`, a new file: `Watersheds.of(grid,
   streamM2)` gives the parts, the divides and the ends. It uses `FlowGrid`'s public functions
   only, so `Drainage.kt` is unchanged. What the real data added to the design:
   - **Twin streams.** Where a valley floor runs between two columns of cells, the flow splits
     into two parallel lines along it, a weakness of eight-direction flow. They made a side valley
     20 parts instead of one. A stream that stays within two cells of a bigger one for 12 cells
     up is the same valley: it makes no junction, and its part is the bigger one's.
   - **Strips.** Land where no stream gathers the water (a coast between rivers, the land around
     a closed basin's floor) is grouped by where its water ends. A stretch of half of *A* or more
     becomes a part of its own; smaller bits join the part beside them whose water ends in the
     same place, so nothing crosses a rim.
   - **One lake, one end.** In the data the Dead Sea's surface is a dozen flats between −412 and
     −416 m, and its shore has hollows lower still. Ends whose waters would join after rising
     less than 20 m above the higher one are one end.
   - **Closed basins from 10 km².** At 90 m, Wadi Mujib's narrow gorge is blocked, making a
     "closed basin" of 1.7 km² more than 50 m deep, with 280 km² draining to it. Smaller deep pits
     are filled, and water spills on.
   - **The main divide shows where both sides' water ends inside the area.** Water that leaves
     the edge ends somewhere unknown, so near the edges, or zoomed in, the divide between two big
     systems gets its width from how much drains instead.
   - **Tests** (`WatershedsTest`, 8 on made-up ground):
     - a junction gives three parts, plus one for the valley beside it, and their divide is
       thinner than the ridge's
     - the ridge between the sea and a lake is the main divide
     - a deep bowl of 14 km² is a closed basin with the main divide on its rim, but a small one
       spills on
     - flats a metre apart are one water
     - all of one height gives nothing
     - 97 % or more of each smaller part lies in one bigger part
   - **Real data** (`WatershedsRealDemTest`): N31E034 and N31E035 at 90 m, from the Mediterranean
     to beyond the Dead Sea, 1.31 million cells.
     - Two ends: the sea, and the Dead Sea as one.
     - The main divide runs at 35.095–35.151° E from 31.5 to 31.8° N, from the Hebron hills to Gush
       Etzion, on the ridge. Further south the western wadis leave the area before the sea.
     - Streams from 30 km²: 158 parts. From 10 km²: 452. That's about one part for each 2 × *A* of
       land, so 20–60 on screen means *A* ≈ the view's area / 80.
   - **Speed:** 0.6–1.0 s for 1.3 million cells on the JVM. In WebAssembly it's measured in step 3.
2. **Heights from the relief tiles: done (2026-12-01).** `stats/WatershedArea.kt`:
   - **`WatershedArea.forView(view, mapZoom)`** chooses what a view is worked out over:
     - **The area:** the view and a quarter of it again each side.
     - **The tiles' zoom:** the map's, rounded, so a cell is about two screen pixels; at most
       12. It goes one coarser while the area would have more than 1.5 million cells (a big
       screen).
     - **The streams' size:** for about 40 basins in the view (a basin is about twice it), in
       steps of 1 and 3 × 10ⁿ m², and never under 200 cells.
     - **No layer below zoom 5.**
   - **`covers`:** a moved view needs no new work while it's inside the area, at the same zoom and
     streams.
   - **`grid(tile, progress)`:** the heights from the decoded tiles (`ReliefTiles.decode`: the sea
     at 0 m), fetched together. Each sample is interpolated between the four nearest pixels,
     across the tiles' seams too.
   - **Tests** (`WatershedAreaTest`, 8): the zoom and detail for a desktop view at zoom 10, zoom 12
     at most and 200 cells, nothing below zoom 5, a big screen one zoom coarser, panning, the
     steps, a plane across seams with a missing tile, and Terrarium tiles giving the engine the sea
     at 0 m.
   - **Real tiles** (`WatershedReliefRealTest`, with `RELIEF_TILES` set to a folder of Terrain
     Tiles' Terrarium PNGs):

     | View | Tiles | Cells | Streams from | Basins in view | Grid | Watersheds |
     |---|---|---|---|---|---|---|
     | Coast to the Dead Sea, zoom 9 | 12 | 552,000 at 305 m | 300 km² | 45 | 0.22 s | 0.72 s |
     | Judean hills, zoom 10 | 20 | 560,000 at 153 m | 100 km² | 37 | 0.11 s | 0.30 s |

     Times are on the JVM; the grid's include decoding the PNGs. At zoom 9 the main divide runs
     without a break from 31.0 to 32.2° N: 35.00° E in the Negev highlands, 35.10° at Hebron,
     35.21° at Jerusalem, 35.28–35.35° in Samaria. The ends are the sea, the Dead Sea, and a real
     closed basin: Marj Sanur near Nablus (349 m, 17 km²).
   - **To tune in step 3, on the map:** the divides' middle weights. With 5 and 50 times the
     streams' size, weight 3 doesn't occur at a view's scale.
3. **The layer:**
   - Land → Watersheds, the view loop, the map layers, the panel's note and credits, the texts,
     and `watersheds` in the address's `data=`
   - **Checked in headless Chrome:** the Dead Sea area, the coast, all of Israel zoomed out, and a
     wadi zoomed in, with timings, in English and Hebrew
4. **The tap:** the basin card for a polygon's outlet.

## Later, maybe

- **Names:** each basin named after its main stream, from OpenStreetMap's waterways.
- **Ready-made basins for Israel at 30 m**, made by the pipeline. Not now: the browser was chosen.
- **On phones:** web only for now, like the rest of the data view.
