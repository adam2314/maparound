package app.maparound.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import app.maparound.shared.util.nowMillis
import app.maparound.stats.BasinFiles
import app.maparound.stats.BasinFormat
import app.maparound.stats.BasinRadar
import app.maparound.stats.BasinRain
import app.maparound.stats.BasinWords
import app.maparound.stats.BasinState
import app.maparound.stats.RadarReading
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import app.maparound.stats.Basins
import app.maparound.stats.Downstream
import app.maparound.stats.DownstreamState
import app.maparound.stats.StatsData
import app.maparound.tools.FlowEnd
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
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

    /** The rain over it: null until asked for ([showRain]). */
    var rain: RainState? by mutableStateOf(null)
        internal set

    /** What the rain radar shows over it now, got with the forecast; null without (off, none). */
    var radar: RadarReading? by mutableStateOf(null)
        internal set

    internal var wantRain by mutableStateOf(false)

    /** Whether the rain over it can be asked for (the weather's source isn't off). */
    var rainOffered: Boolean = false
        internal set

    /** The device's clock's offset from UTC at a time, in seconds (the browser knows it). */
    internal var zoneOffset: (Long) -> Int = { 0 }

    fun showRain() {
        wantRain = true
    }
}

/** How getting the rain over a basin stands. */
sealed class RainState {
    data object Working : RainState()
    data class Done(val rain: BasinRain) : RainState()
    data object Failed : RainState()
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
    val view = remember(tap, terrain) {
        if (tap != null && terrain != null) {
            BasinView().apply {
                rainOffered = stats?.hasRain == true
                zoneOffset = { millis -> stats?.zoneOffset(null, millis) ?: 0 }
            }
        } else {
            null
        }
    }
    // The rain over it, once asked (and again when asked after it failed).
    LaunchedEffect(view, view?.wantRain) {
        val v = view ?: return@LaunchedEffect
        val done = v.state as? BasinState.Done ?: return@LaunchedEffect
        if (!v.wantRain || v.rain is RainState.Done) return@LaunchedEffect
        v.rain = RainState.Working
        val s = stats ?: return@LaunchedEffect
        // The forecast and the radar together; the radar is a bonus (its source may be off).
        val (got, radar) = coroutineScope {
            val forecast = async { s.basinRain(BasinRain.points(done.basin)) }
            val now = async { runCatching { radarOver(s, done.basin) }.getOrNull() }
            forecast.await() to now.await()
        }
        v.radar = radar
        v.rain = if (got != null) RainState.Done(got) else RainState.Failed
        v.wantRain = false
    }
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

/**
 * What RainViewer's newest radar picture shows over [b]: its tiles at zoom 7 fetched, decoded
 * and read ([BasinRadar]). Null when the radar is off or nothing came.
 */
private suspend fun radarOver(stats: StatsData, b: app.maparound.tools.Basin): RadarReading? {
    val frame = stats.radarFrames()?.lastOrNull() ?: return null
    val got = HashMap<Pair<Int, Int>, IntArray>()
    for ((x, y) in BasinRadar.tiles(b)) {
        val url = frame.tiles.replace("{z}", "${BasinRadar.ZOOM}").replace("{x}", "$x").replace("{y}", "$y")
        val image = runCatching { app.maparound.shared.net.httpGetAsync(url, 30_000) }.getOrNull()?.let(::decodeImage) ?: continue
        if (image.width != BasinRadar.TILE || image.height != BasinRadar.TILE) continue
        got[x to y] = IntArray(image.width * image.height).also { image.readPixels(it) }
    }
    return BasinRadar.read(b, frame.timeMillis) { x, y -> got[x to y] }
}

/** A tapped basin in a line, for the folded drawer: its area ("1.1 km²"), or how it's going. */
fun basinSummary(view: BasinView): String {
    val s = T.stats
    return when (val state = view.state) {
        is BasinState.Working -> if (state.total != null) s.basinGettingTerrain(state.done ?: 0, state.total) else s.basinWorking
        is BasinState.NoData -> state.why?.let(s::basinNoDataWhy) ?: s.basinNoData
        is BasinState.Sea -> s.seaTap
        is BasinState.Done -> {
            val km2 = state.basin.areaM2 / 1e6
            when {
                km2 < Basins.SLOPE_KM2 && state.lakeM == null -> s.basinOnSlope
                state.capped || state.terrainShort -> s.atLeast(s.areaValue(km2))
                else -> s.areaValue(km2)
            }
        }
    }
}

/** A tapped drainage basin: how it's being worked out, or its figures and where its water goes. */
@Composable
fun BasinCard(view: BasinView, onPin: (GeoPoint, String) -> Unit, onClose: () -> Unit) {
    val s = T.stats
    val state = view.state
    DataCardFrame {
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
            // Scrolls past its room (with the rain, taller than a phone's map), as the forecast's card.
            Column(
                Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when (state) {
                    is BasinState.Working -> Progress(
                        if (state.total != null) s.basinGettingTerrain(state.done ?: 0, state.total) else s.basinWorking,
                    )
                    is BasinState.NoData -> Text(state.why?.let(s::basinNoDataWhy) ?: s.basinNoData, style = MaterialTheme.typography.bodyMedium)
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
        (state.why?.let(s::basinTerrainNotFetched) ?: s.basinTerrainShort).takeIf { state.terrainShort },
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
    // The rain over it: asked for, then as it comes, then hour by hour.
    when (val r = view.rain) {
        null -> {}
        RainState.Working -> Progress(s.gettingRain)
        RainState.Failed -> Text(s.rainFailed, style = MaterialTheme.typography.bodyMedium)
        is RainState.Done -> RainSection(r.rain, view.radar, view.zoneOffset)
    }
    FlowRow {
        if (view.rainOffered && (view.rain == null || view.rain == RainState.Failed)) {
            TextButton(onClick = view::showRain) { Text(s.rainOverBasin) }
        }
        if (down == null && state.lakeM == null) TextButton(onClick = view::followDownstream) { Text(s.whereWaterGoes) }
        TextButton(onClick = { onPin(b.highest, s.basinTop) }) { Text(s.pinTop) }
        if (down is DownstreamState.Done) down.way.path.lastOrNull()?.let { end ->
            TextButton(onClick = { onPin(end, s.waterEndLabel) }) { Text(s.pinEnd) }
        }
        ShareBasin(state, (down as? DownstreamState.Done)?.way)
    }
}

/** Share: the basin as a GeoJSON, GPX or KML file, through the platform's sharing (a download on the web). */
@Composable
private fun ShareBasin(state: BasinState.Done, down: Downstream?) {
    val platform = LocalPlatform.current
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(T.common.share) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (f in BasinFormat.entries) {
                DropdownMenuItem(
                    text = { Text(T.stats.shareBasinAs(f.extension)) },
                    onClick = {
                        open = false
                        val words = basinWords(state, down)
                        val whole = !state.capped && !state.terrainShort
                        val text = BasinFiles.write(f, state.basin, whole, down, words, nowMillis())
                        platform.shareTextFile(BasinFiles.fileName(state.basin, f), f.mimeType, text, words.name)
                    },
                )
            }
        }
    }
}

/** What a shared basin's file says: the card's figures and notes, where it's from, its parts' names. */
private fun basinWords(state: BasinState.Done, down: Downstream?): BasinWords {
    val s = T.stats
    val b = state.basin
    val km2 = b.areaM2 / 1e6
    val area = if (state.capped || state.terrainShort) s.atLeast(s.areaValue(km2)) else s.areaValue(km2)
    val lines = listOfNotNull(
        state.lakeM?.let { s.basinOfLake(Fmt.height(it)) },
        s.area(area),
        s.basinHeights(Fmt.height(b.outletHeightM), Fmt.height(b.highestM)),
        s.longestFlow(Fmt.distance(b.longestFlowM.toFloat())),
        s.meanSlope(b.meanSlopeDeg.roundToInt()),
        s.basinCapped.takeIf { state.capped },
        (state.why?.let(s::basinTerrainNotFetched) ?: s.basinTerrainShort).takeIf { state.terrainShort },
        s.basinRough.takeIf { Basins.rough(b) && state.lakeM == null },
        down?.let(::wayText),
        if (b.cellM > 50) s.basinFrom90 else s.basinFrom30,
        s.basinFileNote,
        T.map.terrainAttribution,
    )
    return BasinWords(
        name = s.basinName(area),
        description = lines,
        outlet = s.basinOutlet,
        top = s.basinTop,
        longest = s.longestFlowName,
        stream = s.streamName,
        streams = s.streamsName,
        downstream = s.whereWaterGoes,
        end = s.waterEndLabel,
        height = { s.heightAlone(Fmt.height(it)) },
    )
}

/**
 * The rain over the basin: the past day's and the next two days' (its average and its wettest
 * point's), when the most falls, the hours as bars, where it's from, and what it doesn't promise.
 */
@Composable
private fun RainSection(rain: BasinRain, radar: RadarReading?, zoneOffset: (Long) -> Int) {
    val s = T.stats
    fun mm(v: Double) = T.live.mm(Fmt.oneDecimal(v))
    fun local(millis: Long) = Instant.fromEpochMilliseconds(millis + zoneOffset(millis) * 1000L).toLocalDateTime(TimeZone.UTC)
    fun dayTime(millis: Long): String {
        val t = local(millis)
        return "${T.live.weekdays[t.date.dayOfWeek.ordinal]} ${Fmt.clock(t.hour, t.minute, null)}"
    }
    // Now, from the radar: how much of the basin, how hard.
    radar?.let { r ->
        val at = local(r.timeMillis).let { Fmt.clock(it.hour, it.minute, null) }
        val heaviest = r.maxMmPerHour
        Text(
            when {
                heaviest == null -> s.radarDry(at)
                else -> s.radarWet(at, (r.wetShare * 100).roundToInt().coerceAtLeast(1), r.snow, s.rainRate(Fmt.oneDecimal(heaviest), rateClass(heaviest)))
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Text(s.rainPast(mm(rain.pastMm), mm(rain.pastWettestMm)), style = MaterialTheme.typography.bodyMedium)
    if (rain.rainAhead) {
        Text(s.rainNext(mm(rain.nextMm), mm(rain.nextWettestMm)), style = MaterialTheme.typography.bodyMedium)
        rain.peakStartMillis?.let { t ->
            Text(s.rainPeak(dayTime(t), dayTime(t + BasinRain.PEAK_HOURS * BasinRain.HOUR_MS)), style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Text(s.rainNone, style = MaterialTheme.typography.bodyMedium)
    }
    RainBars(rain)
    Text(
        s.rainSource(rain.points) + if (radar != null) " " + s.radarSource else "",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(s.floodNote, style = MaterialTheme.typography.bodySmall)
}

/** How hard [mmPerHour] is: 0 light, 1 moderate, 2 heavy, 3 violent (the usual bounds: 2.5, 10, 50). */
private fun rateClass(mmPerHour: Double): Int = when {
    mmPerHour < 2.5 -> 0
    mmPerHour < 10 -> 1
    mmPerHour < 50 -> 2
    else -> 3
}

/**
 * The basin's average rain, hour by hour: one bar an hour on a common baseline, the past day
 * greyed and the next two in the basin's blue, a tick at now. Scaled to the wettest hour, or 2 mm
 * when none is wetter (so a drizzle doesn't look like a storm). The words above carry the numbers.
 */
@Composable
private fun RainBars(rain: BasinRain) {
    // Rain in the basin's streams' blue (the map's), readable on light and dark cards alike.
    val ahead = androidx.compose.ui.graphics.Color(0xFF42A5F5)
    val past = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val rule = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val top = maxOf(rain.hours.maxOfOrNull { it.meanMm } ?: 0.0, 2.0)
    // Time runs left to right, in Hebrew too: the labels with the bars.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Column {
        Canvas(Modifier.fillMaxWidth().height(44.dp).padding(top = 4.dp)) {
            val n = rain.hours.size.coerceAtLeast(1)
            val gap = 1.dp.toPx()
            val w = (size.width - gap * (n - 1)) / n
            val corner = CornerRadius(minOf(2.dp.toPx(), w / 2))
            for ((i, h) in rain.hours.withIndex()) {
                val bar = (h.meanMm / top * size.height).toFloat()
                if (bar <= 0f) continue
                val x = i * (w + gap)
                drawRoundRect(
                    color = if (h.timeMillis + BasinRain.HOUR_MS > rain.nowMillis) ahead else past,
                    topLeft = Offset(x, size.height - bar),
                    size = Size(w, bar),
                    cornerRadius = corner,
                )
            }
            drawLine(rule, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            val nowAt = rain.hours.indexOfFirst { it.timeMillis + BasinRain.HOUR_MS > rain.nowMillis }
            if (nowAt > 0) {
                val x = nowAt * (w + gap) - gap / 2
                drawLine(rule, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val small = MaterialTheme.typography.labelSmall
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            val nowShare = (BasinRain.PAST_HOURS.toFloat() / (BasinRain.PAST_HOURS + BasinRain.NEXT_HOURS))
            Text(T.stats.rainChartPast, style = small, color = ink, modifier = Modifier.weight(nowShare))
            Text(T.stats.rainChartNow, style = small, color = ink, modifier = Modifier.weight(1 - nowShare))
            Text(T.stats.rainChartNext, style = small, color = ink)
        }
    } }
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
