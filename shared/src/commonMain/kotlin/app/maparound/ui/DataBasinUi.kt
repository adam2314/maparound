package app.maparound.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.map.MapSurface
import app.maparound.map.maplibre.MapStyle
import app.maparound.routing.GeoPoint
import app.maparound.stats.BasinState
import app.maparound.stats.Basins
import app.maparound.stats.StatsData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The drainage basin of [key] (a [Basins.TAP] key; null or another: none), worked out from
 * [stats]' terrain as it comes and drawn on [map]; null while there's none. A new key starts
 * again; the last one's drawing goes at once.
 */
@Composable
fun rememberBasin(map: MapSurface, stats: StatsData?, key: String?): BasinState? {
    val tap = key?.let(Basins::placeOf)
    val terrain = stats?.basinTerrain
    var state by remember { mutableStateOf<BasinState?>(null) }
    LaunchedEffect(tap, terrain) {
        map.setDataPoints(MapStyle.DATA_BASIN, null)
        state = null
        if (tap == null || terrain == null) return@LaunchedEffect
        state = BasinState.Working()
        val result = withContext(Dispatchers.Default) { Basins.work(tap, terrain, T.stats.basinTerrainLabel) { state = it } }
        state = result
        if (result is BasinState.Done) {
            map.setDataPoints(MapStyle.DATA_BASIN, withContext(Dispatchers.Default) { Basins.geoJson(result.basin, whole = !result.capped && !result.terrainShort) })
        }
    }
    return state.takeIf { tap != null }
}

/** A tapped drainage basin: how it's being worked out, or its figures. */
@Composable
fun BasinCard(state: BasinState, onPin: (GeoPoint, String) -> Unit, onClose: () -> Unit) {
    val s = T.stats
    Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(top = 8.dp)) {
                    Text(s.basinTitle, style = MaterialTheme.typography.titleMedium)
                    if (state is BasinState.Done) {
                        Text(
                            if (state.basin.cellM > 50) s.basinFrom90 else s.basinFrom30,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Tip(T.common.close) { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = T.common.close) } }
            }
            Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (state) {
                    is BasinState.Working -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            if (state.total != null) s.basinGettingTerrain(state.done ?: 0, state.total) else s.basinWorking,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    is BasinState.NoData -> Text(s.basinNoData, style = MaterialTheme.typography.bodyMedium)
                    is BasinState.Done -> BasinFigures(state, onPin)
                }
            }
        }
    }
}

@Composable
private fun BasinFigures(state: BasinState.Done, onPin: (GeoPoint, String) -> Unit) {
    val s = T.stats
    val b = state.basin
    val km2 = b.areaM2 / 1e6
    if (km2 < Basins.SLOPE_KM2) {
        Text(s.basinOnSlope, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val bigger = state.capped || state.terrainShort
    Text(s.area(if (bigger) s.atLeast(s.areaValue(km2)) else s.areaValue(km2)), style = MaterialTheme.typography.bodyLarge)
    Text(s.basinHeights(Fmt.height(b.outletHeightM), Fmt.height(b.highestM)), style = MaterialTheme.typography.bodyMedium)
    Text(s.longestFlow(Fmt.distance(b.longestFlowM.toFloat())), style = MaterialTheme.typography.bodyMedium)
    Text(s.meanSlope(b.meanSlopeDeg.roundToInt()), style = MaterialTheme.typography.bodyMedium)
    val notes = listOfNotNull(
        s.basinCapped.takeIf { state.capped },
        s.basinTerrainShort.takeIf { state.terrainShort },
        s.basinRough.takeIf { Basins.rough(b) },
    )
    for (n in notes) Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = { onPin(b.highest, s.basinTop) }) { Text(s.pinTop) }
}
