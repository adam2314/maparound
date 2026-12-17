package app.maparound.routing

import app.maparound.shared.util.toRadians
import app.maparound.testing.assertEquals
import app.maparound.testing.assertFalse
import app.maparound.testing.assertNotNull
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.ui.routeBLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.math.cos
import kotlin.test.Test

class AlternativesTest {
    private val metresPerDegree = 111_195.0

    /** A point [north] and [east] metres from 32°N 35°E. */
    private fun at(north: Double, east: Double) =
        GeoPoint(32.0 + north / metresPerDegree, 35.0 + east / (metresPerDegree * cos(toRadians(32.0))))

    /** Straight 10 km north. */
    private val a = listOf(at(0.0, 0.0), at(10_000.0, 0.0))

    /** Away from [a] between 2 and 8 km: 1.5 km east of it. */
    private val detour = listOf(at(0.0, 0.0), at(2_000.0, 0.0), at(2_500.0, 1_500.0), at(7_500.0, 1_500.0), at(8_000.0, 0.0), at(10_000.0, 0.0))

    private fun result(points: List<GeoPoint>, durationS: Long?) =
        RouteResult(points, TrackStats.of(points), durationS, RouteResult.Source.OFFLINE)

    @Test
    fun measuresTheShareAlongTheRoute() {
        assertEquals(1.0, Alternatives.shared(a, a), 0.01)
        // 4 km of 12.2 km along A (its two ends), give or take the turns.
        val length = Guidance.cumulative(detour).last()
        assertEquals(4_000.0 / length, Alternatives.shared(a, detour), 0.02)
        // Next to A, 20 m off: along it.
        assertEquals(1.0, Alternatives.shared(a, listOf(at(0.0, 20.0), at(10_000.0, 20.0))), 0.01)
        // 60 m off: not along it.
        assertEquals(0.0, Alternatives.shared(a, listOf(at(0.0, 60.0), at(10_000.0, 60.0))), 0.01)
    }

    @Test
    fun offersAnotherWayNotMuchSlower() {
        val route = result(a, 600)
        assertTrue(Alternatives.worth(route, result(detour, 800)))
        // Much slower.
        assertFalse(Alternatives.worth(route, result(detour, 1000)))
        // The same way.
        assertFalse(Alternatives.worth(route, result(a, 600)))
        // Mostly the same way: away from it for 1 km of 10.
        val mostly = listOf(at(0.0, 0.0), at(4_500.0, 0.0), at(4_500.0, 500.0), at(5_500.0, 500.0), at(5_500.0, 0.0), at(10_000.0, 0.0))
        assertFalse(Alternatives.worth(route, result(mostly, 620)))
        // No times (a straight line has none): by length.
        assertTrue(Alternatives.worth(result(a, null), result(detour, null)))
        assertFalse(Alternatives.worth(result(a, null), result(listOf(at(0.0, 0.0), at(5_000.0, 6_000.0), at(10_000.0, 0.0)), null)))
    }

    @Test
    fun findsWhereItLeavesTheRoute() {
        val stretch = Alternatives.apart(a, detour)
        assertTrue("${stretch.size} points", stretch.size > 100)
        // From just off A near 2 km to just before 8 km, all of it 25 m or more off A.
        assertTrue(Geo.distance(stretch.first(), at(2_000.0, 0.0)) < 60)
        assertTrue(Geo.distance(stretch.last(), at(8_000.0, 0.0)) < 60)
        // Its label at its middle, 1.5 km east of A.
        val label = Alternatives.labelAt(a, detour)
        assertNotNull(label)
        assertTrue("$label", Geo.distance(label!!, at(5_000.0, 1_500.0)) < 50)
        // The same way: nowhere apart.
        assertTrue(Alternatives.apart(a, a).isEmpty())
        assertNull(Alternatives.labelAt(a, a))
    }

    @Test
    fun probesTheRoadAwayFromTheRoute() {
        val probes = Alternatives.probes(Alternatives.apart(a, detour))
        assertEquals(5, probes.size)
        for (p in probes) {
            assertTrue(p.points.size >= 2)
            assertEquals(40.0, Guidance.cumulative(p.points).last(), 1.0)
            // On the detour, away from A.
            assertTrue(p.points.all { Geo.distance(it, GeoPoint(it.lat, a[0].lon)) > 25 })
        }
        // Too short a stretch: none.
        assertTrue(Alternatives.probes(listOf(at(0.0, 0.0), at(50.0, 0.0))).isEmpty())
    }

    @Test
    fun picksTheRoadItGoesBy() {
        val six = RoadName(null, "6", "motorway")
        val street = RoadName("Herzl", null, "residential")
        val road = RoadName("Hanassi", "672", "secondary")
        // The most important road, even met once.
        assertEquals(six, Alternatives.via(listOf(street, street, road, six, null)))
        // Among alike roads, the one met most often.
        val other = RoadName("Jabotinsky", null, "secondary")
        assertEquals(other, Alternatives.via(listOf(road, other, other, null)))
        // Links count as their roads.
        assertEquals(RoadName(null, "6", "motorway_link"), Alternatives.via(listOf(road, RoadName(null, "6", "motorway_link"))))
        assertNull(Alternatives.via(listOf(null, null, RoadName(null, null, "track"))))
    }

    @Test
    fun saysHowRouteBCompares() {
        val route = result(a, 600)
        val six = RoadName(null, "6", "motorway")
        assertEquals("+6 min · via Route 6", routeBLabel(route, PlannerSession.Alternative(result(detour, 960), six)))
        assertEquals("−4 min", routeBLabel(route, PlannerSession.Alternative(result(detour, 360))))
        // As the times show, rounded: 4589 s (1 h 16 min) and 4719 s (1 h 19 min).
        assertEquals("+3 min", routeBLabel(result(a, 4589), PlannerSession.Alternative(result(detour, 4719))))
        // About as long in time: by length.
        assertEquals("+2.2 km", routeBLabel(route, PlannerSession.Alternative(result(detour, 620))))
        assertEquals("Route B", routeBLabel(route, PlannerSession.Alternative(result(a, 600))))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun plannerOffersRouteBAndSwapsIt() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val probed = ArrayList<String>()
        try {
            val routeA = result(a, 600)
            val same = result(a, 610)
            val routeB = result(detour, 800)
            val asked = ArrayList<Int>()
            PlannerSession.router = { _, _ -> routeA }
            // Alternative 1 is the same way: alternative 2 is tried.
            PlannerSession.alternativeRouter = { _, _, n -> asked += n; if (n == 1) same else routeB }
            // The roads: the motorway along B's detour, Herzl along A there.
            NavigationSession.roadSource = { path ->
                probed += path
                val probes = RoadNames.parse(path.removePrefix("/roads/"))!!
                RoadNames.encode(probes.map { p ->
                    // East of A: on B's detour.
                    if (p.points.first().lon > a[0].lon + 0.001) RoadName(null, "6", "motorway") else RoadName("Herzl", null, "residential")
                })
            }
            PlannerSession.close()
            PlannerSession.open()
            PlannerSession.setProfile(RouteProfile.CAR)
            PlannerSession.add(a.first())
            PlannerSession.add(a.last())
            advanceUntilIdle()
            val s = PlannerSession.state.value
            assertEquals(routeA, s.route)
            assertEquals(listOf(1, 2), asked)
            val b = s.alternative
            assertNotNull(b)
            assertEquals(routeB, b!!.route)
            assertEquals("6", b.via?.ref)
            assertEquals("Herzl", b.otherVia?.name)
            assertEquals(2, probed.size)

            // Tapped: B becomes the route, and A route B, going by Herzl.
            PlannerSession.useAlternative()
            val swapped = PlannerSession.state.value
            assertEquals(routeB, swapped.route)
            assertEquals(routeA, swapped.alternative?.route)
            assertEquals("Herzl", swapped.alternative?.via?.name)
            assertEquals("6", swapped.alternative?.otherVia?.ref)

            // Another stop: route B is looked for again; none while it is.
            PlannerSession.add(at(12_000.0, 0.0))
            assertNull(PlannerSession.state.value.alternative)
            advanceUntilIdle()
            assertNotNull(PlannerSession.state.value.alternative)

            // A straight line has none.
            asked.clear()
            PlannerSession.setProfile(RouteProfile.LINE)
            advanceUntilIdle()
            assertNull(PlannerSession.state.value.alternative)
            assertTrue(asked.isEmpty())
        } finally {
            PlannerSession.close()
            PlannerSession.alternativeRouter = null
            NavigationSession.roadSource = null
            Dispatchers.resetMain()
        }
    }
}
