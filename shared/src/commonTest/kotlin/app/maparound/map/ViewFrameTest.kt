package app.maparound.map

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The view's pixels and Mercator, both ways: north up, turned, and tilted (none). */
class ViewFrameTest {
    private val width = 1000.0
    private val height = 2000.0
    private val density = 2.0
    private val zoom = 7.0
    private val scale = 512 * 2.0.pow(zoom) * density
    private val cx = ScreenMercator.x(35.0)
    private val cy = ScreenMercator.y(31.5)

    /** What a flat map shows round the middle, [boxW] × [boxH] pixels (its turned view's box). */
    private fun frame(boxW: Double, boxH: Double, bearing: Double) = ViewFrame(
        south = ScreenMercator.lat(cy + boxH / 2 / scale), west = (cx - boxW / 2 / scale) * 360 - 180,
        north = ScreenMercator.lat(cy - boxH / 2 / scale), east = (cx + boxW / 2 / scale) * 360 - 180,
        zoom = zoom, bearing = bearing,
    )

    @Test
    fun northUp() {
        val v = assertNotNull(ScreenMercator.of(frame(width, height, 0.0), width, height, density))
        assertEquals(scale, v.scale, scale * 1e-6)
        val m = DoubleArray(2)
        v.toMercator(width / 2, height / 2, m)
        assertEquals(cx, m[0], 1e-12)
        assertEquals(cy, m[1], 1e-12)
        v.toMercator(0.0, 0.0, m)
        assertEquals(cx - width / 2 / scale, m[0], 1e-12)
        assertEquals(cy - height / 2 / scale, m[1], 1e-12)
        val s = DoubleArray(2)
        v.toScreen(m[0], m[1], s)
        assertEquals(0.0, s[0], 1e-6)
        assertEquals(0.0, s[1], 1e-6)
        // A move east goes right, north goes up.
        v.turn(1.0, 0.0, s)
        assertEquals(1.0, s[0], 1e-12)
        assertEquals(0.0, s[1], 1e-12)
        v.turn(0.0, 1.0, s)
        assertEquals(-1.0, s[1], 1e-12)
    }

    @Test
    fun turned() {
        // East up: the view's box is as wide as the view is high.
        val v = assertNotNull(ScreenMercator.of(frame(height, width, 90.0), width, height, density))
        val s = DoubleArray(2)
        // 100 pixels east of the middle: 100 pixels up.
        v.toScreen(cx + 100 / scale, cy, s)
        assertEquals(width / 2, s[0], 1e-6)
        assertEquals(height / 2 - 100, s[1], 1e-6)
        v.turn(1.0, 0.0, s)
        assertEquals(0.0, s[0], 1e-12)
        assertEquals(-1.0, s[1], 1e-12)
        // North: left.
        v.turn(0.0, 1.0, s)
        assertEquals(-1.0, s[0], 1e-12)
        val m = DoubleArray(2)
        v.toMercator(123.0, 456.0, m)
        v.toScreen(m[0], m[1], s)
        assertEquals(123.0, s[0], 1e-6)
        assertEquals(456.0, s[1], 1e-6)
    }

    @Test
    fun tiltedIsNone() {
        // Tilted, far more shows to the north than a flat map would.
        assertNull(ScreenMercator.of(frame(width, height * 1.6, 0.0), width, height, density))
        assertNull(ScreenMercator.of(frame(width, height, 0.0), 0.0, height, density))
    }
}
