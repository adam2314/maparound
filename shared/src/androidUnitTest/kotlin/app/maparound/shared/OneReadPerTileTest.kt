package app.maparound.shared

import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfData
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * A tile inside one stored block, read once with the next zoom's data (as MapsforgeToMvt.fill
 * does), holds exactly what its four sub-tiles hold, each way once (as often as the map holds
 * it). Runs with MAP_FILE=<a map>.
 */
class OneReadPerTileTest {
    @Test
    fun oneReadHoldsTheSubTilesWaysOnce() {
        val path = System.getenv("MAP_FILE")
        assumeTrue(path != null && File(path).isFile)
        val m = MapsforgeFile(openTestFile(path!!))
        val h = m.header
        var tiles = 0
        var ways = 0
        var repeats = 0
        for (z in 14..16) {
            val x0 = MapsforgeFile.lonToTileX(h.minLon, z)
            val x1 = MapsforgeFile.lonToTileX(h.maxLon, z)
            val y0 = MapsforgeFile.latToTileY(h.maxLat, z)
            val y1 = MapsforgeFile.latToTileY(h.minLat, z)
            for (x in x0..x1) for (y in y0..y1) {
                val parts = (0..3).map { m.read(z + 1, 2 * x + it % 2, 2 * y + it / 2) }
                val once = m.read(z, x, y, dataZoom = z + 1)
                val partWays = parts.flatMap { wayKeys(it) }
                assertEquals("ways of $z/$x/$y", partWays.toSet(), wayKeys(once).toSet())
                // Each way as often as a sub-tile has it: once, unless the map holds two ways alike
                // (Liechtenstein's has a forest twice, same tags and outline), then each read has both.
                val most = HashMap<String, Int>()
                for (p in parts) for ((k, n) in wayKeys(p).groupingBy { it }.eachCount()) most[k] = maxOf(most[k] ?: 0, n)
                assertEquals("each way once in $z/$x/$y", most, wayKeys(once).groupingBy { it }.eachCount())
                assertEquals("points of $z/$x/$y", parts.flatMap { poiKeys(it) }.toSet(), poiKeys(once).toSet())
                assertEquals("water of $z/$x/$y", parts.all { it.isWater }, once.isWater)
                tiles++
                ways += once.ways.size
                repeats += partWays.size - partWays.toSet().size
            }
        }
        println("tiles=$tiles ways=$ways repeats the four reads made=$repeats")
    }

    private fun wayKeys(d: MfData) = d.ways.map { w -> "${w.layer} ${w.tags} ${w.rings.joinToString { it.contentToString() }}" }
    private fun poiKeys(d: MfData) = d.pois.map { p -> "${p.layer} ${p.tags} ${p.lat} ${p.lon}" }
}
