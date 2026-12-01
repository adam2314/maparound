package app.maparound.stats

import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.three.ReliefTiles
import app.maparound.three.TileId
import app.maparound.tools.Watersheds
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.test.Test

class WatershedAreaTest {
    // A desktop window (1280 × 900 pixels) at zoom 10 over the Judean hills and the Dead Sea.
    private val view = GeoBounds(31.35, 34.8, 31.88, 35.68)

    @Test
    fun aViewAtZoomTenIsWorkedOutAtTwoPixelsACell() {
        val a = WatershedArea.forView(view, 10.0)!!
        assertEquals(10, a.zoom)
        assertEquals(728, a.perDegree) // 256 × 1024 / 360
        // The view and a quarter of it again each side.
        assertEquals(31.35 - 0.53 * 0.25, a.bounds.minLat, 1e-9)
        assertEquals(35.68 + 0.88 * 0.25, a.bounds.maxLon, 1e-9)
        val cells = DemGrid.cellsIn(a.bounds, a.perDegree)
        assertTrue("$cells cells", cells in 400_000L..WatershedArea.MAX_CELLS)
        // Streams of a step's size, for about 40 basins of about twice that in the view.
        val wanted = WatershedArea.areaM2(view) / 80
        assertTrue("${a.streamM2} for $wanted", a.streamM2 / wanted in 1 / sqrt(3.0)..sqrt(3.0))
        val digits = a.streamM2 / Math10.pow(floor(kotlin.math.log10(a.streamM2)))
        assertTrue("${a.streamM2}", abs(digits - 1) < 1e-9 || abs(digits - 3) < 1e-9)
    }

    @Test
    fun zoomedInTheTilesStopAtTwelveAndStreamsAtTwoHundredCells() {
        val a = WatershedArea.forView(GeoBounds(31.6, 35.2, 31.61, 35.215), 16.0)!!
        assertEquals(ReliefTiles.MAX_ZOOM, a.zoom)
        val cellM2 = (6_371_008.8 * PI / 180 / a.perDegree).let { it * it * cos(31.6 * PI / 180) }
        assertTrue("${a.streamM2}", a.streamM2 >= WatershedArea.MIN_STREAM_CELLS * cellM2)
        assertTrue("${a.streamM2}", a.streamM2 < 3 * WatershedArea.MIN_STREAM_CELLS * cellM2)
    }

    @Test
    fun zoomedOutTooFarThereIsNone() {
        assertNull(WatershedArea.forView(GeoBounds(0.0, 0.0, 40.0, 60.0), 4.0))
    }

    @Test
    fun aBigScreenTakesACoarserZoom() {
        val big = GeoBounds(31.08, 34.36, 32.14, 36.12) // twice the window each way
        val a = WatershedArea.forView(big, 10.0)!!
        assertEquals(9, a.zoom)
        assertTrue(DemGrid.cellsIn(a.bounds, a.perDegree) <= WatershedArea.MAX_CELLS)
    }

    @Test
    fun panningALittleNeedsNoNewWork() {
        val a = WatershedArea.forView(view, 10.0)!!
        val moved = GeoBounds(view.minLat + 0.05, view.minLon + 0.08, view.maxLat + 0.05, view.maxLon + 0.08)
        assertTrue(a.covers(moved, WatershedArea.forView(moved, 10.0)!!))
        val far = GeoBounds(view.minLat + 0.3, view.minLon, view.maxLat + 0.3, view.maxLon)
        assertTrue(!a.covers(far, WatershedArea.forView(far, 10.0)!!))
        val closer = GeoBounds(31.48, 35.02, 31.75, 35.46)
        assertTrue(!a.covers(closer, WatershedArea.forView(closer, 11.0)!!))
    }

    @Test
    fun stepsOfOneAndThree() {
        assertEquals(100e6, WatershedArea.step(61e6), 1e-3)
        assertEquals(30e6, WatershedArea.step(40e6), 1e-3)
        assertEquals(3e6, WatershedArea.step(2e6), 1e-3)
        assertEquals(1e6, WatershedArea.step(1e6), 1e-3)
        assertEquals(3e6, WatershedArea.step(1.2e6, up = true), 1e-3)
        assertEquals(10e6, WatershedArea.step(3.5e6, up = true), 1e-3)
    }

    // Web Mercator, as the tiles are.
    private fun xOf(lon: Double) = (lon + 180) / 360
    private fun yOf(lat: Double): Double {
        val r = lat * PI / 180
        return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2
    }

    @Test
    fun theGridIsInterpolatedAcrossTheTilesSeams() = runTest {
        val a = WatershedArea.forView(GeoBounds(31.5, 35.1, 31.6, 35.25), 12.0)!!
        val tiles = a.tiles
        val gx0 = tiles.minOf { it.x } * 256
        val gy0 = tiles.minOf { it.y } * 256
        // Heights rising east and south, the same formula in every tile: a plane across seams.
        fun plane(gx: Double, gy: Double) = (gx - gx0) * 0.5 + (gy - gy0) * 0.25
        val missing = tiles[tiles.size / 2]
        var last = 0 to 0
        val grid = a.grid({ t ->
            if (t == missing) {
                null
            } else {
                ShortArray(256 * 256) { i -> plane(t.x * 256.0 + i % 256, t.y * 256.0 + i / 256).toInt().toShort() }
            }
        }) { done, total -> last = done to total }
        assertEquals(tiles.size to tiles.size, last)
        val world = 256.0 * (1 shl a.zoom)
        var checked = 0
        var seams = 0
        for (r in 0 until grid.rows) for (c in 0 until grid.cols) {
            val fx = xOf(grid.lon(c)) * world - 0.5
            val fy = yOf(grid.lat(r)) * world - 0.5
            // The nearest seam, on either side.
            val tx = kotlin.math.round((fx + 0.5) / 256).toInt()
            val ty = kotlin.math.round((fy + 0.5) / 256).toInt()
            // Away from the missing tile (and a pixel round it).
            val nearMissing = floor((fx - 1) / 256).toInt() <= missing.x && floor((fx + 2) / 256).toInt() >= missing.x &&
                floor((fy - 1) / 256).toInt() <= missing.y && floor((fy + 2) / 256).toInt() >= missing.y
            if (nearMissing) continue
            assertEquals("at $r, $c", plane(fx, fy), grid[r, c].toDouble(), 1.0)
            checked++
            if (abs((fx + 0.5) - tx * 256) < 1 || abs((fy + 0.5) - ty * 256) < 1) seams++
        }
        assertTrue("$checked checked", checked > 1000)
        assertTrue("$seams beside seams", seams > 0)
        // The middle of the missing tile has no heights.
        val midLon = TileId.lonOf(missing.x, a.zoom) + (TileId.lonOf(missing.x + 1, a.zoom) - TileId.lonOf(missing.x, a.zoom)) / 2
        val midLat = (TileId.latOf(missing.y, a.zoom) + TileId.latOf(missing.y + 1, a.zoom)) / 2
        assertEquals(DemGrid.NO_DATA.toInt(), grid[grid.rowOf(midLat), grid.colOf(midLon)])
    }

    /** Terrarium's encoding of a height: 32768 m more, as red × 256 + green + blue / 256. */
    private fun terrarium(h: Double): Int {
        val v = h + 32768
        val red = floor(v / 256).toInt()
        val green = floor(v - red * 256).toInt()
        val blue = ((v - red * 256 - green) * 256).toInt()
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    @Test
    fun reliefTilesGiveTheEngineItsGround() = runTest {
        // A valley running south to the sea at 31.5° N, as Terrarium tiles decode it.
        val a = WatershedArea.forView(GeoBounds(31.5, 34.6, 31.7, 34.9), 11.0)!!
        val world = 256.0 * (1 shl a.zoom)
        val grid = a.grid({ t ->
            val px = IntArray(256 * 256) { i ->
                val lon = ((t.x * 256 + i % 256 + 0.5) / world) * 360 - 180
                val y = (t.y * 256 + i / 256 + 0.5) / world
                val lat = kotlin.math.atan(kotlin.math.sinh(PI * (1 - 2 * y))) * 180 / PI
                val h = if (lat < 31.5) -40.0 else (lat - 31.5) * 2000 + abs(lon - 34.75) * 3000
                terrarium(h)
            }
            ReliefTiles.decode(px, mapbox = false, tile = t)
        })
        // The sea's floor came out at 0 m (N31E034 is no land below sea level).
        assertEquals(0, grid[grid.rows - 1, grid.cols / 2])
        val w = Watersheds.of(grid, a.streamM2)
        assertTrue(w.parts.isNotEmpty())
        assertEquals(1, w.ends.size)
        assertTrue(w.ends.single().water && w.ends.single().heightM == 0)
    }
}

/** 10ⁿ without java.lang.Math. */
private object Math10 {
    fun pow(n: Double): Double = kotlin.math.exp(n * ln(10.0))
}
