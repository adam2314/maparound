package app.maparound.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.routing.Guidance
import app.maparound.routing.Maneuver
import app.maparound.routing.NavigationSession
import app.maparound.routing.PlannerSession
import app.maparound.routing.RoadName
import app.maparound.routing.RoadNames
import app.maparound.routing.RouteResult
import app.maparound.routing.TurnList
import kotlinx.coroutines.CancellationException

// The route's turns as a list: from the route card, and while navigating.

/** Roads read for the list at once (as navigation reads them). */
private const val ROADS_BATCH = 24

/**
 * The turns of [route] ([maneuvers] along it), each with the distance to it, in a sheet. [roads]:
 * the roads they lead onto, when navigation has read them; else they're read here, from the maps
 * ([NavigationSession.roadSource]), with the exits' signs when the route [drives]. [alongM]: how
 * far along the route we are while navigating, the turns behind left out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TurnListSheet(
    route: RouteResult,
    maneuvers: List<Maneuver>,
    roads: Map<Int, RoadName>?,
    alongM: Double?,
    onDismiss: () -> Unit,
    drives: Boolean = false,
    /** Under the title: the route's length and time, or while navigating what's left of them. */
    summary: String = listOfNotNull(Fmt.distance(route.stats.distanceM.toFloat()), route.durationS?.let(Fmt::duration)).joinToString(" · "),
) {
    val all = remember(route, maneuvers) { TurnList.steps(route.points, maneuvers) }
    val steps = if (alongM == null) all else TurnList.ahead(all, alongM)
    val read by produceState(emptyMap<Int, RoadName>(), route, maneuvers, roads == null, drives) {
        if (roads != null) return@produceState
        val source = NavigationSession.roadSource ?: return@produceState
        val found = HashMap<Int, RoadName>()
        // The lanes before the turns aren't shown here: only the roads they lead onto are read.
        for (batch in RoadNames.probes(route.points, maneuvers, drives).filter { !it.second.before }.chunked(ROADS_BATCH)) {
            val bytes = try {
                source(RoadNames.path(batch.map { it.second }))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return@produceState
            val names = RoadNames.decode(bytes)
            batch.forEachIndexed { k, (index, _) -> names.getOrNull(k)?.let { found[index] = it } }
            value = found.toMap()
        }
    }
    val names = roads ?: read
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(T.nav.turns, style = MaterialTheme.typography.titleLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            itemsIndexed(steps) { i, s ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp))
                TurnRow(s, names[s.maneuver.index], next = alongM != null && i == 0)
            }
        }
    }
}

/** The route card's button for the planned route's turns ([TurnListSheet]). */
@Composable
fun TurnsButton(state: PlannerSession.State) {
    var open by remember { mutableStateOf(false) }
    val route = state.route
    TextButton(
        onClick = { open = true },
        enabled = route != null && !state.busy && state.waypoints.size >= 2,
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(T.nav.turns)
    }
    if (open && route != null) {
        val maneuvers = remember(route, state.waypoints) { Guidance.maneuvers(route.points, route.maneuvers, state.waypoints) }
        TurnListSheet(route, maneuvers, roads = null, alongM = null, onDismiss = { open = false }, drives = state.profile.drives)
    }
}

/** Navigation's turns from here on ([TurnListSheet]), with the roads it has read. */
@Composable
fun NavigationTurnsButton(nav: NavigationSession.State) {
    var open by remember { mutableStateOf(false) }
    Tip(T.nav.turns) {
        IconButton(onClick = { open = true }, enabled = nav.route != null) {
            Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = T.nav.turns)
        }
    }
    val route = nav.route
    if (open && route != null) {
        val p = nav.progress
        TurnListSheet(
            route, nav.maneuvers, roads = nav.roads, alongM = p?.alongM ?: 0.0, onDismiss = { open = false },
            summary = listOfNotNull(
                (p?.remainingS ?: route.durationS)?.let(Fmt::duration),
                Fmt.distance((p?.remainingM ?: route.stats.distanceM).toFloat()),
            ).joinToString(" · "),
        )
    }
}

/** A turn: its arrow, what to do, and how far after the one before (from here for the next one). */
@Composable
private fun TurnRow(s: TurnList.Step, road: RoadName?, next: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TurnIcon(
            s.maneuver.turn, s.maneuver.exit, Modifier.size(32.dp),
            color = if (next) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            Guidance.instruction(s.maneuver, RoadNames.label(road), RoadNames.sign(road)),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (next) FontWeight.Bold else null,
        )
        Text(
            Fmt.distance(Guidance.rounded(s.gapM).toFloat()),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
