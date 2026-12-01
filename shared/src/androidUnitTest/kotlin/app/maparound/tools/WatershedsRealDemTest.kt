package app.maparound.tools

import app.maparound.terrain.DemGrid
import app.maparound.terrain.DemIndex
import app.maparound.terrain.GeoBounds
import app.maparound.terrain.HgtProcessor
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Watersheds on real terrain (Terrain Tiles' 1″ .hgt, read at 3″), from the Mediterranean to the
 * Dead Sea. Runs only with DRAINAGE_DEM=<folder with N31E034.hgt and N31E035.hgt>.
 */
class WatershedsRealDemTest {
    private val dir = System.getenv("DRAINAGE_DEM")?.let(::File)

    @Test
    fun fromTheSeaToTheDeadSea() = runBlocking {
        assumeTrue(dir != null && File(dir, "N31E034.hgt").exists() && File(dir, "N31E035.hgt").exists())
        // About a view and its margins at zoom 9: 1.3 million cells.
        val grid = DemGrid.read(DemIndex(dir!!.path), GeoBounds(31.2, 34.45, 31.9, 35.75), 1200)
        // The sea's floor at 0 m, as the app's tiles have it; the Dead Sea's land keeps its heights.
        for (r in 0 until grid.rows) for (c in 0 until grid.cols) {
            val i = r * grid.cols + c
            val v = grid.heights[i]
            if (v < 0 && v != DemGrid.NO_DATA && !HgtProcessor.keepsNegativeHeights(floor(grid.lat(r)).toInt(), floor(grid.lon(c)).toInt())) {
                grid.heights[i] = 0
            }
        }
        for (km2 in listOf(30.0, 10.0)) {
            val t0 = System.nanoTime()
            val w = Watersheds.of(grid, km2 * 1e6)
            val ms = (System.nanoTime() - t0) / 1_000_000
            val main = w.divides.filter { it.weight == Watersheds.MAIN }
            val mainKm = main.sumOf { d -> d.line.zipWithNext { a, b -> hypot((b.lat - a.lat) * 111.2, (b.lon - a.lon) * 95.0) }.sum() }
            println(
                "streams from $km2 km²: ${grid.size} cells, ${w.parts.size} parts (${w.parts.count { it.cut }} cut), " +
                    "${w.divides.size} divides by weight ${(1..4).map { k -> w.divides.count { it.weight == k } }}, " +
                    "main divide ${"%.0f".format(mainKm)} km, in $ms ms",
            )
            for ((e, end) in w.ends.withIndex()) {
                val ps = w.parts.filter { it.end == e }
                println(
                    "  end $e: ${if (end.water) "water" else "closed"} at ${end.heightM} m, %.4f, %.4f, %.1f km²; %d parts, %.0f km²"
                        .format(end.at.lat, end.at.lon, end.areaM2 / 1e6, ps.size, ps.sumOf { it.areaM2 } / 1e6),
                )
            }
            val pairs = main.groupBy { listOf(w.parts[it.a].end, w.parts[it.b].end).sorted() }
            for ((pair, ds) in pairs) println("  main divides between ends $pair: ${ds.size}")
            // The main divide, by latitude band: where it runs east–west.
            for (band in 0 until 7) {
                val lat = 31.2 + band * 0.1
                val lons = main.flatMap { d -> d.line.filter { it.lat >= lat && it.lat < lat + 0.1 }.map { it.lon } }
                if (lons.isNotEmpty()) println("  %.1f–%.1f° N: main divide at %.3f–%.3f° E".format(lat, lat + 0.1, lons.min(), lons.max()))
            }
            assertTrue(main.isNotEmpty())
            // Through the Hebron hills and Gush Etzion, the watershed between the two seas runs
            // along the ridge, about 35.05–35.2° E.
            val ridge = main.flatMap { d -> d.line.filter { it.lat in 31.5..31.7 } }
            assertTrue(ridge.isNotEmpty())
            for (p in ridge) assertTrue(p.lon in 35.0..35.25, "main divide at ${p.lat}, ${p.lon}")
        }
    }
}
