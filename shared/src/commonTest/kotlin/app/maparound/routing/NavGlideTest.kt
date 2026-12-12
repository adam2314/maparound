package app.maparound.routing

import app.maparound.sensors.GeoFix
import app.maparound.shared.util.toRadians
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.Test

class NavGlideTest {
    private val metresPerDegree = 111_195.0

    /** A point [north] and [east] metres from 47°N 9°E. */
    private fun at(north: Double, east: Double) =
        GeoPoint(47.0 + north / metresPerDegree, 9.0 + east / (metresPerDegree * cos(toRadians(47.0))))

    private fun northOf(p: GeoPoint) = (p.lat - 47.0) * metresPerDegree
    private fun eastOf(p: GeoPoint) = (p.lon - 9.0) * metresPerDegree * cos(toRadians(47.0))

    /** A fix at [north], [east] metres, taken at [ms]. */
    private fun fix(north: Double, east: Double, speedKmh: Double, bearing: Float?, ms: Long): GeoFix {
        val p = at(north, east)
        return GeoFix(
            lat = p.lat, lon = p.lon, altitudeM = null, accuracyM = 5f, speedMps = (speedKmh / 3.6).toFloat(),
            speedAccuracyMps = null, bearingDeg = bearing, timeMs = ms, elapsedMs = ms, satellite = true,
        )
    }

    private fun NavGlide.at(ms: Long) = frame(ms, 0.0, 16.0, tilted = true)!!

    @Test
    fun nothingBeforeTheFirstFix() {
        assertNull(NavGlide().frame(0, 0.0, 16.0, tilted = true))
    }

    @Test
    fun goesOnAtTheFixSpeedBetweenFixes() {
        val g = NavGlide()
        // 36 km/h east: 10 m a second.
        g.onFix(fix(0.0, 0.0, 36.0, 90f, 1_000), 1_000, null, 0.0)
        assertEquals(0.0, eastOf(GeoPoint(g.at(1_000).lat, g.at(1_000).lon)), 0.01)
        val half = g.at(1_500)
        assertEquals(5.0, eastOf(GeoPoint(half.lat, half.lon)), 0.05)
        assertEquals(0.0, northOf(GeoPoint(half.lat, half.lon)), 0.05)
        assertEquals(90.0, half.heading!!, 0.01)
        // No more fixes: on for a while, then it stops.
        val late = g.at(10_000)
        assertEquals(25.0, eastOf(GeoPoint(late.lat, late.lon)), 0.05)
    }

    @Test
    fun aFixTakenAMomentAgoCountsFromThen() {
        val g = NavGlide()
        // Handed over 400 ms after it was taken: already 4 m on.
        g.onFix(fix(0.0, 0.0, 36.0, 90f, 1_000), 1_400, null, 0.0)
        val f = g.at(1_400)
        assertEquals(4.0, eastOf(GeoPoint(f.lat, f.lon)), 0.05)
    }

    @Test
    fun aFixThatDisagreesIsCaughtUpWithNotJumpedTo() {
        val g = NavGlide()
        g.onFix(fix(0.0, 0.0, 36.0, 90f, 0), 0, null, 0.0)
        val before = g.at(1_000)
        // The next fix puts us 6 m further north than the glide had us.
        g.onFix(fix(6.0, 10.0, 36.0, 90f, 1_000), 1_000, null, 0.0)
        val after = g.at(1_000)
        assertEquals(northOf(GeoPoint(before.lat, before.lon)), northOf(GeoPoint(after.lat, after.lon)), 0.01)
        assertEquals(eastOf(GeoPoint(before.lat, before.lon)), eastOf(GeoPoint(after.lat, after.lon)), 0.01)
        // Part of the way there in a moment, all of it soon after.
        val soon = g.at(1_200)
        val north = northOf(GeoPoint(soon.lat, soon.lon))
        assertTrue("$north", north > 1.5 && north < 4.0)
        val later = g.at(4_000)
        assertEquals(6.0, northOf(GeoPoint(later.lat, later.lon)), 0.01)
        assertEquals(35.0, eastOf(GeoPoint(later.lat, later.lon)), 0.05)
    }

    @Test
    fun aFixFarOffIsJumpedTo() {
        val g = NavGlide()
        g.onFix(fix(0.0, 0.0, 36.0, 90f, 0), 0, null, 0.0)
        g.at(1_000)
        g.onFix(fix(500.0, 0.0, 36.0, 90f, 1_000), 1_000, null, 0.0)
        val f = g.at(1_000)
        assertEquals(500.0, northOf(GeoPoint(f.lat, f.lon)), 0.01)
    }

    /** North 100 m, then east 100 m. */
    private val corner = listOf(at(0.0, 0.0), at(100.0, 0.0), at(100.0, 100.0))

    @Test
    fun alongTheRouteRoundItsBends() {
        val g = NavGlide()
        // 95 m along, going north at 36 km/h: a second later 5 m past the corner, going east.
        g.onFix(fix(95.0, 0.0, 36.0, 0f, 0), 0, corner, 95.0)
        // Near the corner the marker already turns into it (the route's way over the next metres).
        val h0 = g.at(0).heading!!
        assertTrue("$h0", h0 > 30.0 && h0 < 70.0)
        var f = g.at(0)
        for (t in 20L..1_000L step 20L) f = g.at(t)
        assertEquals(100.0, northOf(GeoPoint(f.lat, f.lon)), 0.05)
        assertEquals(5.0, eastOf(GeoPoint(f.lat, f.lon)), 0.05)
        assertEquals(90.0, f.heading!!, 1.0)
    }

    @Test
    fun heldOnTheRoutesLine() {
        val g = NavGlide()
        // Standing 8 m west of the road, says the GPS; on the route we're on its line.
        g.onFix(fix(50.0, -8.0, 0.0, null, 0), 0, corner, 50.0)
        val f = g.at(0)
        assertEquals(0.0, eastOf(GeoPoint(f.lat, f.lon)), 0.01)
        assertEquals(50.0, northOf(GeoPoint(f.lat, f.lon)), 0.01)
        // Standing still on the route: facing the route's way.
        assertEquals(0.0, f.heading!!, 0.01)
    }

    @Test
    fun goingAgainstTheRouteGoesStraightOn() {
        val g = NavGlide()
        // On the route's line but driving south, back along it: not along the route.
        g.onFix(fix(50.0, 0.0, 36.0, 180f, 0), 0, corner, 50.0)
        val f = g.at(1_000)
        assertEquals(40.0, northOf(GeoPoint(f.lat, f.lon)), 0.05)
        assertEquals(180.0, f.heading!!, 0.01)
    }

    @Test
    fun slowAndNoCourseStaysPut() {
        val g = NavGlide()
        // 2 km/h with a wandering course: where the fix is, facing as it was (nothing known).
        g.onFix(fix(0.0, 0.0, 2.0, 123f, 0), 0, null, 0.0)
        val f = g.at(2_000)
        assertEquals(0.0, northOf(GeoPoint(f.lat, f.lon)), 0.001)
        assertNull(f.heading)
    }

    @Test
    fun theCameraComesFromWhereTheMapWas() {
        val g = NavGlide()
        g.onFix(fix(0.0, 0.0, 0.0, null, 0), 0, null, 0.0)
        val overview = at(2_000.0, 0.0)
        g.cameraAt(overview.lat, overview.lon, 12.0, 30.0)
        val first = g.frame(0, 90.0, 17.0, tilted = true)!!
        // The first frame is the map as it was: flat, the overview's zoom and bearing.
        assertEquals(2_000.0, northOf(GeoPoint(first.camLat, first.camLon)), 0.5)
        assertEquals(12.0, first.zoom, 1e-9)
        assertEquals(30.0, first.bearing, 1e-9)
        assertEquals(0.0, first.pitch, 1e-9)
        assertEquals(0.5, first.anchor, 1e-9)
        // A few seconds of frames later: on us, tilted, turned and zoomed to navigation's view.
        var f = first
        for (t in 16L..5_000L step 16L) f = g.frame(t, 90.0, 17.0, tilted = true)!!
        assertEquals(0.0, northOf(GeoPoint(f.camLat, f.camLon)), 0.01)
        assertEquals(17.0, f.zoom, 0.05)
        assertEquals(90.0, f.bearing, 0.1)
        assertEquals(NavView.PITCH, f.pitch, 0.05)
        assertEquals(NavView.ANCHOR, f.anchor, 0.001)
        // Flat again (2D): north up, us in the middle.
        for (t in 5_016L..10_000L step 16L) f = g.frame(t, 90.0, 17.0, tilted = false)!!
        assertEquals(0.0, f.bearing, 0.1)
        assertEquals(0.0, f.pitch, 0.05)
        assertEquals(0.5, f.anchor, 0.001)
    }

    @Test
    fun standingStillTheFramesSettle() {
        val g = NavGlide()
        g.onFix(fix(0.0, 0.0, 0.0, null, 0), 0, corner, 0.0)
        var a = g.frame(0, 0.0, 17.0, tilted = true)!!
        for (t in 16L..6_000L step 16L) a = g.frame(t, 0.0, 17.0, tilted = true)!!
        val b = g.frame(6_016, 0.0, 17.0, tilted = true)!!
        // Nothing moves: the map needn't be drawn again.
        assertEquals(a, b)
    }

    @Test
    fun aTurnIsTheShortWayRound() {
        val g = NavGlide()
        g.onFix(fix(0.0, 0.0, 36.0, 350f, 0), 0, null, 0.0)
        g.at(0)
        g.onFix(fix(10.0, 0.0, 36.0, 10f, 1_000), 1_000, null, 0.0)
        val h = g.frame(1_050, 0.0, 16.0, tilted = true)!!.heading!!
        assertTrue("$h", h > 350.0 || h < 10.0)
        assertTrue("$h", abs(Guidance.angle(h, 10.0)) < 20.0)
    }
}
