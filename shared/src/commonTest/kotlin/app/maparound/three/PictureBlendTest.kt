package app.maparound.three

import app.maparound.shared.util.toRadians
import app.maparound.testing.assertEquals
import app.maparound.testing.assertTrue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.Test

class PictureBlendTest {
    private fun viewProj(cam: GlobeCamera) = Mat4.multiply(Mat4.perspective(45.0, 0.5, 20.0, 600_000.0), cam.viewMatrix())

    /**
     * Where a leaf meets a leaf of another zoom, both show the same zoom at every spot of the
     * edge (no seam): by the distance, and where the view's budget of tiles left a coarser one
     * nearer than that, by the finer one holding back to it at the edge.
     */
    @Test
    fun bothSidesOfAnEdgeBetweenZoomsShowTheSame() {
        val cameras = listOf(
            GlobeCamera(32.80, 35.00, 200.0, 1_500.0, yaw = 20.0, pitch = 30.0),
            GlobeCamera(46.5, 8.0, 2_000.0, 6_000.0, yaw = 0.0, pitch = 35.0),
            GlobeCamera(31.5, 35.2, 300.0, 20_000.0, yaw = 120.0, pitch = 55.0),
            GlobeCamera(60.0, 10.0, 0.0, 3_000.0, yaw = 250.0, pitch = 20.0),
        )
        for (cam in cameras) {
            check(cam, GlobeTileSelector.select(cam.eye, viewProj(cam), maxZoom = 17))
            // Moved a little: tiles split before stay split a little further out (hysteresis).
            val moved = GlobeCamera(cam.lat + 0.004, cam.lon + 0.003, cam.groundH, cam.distance * 1.1, cam.yaw + 5, cam.pitch)
            val before = GlobeTileSelector.select(cam.eye, viewProj(cam), maxZoom = 17)
            check(moved, GlobeTileSelector.select(moved.eye, viewProj(moved), maxZoom = 17, previous = before))
        }
    }

    private fun check(cam: GlobeCamera, sel: TileSelection) {
        val leaves = sel.leaves
        var edges = 0
        var byEdge = 0
        val bad = ArrayList<String>()
        for (t in leaves) {
            val eps = (t.north - t.south) * 1e-4
            for (i in 0 until 9) {
                val f = (i + 0.5) / 9
                val lat = t.south + (t.north - t.south) * f
                val lon = t.west + (t.east - t.west) * f
                // A spot on each edge, and one just past it.
                for (s in listOf(
                    doubleArrayOf(t.north, lon, t.north + eps, lon),
                    doubleArrayOf(t.south, lon, t.south - eps, lon),
                    doubleArrayOf(lat, t.west, lat, t.west - eps),
                    doubleArrayOf(lat, t.east, lat, t.east + eps),
                )) {
                    val n = leaves.firstOrNull { it != t && s[2] in it.south..it.north && s[3] in it.west..it.east } ?: continue
                    if (n.z == t.z) continue
                    edges++
                    val zoom = PictureBlend.zoomAt((Wgs84.ecef(s[0], s[1], 0.0) - cam.eye).length, cos(toRadians(s[0])))
                    // The finer one holds back to the coarser one's zoom at the edge.
                    val a = PictureBlend.shown(zoom, t.z, if (n.z < t.z) n.z.toDouble() else Double.MAX_VALUE)
                    val b = PictureBlend.shown(zoom, n.z, if (t.z < n.z) t.z.toDouble() else Double.MAX_VALUE)
                    if (abs(a - b) > 1e-9) bad += "$t/$n at ${s[0]},${s[1]}: zoom $zoom, $a vs $b"
                    // Where the distance alone wouldn't do (a coarser tile left unsplit by the budget).
                    if (abs(PictureBlend.shown(zoom, t.z) - PictureBlend.shown(zoom, n.z)) > 1e-9) byEdge++
                }
            }
        }
        println("PictureBlend: ${leaves.size} leaves, $edges spots on edges between zooms, $byEdge held back by the edge")
        assertTrue("edges between zooms: $edges", edges > 20)
        assertTrue(bad.take(5).joinToString("\n") + " (${bad.size} of $edges)", bad.isEmpty())
    }

    @Test
    fun aTileKnowsTheCoarserTilesAcrossItsEdges() {
        val t = TileId(12, 2441, 1650) // the east half of its parent
        val east = TileId(12, 2442, 1650).parent!! // a zoom-11 tile across the east edge
        val north = TileId(12, 2441, 1649) // the same zoom across the north edge
        val south = TileId(13, 4882, 3302) // finer ones across the south edge
        val drawn = setOf(t, east, north, south)
        assertEquals(listOf(12, 11, 12, 12), PictureBlend.edgeZooms(t, drawn).toList())
        // Near the coarser one, held back to its zoom, rising a zoom each EDGE_RAMP in.
        assertEquals(11.0, PictureBlend.shown(13.0, 12, 11.0, 0.0), 1e-9)
        assertEquals(11.5, PictureBlend.shown(13.0, 12, 11.0, PictureBlend.EDGE_RAMP / 2), 1e-9)
        assertEquals(12.0, PictureBlend.shown(13.0, 12, 11.0, 0.6), 1e-9)
        // A coarser one three zooms down: shown as far down as that, not just the grandparent's.
        assertEquals(9.0, PictureBlend.lowest(12, 9.0), 1e-9)
        assertEquals(10.0, PictureBlend.lowest(12), 1e-9)
    }

    @Test
    fun eachZoomHoldsThenBlendsIntoTheCoarser() {
        val cosLat = cos(toRadians(32.8))
        for (z in 8..17) {
            // Where the coarser zoom's tiles may begin: no finer than that zoom.
            val start = GlobeTileSelector.DETAIL * TileId.sizeM(z - 1, 32.8)
            assertTrue("zoom $z", PictureBlend.zoomAt(start, cosLat) <= z - 1.0)
            // Nearer than the ramp: all of this zoom.
            assertEquals(z.toDouble(), PictureBlend.zoomAt(start * 0.7, cosLat), 1e-9)
            // In between: a blend.
            val mid = PictureBlend.zoomAt(start * 0.9, cosLat)
            assertTrue("zoom $z: $mid", mid > z - 1.0 && mid < z.toDouble())
        }
        // Farther is never finer.
        var last = Double.MAX_VALUE
        var d = 50.0
        while (d < 5e6) {
            val zoom = PictureBlend.zoomAt(d, cosLat)
            assertTrue("$d m: $zoom after $last", zoom <= last + 1e-12)
            last = zoom
            d *= 1.03
        }
    }
}
