package app.maparound.stats

import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import app.maparound.three.ReliefTiles
import app.maparound.three.TileId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

// The data view's watersheds (docs/WATERSHEDS_PLAN.md): what a view's are worked out over, and the
// heights there from the 3D view's relief tiles. Plain Kotlin. Unit-tested.

/**
 * What the watersheds of a view are worked out over: [bounds] (the view and a margin), the relief
 * tiles' [zoom], the grid's detail ([perDegree], about a tile pixel), and the streams' size
 * ([streamM2]).
 */
class WatershedArea(val bounds: GeoBounds, val zoom: Int, val perDegree: Int, val streamM2: Double) {
    /** The relief tiles the grid needs, with a pixel to spare all round (for interpolating). */
    val tiles: List<TileId>
        get() {
            val n = 1 shl zoom
            val world = n * ReliefTiles.SIZE.toDouble()
            val x0 = floor(xOf(bounds.minLon) * world - 1).toInt().coerceAtLeast(0) / ReliefTiles.SIZE
            val x1 = floor(xOf(bounds.maxLon) * world + 1).toInt().coerceAtMost(n * ReliefTiles.SIZE - 1) / ReliefTiles.SIZE
            val y0 = floor(yOf(bounds.maxLat) * world - 1).toInt().coerceAtLeast(0) / ReliefTiles.SIZE
            val y1 = floor(yOf(bounds.minLat) * world + 1).toInt().coerceAtMost(n * ReliefTiles.SIZE - 1) / ReliefTiles.SIZE
            return (y0..y1).flatMap { y -> (x0..x1).map { x -> TileId(zoom, x, y) } }
        }

    /**
     * A wider, coarser area round this one, to tell where water leaving it ends
     * ([app.maparound.tools.Watersheds.WaterEnds]): [CONTEXT_HALF_DEG] each way at zoom
     * [CONTEXT_ZOOM] (cells of about 1.2 km), and this area whole. Null when this one is that
     * coarse already.
     */
    val context: WatershedArea?
        get() {
            if (zoom <= CONTEXT_ZOOM) return null
            val lat = (bounds.minLat + bounds.maxLat) / 2
            val lon = (bounds.minLon + bounds.maxLon) / 2
            val halfLon = CONTEXT_HALF_DEG / cos(lat * PI / 180).coerceAtLeast(0.2)
            val b = GeoBounds(
                minOf(bounds.minLat, lat - CONTEXT_HALF_DEG).coerceAtLeast(-85.0),
                minOf(bounds.minLon, lon - halfLon),
                maxOf(bounds.maxLat, lat + CONTEXT_HALF_DEG).coerceAtMost(85.0),
                maxOf(bounds.maxLon, lon + halfLon),
            )
            return WatershedArea(b, CONTEXT_ZOOM, perDegreeAt(CONTEXT_ZOOM), streamM2)
        }

    /** Whether [other] lies inside these bounds. */
    fun contains(other: GeoBounds): Boolean =
        other.minLat >= bounds.minLat && other.maxLat <= bounds.maxLat && other.minLon >= bounds.minLon && other.maxLon <= bounds.maxLon

    /** Whether [other] needs no new work: the same zoom and streams, its view inside these bounds. */
    fun covers(view: GeoBounds, other: WatershedArea): Boolean =
        other.zoom == zoom && other.streamM2 == streamM2 &&
            view.minLat >= bounds.minLat && view.maxLat <= bounds.maxLat &&
            view.minLon >= bounds.minLon && view.maxLon <= bounds.maxLon

    /**
     * The heights of [bounds] from the relief tiles: [tile] gives one's heights (decoded by
     * [ReliefTiles.decode], so the sea is at 0 m), or null when it can't be had. Fetched together;
     * [progress] hears how many of how many are in. Each sample is interpolated between the four
     * nearest pixels, across the tiles' seams too; with none, [DemGrid.NO_DATA].
     */
    suspend fun grid(
        tile: suspend (TileId) -> ShortArray?,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): DemGrid {
        val wanted = tiles
        var done = 0
        progress(0, wanted.size)
        val got = coroutineScope {
            wanted.map { t ->
                async {
                    val h = tile(t)?.takeIf { it.size == ReliefTiles.SIZE * ReliefTiles.SIZE }
                    progress(++done, wanted.size)
                    t to h
                }
            }.awaitAll()
        }
        val byXy = HashMap<Long, ShortArray>()
        for ((t, h) in got) if (h != null) byXy[key(t.x, t.y)] = h
        val size = ReliefTiles.SIZE
        val worldPx = (1 shl zoom) * size
        fun pixel(gx: Int, gy: Int): Float {
            if (gy < 0 || gy >= worldPx) return Float.NaN
            val x = gx.mod(worldPx)
            val h = byXy[key(x / size, gy / size)] ?: return Float.NaN
            return h[(gy % size) * size + x % size].toFloat()
        }
        // Rows come one latitude at a time: its Mercator row once per row.
        var lastLat = Double.NaN
        var fy = 0.0
        return DemGrid.from(bounds, perDegree) { lat, lon ->
            if (lat != lastLat) {
                lastLat = lat
                fy = yOf(lat) * worldPx - 0.5
            }
            val fx = xOf(lon) * worldPx - 0.5
            val c = floor(fx).toInt()
            val r = floor(fy).toInt()
            val dx = (fx - c).toFloat()
            val dy = (fy - r).toFloat()
            val a = pixel(c, r)
            val b = pixel(c + 1, r)
            val d = pixel(c, r + 1)
            val e = pixel(c + 1, r + 1)
            if (a.isNaN() || b.isNaN() || d.isNaN() || e.isNaN()) {
                // At the edge of what came: the nearest pixel, if it's there.
                pixel((fx + 0.5).toInt(), (fy + 0.5).toInt()).toDouble()
            } else {
                val top = a + (b - a) * dx
                (top + (d + (e - d) * dx - top) * dy).toDouble()
            }
        }
    }

    companion object {
        /** Below this map zoom the layer asks to zoom in (a view of a continent). */
        const val MIN_ZOOM = 5.0

        /** The view's size this far again on each side, so basins at its edge are more often whole. */
        const val MARGIN = 0.25

        /** About this many basins on screen. */
        const val PARTS_ON_SCREEN = 40

        /** On real ground a basin between junctions is about this many times the streams' size (WATERSHEDS_PLAN step 1). */
        const val PART_PER_STREAM = 2.0

        /** The most cells worked at once: a coarser zoom beyond it (a big screen). */
        const val MAX_CELLS = 1_500_000L

        /** Streams start from at least this many cells: smaller is the data's noise. */
        const val MIN_STREAM_CELLS = 200

        /** The [context]: its zoom, and how far it reaches north and south of the area's middle (about 170 km). */
        const val CONTEXT_ZOOM = 7
        const val CONTEXT_HALF_DEG = 1.5

        private const val R = 6_371_008.8

        /**
         * What [view] at map zoom [mapZoom] (MapLibre's, 512-pixel tiles) is worked out over; null
         * when zoomed out too far. The relief tiles at the map's zoom (rounded) have a pixel about
         * every two screen pixels, at most [ReliefTiles.MAX_ZOOM] and coarser while the area would
         * have more than [MAX_CELLS]. The streams' size gives about [PARTS_ON_SCREEN] basins in the
         * view, in steps of 1 and 3 × 10ⁿ m² so that panning keeps it.
         */
        fun forView(view: GeoBounds, mapZoom: Double): WatershedArea? {
            if (mapZoom < MIN_ZOOM) return null
            val dLat = view.maxLat - view.minLat
            val dLon = view.maxLon - view.minLon
            val bounds = GeoBounds(
                (view.minLat - dLat * MARGIN).coerceAtLeast(-85.0),
                view.minLon - dLon * MARGIN,
                (view.maxLat + dLat * MARGIN).coerceAtMost(85.0),
                view.maxLon + dLon * MARGIN,
            )
            var zoom = mapZoom.roundToInt().coerceAtMost(ReliefTiles.MAX_ZOOM)
            var pd = perDegreeAt(zoom)
            while (zoom > 1 && DemGrid.cellsIn(bounds, pd) > MAX_CELLS) pd = perDegreeAt(--zoom)
            val cellM = R * PI / 180 / pd
            val cellM2 = cellM * cellM * cos((view.minLat + view.maxLat) / 2 * PI / 180)
            val wanted = areaM2(view) / (PART_PER_STREAM * PARTS_ON_SCREEN)
            return WatershedArea(bounds, zoom, pd, step(maxOf(wanted, MIN_STREAM_CELLS * cellM2), up = wanted < MIN_STREAM_CELLS * cellM2))
        }

        /** A relief pixel's width in degrees, as samples per degree: 256 × 2^zoom / 360. */
        fun perDegreeAt(zoom: Int): Int = (ReliefTiles.SIZE * (1 shl zoom) / 360.0).roundToInt().coerceAtLeast(1)

        /** The nearest of 1 and 3 × 10ⁿ to [m2] (by ratio), or the next one up ([up]). */
        fun step(m2: Double, up: Boolean = false): Double {
            val k = floor(log10(m2))
            val candidates = listOf(1.0, 3.0, 10.0).map { it * 10.0.pow(k) }
            return if (up) {
                candidates.first { it >= m2 * 0.999 }
            } else {
                candidates.minBy { abs(ln(it / m2)) }
            }
        }

        /** The ground [b] covers, in m². */
        fun areaM2(b: GeoBounds): Double =
            R * R * (b.maxLon - b.minLon) * PI / 180 * abs(sin(b.maxLat * PI / 180) - sin(b.minLat * PI / 180))

        /** 0 at the west of the Web Mercator square, 1 at the east. */
        private fun xOf(lon: Double): Double = (lon + 180) / 360

        /** 0 at the north edge of the Web Mercator square, 1 at the south. */
        private fun yOf(lat: Double): Double {
            val r = lat.coerceIn(-85.0511, 85.0511) * PI / 180
            return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2
        }

        private fun key(x: Int, y: Int): Long = x.toLong() shl 32 or (y.toLong() and 0xffffffffL)
    }
}
