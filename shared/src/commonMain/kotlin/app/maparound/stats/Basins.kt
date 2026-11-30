package app.maparound.stats

import app.maparound.data.TerrainData
import app.maparound.map.maplibre.GeoJson
import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import app.maparound.tools.Basin
import app.maparound.tools.Drainage
import app.maparound.tools.FlowGrid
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

/** How working out a tapped basin stands. */
sealed class BasinState {
    /** Getting the terrain ([done] of [total] tiles), or (null) working the basin out. */
    data class Working(val done: Int? = null, val total: Int? = null) : BasinState()

    /**
     * Worked out. [capped]: too big to work out whole here, so it's bigger; [terrainShort]: part of
     * it has no elevation data (more tiles than are fetched without asking), so it may be bigger.
     */
    data class Done(val basin: Basin, val capped: Boolean = false, val terrainShort: Boolean = false) : BasinState()

    /** No elevation data at the tap. */
    data object NoData : BasinState()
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
        while (true) {
            val complete = fetch(terrain, window, perDegree == FINE, tried, label, report)
            report(BasinState.Working())
            val grid = terrain.read(window, perDegree)
            val flow = FlowGrid.compute(grid)
            val outlet = carried?.let { (p, area) -> flow.snapByArea(p, Drainage.SNAP_M, area * 0.95) } ?: flow.snap(tap, Drainage.SNAP_M)
            if (outlet < 0) return BasinState.NoData
            val basin = flow.basin(outlet)
            if (!complete) return BasinState.Done(basin, terrainShort = true)
            var next = Drainage.grow(window, basin, perDegree, maxCells)
            if (next == null && !basin.whole && perDegree == FINE) {
                perDegree = COARSE
                carried = basin.outlet to basin.areaM2
                next = Drainage.grow(window, basin, perDegree, maxCells)
            }
            if (next == null) return BasinState.Done(basin, capped = !basin.whole)
            window = next
        }
    }

    /**
     * Gets the tiles [bounds] lacks (at 30 m if [fine]) that weren't [tried] before, and waits for
     * them. False when more are missing than are fetched without asking: it goes on without them.
     */
    private suspend fun fetch(
        terrain: BasinTerrain,
        bounds: GeoBounds,
        fine: Boolean,
        tried: MutableSet<Pair<Int, Int>>,
        label: String,
        report: (BasinState) -> Unit,
    ): Boolean {
        val data = terrain.data
        val missing = (if (fine) terrain.missingFine(bounds) else data.missingCells(bounds)).filterNot { it in tried }
        if (missing.isEmpty()) return true
        if (missing.size > TerrainData.AUTO_MAX_CELLS) return false
        // Another download first (the map's, a tool's): one at a time.
        data.state.first { it.progress == null }
        tried += missing
        // Null: it started (else why not: already there, Wi-Fi only…; it goes on with what there is).
        if (data.download(label, bounds, fine) != null) return true
        data.state.takeWhile { it.progress != null }.collect { s ->
            s.progress?.let { report(BasinState.Working(it.done, it.total)) }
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
    fun geoJson(b: Basin, whole: Boolean = b.whole): String = GeoJson.collection(buildList {
        add(GeoJson.polygon(b.outline, mapOf("role" to "basin", "cut" to !whole)))
        for (s in b.streams) {
            GeoJson.line(s.points, mapOf("role" to "stream", "w" to round(log10(max(s.upstreamM2 / 1e6, 0.01)) * 100) / 100))?.let(::add)
        }
        GeoJson.line(b.longestFlow, mapOf("role" to "longest"))?.let(::add)
        add(GeoJson.point(b.outlet.lat, b.outlet.lon, mapOf("role" to "outlet")))
        add(GeoJson.point(b.highest.lat, b.highest.lon, mapOf("role" to "top")))
    })
}
