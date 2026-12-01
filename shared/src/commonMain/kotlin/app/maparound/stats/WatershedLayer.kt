package app.maparound.stats

import app.maparound.map.maplibre.GeoJson
import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.three.TileId
import app.maparound.tools.Watersheds
import kotlin.math.round

// The data view's watersheds layer (docs/WATERSHEDS_PLAN.md): a view's area worked out from the
// relief tiles, kept a while, and drawn. Plain Kotlin but for fetching the tiles. Unit-tested.

/** How the watersheds layer stands. */
sealed class WatershedState {
    /** Zoomed out too far ([WatershedArea.MIN_ZOOM]). */
    data object ZoomIn : WatershedState()

    /** Getting the terrain ([done] of [total] tiles), or (null) working the watersheds out. */
    data class Working(val done: Int? = null, val total: Int? = null) : WatershedState()

    /** On the map: [parts] basins, the main divide among the divides or not. */
    data class Shown(val parts: Int, val mainDivide: Boolean) : WatershedState()

    /** No terrain came (offline?). */
    data object Failed : WatershedState()
}

/**
 * Works out a view's watersheds from the relief tiles [fetch] gives (decoded, or null), keeping the
 * last [keep] tiles so that a small move or zooming back needs no new downloads.
 */
class WatershedLayer(private val keep: Int = KEEP_TILES, private val fetch: suspend (TileId) -> ShortArray?) {
    private val tiles = LinkedHashMap<TileId, ShortArray>()

    /** A tile from those kept, or fetched (and kept); null when it can't be had (not kept: asked again next time). */
    suspend fun tile(t: TileId): ShortArray? {
        tiles.remove(t)?.let { h ->
            tiles[t] = h // the most recent last
            return h
        }
        val h = fetch(t) ?: return null
        tiles[t] = h
        while (tiles.size > keep) tiles.remove(tiles.keys.first())
        return h
    }

    /** How many tiles are kept. */
    val kept: Int get() = tiles.size

    /** The last context worked out, and its area: kept while the areas worked out lie in it. */
    private var context: Pair<WatershedArea, Watersheds.WaterEnds>? = null

    /**
     * The watersheds of [area], with where water leaving it ends from its context
     * ([WatershedArea.context], kept while areas lie in it); null when no terrain came.
     * [progress] hears the tiles as they come ([WatershedState.Working]).
     */
    suspend fun work(area: WatershedArea, progress: (WatershedState) -> Unit = {}): Watersheds? {
        val wanted = area.context
        val kept = context?.takeIf { (a, _) -> wanted != null && a.zoom == wanted.zoom && a.contains(area.bounds) }
        val fetchContext = wanted != null && kept == null
        val contextTiles = if (fetchContext) wanted!!.tiles.size else 0
        val total = contextTiles + area.tiles.size
        val ends = when {
            kept != null -> kept.second
            wanted == null -> null
            else -> {
                val grid = wanted.grid(::tile) { done, _ -> progress(WatershedState.Working(done, total)) }
                // Without its terrain, no context: it would say all water runs into no data.
                if (grid.heights.all { it == DemGrid.NO_DATA }) null else Watersheds.endsOf(grid).also { context = wanted to it }
            }
        }
        val grid = area.grid(::tile) { done, _ -> progress(WatershedState.Working(contextTiles + done, total)) }
        if (grid.heights.all { it == DemGrid.NO_DATA }) return null
        progress(WatershedState.Working())
        return Watersheds.of(grid, area.streamM2, ends)
    }

    companion object {
        /** About 12 MB of heights: a few views' worth. */
        const val KEEP_TILES = 96

        /** The basin of [w] that [p] is in, or null (water, outside, a gap between outlines). */
        fun partAt(w: Watersheds, p: GeoPoint): Watersheds.Part? =
            w.parts.firstOrNull { part -> part.outline.isNotEmpty() && insideOutline(p, part.outline) }

        /**
         * What a tap at [p] on [w] opens: the basin card's key ([Basins.key]) at the tapped basin's
         * own stream ([Watersheds.Part.tapAt]); null off the basins, or on a strip no stream gathers.
         */
        fun tapKey(w: Watersheds, p: GeoPoint): String? = partAt(w, p)?.tapAt?.let(Basins::key)

        /**
         * [w] for the map: each part a polygon ("part": its colour "c", "cut" where the worked area
         * cut it), each divide a line ("divide": its weight "w", 1 to [Watersheds.MAIN]).
         * Positions to 5 decimals (about a metre).
         */
        fun geoJson(w: Watersheds): String = GeoJson.collection(buildList {
            for (p in w.parts) {
                add(GeoJson.polygon(p.outline.map(::rounded), mapOf("role" to "part", "c" to p.colour, "cut" to p.cut)))
            }
            for (d in w.divides) GeoJson.line(rounded(d.line), mapOf("role" to "divide", "w" to d.weight))?.let(::add)
        })

        private fun rounded(points: List<GeoPoint>): List<GeoPoint> = points.map { GeoPoint(round(it.lat * 1e5) / 1e5, round(it.lon * 1e5) / 1e5) }
    }
}
