package app.maparound.routing

// Plain Kotlin: a route's turns as a list. Unit-tested.

/**
 * A route's turns as a list, for the route card, navigation and the car: each maneuver, how far
 * along the route it is, and how far it is from the one before (from the start for the first).
 */
object TurnList {
    /** [maneuver] at [atM] metres along the route, [gapM] metres after the one before it. */
    data class Step(val maneuver: Maneuver, val atM: Double, val gapM: Double)

    /**
     * The turns of a planned route through [waypoints] ([Guidance.maneuvers]: the router's turns,
     * the stops and the arrival).
     */
    fun planned(route: RouteResult, waypoints: List<GeoPoint>): List<Step> =
        if (route.points.size < 2 || waypoints.size < 2) emptyList()
        else steps(route.points, Guidance.maneuvers(route.points, route.maneuvers, waypoints))

    /** [maneuvers] along [points], in their order along it. */
    fun steps(points: List<GeoPoint>, maneuvers: List<Maneuver>): List<Step> {
        if (points.size < 2) return emptyList()
        val cum = Guidance.cumulative(points)
        var before = 0.0
        return maneuvers.filter { it.index in points.indices }.sortedBy { it.index }.map { m ->
            val at = cum[m.index]
            Step(m, at, at - before).also { before = at }
        }
    }

    /**
     * Those still ahead at [alongM] metres along the route (navigation's progress), the first's gap
     * from there. A maneuver just reached ([JUST_PASSED_M]) still counts as ahead.
     */
    fun ahead(steps: List<Step>, alongM: Double): List<Step> {
        val left = steps.filter { it.atM >= alongM - JUST_PASSED_M }
        return left.mapIndexed { i, s -> if (i == 0) s.copy(gapM = (s.atM - alongM).coerceAtLeast(0.0)) else s }
    }

    private const val JUST_PASSED_M = 5.0
}
