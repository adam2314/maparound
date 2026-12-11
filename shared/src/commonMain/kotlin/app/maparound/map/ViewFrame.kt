package app.maparound.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

// Plain Kotlin: where the map looks, for drawing over it in the screen's pixels (the wind's
// particles): from what's in view, the zoom and the turn. Unit-tested.

/**
 * Where the map looks: what's in view ([south] … [east]; all of it when turned), MapLibre's [zoom]
 * (512-point tiles) and [bearing] (degrees: what's up).
 */
data class ViewFrame(val south: Double, val west: Double, val north: Double, val east: Double, val zoom: Double, val bearing: Double)

/**
 * A view's pixels and Web Mercator (0-1 across the world, x east, y south), both ways. [scale]:
 * pixels to a Mercator unit.
 */
class ScreenMercator private constructor(
    private val width: Double,
    private val height: Double,
    private val cx: Double,
    private val cy: Double,
    val scale: Double,
    private val cos: Double,
    private val sin: Double,
) {
    /** The pixel ([x], [y]) in Mercator, into [out] (x, y). */
    fun toMercator(x: Double, y: Double, out: DoubleArray) {
        val dx = x - width / 2
        val dy = y - height / 2
        out[0] = cx + (dx * cos - dy * sin) / scale
        out[1] = cy + (dx * sin + dy * cos) / scale
    }

    /** Mercator ([mx], [my]) on the screen, into [out] (x, y in pixels). */
    fun toScreen(mx: Double, my: Double, out: DoubleArray) {
        val e = (mx - cx) * scale
        val s = (my - cy) * scale
        out[0] = width / 2 + e * cos + s * sin
        out[1] = height / 2 - e * sin + s * cos
    }

    /** How a move east [e] and north [n] shows on the screen (x right, y down), into [out]. */
    fun turn(e: Double, n: Double, out: DoubleArray) {
        out[0] = e * cos - n * sin
        out[1] = -(e * sin + n * cos)
    }

    companion object {
        /** Mercator's y of [lat]. */
        fun y(lat: Double): Double = (1 - ln(tan(PI / 4 + lat.coerceIn(-85.05, 85.05) * PI / 360)) / PI) / 2

        /** Mercator's x of [lon]. */
        fun x(lon: Double): Double = (lon + 180) / 360

        /** [lat] of Mercator's [y]. */
        fun lat(y: Double): Double = kotlin.math.atan(kotlin.math.sinh(PI * (1 - 2 * y))) * 180 / PI

        /**
         * [frame] on a view [width] × [height] pixels, [density] pixels a point; null when it
         * doesn't fit a flat map at its zoom (tilted, or the whole world and more in view).
         */
        fun of(frame: ViewFrame, width: Double, height: Double, density: Double): ScreenMercator? {
            if (width <= 0 || height <= 0) return null
            val west = x(frame.west)
            val east = x(if (frame.east < frame.west) frame.east + 360 else frame.east)
            val north = y(frame.north)
            val south = y(frame.south)
            val spanX = east - west
            val spanY = south - north
            if (spanX <= 0 || spanY <= 0) return null
            val expected = 512 * 2.0.pow(frame.zoom) * density
            val b = ((frame.bearing % 360) + 360) % 360
            val turned = b > 0.5 && b < 359.5
            val r = b * PI / 180
            val c = if (turned) cos(r) else 1.0
            val s = if (turned) sin(r) else 0.0
            // What's in view, as the map says, against a flat map's at this zoom (and turn).
            val boxX = (width * abs(c) + height * abs(s)) / expected
            val boxY = (width * abs(s) + height * abs(c)) / expected
            if (abs(spanX / boxX - 1) > FIT || abs(spanY / boxY - 1) > FIT) return null
            // Unturned, the view's edges give the scale (whatever the camera's padding); turned, the zoom does.
            val scale = if (turned) expected else (width / spanX + height / spanY) / 2
            return ScreenMercator(width, height, (west + east) / 2, (north + south) / 2, scale, c, s)
        }

        private const val FIT = 0.15
    }
}
