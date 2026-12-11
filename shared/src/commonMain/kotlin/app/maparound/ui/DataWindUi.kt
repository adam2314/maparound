package app.maparound.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import app.maparound.map.MapSurface
import app.maparound.map.ScreenMercator
import app.maparound.stats.WeatherMapField
import app.maparound.stats.WindField
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

// The weather map's wind on the phones (the web draws it on the graphics card, weather.js):
// particles drifting with it over the map, leaving fading trails, after Vladimir Agafonkin's
// webgl-wind (github.com/mapbox/webgl-wind, ISC). They live in Mercator, so they go with the map
// when it moves; zoomed in or out they start again over the view.

/**
 * The wind's particles over the map ([map]'s [MapSurface.viewFrame]), [wind] the hour's, white
 * over a field ([field]'s own colour: dark over clouds), dark blue over the map alone; nothing
 * while [wind] is null or the map is tilted.
 */
@Composable
internal fun WindOverlay(map: MapSurface, wind: WindField?, field: WeatherMapField?) {
    if (wind == null) return
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val particles = remember(size) { WindParticles(WindParticles.count(size.width / density, size.height / density)) }
    var frame by remember { mutableStateOf(0L) }
    LaunchedEffect(particles, wind, density) {
        if (size == IntSize.Zero) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 1 / 60.0 else ((now - last) / 1e9).coerceIn(0.0, 0.05)
            last = now
            val f = map.viewFrame()
            val view = f?.let { ScreenMercator.of(it, size.width.toDouble(), size.height.toDouble(), density.toDouble()) }
            particles.view = view
            if (f != null && view != null) particles.step(wind, view, f.zoom, size.width.toDouble(), size.height.toDouble(), density.toDouble(), dt)
            frame = now
        }
    }
    val colour = when {
        field == null -> WIND_ON_MAP
        else -> runCatching { Color(0xFF000000 or field.particles.removePrefix("#").toLong(16)) }.getOrDefault(Color.White).copy(alpha = 0.85f)
    }
    Canvas(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (frame != 0L) particles.draw(this, colour, 1.6f * density)
    }
}

/** Dark blue over the map without a field (as weather.js). */
private val WIND_ON_MAP = Color(0.12f, 0.16f, 0.3f, 0.8f)

/** [count] particles: where each is (Mercator) and where it was lately ([TRAIL] points, the newest first). */
internal class WindParticles(val count: Int) {
    private val x = DoubleArray(count)
    private val y = DoubleArray(count)
    private val trailX = DoubleArray(count * TRAIL)
    private val trailY = DoubleArray(count * TRAIL)

    /** The zoom they were started at; NaN: not yet. */
    private var zoom = Double.NaN
    private var sinceTrail = 0.0
    private val random = Random.Default
    private val m = DoubleArray(2)
    private val w = DoubleArray(2)

    /** The view they're drawn on (the last [step]'s), or null: none. */
    var view: ScreenMercator? = null

    /** [dt] seconds on: each moves with [wind] at its place, a few start again elsewhere. */
    fun step(wind: WindField, view: ScreenMercator, zoom: Double, width: Double, height: Double, density: Double, dt: Double) {
        if (this.zoom.isNaN() || abs(zoom - this.zoom) > RESTART_ZOOM) {
            this.zoom = zoom
            for (i in 0 until count) restart(i, view, width, height)
        }
        // Mercator units for a m/s of wind, this frame: so many points a second on the screen.
        val k = SPEED * density * dt / view.scale
        for (i in 0 until count) {
            wind.at(ScreenMercator.lat(y[i]), x[i] * 360 - 180, w)
            x[i] += w[0] * k
            y[i] -= w[1] * k
            view.toScreen(x[i], y[i], m)
            val outside = m[0] < 0 || m[0] > width || m[1] < 0 || m[1] > height
            // More start again in fast wind, so the trails stay even.
            val drop = random.nextDouble() < (DROP + hypot(w[0], w[1]) / 40 * DROP_BUMP) * dt * 60
            if (outside || drop) restart(i, view, width, height)
        }
        sinceTrail += dt
        if (sinceTrail >= TRAIL_S) {
            sinceTrail = 0.0
            for (i in 0 until count) {
                val o = i * TRAIL
                trailX.copyInto(trailX, o + 1, o, o + TRAIL - 1)
                trailY.copyInto(trailY, o + 1, o, o + TRAIL - 1)
                trailX[o] = x[i]
                trailY[o] = y[i]
            }
        }
    }

    /** Particle [i] somewhere in the view, without a trail. */
    private fun restart(i: Int, view: ScreenMercator, width: Double, height: Double) {
        view.toMercator(random.nextDouble() * width, random.nextDouble() * height, m)
        x[i] = m[0]
        y[i] = m[1]
        val o = i * TRAIL
        trailX.fill(m[0], o, o + TRAIL)
        trailY.fill(m[1], o, o + TRAIL)
    }

    /**
     * The trails' pieces of each age as one path (an age's pieces in one draw: thick lines drawn
     * one by one would be thousands of draws a frame), reused frame to frame.
     */
    private val paths = Array(TRAIL) { Path() }

    /** The trails, the newest pieces strongest, in [colour], [width] pixels wide. */
    fun draw(scope: DrawScope, colour: Color, width: Float) {
        val view = view ?: return
        for (p in paths) p.reset()
        val a = DoubleArray(2)
        val b = DoubleArray(2)
        for (i in 0 until count) {
            val o = i * TRAIL
            view.toScreen(x[i], y[i], a)
            for (age in 0 until TRAIL) {
                view.toScreen(trailX[o + age], trailY[o + age], b)
                // Nothing to draw where it just started.
                if (abs(a[0] - b[0]) + abs(a[1] - b[1]) >= 0.01) {
                    val path = paths[age]
                    path.moveTo(a[0].toFloat(), a[1].toFloat())
                    path.lineTo(b[0].toFloat(), b[1].toFloat())
                }
                a[0] = b[0]
                a[1] = b[1]
            }
        }
        val stroke = Stroke(width = width, cap = StrokeCap.Round)
        for (age in 0 until TRAIL) {
            scope.drawPath(paths[age], colour, alpha = 1 - age / TRAIL.toFloat(), style = stroke)
        }
    }

    companion object {
        /** Points a trail keeps, one every [TRAIL_S] seconds. */
        const val TRAIL = 10
        const val TRAIL_S = 0.05

        /** Points a second on the screen for a m/s of wind (weather.js: 0.12 a frame). */
        const val SPEED = 7.2

        /** Each frame (at 60 a second) a few start again elsewhere, more in fast wind. */
        const val DROP = 0.004
        const val DROP_BUMP = 0.01

        /** Zoomed in or out this much (MapLibre's zoom), they start again over the view. */
        const val RESTART_ZOOM = 0.3

        /** How many for a view [width] × [height] points: about one for each 180 square points. */
        fun count(width: Float, height: Float): Int = (width * height / 180).toInt().coerceIn(400, 2500)
    }
}
