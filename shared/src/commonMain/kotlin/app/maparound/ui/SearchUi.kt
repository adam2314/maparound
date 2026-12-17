package app.maparound.ui

import app.maparound.sources.Sources
import app.maparound.sources.SourceKind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.routing.Geo
import app.maparound.routing.GeoPoint
import app.maparound.search.SearchEngine
import app.maparound.search.SearchMerge
import app.maparound.search.SearchResult
import app.maparound.shared.util.nowMillis
import app.maparound.sensors.GeoFix
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Search over the map: your places, coordinates and the offline maps as you type; OpenStreetMap
 * online too once typing pauses (Photon, which is made for that: at most one request every
 * [SUGGEST_GAP_MS], each query once), and on pressing search (every server in turn, Nominatim
 * included). One list, best first ([SearchMerge]).
 */
@Composable
fun SearchOverlay(mapCenter: GeoPoint, myLocation: GeoFix?, onPick: (SearchResult) -> Unit, onClose: () -> Unit) {
    PlatformBackHandler(onBack = onClose)
    val searcher = LocalSearcher.current
    var query by rememberSaveable { mutableStateOf("") }
    var quick by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var offline by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var online by remember { mutableStateOf<List<SearchResult>?>(null) }
    var offlineBusy by remember { mutableStateOf(false) }
    var onlineBusy by remember { mutableStateOf(false) }
    var typingBusy by remember { mutableStateOf(false) }
    // What was found online while typing, by query (back to an earlier one: no new request); when it last asked.
    val typed = remember { HashMap<String, List<SearchResult>>() }
    val lastAsked = remember { longArrayOf(0L) }
    var onlineError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var onlineJob by remember { mutableStateOf<Job?>(null) }
    val focus = remember { FocusRequester() }
    val me = myLocation?.let { GeoPoint(it.lat, it.lon) }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        online = null
        onlineError = null
        onlineJob?.cancel()
        quick = if (query.isBlank()) emptyList() else searcher.quick(query, mapCenter)
        offline = emptyList()
        val q = query.trim()
        if (q.length < 2) return@LaunchedEffect
        typed[q]?.let { online = it }
        delay(350) // wait for typing to pause
        if (online == null && q.length >= SearchEngine.SUGGEST_FROM && !Sources.isOff(SourceKind.SEARCH)) {
            launch {
                delay(SUGGEST_PAUSE_MS - 350)
                delay((lastAsked[0] + SUGGEST_GAP_MS - nowMillis()).coerceAtLeast(0))
                lastAsked[0] = nowMillis()
                typingBusy = true
                try {
                    // Quietly nothing on errors (no connection, the server busy): pressing search still tries.
                    val found = try {
                        searcher.suggest(q, mapCenter)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    if (found != null) {
                        typed[q] = found
                        if (online == null) online = found
                    }
                } finally {
                    typingBusy = false
                }
            }
        }
        offlineBusy = true
        val ctx = coroutineContext
        offline = withContext(Dispatchers.Default) { searcher.offline(query, mapCenter, isActive = { ctx.isActive }) }
        offlineBusy = false
    }

    fun searchOnline() {
        if (query.trim().length < 2 || Sources.isOff(SourceKind.SEARCH)) return
        onlineJob?.cancel()
        onlineJob = scope.launch {
            onlineBusy = true
            onlineError = null
            val r = withContext(Dispatchers.Default) { runCatching { searcher.online(query, mapCenter) } }
            online = r.getOrNull()
            onlineError = r.exceptionOrNull()?.let { T.poi.onlineSearchFailed }
            onlineBusy = false
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Tip(T.poi.closeSearch) { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = T.poi.closeSearch) } }
                OutlinedTextField(
                    query, { query = it },
                    placeholder = { Text(T.poi.searchHint) },
                    singleLine = true,
                    trailingIcon = {
                        if (query.isNotEmpty()) Tip(T.poi.clearSearch) { IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = T.poi.clearSearch) } }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { searchOnline() }),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
            }
            if (offlineBusy || onlineBusy || typingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            // Nearest first from you, as the rows' distances are, unless the map is far from you
            // (looking somewhere else): then from its middle, where the offline maps were searched.
            val from = me?.takeIf { Geo.distance(it, mapCenter) < RANK_FROM_ME_M } ?: mapCenter
            val results = remember(quick, offline, online, from) {
                SearchMerge.merge(listOf(quick, offline, online.orEmpty()), from, RESULTS)
            }
            // Each row by what it is: re-ranked as more is typed, the rows move rather than all
            // being drawn again (docs/PERFORMANCE_PLAN.md).
            val keys = remember(results) { resultKeys(results) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(results, key = { i, _ -> keys[i] }) { _, r -> ResultRow(r, me ?: mapCenter, onPick) }
                if (query.trim().length >= 2) {
                    if (!offlineBusy && offline.isEmpty() && quick.isEmpty() && online.isNullOrEmpty()) {
                        item {
                            Text(
                                T.poi.nothingNearby,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    if (online == null && !onlineBusy && !typingBusy && !Sources.isOff(SourceKind.SEARCH)) {
                        item {
                            ListItem(
                                modifier = Modifier.clickable { searchOnline() },
                                leadingContent = { Icon(Icons.Filled.Public, contentDescription = null) },
                                headlineContent = { Text(T.poi.searchOnlineFor(query.trim())) },
                                supportingContent = { Text(onlineError ?: T.poi.searchOnlineWhere) },
                            )
                        }
                    } else if (online?.isEmpty() == true) {
                        item { Text(T.poi.nothingFoundOnline, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
}

/** Online results while typing: this long after the last key, and this long after the last request at least. */
private const val SUGGEST_PAUSE_MS = 700L
private const val SUGGEST_GAP_MS = 1_500L

/** At most this many results in the list. */
private const val RESULTS = 60

/** The map's middle this close to you: results ranked by their distance from you. */
private const val RANK_FROM_ME_M = 20_000.0

@Composable
private fun ResultRow(r: SearchResult, from: GeoPoint, onPick: (SearchResult) -> Unit) {
    val d = Geo.distance(from, r.point)
    ListItem(
        modifier = Modifier.clickable { onPick(r) },
        leadingContent = {
            Icon(
                when (r.source) {
                    SearchResult.Source.COORDINATES -> Icons.Filled.MyLocation
                    SearchResult.Source.PLACES -> Icons.Filled.Bookmark
                    SearchResult.Source.MAP -> Icons.Filled.Map
                    SearchResult.Source.ONLINE -> Icons.Filled.Search
                },
                contentDescription = null,
            )
        },
        headlineContent = { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(listOf(r.detail, Fmt.distance(d.toFloat())).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
    )
}

/** A key for each of [results], unique (a second one alike gets "#2"…), the same for the same result. */
internal fun resultKeys(results: List<app.maparound.search.SearchResult>): List<String> {
    val seen = HashMap<String, Int>()
    return results.map { r ->
        val base = "${r.source}|${r.placeId.orEmpty()}|${r.name}|${r.lat}|${r.lon}"
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        if (n == 1) base else "$base#$n"
    }
}
