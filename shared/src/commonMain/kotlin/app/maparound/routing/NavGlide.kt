package app.maparound.routing

import app.maparound.sensors.GeoFix
import app.maparound.shared.util.toRadians
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

// Plain Kotlin: where navigation draws us between fixes. Unit-tested.

/**
 * Navigation drawn every frame instead of once a fix: our marker and the map glide between fixes
 * instead of jumping a second's travel at a time (28 m at 100 km/h).
 *
 * From each fix it carries on at the fix's speed, so the marker shows where we are now rather
 * than where the fix was: along the route while we're on it (round its bends, and held on its
 * line rather than wandering sideways with the GPS), else straight on the way we go. When a fix
 * shows the glide had got ahead or fallen behind, the difference is made up over a moment
 * ([CATCH_UP_MS]), not jumped. The camera turns, zooms and tilts toward [NavView]'s view the same
 * way, and comes to us smoothly from wherever the map was (the route's overview, a look around).
 *
 * Times are ms on [GeoFix.elapsedMs]'s clock.
 */
class NavGlide {
    /**
     * One frame: our marker at ([lat], [lon]) facing [heading] (degrees from north; null: not
     * known); the camera on ([camLat], [camLon]), that point [anchor] of the view's height from
     * its top, [bearing] up, tilted [pitch] degrees, at [zoom] (MapPos's).
     */
    data class Frame(
        val lat: Double,
        val lon: Double,
        val heading: Double?,
        val camLat: Double,
        val camLon: Double,
        val zoom: Double,
        val bearing: Double,
        val pitch: Double,
        val anchor: Double,
    )

    // The latest fix's motion: from [start] at [startMs] at [speed] m/s, along [line] from [along]
    // metres, or straight on along [course].
    private var start: GeoPoint? = null
    private var startMs = 0L
    private var speed = 0.0
    private var course: Double? = null
    private var line: List<GeoPoint>? = null
    private var along = 0.0

    /** [cum] is for this line (kept while off the route, for coming back to it). */
    private var cumOf: List<GeoPoint>? = null
    private var cum = DoubleArray(0)

    // Where the glide was, from where the latest fix's motion puts us, when that fix came
    // (metres east and north): made up over CATCH_UP_MS.
    private var offE = 0.0
    private var offN = 0.0
    private var offMs = 0L

    /** The way the marker faces, and the last way known (kept while there's none). */
    private var heading: Double? = null
    private var lastWay: Double? = null

    // The camera: its offset from us (metres east and north) made up over CAMERA_MS from
    // [camMs], and its zoom, bearing, tilt and anchor as last drawn.
    private var camE = 0.0
    private var camN = 0.0
    private var camMs = 0L
    private var seed: Seed? = null
    private var zoom = Double.NaN
    private var bearing = 0.0
    private var pitch = 0.0
    private var anchor = 0.5
    private var lastFrameMs = NO_FRAME

    private class Seed(val lat: Double, val lon: Double, val zoom: Double, val bearing: Double)

    /** A new navigation: no fix yet, the map flat as it is outside navigation. */
    fun reset() {
        start = null
        line = null
        offE = 0.0
        offN = 0.0
        heading = null
        lastWay = null
        camE = 0.0
        camN = 0.0
        seed = null
        zoom = Double.NaN
        bearing = 0.0
        pitch = 0.0
        anchor = 0.5
        lastFrameMs = NO_FRAME
    }

    /**
     * The map's camera is on ([lat], [lon]) at [zoom], [bearing] up (when navigation starts, or the
     * view comes back to us after a look around): the next frames go from there to us.
     */
    fun cameraAt(lat: Double, lon: Double, zoom: Double, bearing: Double) {
        seed = Seed(lat, lon, zoom, bearing)
    }

    /**
     * [fix] came at [nowMs], in navigation's [state]: held on the route while we're on it (joined,
     * not off it, within [HOLD_M] of it).
     */
    fun onFix(fix: GeoFix, nowMs: Long, state: NavigationSession.State) {
        onFix(fix, nowMs, if (heldOnRoute(state)) state.route?.points else null, state.progress?.alongM ?: 0.0)
    }

    /** [fix] came at [nowMs]; on the route [line] [alongM] metres along it (null: off it). */
    fun onFix(fix: GeoFix, nowMs: Long, line: List<GeoPoint>?, alongM: Double) {
        val line = line?.takeIf { it.size >= 2 }
        val was = position(nowMs)
        val moving = (fix.speedMps ?: 0f) * 3.6 >= NavView.MOVING_KMH
        speed = if (moving) fix.speedMps!!.toDouble() else 0.0
        course = fix.bearingDeg?.toDouble()?.takeIf { moving }
        // Taken a moment ago (the GPS and the phone take a while to hand it over): from then on.
        startMs = nowMs - (nowMs - fix.elapsedMs).coerceIn(0L, MAX_AGE_MS)
        var onLine = line != null
        if (line != null) {
            useLine(line)
            // Only the way the route goes: turned back, straight on until navigation knows better.
            val way = wayAt(alongM)
            val c = course
            if (c != null && way != null && abs(Guidance.angle(way, c)) > 90.0) onLine = false
        }
        if (onLine) {
            this.line = line
            along = alongM.coerceIn(0.0, cum.last())
            start = pointAt(along)
        } else {
            this.line = null
            start = GeoPoint(fix.lat, fix.lon)
        }
        offMs = nowMs
        val now = motion(nowMs)!!
        val (e, n) = if (was == null) ZERO else metres(now, was)
        // Far off (back from a tunnel, a GPS jump): there at once.
        if (hypot(e, n) > JUMP_M) {
            offE = 0.0
            offN = 0.0
        } else {
            offE = e
            offN = n
        }
    }

    /**
     * The frame at [nowMs], the camera going toward navigation's view: [tilted], tilted with
     * [bearing] up and us low in it; else flat, north up, us in the middle; at [zoom] (NaN: as it
     * is). Null before the first fix.
     */
    fun frame(nowMs: Long, bearing: Double, zoom: Double, tilted: Boolean): Frame? {
        val s = start ?: return null
        val d = travelled(nowMs)
        val at = position(nowMs) ?: s
        val dt = if (lastFrameMs == NO_FRAME) 0L else (nowMs - lastFrameMs).coerceIn(0L, MAX_STEP_MS)
        lastFrameMs = nowMs

        // The marker faces the route's way just ahead, else the way we go, else as it did.
        val way = if (line != null) wayAt(along + d) else course
        if (way != null) lastWay = way
        val target = way ?: lastWay
        val h = heading
        heading = when {
            target == null -> null
            h == null -> target
            else -> turn(h, target, ease(dt, TURN_MS))
        }

        seed?.let { c ->
            val (e, n) = metres(at, GeoPoint(c.lat, c.lon))
            if (hypot(e, n) <= CAMERA_FAR_M) {
                camE = e
                camN = n
            } else {
                camE = 0.0
                camN = 0.0
            }
            camMs = nowMs
            this.zoom = c.zoom
            this.bearing = c.bearing
            seed = null
        }
        if (this.zoom.isNaN()) this.zoom = zoom
        if (this.zoom.isNaN()) return null
        if (!zoom.isNaN()) this.zoom = approach(this.zoom, zoom, ease(dt, ZOOM_MS), 0.002)
        this.bearing = turn(this.bearing, if (tilted) bearing else 0.0, ease(dt, BEARING_MS))
        pitch = approach(pitch, if (tilted) NavView.PITCH else 0.0, ease(dt, TILT_MS), 0.02)
        anchor = approach(anchor, if (tilted) NavView.ANCHOR else 0.5, ease(dt, TILT_MS), 0.0002)
        val k = fade(nowMs - camMs, CAMERA_MS)
        val cam = if (k == 0.0) at else shift(at, camE * k, camN * k)
        return Frame(at.lat, at.lon, heading, cam.lat, cam.lon, this.zoom, this.bearing, pitch, anchor)
    }

    /** Where we are at [t]: the latest fix's motion, plus what's left of the catching up. */
    private fun position(t: Long): GeoPoint? {
        val m = motion(t) ?: return null
        val k = fade(t - offMs, CATCH_UP_MS)
        return if (k == 0.0) m else shift(m, offE * k, offN * k)
    }

    /** Metres gone since the latest fix by [t], at its speed (for [MAX_AHEAD_MS] at most). */
    private fun travelled(t: Long): Double = speed * (t - startMs).coerceIn(0L, MAX_AHEAD_MS) / 1000.0

    private fun motion(t: Long): GeoPoint? {
        val s = start ?: return null
        val d = travelled(t)
        if (d == 0.0) return s
        if (line != null) return pointAt(along + d)
        val c = course ?: return s
        val r = toRadians(c)
        return shift(s, d * sin(r), d * cos(r))
    }

    private fun useLine(points: List<GeoPoint>) {
        if (points === cumOf) return
        cumOf = points
        cum = Guidance.cumulative(points)
    }

    /** The point [m] metres along the line [cum] is for (its ends beyond them). */
    private fun pointAt(m: Double): GeoPoint {
        val pts = cumOf!!
        if (m <= 0.0) return pts.first()
        if (m >= cum.last()) return pts.last()
        // The last point at or before m.
        var lo = 0
        var hi = cum.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (cum[mid] <= m) lo = mid else hi = mid
        }
        val a = pts[lo]
        val b = pts[hi]
        val len = cum[hi] - cum[lo]
        val t = if (len > 0) (m - cum[lo]) / len else 0.0
        return GeoPoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    /** The line's way from [m] metres along it, over the next [LOOK_M] (its last ones near its end); null on a line under a metre. */
    private fun wayAt(m: Double): Double? {
        val from = (cum.last() - LOOK_M).coerceAtLeast(0.0).coerceAtMost(m)
        val a = pointAt(from)
        val b = pointAt(from + LOOK_M)
        return if (Geo.distance(a, b) > 1.0) Guidance.bearing(a, b) else null
    }

    companion object {
        /** Held on the route's line while the fixes are this close to it, metres. */
        const val HOLD_M = 30.0

        /** Whether our marker is held on the route in [state]: we're on it (joined, not off it, within [HOLD_M] of it). */
        fun heldOnRoute(state: NavigationSession.State): Boolean {
            val p = state.progress ?: return false
            val points = state.route?.points ?: return false
            return points.size >= 2 && p.joined && !p.offRoute && !p.arrived && p.offsetM <= HOLD_M
        }

        /** A fix older than this counts from this long ago. */
        const val MAX_AGE_MS = 1_500L

        /** Carried on from a fix for this long at most (no fixes: the marker stops). */
        const val MAX_AHEAD_MS = 2_500L

        /** A fix this far from the glide is jumped to, metres. */
        const val JUMP_M = 150.0

        /** The marker faces the route's way over this much of it, metres. */
        const val LOOK_M = 12.0

        // How quickly each thing goes the rest of the way (time constants, ms: about two thirds
        // of the way in this long, all of it in three times as long).
        const val CATCH_UP_MS = 400.0
        const val TURN_MS = 200.0
        const val CAMERA_MS = 400.0
        const val ZOOM_MS = 1_000.0
        const val BEARING_MS = 450.0
        const val TILT_MS = 350.0

        /** The camera this far off jumps to us, metres. */
        const val CAMERA_FAR_M = 20_000.0

        /** A longer gap between frames (the app in the background) counts as this long. */
        const val MAX_STEP_MS = 250L

        private const val NO_FRAME = Long.MIN_VALUE
        private const val METRES_PER_DEGREE = 111_195.0
        private val ZERO = 0.0 to 0.0

        /** How much of the way to go in [dt] ms with time constant [tau]. */
        private fun ease(dt: Long, tau: Double): Double = 1 - exp(-dt / tau)

        /** How much is left after [dt] ms with time constant [tau] (none once it's next to nothing). */
        private fun fade(dt: Long, tau: Double): Double {
            if (dt <= 0) return 1.0
            val k = exp(-dt / tau)
            return if (k < 0.002) 0.0 else k
        }

        private fun approach(from: Double, to: Double, part: Double, close: Double): Double =
            if (abs(to - from) <= close) to else from + (to - from) * part

        private fun turn(from: Double, to: Double, part: Double): Double =
            if (abs(Guidance.angle(from, to)) <= 0.05) (to % 360.0 + 360.0) % 360.0 else NavView.turnToward(from, to, part)

        /** From [a] to [b] in metres east and north (near enough for a few kilometres). */
        private fun metres(a: GeoPoint, b: GeoPoint): Pair<Double, Double> =
            (b.lon - a.lon) * METRES_PER_DEGREE * cos(toRadians(a.lat)) to (b.lat - a.lat) * METRES_PER_DEGREE

        private fun shift(p: GeoPoint, east: Double, north: Double): GeoPoint =
            GeoPoint(p.lat + north / METRES_PER_DEGREE, p.lon + east / (METRES_PER_DEGREE * cos(toRadians(p.lat))))
    }
}
