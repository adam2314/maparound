package app.maparound.routing

import app.maparound.sensors.GeoFix

/**
 * Test drive: a made-up position that drives along a route at the route's own pace, for navigation
 * to follow instead of the GPS ([NavigationSession.testDrive]). Android Auto requires it of
 * navigation apps (quality guideline NF-7). Its reviewers turn it on with
 * `adb shell dumpsys activity service app.maparound/.car.MapAroundCarService AUTO_DRIVE`.
 */
class TestDrive(route: RouteResult, profile: RouteProfile) {
    private val pts = route.points
    private val cum = Guidance.cumulative(pts)
    val lengthM: Double = cum.lastOrNull() ?: 0.0

    /**
     * Metres a second: the route's average by its time estimate, kept to what [profile] can do;
     * without an estimate, a usual speed for it.
     */
    val speedMps: Double = run {
        val (usual, range) = when (profile) {
            RouteProfile.CAR, RouteProfile.JEEP -> 50 / 3.6 to 3.0..36.0
            RouteProfile.BIKE -> 15 / 3.6 to 1.5..12.0
            RouteProfile.HIKE, RouteProfile.LINE -> 4.5 / 3.6 to 0.5..2.5
        }
        val s = route.durationS?.takeIf { it > 0 }?.let { lengthM / it } ?: usual
        if (s.isFinite() && s > 0) s.coerceIn(range) else usual
    }

    /** The position [alongM] metres along the route at [timeMs], heading the way it goes (stopped at its end). */
    fun fixAt(alongM: Double, timeMs: Long): GeoFix {
        val a = alongM.coerceIn(0.0, lengthM)
        // The segment [i, i + 1] that holds [a].
        var i = 0
        if (pts.size >= 2) {
            var lo = 0
            var hi = pts.lastIndex - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (cum[mid] <= a) lo = mid else hi = mid - 1
            }
            i = lo
        }
        val p = pts.getOrNull(i) ?: GeoPoint(0.0, 0.0)
        val q = pts.getOrNull(i + 1) ?: p
        val seg = cum.getOrElse(i + 1) { 0.0 } - cum.getOrElse(i) { 0.0 }
        val t = if (seg > 0) ((a - cum[i]) / seg).coerceIn(0.0, 1.0) else 0.0
        return GeoFix(
            lat = p.lat + t * (q.lat - p.lat),
            lon = p.lon + t * (q.lon - p.lon),
            altitudeM = null,
            accuracyM = 3f,
            speedMps = if (a < lengthM) speedMps.toFloat() else 0f,
            speedAccuracyMps = 0.5f,
            bearingDeg = bearingAt(i)?.toFloat(),
            timeMs = timeMs,
            elapsedMs = timeMs,
            satellite = true,
        )
    }

    /** The way the route goes from point [i]: its next stretch that isn't a repeated point, else the one before. */
    private fun bearingAt(i: Int): Double? {
        for (j in i until pts.lastIndex) if (cum[j + 1] > cum[j]) return Guidance.bearing(pts[j], pts[j + 1])
        for (j in minOf(i, pts.lastIndex) - 1 downTo 0) if (cum[j + 1] > cum[j]) return Guidance.bearing(pts[j], pts[j + 1])
        return null
    }
}
