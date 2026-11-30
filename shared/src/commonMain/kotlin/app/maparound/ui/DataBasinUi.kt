package app.maparound.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.map.MapSurface
import app.maparound.map.maplibre.MapStyle
import app.maparound.routing.GeoPoint
import app.maparound.stats.BasinState
import app.maparound.stats.Basins
import app.maparound.stats.Downstream
import app.maparound.stats.DownstreamState
import app.maparound.stats.StatsData
import app.maparound.tools.FlowEnd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** A tapped drainage basin on screen: how working it out stands, and where its water goes. */
@Stable
class BasinView internal constructor() {
    var state: BasinState by mutableStateOf(BasinState.Working())
        internal set

    /** Null until asked for ([followDownstream]). */
    var downstream: DownstreamState? by mutableStateOf(null)
        internal set

    internal var wantDownstream by mutableStateOf(false)

    fun followDownstream() {
        wantDownstream = true
    }
}

/**
 * The drainage basin of [key] (a [Basins.TAP] key; null or another: none), worked out from
 * [stats]' terrain as it comes and drawn on [map], and where its water goes when asked; null while
 * there's none. A new key starts again; the last one's drawing goes at once.
 */
@Composable
fun rememberBasin(map: MapSurface, stats: StatsData?, key: String?): BasinView? {
    val tap = key?.let(Basins::placeOf)
    val terrain = stats?.basinTerrain
    val view = remember(tap, terrain) { if (tap != null && terrain != null) BasinView() else null }
    LaunchedEffect(view) {
        map.setDataPoints(MapStyle.DATA_BASIN, null)
        if (view == null || tap == null || terrain == null) return@LaunchedEffect
        val label = T.stats.basinTerrainLabel
        val result = withContext(Dispatchers.Default) { Basins.work(tap, terrain, label) { view.state = it } }
        view.state = result
        if (result !is BasinState.Done) return@LaunchedEffect
        val b = result.basin
        val whole = !result.capped && !result.terrainShort
        map.setDataPoints(MapStyle.DATA_BASIN, withContext(Dispatchers.Default) { Basins.geoJson(b, whole) })
        // Where the water goes, once asked.
        snapshotFlow { view.wantDownstream }.first { it }
        view.downstream = DownstreamState.Working()
        val way = withContext(Dispatchers.Default) {
            Basins.downstream(b.outlet, b.areaM2, b.outletHeightM, terrain, label) { view.downstream = it }
        }
        view.downstream = DownstreamState.Done(way)
        map.setDataPoints(MapStyle.DATA_BASIN, withContext(Dispatchers.Default) { Basins.geoJson(b, whole, way) })
    }
    return view
}

/** A tapped drainage basin: how it's being worked out, or its figures and where its water goes. */
@Composable
fun BasinCard(view: BasinView, onPin: (GeoPoint, String) -> Unit, onClose: () -> Unit) {
    val s = T.stats
    val state = view.state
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
                    is BasinState.Working -> Progress(
                        if (state.total != null) s.basinGettingTerrain(state.done ?: 0, state.total) else s.basinWorking,
                    )
                    is BasinState.NoData -> Text(s.basinNoData, style = MaterialTheme.typography.bodyMedium)
                    is BasinState.Sea -> Text(s.seaTap, style = MaterialTheme.typography.bodyMedium)
                    is BasinState.Done -> BasinFigures(state, view, onPin)
                }
            }
        }
    }
}

@Composable
private fun Progress(text: String) {
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BasinFigures(state: BasinState.Done, view: BasinView, onPin: (GeoPoint, String) -> Unit) {
    val s = T.stats
    val b = state.basin
    val km2 = b.areaM2 / 1e6
    if (km2 < Basins.SLOPE_KM2 && state.lakeM == null) {
        Text(s.basinOnSlope, style = MaterialTheme.typography.bodyMedium)
        return
    }
    state.lakeM?.let { Text(s.basinOfLake(Fmt.height(it)), style = MaterialTheme.typography.bodyMedium) }
    val bigger = state.capped || state.terrainShort
    Text(s.area(if (bigger) s.atLeast(s.areaValue(km2)) else s.areaValue(km2)), style = MaterialTheme.typography.bodyLarge)
    Text(s.basinHeights(Fmt.height(b.outletHeightM), Fmt.height(b.highestM)), style = MaterialTheme.typography.bodyMedium)
    Text(s.longestFlow(Fmt.distance(b.longestFlowM.toFloat())), style = MaterialTheme.typography.bodyMedium)
    Text(s.meanSlope(b.meanSlopeDeg.roundToInt()), style = MaterialTheme.typography.bodyMedium)
    val notes = listOfNotNull(
        s.basinCapped.takeIf { state.capped },
        s.basinTerrainShort.takeIf { state.terrainShort },
        s.basinRough.takeIf { Basins.rough(b) && state.lakeM == null },
    )
    for (n in notes) Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // Where the water goes: asked for, then as it's followed, then how it ends.
    val down = view.downstream
    when (down) {
        null -> {}
        is DownstreamState.Working -> Progress(
            if (down.total != null) s.basinGettingTerrain(down.done ?: 0, down.total) else s.followingWater,
        )
        is DownstreamState.Done -> Text(wayText(down.way), style = MaterialTheme.typography.bodyMedium)
    }
    FlowRow {
        if (down == null && state.lakeM == null) TextButton(onClick = view::followDownstream) { Text(s.whereWaterGoes) }
        TextButton(onClick = { onPin(b.highest, s.basinTop) }) { Text(s.pinTop) }
        if (down is DownstreamState.Done) down.way.path.lastOrNull()?.let { end ->
            TextButton(onClick = { onPin(end, s.waterEndLabel) }) { Text(s.pinEnd) }
        }
    }
}

/** How the water's way ends, in words. */
private fun wayText(w: Downstream): String {
    val s = T.stats
    val length = Fmt.distance(w.lengthM.toFloat())
    return when (w.end) {
        FlowEnd.SEA -> s.downstreamSea(length, Fmt.height(maxOf(0, w.startHeightM)))
        FlowEnd.LAKE -> s.downstreamLake(Fmt.height(w.endHeightM), length)
        FlowEnd.CLOSED -> s.downstreamClosed(Fmt.height(w.endHeightM), length)
        FlowEnd.NO_DATA -> s.downstreamNoData(length)
        FlowEnd.EDGE -> s.downstreamOn(length)
    }
}
