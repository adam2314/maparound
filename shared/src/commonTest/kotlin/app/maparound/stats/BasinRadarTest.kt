package app.maparound.stats

import app.maparound.routing.GeoPoint
import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.tools.Basin
import kotlin.test.Test

class BasinRadarTest {
    @Test
    fun coloursAreReadBackAsEchoes() {
        // Exact colours from RainViewer's table: rain at 20 and 45 dBZ, snow at 20.
        assertEquals(20 to false, RadarColors.echo(0xFF00A3E0.toInt()))
        assertEquals(45 to false, RadarColors.echo(0xFFFF4400.toInt()))
        assertEquals(20 to true, RadarColors.echo(0xFF7FBFFF.toInt()))
        // Between two (the pictures are smoothed): the nearest.
        assertEquals(20 to false, RadarColors.echo(0xFF01A2DF.toInt()))
        assertNull("faint: nothing", RadarColors.echo(0x1000A3E0))
        assertNull("transparent: nothing", RadarColors.echo(0))
        // Marshall–Palmer: 20 dBZ is about 0.65 mm an hour, 40 about 11.5.
        assertEquals(0.65, RadarColors.mmPerHour(20), 0.01)
        assertEquals(11.53, RadarColors.mmPerHour(40), 0.05)
    }

    /** A basin: a square [side] degrees across from 31.5° N, 35° E. */
    private fun square(side: Double): Basin {
        val ring = listOf(GeoPoint(31.5, 35.0), GeoPoint(31.5, 35.0 + side), GeoPoint(31.5 + side, 35.0 + side), GeoPoint(31.5 + side, 35.0))
        return Basin(
            outlet = GeoPoint(31.5, 35.0), outletHeightM = 0, cells = 1, areaM2 = 1e8,
            highest = GeoPoint(31.5, 35.0), highestM = 0, longestFlowM = 0.0, longestFlow = emptyList(), meanSlopeDeg = 5.0,
            nearEdges = 0, besideNoData = 0, outline = listOf(ring), streams = emptyList(),
            window = GeoBounds(31.0, 34.5, 32.0, 35.5), cellM = 30.0,
        )
    }

    @Test
    fun aBasinHalfUnderRain() {
        val b = square(0.2)
        // At zoom 7, 31.5° N 35° E is on tile x 76, y 52.
        assertEquals(listOf(76 to 52), BasinRadar.tiles(b))
        // West of 35.1° E: rain at 45 dBZ; east: nothing.
        val split = ((35.1 + 180) / 360 * 256 * 128).toInt() - 76 * 256
        val tile = IntArray(256 * 256) { i -> if (i % 256 < split) 0xFFFF4400.toInt() else 0 }
        val r = BasinRadar.read(b, 1_000L) { x, y -> if (x == 76 && y == 52) tile else null }!!
        assertEquals(0.5, r.wetShare, 0.1)
        assertEquals(45, r.maxDbz)
        assertTrue(!r.snow)
        assertTrue("about 20 × 24 pixels: ${r.pixels}", r.pixels in 300..700)
        // No tile: no reading; a dry tile: dry.
        assertNull(BasinRadar.read(b, 1_000L) { _, _ -> null })
        val dry = BasinRadar.read(b, 1_000L) { _, _ -> IntArray(256 * 256) }!!
        assertEquals(0.0, dry.wetShare, 1e-9)
        assertNull(dry.maxDbz)
    }

    @Test
    fun aBasinSmallerThanAPixelTakesTheOneAtItsOutlet() {
        val r = BasinRadar.read(square(0.002), 1_000L) { _, _ -> IntArray(256 * 256) { 0xFF00A3E0.toInt() } }!!
        assertEquals(1, r.pixels)
        assertEquals(20, r.maxDbz)
    }
}
