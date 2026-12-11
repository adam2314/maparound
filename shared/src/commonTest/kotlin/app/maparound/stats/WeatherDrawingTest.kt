package app.maparound.stats

import app.maparound.map.maplibre.Png
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phones' weather maps: the pictures read and sampled, the colour scales (weather.js's), the field's tiles, the wind. */
class WeatherDrawingTest {
    private val manifest = """
        {"v": 1, "run": "2026-11-18T06:00Z",
         "grid": {"width": 4, "height": 3, "west": -180, "north": 90, "step": 90},
         "ranges": {"u": [-40.0, 40.0], "v": [-40.0, 40.0], "t": [-50.0, 50.0],
                    "cloud": [0.0, 100.0], "precip": [0.0, 20.0], "pressure": [950.0, 1050.0]},
         "steps": [{"hour": 3, "time": "2026-11-18T09:00Z", "wt": "wt_f003.png", "cp": "cp_f003.png"}]}
    """.trimIndent()

    private val run = assertNotNull(WeatherMap.parse(manifest))

    /** A 4 × 3 picture (90° apart, from 180°W and 90°N): [value] of each point and channel. */
    private fun picture(value: (col: Int, row: Int, channel: Int) -> Int): WeatherPicture {
        val px = ByteArray(4 * 3 * 3) { i -> value(i / 3 % 4, i / 12, i % 3).toByte() }
        return assertNotNull(WeatherPicture.read(Png.rgb(4, 3, px)))
    }

    @Test
    fun readsTheGrid() {
        assertEquals(WeatherGrid(4, 3, -180.0, 90.0, 90.0), WeatherDrawing.grid(run))
    }

    @Test
    fun samplesBetweenThePointsAndRoundTheWorld() {
        val grid = assertNotNull(WeatherDrawing.grid(run))
        val p = picture { col, row, ch -> if (ch == 0) col * 60 + row * 10 else 0 }
        assertEquals(0.0, p.sample(0, 90.0, -180.0, grid), 1e-9)
        assertEquals(70.0, p.sample(0, 0.0, -90.0, grid), 1e-9)
        // Halfway between two points east to west, and north to south.
        assertEquals(30.0, p.sample(0, 90.0, -135.0, grid), 1e-9)
        assertEquals(65.0, p.sample(0, 45.0, -90.0, grid), 1e-9)
        // Between the last column (90°E: 180) and the first (180°W: 0), across the date line.
        assertEquals(90.0, p.sample(0, 90.0, 135.0, grid), 1e-9)
        assertEquals(p.sample(0, 90.0, 135.0, grid), p.sample(0, 90.0, -225.0, grid), 1e-9)
        // Beyond the poles: the last row.
        assertEquals(p.sample(0, -90.0, 0.0, grid), p.sample(0, -95.0, 0.0, grid), 1e-9)
    }

    @Test
    fun theScalesAreTheWebsColours() {
        val t = WeatherDrawing.ramp(WeatherMapField.TEMPERATURE, -50.0 to 50.0)
        fun rgba(r: ByteArray, i: Int) = (0 until 4).map { r[i * 4 + it].toInt() and 0xFF }
        // -50 °C and 50 °C: the ends.
        assertEquals(listOf(0x3b, 0x0f, 0x70, 158), rgba(t, 0))
        assertEquals(listOf(0x5f, 0x0f, 0x2a, 168), rgba(t, 255))
        // 0.2 °C: just past 0 °C's light blue, towards 5 °C's green.
        assertEquals(listOf(142, 213, 236, 140), rgba(t, 128))
        // Rain by its square root: nothing at 0, red at 20 mm/h.
        val rain = WeatherDrawing.ramp(WeatherMapField.PRECIP, 0.0 to 20.0)
        assertEquals(0, rgba(rain, 0)[3])
        assertEquals(listOf(0xff, 0x3f, 0x3f, 230), rgba(rain, 255))
        assertTrue(rgba(rain, 40)[3] > 100, "1 mm/h or so shows")
    }

    @Test
    fun theFieldsTilesAreItsColours() {
        val p = picture { _, _, ch -> if (ch == 2) 128 else 0 }
        val field = assertNotNull(WeatherDrawing.field(run, "https://x/wt_f003.png", WeatherMapField.TEMPERATURE, p))
        val ramp = WeatherDrawing.ramp(WeatherMapField.TEMPERATURE, -50.0 to 50.0)
        val px = field.pixels(0, 0, 0)
        assertEquals(WeatherField.SIZE * WeatherField.SIZE * 4, px.size)
        for (i in listOf(0, 1000, px.size / 4 - 1)) assertContentEquals(ramp.copyOfRange(128 * 4, 129 * 4), px.copyOfRange(i * 4, i * 4 + 4))
        assertNotNull(Png.read(field.tile(3, 2, 5)))
        // Clear where there are no clouds.
        val clear = assertNotNull(WeatherDrawing.field(run, "https://x/cp_f003.png", WeatherMapField.CLOUDS, picture { _, _, _ -> 0 }))
        assertTrue(clear.pixels(2, 1, 1).withIndex().all { (i, b) -> i % 4 != 3 || b.toInt() == 0 })
    }

    @Test
    fun aNewRunHourOrFieldIsANewKey() {
        val p = picture { _, _, _ -> 0 }
        val a = assertNotNull(WeatherDrawing.field(run, "https://x/wt_f003.png", WeatherMapField.TEMPERATURE, p)).key
        assertEquals(a, WeatherDrawing.field(run, "https://x/wt_f003.png", WeatherMapField.TEMPERATURE, p)?.key)
        assertNotEquals(a, WeatherDrawing.field(run, "https://x/wt_f006.png", WeatherMapField.TEMPERATURE, p)?.key)
        assertNotEquals(a, WeatherDrawing.field(run, "https://x/cp_f003.png", WeatherMapField.CLOUDS, p)?.key)
        assertNotEquals(a, WeatherDrawing.field(run.copy(runMillis = run.runMillis + 6 * 3_600_000L), "https://x/wt_f003.png", WeatherMapField.TEMPERATURE, p)?.key)
        // Only letters, digits and dashes: a part of the tiles' address.
        assertTrue(Regex("[a-z0-9-]+").matches(a), a)
    }

    @Test
    fun aPictureNotOfTheGridIsLeftOut() {
        val other = assertNotNull(WeatherPicture.read(Png.rgb(5, 3, ByteArray(5 * 3 * 3))))
        assertNull(WeatherDrawing.field(run, "https://x/wt_f003.png", WeatherMapField.TEMPERATURE, other))
        assertNull(WeatherDrawing.wind(run, other))
    }

    @Test
    fun theWindInMetresASecond() {
        val wind = assertNotNull(WeatherDrawing.wind(run, picture { _, _, ch -> if (ch == 0) 255 else 0 }))
        val out = DoubleArray(2)
        wind.at(31.5, 35.0, out)
        assertEquals(40.0, out[0], 1e-9)
        assertEquals(-40.0, out[1], 1e-9)
    }
}
