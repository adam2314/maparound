package app.maparound.routing

import app.maparound.sensors.GeoFix
import app.maparound.shared.util.nowMillis
import app.maparound.shared.util.toRadians
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Android Auto's test drive: a made-up position goes along the route, and navigation follows it. */
@OptIn(ExperimentalCoroutinesApi::class)
class TestDriveTest {
    private val metresPerDegree = 111_195.0

    private fun at(north: Double, east: Double) =
        GeoPoint(47.0 + north / metresPerDegree, 9.0 + east / (metresPerDegree * cos(toRadians(47.0))))

    /** 1 km north, then 500 m east; a point every 50 m (the corner twice: a repeated point). */
    private val points = (0..20).map { at(it * 50.0, 0.0) } + (0..10).map { at(1000.0, it * 50.0) }

    private fun route(seconds: Long?) = RouteResult(points, TrackStats.of(points), seconds, RouteResult.Source.OFFLINE, listOf(Maneuver(21, Turn.RIGHT)))

    private fun metres(a: GeoPoint, fix: GeoFix) = Geo.distance(a, GeoPoint(fix.lat, fix.lon))

    @BeforeTest fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @AfterTest fun tearDown() {
        NavigationSession.testDrive = false
        NavigationSession.stop()
        Dispatchers.resetMain()
    }

    @Test fun wherePositionsAreAlongTheRoute() {
        val drive = TestDrive(route(100), RouteProfile.CAR)
        assertEquals(1500.0, drive.lengthM, 1.0)
        val start = drive.fixAt(0.0, 0)
        assertTrue(metres(points.first(), start) < 1, "$start")
        assertEquals(0.0, start.bearingDeg!!.toDouble(), 1.0)
        val north = drive.fixAt(725.0, 0)
        assertTrue(metres(at(725.0, 0.0), north) < 1, "$north")
        assertEquals(15.0, north.speedMps!!.toDouble(), 0.01)
        // Just past the corner (a repeated point) it heads east.
        assertEquals(90.0, drive.fixAt(1001.0, 0).bearingDeg!!.toDouble(), 1.0)
        val east = drive.fixAt(1250.0, 0)
        assertTrue(metres(at(1000.0, 250.0), east) < 1, "$east")
        assertEquals(90.0, east.bearingDeg!!.toDouble(), 1.0)
        // Past the end: there, stopped.
        val end = drive.fixAt(5000.0, 0)
        assertTrue(metres(points.last(), end) < 1, "$end")
        assertEquals(0f, end.speedMps)
        assertEquals(90.0, end.bearingDeg!!.toDouble(), 1.0)
    }

    @Test fun itsPaceIsTheRoutesWithinWhatTheProfileCanDo() {
        assertEquals(15.0, TestDrive(route(100), RouteProfile.CAR).speedMps, 0.01)
        // 1.5 km in 10 s isn't a car's pace; with no estimate, a usual speed.
        assertEquals(36.0, TestDrive(route(10), RouteProfile.CAR).speedMps, 0.01)
        assertEquals(50 / 3.6, TestDrive(route(null), RouteProfile.CAR).speedMps, 0.01)
        assertEquals(1500.0 / 900, TestDrive(route(900), RouteProfile.HIKE).speedMps, 0.01)
    }

    @Test fun navigationDrivesItselfToTheEnd() = runTest {
        NavigationSession.testDrive = true
        NavigationSession.start(route(100), listOf(points.first(), points.last()), RouteProfile.CAR)
        runCurrent()
        assertTrue(metres(points.first(), assertNotNull(NavigationSession.driven.value)) < 1)

        advanceTimeBy(50_500)
        val halfway = assertNotNull(NavigationSession.state.value.progress)
        assertEquals(750.0, halfway.alongM, 1.0)
        assertEquals(Turn.RIGHT, halfway.next?.turn)
        assertTrue(metres(at(750.0, 0.0), assertNotNull(NavigationSession.driven.value)) < 1)

        // The GPS's fixes (somewhere else) are left out.
        val far = at(-5000.0, 0.0)
        NavigationSession.onFix(GeoFix(far.lat, far.lon, null, 5f, 10f, null, 0f, nowMillis() + 1000, 0, true))
        assertEquals(750.0, assertNotNull(NavigationSession.state.value.progress).alongM, 1.0)

        // A second past the end (1499.98 m at 15 m/s).
        advanceTimeBy(51_000)
        val end = assertNotNull(NavigationSession.state.value.progress)
        assertTrue(end.arrived, "$end")
        assertFalse(end.offRoute)
        assertEquals(0f, NavigationSession.driven.value?.speedMps)

        // The car session ends: the made-up navigation stops, and the position goes.
        NavigationSession.testDrive = false
        assertFalse(NavigationSession.state.value.active)
        assertNull(NavigationSession.driven.value)
    }

    @Test fun turnedOnWhileNavigatingItGoesOnFromWhereWeAre() = runTest {
        NavigationSession.start(route(100), listOf(points.first(), points.last()), RouteProfile.CAR)
        val p = at(300.0, 0.0)
        NavigationSession.onFix(GeoFix(p.lat, p.lon, null, 5f, 15f, null, 0f, nowMillis(), 0, true))
        assertNull(NavigationSession.driven.value)
        NavigationSession.testDrive = true
        runCurrent()
        assertTrue(metres(p, assertNotNull(NavigationSession.driven.value)) < 1)
        advanceTimeBy(10_500)
        assertTrue(abs(assertNotNull(NavigationSession.state.value.progress).alongM - 450.0) < 1)
    }
}
