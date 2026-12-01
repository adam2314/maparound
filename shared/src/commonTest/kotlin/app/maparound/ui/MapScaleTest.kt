package app.maparound.ui

import app.maparound.map.ZoomTarget
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The scale line's paper scales: 1:n on the screen, and the zoom that gets there. */
class MapScaleTest {
    /** A map whose dp covers [base] metres at zoom 0, half that at each zoom step. */
    private class FakeMap(private var z: Double, val base: Double = 100_000.0) : ZoomTarget {
        override val zoomRange = 2.0..21.0
        override fun zoomLevel() = z
        override fun setZoom(zoom: Double) { z = zoom }
        override fun metresPerDp() = base / 2.0.pow(z)
    }

    @Test fun ratioOnTheScreen() {
        // 160 dp an inch: a dp is 0.15875 mm, so 7.9375 m a dp is 1:50,000.
        assertEquals(50_000.0, scaleRatio(7.9375, 160.0)!!, 1e-6)
        assertNull(scaleRatio(Double.NaN, 160.0))
        assertNull(scaleRatio(0.0, 160.0))
    }

    @Test fun zoomForEachPaperScale() {
        for (ratio in MAP_SCALES) {
            val map = FakeMap(9.3)
            map.setZoom(zoomForScale(map, ratio, 155.0)!!)
            assertEquals(ratio.toDouble(), scaleRatio(map.metresPerDp(), 155.0)!!, ratio * 1e-9)
        }
    }

    @Test fun keptInTheZoomRange() {
        val map = FakeMap(10.0, base = 1.0)
        assertEquals(2.0, zoomForScale(map, 250_000, 160.0))
    }

    @Test fun labels() {
        assertEquals("1:250,000", ratioLabel(250_000.0, '.'))
        assertEquals("1:25,000", ratioLabel(25_000.0, '.'))
        assertEquals("1:1,200,000", ratioLabel(1_200_000.0, '.'))
        assertEquals("1:950", ratioLabel(950.0, '.'))
        assertEquals("1:50 000", ratioLabel(50_000.0, ','))
    }

    @Test fun roughlyTwoDigits() {
        assertEquals(63_000.0, roughly(63_412.0))
        assertEquals(1_200_000.0, roughly(1_234_567.0))
        assertEquals(48.0, roughly(47.6))
    }
}
