package app.maparound.tools

import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.terrain.DemIndex
import app.maparound.terrain.GeoBounds
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Drainage basins on real terrain (Terrain Tiles' 1″ .hgt), against gauges' published areas. Runs
 * only with DRAINAGE_DEM=<folder with the tiles named below>.
 */
class DrainageRealDemTest {
    private val dir = System.getenv("DRAINAGE_DEM")?.let(::File)

    private class Gauge(val name: String, val lat: Double, val lon: Double, val mi2: Double) {
        val km2 get() = mi2 * 2.589988
    }

    /**
     * USGS stream gauges in Arizona's Verde basin whose positions are given to half a second or
     * better (waterservices.usgs.gov site service, read 2026-11-30): NAD83 position, drainage area.
     */
    private val gauges = listOf(
        Gauge("09504420 Oak Creek near Sedona", 34.86153889, -111.7619972, 233.0),
        Gauge("09504410 Oak Creek below Grasshopper Point", 34.885992, -111.732286, 222.0),
        Gauge("09504380 Oak Creek at Slide Rock below SR 89A", 34.9436333, -111.7520806, 142.7),
        Gauge("09504350 West Fork Oak Creek near Sedona", 34.98775, -111.7461944, 42.8),
        Gauge("342048111160700 Ellison Creek near Payson", 34.34678889, -111.2686389, 41.0),
        Gauge("341812111210000 East Verde River at Flowing Springs Rd", 34.3034472, -111.3501083, 130.0),
    )

    /** Gauges whose positions are only good to 30″ (about 900 m): looked at, not held to it. */
    private val roughGauges = listOf(
        Gauge("09505200 Wet Beaver Creek near Rimrock", 34.674894, -111.672322, 111.0),
        Gauge("09505800 West Clear Creek near Camp Verde", 34.538742, -111.694131, 241.0),
    )

    @Test
    fun usgsGauges() = runBlocking {
        assumeTrue(dir != null && File(dir, "N34W112.hgt").exists() && File(dir, "N35W112.hgt").exists())
        val dem = DemIndex(dir!!.path)
        val worst = HashMap<Int, Double>()
        for (detail in listOf(3600, 1200)) {
            for ((rough, list) in listOf(false to gauges, true to roughGauges)) for (g in list) {
                var windows = 0
                var cells = 0L
                val t0 = System.nanoTime()
                val b = Drainage.delineate(
                    GeoPoint(g.lat, g.lon),
                    { windows++; DemGrid.read(dem, it, detail).also { grid -> cells = grid.size.toLong() } },
                    snapM = if (rough) 600.0 else Drainage.SNAP_M,
                )!!
                val ms = (System.nanoTime() - t0) / 1_000_000
                val km2 = b.areaM2 / 1e6
                val off = (km2 - g.km2) / g.km2
                println(
                    "${if (detail == 3600) "30 m" else "90 m"} ${g.name}: ${"%.1f".format(km2)} km² vs ${"%.1f".format(g.km2)} " +
                        "(${"%+.1f".format(off * 100)} %), outlet moved ${app.maparound.routing.Geo.distance(GeoPoint(g.lat, g.lon), b.outlet).toInt()} m, " +
                        "whole=${b.whole}, ${windows} windows, last ${cells / 1000}k cells, $ms ms; " +
                        "outlet ${b.outletHeightM} m, top ${b.highestM} m, longest ${"%.1f".format(b.longestFlowM / 1000)} km, " +
                        "slope ${"%.1f".format(b.meanSlopeDeg)}°, outline ${b.outline.sumOf { it.size }} points, ${b.streams.size} streams",
                )
                if (!rough) worst[detail] = maxOf(worst[detail] ?: 0.0, abs(off))
            }
        }
        // At 90 m, West Fork Oak Creek's gauge sits within a cell of its mouth, so it comes out as
        // Oak Creek's (+210 %): the reason to work at 30 m where it can.
        println("worst: 30 m ${"%.1f".format(worst[3600]!! * 100)} %, 90 m ${"%.1f".format(worst[1200]!! * 100)} %")
        assertTrue(worst[3600]!! <= 0.10, "30 m within 10 %")
    }

    /**
     * The Dead Sea's western tributaries: Belachsen et al. (HESS 21, 5165, 2017, table 1) give two
     * gauged catchments side by side, Darga 73 km² (−19 to 813 m) and Teqoa 140 km² (−20 to
     * 992 m), without the gauges' places. Of the streams crossing those heights
     * ([deadSeaStreams]), two side by side match both area and top: these.
     */
    @Test
    fun deadSeaGauges() = runBlocking {
        assumeTrue(dir != null && File(dir, "N31E035.hgt").exists())
        val dem = DemIndex(dir!!.path)
        for ((name, at, km2, top) in listOf(
            listOf("Darga", GeoPoint(31.59750, 35.36639), 73.0, 813),
            listOf("Teqoa", GeoPoint(31.58389, 35.35778), 140.0, 992),
        )) {
            val b = Drainage.delineate(at as GeoPoint, { DemGrid.read(dem, it, 3600) })!!
            val area = b.areaM2 / 1e6
            println("$name: ${"%.1f".format(area)} km² vs $km2, ${b.outletHeightM} to ${b.highestM} m vs $top, whole=${b.whole}")
            assertTrue(abs(area - km2 as Double) <= 0.1 * km2, "$name's area")
            assertTrue(abs(b.highestM - top as Int) <= 25, "$name's top")
            assertTrue(b.whole)
        }
    }

    /**
     * From Darga's and Teqoa's gauges the water runs down into the Dead Sea's closed basin. In this
     * data the shore is lower than the lake's surface (an older level), so it ends in a hollow of
     * the shore: a closed basin, far below sea level.
     */
    @Test
    fun deadSeaDownstream() = runBlocking {
        assumeTrue(dir != null && File(dir, "N31E035.hgt").exists())
        val dem = DemIndex(dir!!.path)
        for ((name, at, km2) in listOf(
            Triple("Darga", GeoPoint(31.59750, 35.36639), 73.0),
            Triple("Teqoa", GeoPoint(31.58389, 35.35778), 140.0),
        )) {
            val grid = DemGrid.read(dem, Drainage.firstWindow(at, 0.25), 1200)
            val flow = FlowGrid.compute(grid)
            val start = flow.snapByArea(at, Drainage.SNAP_M, km2 * 1e6 * 0.9)
            val way = flow.follow(start, margin = minOf(grid.rows, grid.cols) / 10)
            val end = way.cells.last()
            println("$name: ${way.end} at ${way.endHeightM} m after ${"%.1f".format(way.lengthM / 1000)} km, at ${grid.lat(end / grid.cols)}, ${grid.lon(end % grid.cols)}")
            assertTrue((way.end == FlowEnd.LAKE || way.end == FlowEnd.CLOSED) && way.endHeightM < -390, "$name ends in the Dead Sea's basin")
            assertTrue(way.lengthM < 20_000, "$name: down to the shore, not along it")
        }
    }

    /** Every stream crossing −16 to −22 m west of the Dead Sea with a basin of 40 to 250 km², for a look. */
    @Test
    fun deadSeaStreams() = runBlocking {
        assumeTrue(dir != null && File(dir, "N31E035.hgt").exists())
        val dem = DemIndex(dir!!.path)
        val grid = DemGrid.read(dem, GeoBounds(31.45, 35.0, 31.85, 35.45), 3600)
        val flow = FlowGrid.compute(grid)
        val seen = HashSet<Int>()
        for (i in 0 until grid.size) {
            val h = grid.heights[i].toInt()
            val a = flow.upstreamM2(i) / 1e6
            if (h !in -22..-16 || a !in 40.0..250.0) continue
            // The stream's last cell at these heights, before it drops below them: one per stream.
            val down = flow.downstream(i)
            if (down < 0 || grid.heights[down] >= -22) continue
            val b = flow.basin(i)
            val key = b.highest.hashCode()
            if (!seen.add(key)) continue
            println(
                "at ${"%.5f".format(grid.lat(i / grid.cols))}, ${"%.5f".format(grid.lon(i % grid.cols))}: $h m, " +
                    "${"%.1f".format(b.areaM2 / 1e6)} km², top ${b.highestM} m at ${b.highest}, whole=${b.whole}",
            )
        }
    }
}
