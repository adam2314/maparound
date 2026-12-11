package app.maparound.stats

import app.maparound.data.TerrainData
import app.maparound.data.TerrainStore
import app.maparound.map.maplibre.GeoJson
import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.terrain.DemIndex
import app.maparound.terrain.GeoBounds
import app.maparound.tools.Basin
import app.maparound.tools.Drainage
import app.maparound.tools.FlowEnd
import app.maparound.tools.FlowGrid
import app.maparound.tools.GridLines
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.round

// The data view's drainage basins (docs/DRAINAGE_BASIN_PLAN.md): a tap's basin worked out from the
// elevation data as it's fetched, and drawn. Plain Kotlin but for the platform's terrain. Unit-tested.

/** What drainage basins need from the platform: its elevation data, downloaded and read. */
interface BasinTerrain {
    /** The downloads: what's missing, getting it, the progress. */
    val data: TerrainData

    /** Whether 30 m heights can be kept here (else 90 m only). */
    val fine: Boolean

    /** The cells of [bounds] without their 30 m heights. */
    fun missingFine(bounds: GeoBounds): List<Pair<Int, Int>>

    /** The heights of [bounds] at [perDegree] (3600: 30 m, 1200: 90 m), from what's there. */
    suspend fun read(bounds: GeoBounds, perDegree: Int): DemGrid
}

/**
 * Drainage basins on the phones (Android, iPhone): from the app's own elevation tiles, at 30 m
 * when the user keeps high detail (Offline maps → Terrain, the phones' default), else at 90 m. At
 * 30 m, the area's 3″ tiles are fetched again at 1″, so the grid has no 90 m patches.
 */
class StoreBasinTerrain(private val store: TerrainStore) : BasinTerrain {
    override val data: TerrainData = object : TerrainData by store {
        override fun download(label: String, bounds: GeoBounds, highDetail: Boolean, remember: Boolean): String? =
            if (highDetail) store.downloadFine(label, bounds) else store.download(label, bounds, false, remember)
    }

    override val fine: Boolean get() = store.autoHighDetail

    override fun missingFine(bounds: GeoBounds): List<Pair<Int, Int>> = store.missingFine(bounds)

    /** The tiles, read again when they've changed (the store's version). */
    private var tiles: Pair<Int, DemIndex>? = null

    override suspend fun read(bounds: GeoBounds, perDegree: Int): DemGrid {
        val version = store.state.value.version
        val dem = tiles?.takeIf { it.first == version }?.second ?: DemIndex(store.demDir).also { tiles = version to it }
        return DemGrid.read(dem, bounds, perDegree)
    }
}

/** How working out a tapped basin stands. */
sealed class BasinState {
    /** Getting the terrain ([done] of [total] tiles), or (null) working the basin out. */
    data class Working(val done: Int? = null, val total: Int? = null) : BasinState()

    /**
     * Worked out. [capped]: too big to work out whole here, so it's bigger; [terrainShort]: part of
     * it has no elevation data (more tiles than are fetched without asking, or [why] they weren't
     * fetched), so it may be bigger. [lakeM]: the tap was on a lake, at this height: the basin is
     * the whole lake's.
     */
    data class Done(
        val basin: Basin,
        val capped: Boolean = false,
        val terrainShort: Boolean = false,
        val lakeM: Int? = null,
        val why: String? = null,
    ) : BasinState()

    /** No elevation data at the tap ([why] it wasn't fetched, if it wasn't: Wi‑Fi only, no room…). */
    data class NoData(val why: String? = null) : BasinState()

    /** The tap was on the sea. */
    data object Sea : BasinState()
}

/** Where the water from a basin's outlet goes: its way, how far, how it ends and at what height. */
class Downstream(
    val path: List<GeoPoint>,
    val lengthM: Double,
    val end: FlowEnd,
    val endHeightM: Int,
    val startHeightM: Int,
)

/** How following the water stands. */
sealed class DownstreamState {
    /** Getting the terrain ([done] of [total] tiles), or (null) following it. */
    data class Working(val done: Int? = null, val total: Int? = null) : DownstreamState()
    data class Done(val way: Downstream) : DownstreamState()
}

object Basins {
    /** A basin's tap key: "data:b:31.5975,35.3664". */
    const val TAP = "data:b:"

    /** The tap key for a basin at [p] (to 4 decimals, about 10 m). */
    fun key(p: GeoPoint): String {
        fun r(v: Double) = round(v * 1e4) / 1e4
        return "$TAP${r(p.lat)},${r(p.lon)}"
    }

    /** Where a basin's tap key was tapped, or null. */
    fun placeOf(key: String): GeoPoint? {
        if (!key.startsWith(TAP)) return null
        val parts = key.removePrefix(TAP).split(',')
        val lat = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
        val lon = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) GeoPoint(lat, lon) else null
    }

    /** At 30 m, a basin under this many km² comes out rough; at 90 m, under ten times that. */
    private const val ROUGH_KM2 = 0.1

    /** Flatter than this on average, roads and channels the data can't see decide. */
    private const val FLAT_DEG = 1.0

    /** A tap whose basin is smaller than this is on a slope, not a stream. */
    const val SLOPE_KM2 = 0.05

    /** Whether [b]'s figures are rough: small for its data's detail, or flat. */
    fun rough(b: Basin): Boolean =
        b.areaM2 / 1e6 < ROUGH_KM2 * (if (b.cellM > 50) 10 else 1) || b.meanSlopeDeg < FLAT_DEG

    /**
     * Works out the basin of the stream at [tap]: a window around it, grown while the basin reaches
     * its edge. Each window's terrain is fetched first (30 m where it can be kept, at most a few
     * tiles without asking); past what 30 m can hold ([maxCells]), it goes on at 90 m from the
     * same outlet. [report] hears how it stands meanwhile.
     */
    suspend fun work(
        tap: GeoPoint,
        terrain: BasinTerrain,
        label: String,
        maxCells: Int = Drainage.MAX_CELLS,
        report: (BasinState) -> Unit = {},
    ): BasinState {
        val tried = HashSet<Pair<Int, Int>>()
        var perDegree = if (terrain.fine) FINE else COARSE
        var window = Drainage.firstWindow(tap)
        // Once 90 m takes over: the 30 m basin's outlet and area, so it goes on from the same stream.
        var carried: Pair<GeoPoint, Double>? = null
        // Why terrain wasn't fetched, when it wasn't (Wi‑Fi only on mobile data, no room…).
        var why: String? = null
        while (true) {
            val complete = fetch(terrain, window, perDegree == FINE, tried, label, { why = it }) { d, t -> report(BasinState.Working(d, t)) }
            report(BasinState.Working())
            val grid = terrain.read(window, perDegree)
            val flow = FlowGrid.compute(grid)
            val outlet = carried?.let { (p, area) -> flow.snapByArea(p, Drainage.SNAP_M, area * 0.95) } ?: flow.snap(tap, Drainage.SNAP_M)
            if (outlet < 0) return BasinState.NoData(why)
            // On water: the sea has no basin to show; a lake's is all that drains into it.
            val water = flow.waterAt(outlet)
            if (water?.sea == true) return BasinState.Sea
            // A lake's basin: all that drains into it, with the lake where the water ends.
            val basin = if (water == null) flow.basin(outlet) else FlowGrid.compute(grid, sinks = water.cells).basin(outlet, water = water)
            val lakeM = water?.heightM
            if (!complete) return BasinState.Done(basin, terrainShort = true, lakeM = lakeM, why = why)
            var next = Drainage.grow(window, basin, perDegree, maxCells)
            if (next == null && !basin.whole && perDegree == FINE) {
                perDegree = COARSE
                carried = basin.outlet to basin.areaM2
                next = Drainage.grow(window, basin, perDegree, maxCells)
            }
            if (next == null) return BasinState.Done(basin, capped = !basin.whole, lakeM = lakeM)
            window = next
        }
    }

    /** Each window downstream reaches this far north and south of where the water is, in degrees. */
    const val DOWN_HALF_DEG = 0.25

    /** Water is followed this far at most, in metres. */
    const val DOWN_MAX_M = 300_000.0

    /**
     * Follows the water from [from] (a basin's outlet, draining [minM2] and [startHeightM] high)
     * down to where it ends ([FlowEnd]), window by window at 90 m: each centred where the last one's
     * way neared its edge, from the stream there draining at least as much. Stops at [maxM], or
     * when a window needs more terrain than is fetched without asking ([FlowEnd.EDGE]: it goes on).
     */
    suspend fun downstream(
        from: GeoPoint,
        minM2: Double,
        startHeightM: Int,
        terrain: BasinTerrain,
        label: String,
        maxM: Double = DOWN_MAX_M,
        report: (DownstreamState) -> Unit = {},
    ): Downstream {
        val tried = HashSet<Pair<Int, Int>>()
        val points = ArrayList<GeoPoint>()
        var at = from
        var area = minM2 * 0.95
        var length = 0.0
        while (true) {
            val window = Drainage.firstWindow(at, DOWN_HALF_DEG)
            val complete = fetch(terrain, window, false, tried, label) { d, t -> report(DownstreamState.Working(d, t)) }
            report(DownstreamState.Working())
            val grid = terrain.read(window, COARSE)
            val flow = FlowGrid.compute(grid)
            val start = flow.snapByArea(at, Drainage.SNAP_M, area)
            if (start < 0) return Downstream(points.ifEmpty { listOf(from) }, length, FlowEnd.NO_DATA, startHeightM, startHeightM)
            val way = flow.follow(start, margin = max(4, minOf(grid.rows, grid.cols) / 10))
            val aspect = grid.cellWidthM(grid.rows / 2) / grid.cellHeightM
            val xs = DoubleArray(way.cells.size) { (way.cells[it] % grid.cols) * aspect }
            val ys = DoubleArray(way.cells.size) { (way.cells[it] / grid.cols).toDouble() }
            for (k in GridLines.simplifyLine(xs, ys, 0.5 * aspect)) {
                val i = way.cells[k]
                val p = GeoPoint(grid.lat(i / grid.cols), grid.lon(i % grid.cols))
                if (points.lastOrNull() != p) points += p
            }
            length += way.lengthM
            if (way.end != FlowEnd.EDGE) return Downstream(points, length, way.end, way.endHeightM, startHeightM)
            if (!complete || length >= maxM) return Downstream(points, length, FlowEnd.EDGE, way.endHeightM, startHeightM)
            val last = way.cells.last()
            at = GeoPoint(grid.lat(last / grid.cols), grid.lon(last % grid.cols))
            area = flow.upstreamM2(last) * 0.9
        }
    }

    /**
     * Gets the tiles [bounds] lacks (at 30 m if [fine]) that weren't [tried] before, and waits for
     * them. False when more are missing than are fetched without asking, or when the download
     * can't start ([refused] hears why: Wi‑Fi only on mobile data, no room…): it goes on without them.
     */
    private suspend fun fetch(
        terrain: BasinTerrain,
        bounds: GeoBounds,
        fine: Boolean,
        tried: MutableSet<Pair<Int, Int>>,
        label: String,
        refused: (String) -> Unit = {},
        progress: (done: Int, total: Int) -> Unit,
    ): Boolean {
        val data = terrain.data
        fun missing() = if (fine) terrain.missingFine(bounds) else data.missingCells(bounds)
        val missing = missing().filterNot { it in tried }
        if (missing.isEmpty()) return true
        if (missing.size > TerrainData.AUTO_MAX_CELLS) return false
        // Another download first (the map's, a tool's): one at a time.
        data.state.first { it.progress == null }
        tried += missing
        // Null: it started. Else why not; unless another download got them meanwhile, it goes on without them.
        data.download(label, bounds, fine, remember = false)?.let { why ->
            if (missing().none { it in missing }) return true
            refused(why)
            return false
        }
        data.state.takeWhile { it.progress != null }.collect { s ->
            s.progress?.let { progress(it.done, it.total) }
        }
        return true
    }

    /** 1″ and 3″: samples per degree. */
    const val FINE = 3600
    const val COARSE = 1200

    /**
     * [b] for the map: the basin's outline (role "basin", "cut" when it isn't whole), its streams
     * ("stream", their width by the log of what they drain, "w"), its longest flow path
     * ("longest"), its outlet and its highest point ("outlet", "top").
     */
    fun geoJson(b: Basin, whole: Boolean = b.whole, down: Downstream? = null): String = GeoJson.collection(buildList {
        add(GeoJson.polygon(b.outline, mapOf("role" to "basin", "cut" to !whole)))
        for (s in b.streams) {
            GeoJson.line(s.points, mapOf("role" to "stream", "w" to round(log10(max(s.upstreamM2 / 1e6, 0.01)) * 100) / 100))?.let(::add)
        }
        GeoJson.line(b.longestFlow, mapOf("role" to "longest"))?.let(::add)
        // Where the water goes from the outlet, and where it ends ("downstream", "end").
        down?.let { d ->
            GeoJson.line(listOf(b.outlet) + d.path, mapOf("role" to "downstream"))?.let(::add)
            d.path.lastOrNull()?.let { add(GeoJson.point(it.lat, it.lon, mapOf("role" to "end"))) }
        }
        add(GeoJson.point(b.outlet.lat, b.outlet.lon, mapOf("role" to "outlet")))
        add(GeoJson.point(b.highest.lat, b.highest.lon, mapOf("role" to "top")))
    })
}
