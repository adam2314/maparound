package app.maparound.routing

import app.maparound.shared.util.toRadians
import app.maparound.testing.assertEquals
import app.maparound.testing.assertTrue
import kotlin.math.cos
import kotlin.test.Test

class TurnListTest {
    private val metresPerDegree = 111_195.0

    private fun at(north: Double, east: Double) =
        GeoPoint(32.0 + north / metresPerDegree, 35.0 + east / (metresPerDegree * cos(toRadians(32.0))))

    /** North 1 km, east 500 m, north 2 km: points every 100 m or so. */
    private val points = Geo.densify(listOf(at(0.0, 0.0), at(1_000.0, 0.0), at(1_000.0, 500.0), at(3_000.0, 500.0)), 100.0)

    private fun indexAt(p: GeoPoint) = points.indexOfFirst { Geo.distance(it, p) < 1.0 }

    @Test
    fun turnsWithTheDistanceFromTheOneBefore() {
        val right = Maneuver(indexAt(at(1_000.0, 0.0)), Turn.RIGHT)
        val left = Maneuver(indexAt(at(1_000.0, 500.0)), Turn.LEFT)
        val arrive = Maneuver(points.lastIndex, Turn.ARRIVE)
        // Out of order, and one past the end: sorted, and dropped.
        val steps = TurnList.steps(points, listOf(left, arrive, right, Maneuver(points.size + 3, Turn.LEFT)))
        assertEquals(listOf(Turn.RIGHT, Turn.LEFT, Turn.ARRIVE), steps.map { it.maneuver.turn })
        assertEquals(1_000.0, steps[0].gapM, 1.0)
        assertEquals(500.0, steps[1].gapM, 1.0)
        assertEquals(2_000.0, steps[2].gapM, 1.0)
        assertEquals(3_500.0, steps[2].atM, 1.0)
    }

    @Test
    fun aheadWhileNavigating() {
        val steps = TurnList.steps(points, listOf(Maneuver(indexAt(at(1_000.0, 0.0)), Turn.RIGHT), Maneuver(indexAt(at(1_000.0, 500.0)), Turn.LEFT), Maneuver(points.lastIndex, Turn.ARRIVE)))
        // 1.2 km along: past the right turn, 300 m to the left one.
        val ahead = TurnList.ahead(steps, 1_200.0)
        assertEquals(listOf(Turn.LEFT, Turn.ARRIVE), ahead.map { it.maneuver.turn })
        assertEquals(300.0, ahead[0].gapM, 1.0)
        assertEquals(2_000.0, ahead[1].gapM, 1.0)
        // At the turn itself: still ahead, 0 m.
        assertEquals(0.0, TurnList.ahead(steps, 1_002.0).first().gapM, 0.01)
        assertTrue(TurnList.ahead(steps, 3_600.0).isEmpty())
    }

    @Test
    fun aPlannedRouteHasItsStopsAndArrival() {
        val stop = at(1_000.0, 500.0)
        val route = RouteResult(points, TrackStats.of(points), 600, RouteResult.Source.OFFLINE, listOf(Maneuver(indexAt(at(1_000.0, 0.0)), Turn.RIGHT)))
        val steps = TurnList.planned(route, listOf(points.first(), stop, points.last()))
        assertEquals(Turn.RIGHT, steps.first().maneuver.turn)
        assertEquals(Turn.ARRIVE, steps.last().maneuver.turn)
        assertTrue("a stop in ${steps.map { it.maneuver }}", steps.any { it.maneuver.stop == 1 })
    }
}
