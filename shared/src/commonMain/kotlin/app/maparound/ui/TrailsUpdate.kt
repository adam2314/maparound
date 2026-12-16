package app.maparound.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.maparound.data.CatalogEntry
import app.maparound.data.CatalogSource
import app.maparound.data.LocalMap
import app.maparound.data.LocalOfflineData
import app.maparound.data.LocalPrefs
import app.maparound.data.MapAroundMaps
import app.maparound.i18n.T
import app.maparound.map.MapSurface
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The marked trails in the Topo styles come built into MapAround's maps. An installed map without
// them (an older one from mapsforge.org) leaves the online overlay (waymarkedtrails.org) to draw
// them, in its own look; where the map looks at one, MapAround's map of its region is offered.
// So with public transport (the data layer), which MapAround's maps have from their version 2.

/** MapAround's map to update an installed one to: for its marked trails, or its public transport ([forTransit]). */
internal class MapUpdate(val entry: CatalogEntry, val forTransit: Boolean) {
    val path: String get() = entry.path
}

/**
 * MapAround's map of the region the map looks at, when the map installed for it lacks what's
 * shown and MapAround has built one with it; else null. Looked for while [allowed]: for the
 * marked trails when they're drawn ([trails]), for public transport while its data layer is on.
 */
@Composable
internal fun rememberTrailsUpdate(map: MapSurface, localMaps: List<LocalMap>, allowed: Boolean, trails: Boolean): MapUpdate? {
    val catalog = LocalOfflineData.current.catalog
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val wantTrails = allowed && trails
    val wantTransit = allowed && DataView.layers.transit
    val found by produceState<MapUpdate?>(null, localMaps, wantTrails, wantTransit) {
        value = null
        if (!wantTrails && !wantTransit) return@produceState
        val regions = regionsWhenRead() ?: return@produceState
        // The installed maps of a region without what's shown, and their versions.
        val without = withContext(Dispatchers.Default) {
            localMaps.filter { !it.isWorld && regions.byFileName(it.fileName) != null }
                .associate { it.fileName to MapAroundMaps.version(it.path) }
                .filterValues { v -> (wantTrails && v < 1) || (wantTransit && v < MapAroundMaps.TRANSIT) }
        }
        if (without.isEmpty()) return@produceState
        // Each region's map in MapAround's list, once read; lists that couldn't be read, tried again later.
        val built = HashMap<String, CatalogEntry?>()
        val triedAt = HashMap<String, Long>()
        while (true) {
            val pos = map.position()
            val region = if (pos.zoom < OFFER_ZOOM) null else withContext(Dispatchers.Default) {
                regions.at(pos.lat, pos.lon).firstOrNull { it.fileName in without }
            }
            value = region?.let { r ->
                if (r.path !in built && nowMillis() - (triedAt[r.path] ?: 0L) > LIST_RETRY_MS) {
                    triedAt[r.path] = nowMillis()
                    builtMap(catalog, r.path)?.let { built[r.path] = it.getOrNull() }
                }
                built[r.path]?.let { e ->
                    when {
                        wantTrails && without.getValue(r.fileName) < 1 -> MapUpdate(e, forTransit = false)
                        // Only a map that has it: the catalog lists its public transport.
                        e.transit != null -> MapUpdate(e, forTransit = true)
                        else -> null
                    }
                }
            }
            lifecycle.delayShown(OFFER_CHECK_MS)
        }
    }
    return found
}

/** [builtIn] for the region at [path], its folder read from [catalog]; null when that can't be read. */
private suspend fun builtMap(catalog: CatalogSource, path: String): Result<CatalogEntry?>? = try {
    builtIn(catalog.list(path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }), path)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

/**
 * MapAround's own map of the region at [path] ("asia/israel-and-palestine") in its folder's
 * [entries]: a success with it, or with null when there's only mapsforge.org's (a basic map) or
 * none; null when the entries are mapsforge.org's list alone (MapAround's couldn't be read: its
 * maps and the basic ones merged in have addresses, mapsforge.org's own list hasn't).
 */
internal fun builtIn(entries: List<CatalogEntry>, path: String): Result<CatalogEntry?>? {
    if (entries.none { it.url != null }) return null
    val entry = entries.firstOrNull { it.path == "$path.map" }
    return Result.success(entry?.takeIf { !it.basic && it.url != null })
}

/** "No marked trails in this map" (or public transport): MapAround's map to update to, one tap; or not now. */
@Composable
internal fun TrailsUpdateCard(modifier: Modifier, update: MapUpdate, onMessage: (String) -> Unit, onDone: () -> Unit) {
    val entry = update.entry
    val offline = LocalOfflineData.current
    val wifiOnly by LocalPrefs.current.wifiOnly.collectAsState()
    ElevatedCard(modifier) {
        Row(Modifier.padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (update.forTransit) T.map.noTransitInMap else T.map.noTrailsInMap, style = MaterialTheme.typography.titleSmall)
                val size = entry.sizeLabel?.let { "${it}B" }
                Text(
                    if (update.forTransit) T.map.transitInUpdate(entry.title, size) else T.map.trailsInUpdate(entry.title, size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = {
                // The card's size is the confirmation the Offline screen asks for big maps.
                onMessage(offline.downloads.enqueue(entry, offline.catalog.urlFor(entry), wifiOnly) ?: T.offline.downloadingMap(entry.title))
                onDone()
            }) { Text(T.offline.update) }
            Tip(T.common.notNow) { IconButton(onClick = onDone) { Icon(Icons.Filled.Close, contentDescription = T.common.notNow) } }
        }
    }
}

/** A list that couldn't be read is tried again after this long. */
private const val LIST_RETRY_MS = 60_000L
