package app.maparound.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.map.MapSurface
import app.maparound.routing.Alternatives
import app.maparound.routing.PlannerSession
import app.maparound.routing.RoadNames
import app.maparound.routing.RouteProfile
import app.maparound.routing.RouteResult
import kotlin.math.abs

// Route B: drawn beside the route, and a line on the route card. docs/TRAFFIC_ROUTES_PLAN.md, step 1.

/** Route B's grey on the map ([app.maparound.map.maplibre.MapStyle]), for its dot on the route card. */
private val ROUTE_B_GREY = Color(0xFF78909C)

/**
 * How route B compares with the route, and the road it goes by where it leaves it:
 * "+6 min · via Route 6"; "+1.2 km" when they take about as long; "Route B" when the maps don't
 * say and they're alike.
 */
fun routeBLabel(a: RouteResult, b: PlannerSession.Alternative): String {
    val parts = ArrayList<String>(2)
    val ta = a.durationS
    val tb = b.route.durationS
    // In whole minutes, as the times show: 1 h 16 min and 1 h 19 min are 3 min apart.
    val dt = if (ta != null && tb != null) (tb + 30) / 60 - (ta + 30) / 60 else null
    val dd = b.route.stats.distanceM - a.stats.distanceM
    when {
        dt != null && dt != 0L -> parts += signed(dt > 0, Fmt.duration(abs(dt) * 60))
        abs(dd) >= 100 -> parts += signed(dd > 0, Fmt.distance(abs(dd).toFloat()))
    }
    RoadNames.label(b.via)?.let { parts += T.nav.via(it) }
    return if (parts.isEmpty()) T.nav.routeB else parts.joinToString(" · ")
}

private fun signed(more: Boolean, amount: String) = if (more) T.nav.more(amount) else T.nav.less(amount)

/**
 * Draws the route planned (or navigation's, [navRoute]), its stops and route B on [map]: the
 * phone's map screen and the car's draw it alike. Route B shows only while planning.
 */
fun drawPlannedRoute(map: MapSurface, planner: PlannerSession.State, navRoute: RouteResult?) {
    val line = when {
        navRoute != null -> navRoute.points
        !planner.active -> emptyList()
        planner.preview != null -> planner.preview
        planner.route != null -> planner.route.points
        planner.profile == RouteProfile.LINE -> planner.waypoints
        else -> emptyList()
    }
    val a = planner.route
    val b = planner.alternative?.takeIf { navRoute == null && planner.active && planner.preview == null && a != null }
    if (a == null || b == null) {
        map.setPlannedRoute(line, if (planner.active) planner.waypoints else emptyList())
        return
    }
    map.setPlannedRoute(line, planner.waypoints, b.route.points, routeBLabel(a, b), Alternatives.labelAt(a.points, b.route.points))
}

/** Route B on the route card: its length and time, how it compares, and a button to take it. */
@Composable
fun RouteBRow(route: RouteResult, b: PlannerSession.Alternative, enabled: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).background(ROUTE_B_GREY, RoundedCornerShape(5.dp)))
        Text(T.nav.routeB, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(
            listOfNotNull(
                Fmt.distance(b.route.stats.distanceM.toFloat()),
                b.route.durationS?.let(Fmt::duration),
                routeBLabel(route, b).takeIf { it != T.nav.routeB },
            ).joinToString(" · "),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(2.dp))
        TextButton(onClick = { PlannerSession.useAlternative() }, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(T.nav.useRouteB)
        }
    }
}
