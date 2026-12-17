package app.maparound.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.maparound.data.ElevationSources
import app.maparound.data.LocalPrefs
import app.maparound.map.MapSurface
import app.maparound.map.maplibre.MapLibreSurface
import app.maparound.map.maplibre.MapStyle
import app.maparound.stats.WatershedArea
import app.maparound.stats.WatershedLayer
import app.maparound.stats.WatershedState
import app.maparound.terrain.GeoBounds
import app.maparound.three.ReliefTiles
import app.maparound.three.TileId
import app.maparound.tools.MapGrid
import app.maparound.tools.Watersheds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// The watersheds (docs/WATERSHEDS_PLAN.md), a Terrain layer: the view's basins between stream
// junctions and the divides between them, worked out on the device from the 3D view's relief tiles
// once the view has stopped, and again when it moves out of what was worked out.

/**
 * Keeps the watersheds of [map]'s view drawn while [on], their state in [DataView.watersheds]. Off:
 * nothing runs, nothing's drawn.
 */
@Composable
internal fun WatershedsEffect(map: MapSurface, on: Boolean) {
    val live = DataView
    // The 3D view's relief tiles (Settings → Sources), Terrarium on AWS unless changed.
    val source by LocalPrefs.current.terrain3dSource.collectAsState()
    val template = source?.template ?: ElevationSources.DEFAULT_3D
    val mapbox = source?.mapbox == true
    val layer = remember(template, mapbox) { WatershedLayer { t -> reliefTile(template, mapbox, t) } }
    LaunchedEffect(on, layer) {
        map.setDataPoints(MapStyle.DATA_WATERSHEDS, null)
        live.watersheds = null
        live.watershedsShown = null
        if (!on) return@LaunchedEffect
        var shown: WatershedArea? = null
        while (true) {
            val view = map.visibleBounds()
            val area = view?.let { WatershedArea.forView(it.bounds, mapZoom(map)) }
            when {
                view == null -> {}
                area == null -> {
                    if (shown != null || live.watersheds !is WatershedState.ZoomIn) map.setDataPoints(MapStyle.DATA_WATERSHEDS, null)
                    shown = null
                    live.watershedsShown = null
                    live.watersheds = WatershedState.ZoomIn
                }
                shown?.covers(view.bounds, area) == true -> {}
                else -> {
                    // Once the view has stopped moving.
                    delay(400)
                    if (map.visibleBounds() == view) {
                        val got = workOut(map, layer, area, live)
                        if (got != null) {
                            map.setDataPoints(MapStyle.DATA_WATERSHEDS, withContext(Dispatchers.Default) { WatershedLayer.geoJson(got) })
                            live.watershedsShown = got
                            live.watersheds = WatershedState.Shown(got.parts.size, got.divides.any { it.weight == Watersheds.MAIN })
                            shown = area
                        }
                    }
                }
            }
            delay(600)
        }
    }
}

/**
 * [area]'s watersheds, or null: no terrain came ([DataView.watersheds] says so), or the view
 * moved out of the area while it was being worked out (left to the next round).
 */
private suspend fun workOut(map: MapSurface, layer: WatershedLayer, area: WatershedArea, live: DataView): Watersheds? = coroutineScope {
    val job = async(Dispatchers.Default) { layer.work(area) { live.watersheds = it } }
    while (job.isActive) {
        delay(300)
        val v = map.visibleBounds() ?: continue
        val now = WatershedArea.forView(v.bounds, mapZoom(map))
        if (now == null || !area.covers(v.bounds, now)) {
            job.cancel()
            return@coroutineScope null
        }
    }
    val w = job.await()
    if (w == null) live.watersheds = WatershedState.Failed
    w
}

/** The watersheds' switch's line (Layers → Terrain): where they're from while off, how they stand while on. */
internal fun watershedsHint(on: Boolean): String {
    val s = app.maparound.i18n.T.stats
    if (!on) return s.watershedsSource
    return when (val w = DataView.watersheds) {
        null, is WatershedState.Working ->
            if (w is WatershedState.Working && w.total != null) s.watershedsTerrain(w.done ?: 0, w.total) else s.watershedsWorking
        WatershedState.ZoomIn -> s.watershedsZoomIn
        WatershedState.Failed -> app.maparound.i18n.T.live.couldntGet
        is WatershedState.Shown -> s.watershedsNote(w.mainDivide)
    }
}

/** The map's zoom as MapLibre counts it (512-pixel tiles); the app's is one more. */
private fun mapZoom(map: MapSurface) = map.zoomLevel() - MapLibreSurface.ZOOM_OFFSET

private val MapGrid.View.bounds: GeoBounds get() = GeoBounds(south, west, north, east)

/** A relief tile's heights: fetched, decoded, read ([ReliefTiles.decode]: the sea at 0 m); null when it can't be had. */
private suspend fun reliefTile(template: String, mapbox: Boolean, t: TileId): ShortArray? {
    val bytes = runCatching { app.maparound.shared.net.httpGetAsync(ReliefTiles.url(template, t), 20_000) }.getOrNull() ?: return null
    val image = decodeImage(bytes) ?: return null
    if (image.width != ReliefTiles.SIZE || image.height != ReliefTiles.SIZE) return null
    val px = IntArray(ReliefTiles.SIZE * ReliefTiles.SIZE)
    image.readPixels(px)
    return ReliefTiles.decode(px, mapbox, t)
}
