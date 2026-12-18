package app.maparound.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.map.MapSurface
import app.maparound.map.maplibre.MapStyle
import app.maparound.stats.Antennas
import app.maparound.stats.StatsData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

// Israel's cell sites (Layers → Data → Cellular): on the map by network, and a tapped one's card.

/**
 * While [on]: Israel's cell sites read ([StatsData.loadAntennas], kept a week) and on [map], one
 * dot each in its network's colour, without the networks the legend took off.
 */
@Composable
internal fun AntennasEffect(map: MapSurface, stats: StatsData?, on: Boolean) {
    val sites by (stats?.antennas ?: remember { MutableStateFlow(null) }).collectAsState()
    LaunchedEffect(stats, on) { if (on) stats?.loadAntennas() }
    LaunchedEffect(on, sites) { DataView.antennas = if (on) sites else null }
    LaunchedEffect(on, sites, DataView.hiddenAntennas) {
        val list = sites
        val hidden = DataView.hiddenAntennas
        map.setDataPoints(
            MapStyle.DATA_ANTENNAS,
            if (on && list != null) withContext(Dispatchers.Default) { Antennas.geoJson(list, hidden) } else null,
        )
    }
}

/** The site a tap key ([Antennas.TAP]) is for, while the layer's on. */
private fun siteOf(key: String): Antennas.Site? =
    key.removePrefix(Antennas.TAP).toLongOrNull()?.let { id -> DataView.antennas?.firstOrNull { it.id == id } }

/** The data drawer folded on a tapped site: its network, and what it is. */
internal fun antennaSummary(key: String): Pair<String, String?>? =
    siteOf(key)?.let { T.live.networks[it.network.ordinal] to T.live.antennaKind(it) }

/**
 * A tapped cell site ([key]): its network and what it is, the generations it serves, where it
 * is, its operating permit (and its PDF) and the most radiation measured round it.
 */
@Composable
internal fun AntennaCard(key: String, onClose: () -> Unit) {
    val s = siteOf(key) ?: return
    val l = T.live
    val platform = LocalPlatform.current
    DataCardFrame {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 8.dp)) {
            CardTitle(l.networks[s.network.ordinal], l.antennaKind(s), onClose)
            val facts = listOfNotNull(
                s.generations.takeIf { it.isNotEmpty() }?.let { g -> l.serves(g.sortedDescending().joinToString(" · ") { "${it}G" }) },
                when {
                    s.address.isEmpty() -> s.city
                    s.city.isEmpty() || s.city in s.address -> s.address
                    else -> "${s.address}, ${s.city}"
                }.takeIf { it.isNotEmpty() },
                s.number.takeIf { it.isNotEmpty() }?.let(l::site),
                s.permitted?.let { l.operatingPermit(Fmt.day(it, withYear = true)) },
                s.radiationPercent?.let { l.radiation(Fmt.oneDecimal(it) + "%") },
            )
            for (f in facts) Text(f, style = MaterialTheme.typography.bodyMedium)
            Small(l.antennasCredit, Modifier.padding(top = 6.dp, end = 12.dp))
            s.permitUrl?.let { url -> TextButton(onClick = { platform.openUrl(url) }) { Text(l.openPermit) } }
        }
    }
}
