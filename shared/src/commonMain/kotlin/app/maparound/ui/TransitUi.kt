package app.maparound.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.maparound.data.LocalOfflineData
import app.maparound.i18n.T
import app.maparound.i18n.ltr
import app.maparound.map.MapSurface
import app.maparound.map.maplibre.MapStyle
import app.maparound.map.maplibre.TransitStyle
import app.maparound.routing.GeoPoint
import app.maparound.stats.Transit
import app.maparound.stats.TransitFiles
import app.maparound.stats.TransitFeeds
import app.maparound.stats.TransitLine
import app.maparound.stats.TransitPick
import app.maparound.stats.TransitPlace
import app.maparound.stats.TransitShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// What's tapped on the public transport layer: a stop (its lines), a street (the lines along it) or
// a line (its directions, operator and network; picked out on the map with its stops). The lines'
// details come from their map's side file (TransitFiles).

/** The card for a public transport key ([Transit.TAP]…): a tapped place, or a line. */
@Composable
internal fun TransitCard(key: String, map: MapSurface, onSelect: (String) -> Unit, onClose: () -> Unit) {
    val pick = Transit.lineOf(key)
    if (pick != null) {
        LineCard(pick, map, onClose = {
            // Back to the stop or street it was picked from.
            val back = transitBack
            transitBack = null
            if (back != null) onSelect(back) else onClose()
        })
    } else {
        Transit.placeOf(key)?.let { PlaceCard(key, it, map, onSelect, onClose) }
    }
}

/** Where a line's card was opened from (a stop's or a street's), for its close to go back to. */
private var transitBack by mutableStateOf<String?>(null)

/** The last place looked at, kept: back from a line's card, the map may have moved off it. */
private var lastPlace: Pair<String, TransitPlace>? = null

/** The line whose card is open, for [transitSummary]. */
private var shownLine by mutableStateOf<Pair<TransitPick, TransitLine>?>(null)

/** The data's drawer folded on a public transport card: the stop's name or the line's number, and its mode or name. */
internal fun transitSummary(key: String): Pair<String, String?> {
    val l = T.live
    Transit.lineOf(key)?.let { pick ->
        val line = shownLine?.takeIf { it.first == pick }?.second ?: return l.transitLine to null
        return lineTitle(line) to line.name
    }
    val stop = lastPlace?.takeIf { it.first == key }?.second?.stop ?: return l.transit to null
    return (stop.name ?: l.transitStop) to modeName(stop.mode)
}

@Composable
private fun PlaceCard(key: String, at: GeoPoint, map: MapSurface, onSelect: (String) -> Unit, onClose: () -> Unit) {
    val l = T.live
    // What the map draws there; looked at again a moment later while it has nothing (a link opened, the map still drawing).
    val place by produceState(lastPlace?.takeIf { it.first == key }?.second, key) {
        if (value != null) return@produceState
        repeat(4) {
            val p = Transit.placeFrom(map.featuresAt(at, Transit.TAP_RADIUS_DP), MapStyle.DATA_TRANSIT)
            if (!p.isEmpty) {
                value = p
                lastPlace = key to p
                return@produceState
            }
            delay(1_500)
        }
        onClose()
    }
    val p = place ?: return
    val stop = p.stop
    val picks = stop?.ids?.map { TransitPick(stop.map, it) } ?: p.lines
    val details = rememberTransitLines(picks.map { it.map }.toSet())
    // In the side file's order: trains first, then by number.
    val lines = details?.let { d -> picks.mapNotNull { pk -> d[pk.map]?.get(pk.id)?.let { pk to it } } }.orEmpty()
        .sortedWith(compareBy({ it.first.map }, { it.first.id.length }, { it.first.id }))
    // A street with one line: its card straight away.
    LaunchedEffect(p, lines.size) {
        if (stop == null && picks.size == 1 && lines.size == 1) {
            transitBack = null
            onSelect(Transit.lineKey(picks[0]))
        }
    }
    DataCardFrame {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 10.dp)) {
            if (stop != null) {
                CardTitle(stop.name ?: l.transitStop, listOfNotNull(modeName(stop.mode), stop.code?.let(::ltr)).joinToString(" · "), onClose)
            } else {
                CardTitle(l.transitLinesHere, null, onClose)
            }
            when {
                lines.isNotEmpty() -> {
                    LineChips(lines.map { it.second }) { i ->
                        transitBack = key
                        onSelect(Transit.lineKey(lines[i].first))
                    }
                    Small(l.transitTapLine, Modifier.padding(top = 6.dp, end = 12.dp))
                }
                details == null -> Unit // still reading
                else -> {
                    // No side file: the numbers the map shows.
                    val refs = stop?.refs?.let(::listOf) ?: p.refs
                    if (refs.isNotEmpty()) Text(refs.joinToString(" · ") { ltr(it) }, style = MaterialTheme.typography.bodyMedium)
                    Small(if (LocalOfflineData.current.sideFiles) l.transitNoDetails else l.transitNoDetailsWeb, Modifier.padding(top = 6.dp, end = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun LineCard(pick: TransitPick, map: MapSurface, onClose: () -> Unit) {
    val l = T.live
    val details = rememberTransitLines(setOf(pick.map))
    val line = details?.get(pick.map)?.get(pick.id)
    // Picked out on the map while the card is open.
    val colour = line?.let(::styleColour)
    DisposableEffect(pick, colour) {
        DataView.transitPick = pick
        DataView.transitPickColour = colour
        shownLine = line?.let { pick to it }
        onDispose {
            if (DataView.transitPick == pick) {
                DataView.transitPick = null
                DataView.transitPickColour = null
                shownLine = null
            }
        }
    }
    // The whole line in view, where it's drawn there. A bus line further out than its tiles have
    // buses (zoom 12; its stops 14) is drawn from its timetable's file, or read from its map by the
    // tile service (a streamed map's only when it's small): the map moves out to it once it is. On
    // a phone the card covers the map's bottom half: the area fitted reaches as far again south.
    val big = LocalBigScreen.current
    LaunchedEffect(pick, line != null) {
        val b = line?.bbox
        fun fit() {
            if (b == null) return
            val below = if (big) emptyList() else listOf(GeoPoint(b[0] - (b[2] - b[0]), (b[1] + b[3]) / 2))
            map.showPoints(listOf(GeoPoint(b[0], b[1]), GeoPoint(b[2], b[3])) + below)
        }
        val feed = TransitFeeds.current?.takeIf { it.map == pick.map }
        val far = line != null && line.mode in TransitShape.FAR_MODES
        val near = b != null && b[2] - b[0] < BUS_FIT_DEG && (b[3] - b[1]) * kotlin.math.cos(b[0] * kotlin.math.PI / 180) < BUS_FIT_DEG
        if (!far || near) fit()
        val json = when {
            feed != null -> withContext(Dispatchers.Default) { feed.lineGeoJson(pick.id, TransitFeeds.today()) }
            far && b != null -> TransitShape.source?.invoke(TransitShape.path(pick.map, pick.id, b))?.decodeToString()
            else -> null
        }
        map.setDataPoints(MapStyle.DATA_TRANSIT_PICK, json)
        if (far && !near && json != null) fit()
    }
    DisposableEffect(pick) { onDispose { map.setDataPoints(MapStyle.DATA_TRANSIT_PICK, null) } }
    val platform = LocalPlatform.current
    DataCardFrame {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 8.dp)) {
            if (line == null) {
                CardTitle(l.transitLine, null, onClose)
                if (details != null) Small(if (LocalOfflineData.current.sideFiles) l.transitNoDetails else l.transitNoDetailsWeb, Modifier.padding(top = 4.dp, end = 12.dp))
                return@Column
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.padding(top = 8.dp, end = 10.dp)) { Badge(line) }
                Column(Modifier.weight(1f)) {
                    CardTitle(lineTitle(line), line.name, onClose)
                }
            }
            for (d in Transit.directions(line).take(MAX_DIRECTIONS)) Text(d, style = MaterialTheme.typography.bodyMedium)
            line.network?.let { Small(it, Modifier.padding(top = 4.dp, end = 12.dp)) }
            Transit.osmUrl(line)?.let { url -> TextButton(onClick = { platform.openUrl(url) }) { Text(l.openInOsm) } }
        }
    }
}

/** The lines' numbers in their colours; a tap gives the line's place in [lines]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineChips(lines: List<TransitLine>, onTap: (Int) -> Unit) {
    FlowRow(Modifier.padding(top = 6.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEachIndexed { i, line -> Box(Modifier.clickable { onTap(i) }) { Badge(line) } }
    }
}

/** A line's number (else its name) on its colour. */
@Composable
private fun Badge(line: TransitLine) {
    Box(Modifier.widthIn(min = 36.dp).clip(RoundedCornerShape(6.dp)).background(composeColour(line)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(ltr(line.ref ?: line.name ?: "?"), color = textOn(composeColour(line)), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** The lines of the maps named [maps], each map's by id, as read; null while they're being read. */
@Composable
private fun rememberTransitLines(maps: Set<String>): Map<String, Map<String, TransitLine>>? {
    val offline = LocalOfflineData.current
    val installed by offline.maps.files.collectAsState()
    val streamed = offline.streamed?.collectAsState()?.value.orEmpty()
    val got by produceState<Map<String, Map<String, TransitLine>>?>(null, maps, installed, streamed) {
        value = maps.mapNotNull { m -> TransitFiles.lines(m, installed, streamed, offline.catalog, offline.sideFiles)?.let { m to it } }.toMap()
    }
    return got
}

/** A line's card's title: its mode, number and operator ("Bus 149 · Metropoline"). */
private fun lineTitle(line: TransitLine): String {
    val head = listOfNotNull(modeName(line.mode), line.ref?.let(::ltr)).joinToString(" ").ifEmpty { T.live.transitLine }
    return line.operator?.let { "$head · $it" } ?: head
}

private fun modeName(mode: String): String? =
    TransitStyle.MODES.indexOfFirst { it.first == mode }.takeIf { it >= 0 }?.let { T.live.transitModes.getOrNull(it) }

/** The line's colour as the map draws it ("#rrggbb"): its own when it's one the map can read, else its mode's. */
internal fun styleColour(line: TransitLine): String = line.colour?.let(::parseColour)?.let { rgb ->
    "#" + rgb.toString(16).padStart(6, '0')
} ?: TransitStyle.colourOf(line.mode)

private fun composeColour(line: TransitLine): Color = Color(0xFF000000 or styleColour(line).removePrefix("#").toLong(16))

/** White on a dark colour, near black on a light one (a yellow line). */
private fun textOn(c: Color): Color = if (0.299 * c.red + 0.587 * c.green + 0.114 * c.blue > 0.65) Color(0xFF212121) else Color.White

/** OpenStreetMap's `colour`: "#rrggbb", "#rgb" or a few names; null otherwise. */
internal fun parseColour(s: String): Long? {
    val c = s.trim().lowercase()
    NAMED[c]?.let { return it }
    val h = c.removePrefix("#")
    if (h.any { it !in "0123456789abcdef" }) return null
    return when (h.length) {
        6 -> h.toLong(16)
        3 -> h.map { "$it$it" }.joinToString("").toLong(16)
        else -> null
    }
}

private val NAMED = mapOf(
    "red" to 0xFF0000L, "green" to 0x008000L, "blue" to 0x0000FFL, "yellow" to 0xFFFF00L, "orange" to 0xFFA500L,
    "purple" to 0x800080L, "brown" to 0xA52A2AL, "grey" to 0x808080L, "gray" to 0x808080L, "black" to 0x000000L,
    "pink" to 0xFFC0CBL, "white" to 0xFFFFFFL, "cyan" to 0x00FFFFL, "magenta" to 0xFF00FFL, "lime" to 0x00FF00L,
    "navy" to 0x000080L, "maroon" to 0x800000L, "olive" to 0x808000L, "teal" to 0x008080L, "silver" to 0xC0C0C0L,
)

/**
 * A bus line's extent (degrees, about 8 km) the map moves to show right away: the tiles have buses
 * from zoom 12. A bigger one once it's drawn further out (TransitShape).
 */
private const val BUS_FIT_DEG = 0.075

/** Directions shown on a line's card (a line can have a dozen variants). */
private const val MAX_DIRECTIONS = 6
