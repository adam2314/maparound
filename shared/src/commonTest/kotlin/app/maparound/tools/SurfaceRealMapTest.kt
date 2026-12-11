package app.maparound.tools

import app.maparound.routing.GeoPoint
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.openFile
import app.maparound.shared.testEnv
import app.maparound.shared.util.nowMillis
import kotlin.test.Test
import kotlin.test.assertTrue

class SurfaceRealMapTest {
    /**
     * Runs with MAP_FILE=<path to liechtenstein.map> (set in CI): a line across Vaduz meets its
     * buildings. SURFACE_LINE="lat,lon,lat,lon" reads another line (another map, to time it).
     */
    @Test
    fun buildingsAlongALineInARealMap() {
        val path = testEnv("MAP_FILE") ?: return
        val line = testEnv("SURFACE_LINE")?.split(',')?.map { it.trim().toDouble() }
        val a = line?.let { GeoPoint(it[0], it[1]) } ?: GeoPoint(47.1370, 9.5120)
        val b = line?.let { GeoPoint(it[2], it[3]) } ?: GeoPoint(47.1450, 9.5300)
        val handle = openFile(path)
        try {
            val map = MapsforgeFile(handle)
            val started = nowMillis()
            val surface = SurfaceAlong.read(listOf(map), a, b)
            println("SurfaceRealMapTest: ${surface.items.size} items in ${nowMillis() - started} ms: " +
                surface.items.groupingBy { it.kind }.eachCount())
            assertTrue(surface.covered)
            assertTrue(surface.items.any { it.kind == SurfaceAlong.Kind.BUILDING }, "no buildings")
            assertTrue(surface.items.zipWithNext().all { (x, y) -> x.fromM <= y.fromM })
            assertTrue(surface.items.all { it.fromM >= 0 && it.toM > it.fromM && it.heightM > 0 })
        } finally {
            handle.close()
        }
    }
}
