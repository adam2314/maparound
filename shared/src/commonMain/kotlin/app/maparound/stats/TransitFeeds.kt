package app.maparound.stats

import app.maparound.tools.MapGrid
import app.maparound.shared.crypto.PureCrypto
import app.maparound.shared.fileSystem
import app.maparound.shared.gunzip
import app.maparound.shared.net.httpGetAsync
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okio.Path.Companion.toPath

/**
 * Israel's buses from the Ministry of Transport's timetable ([TransitFeed]), which my-pipeline's
 * nightly job (transit.yml) publishes: fetched when the map looks at Israel with public transport
 * on ([ensure]), checked for a newer one every few hours, and kept for when there's no signal.
 */
object TransitFeeds {
    /** Its tiles' map, and its lines' in the cards ([TransitPick.map]). */
    const val ISRAEL = "gtfs:israel"

    /** Where the map has to look for it to be fetched (as the live buses'). */
    val AREA: MapGrid.View = Buses.AREA

    /** Where the job publishes it: manifest.json, and the file that names. */
    private const val BASE = "https://raw.githubusercontent.com/adam2314/my-pipeline/transit/"
    private const val FILE = "israel.transit.json.gz"
    private const val MANIFEST = "manifest.json"

    /** Its days start at midnight in Israel, as transit_il.py has them (UTC+2). */
    private const val OFFSET_MS = 2 * 3_600_000L

    /** How often a newer one is looked for, and how soon again after a failure. */
    private const val CHECK_MS = 6 * 3_600_000L
    private const val RETRY_MS = 60_000L

    sealed interface Status {
        /** Not asked for yet. */
        data object None : Status

        /** Being fetched ([sizeBytes] when known) or read. */
        data class Getting(val sizeBytes: Long?) : Status

        /** Drawn: the timetable published at [made] ("2026-12-16T19:34"). */
        data class Shown(val made: String) : Status

        /** Couldn't be fetched, and there's none kept. */
        data object Failed : Status
    }

    /** Where it's kept: set by the platform at start; null: fetched each time the app runs. */
    var dir: String? = null

    /** The web: the feed's JSON for the tile worker, which makes the tiles there. Called before [status] says it's shown. */
    var onLoaded: ((ByteArray) -> Unit)? = null

    /** The feed the tiles draw; null: none yet. */
    @kotlin.concurrent.Volatile
    var current: TransitFeed? = null
        private set

    private val state = MutableStateFlow<Status>(Status.None)
    val status: StateFlow<Status> get() = state

    private val lock = Mutex()
    private var checkedAt = 0L
    private var keptSha: String? = null

    /** Today in [current]'s timetable; null without one, or outside its days (all its routes are drawn then). */
    fun today(): Int? = current?.dayOf(((nowMillis() + OFFSET_MS) / 86_400_000L).toInt())

    /** In the public transport tiles' addresses: the feed and its day; empty without one. */
    fun tileKey(): String = current?.let { "-b${it.key}.${today() ?: "a"}" }.orEmpty()

    /** Reads the kept feed, else fetches it; and looks for a newer one every few hours. */
    suspend fun ensure() {
        lock.withLock {
            try {
                if (current == null) readKept()
                val wait = if (current == null && state.value == Status.Failed) RETRY_MS else CHECK_MS
                if (nowMillis() - checkedAt >= wait) fetch()
            } finally {
                // Taken off half way: as it was.
                if (state.value is Status.Getting) state.value = current?.let { Status.Shown(it.made) } ?: Status.None
            }
        }
    }

    private suspend fun readKept() {
        val d = dir ?: return
        val file = "$d/$FILE".toPath()
        val ok = runCatching {
            if (!withContext(Dispatchers.Default) { fileSystem.exists(file) }) return
            state.value = Status.Getting(null)
            val gz = withContext(Dispatchers.Default) { fileSystem.read(file) { readByteArray() } }
            val json = gunzip(gz)
            val feed = withContext(Dispatchers.Default) { TransitFeed.parse(ISRAEL, json) } ?: return@runCatching false
            keptSha = withContext(Dispatchers.Default) {
                runCatching { Manifest.parse(fileSystem.read("$d/$MANIFEST".toPath()) { readUtf8() })?.sha256 }.getOrNull()
            }
            use(feed, json)
            true
        }.getOrDefault(false)
        if (!ok) withContext(Dispatchers.Default) { runCatching { fileSystem.delete(file) } }
    }

    private suspend fun fetch() {
        checkedAt = nowMillis()
        try {
            val text = httpGetAsync(BASE + MANIFEST, 20_000).decodeToString()
            val manifest = Manifest.parse(text) ?: error("manifest")
            // A newer format, for a newer app: the maps' lines meanwhile.
            if (manifest.version != 1L) return
            if (current != null && manifest.sha256 == keptSha) return
            state.value = Status.Getting(manifest.size)
            val gz = httpGetAsync(BASE + manifest.file, 120_000)
            val sha = withContext(Dispatchers.Default) { hexOf(PureCrypto.sha256(gz)) }
            if (sha != manifest.sha256) error("sha256")
            val json = gunzip(gz)
            val feed = withContext(Dispatchers.Default) { TransitFeed.parse(ISRAEL, json) } ?: error("feed")
            dir?.let { d ->
                withContext(Dispatchers.Default) {
                    runCatching {
                        fileSystem.createDirectories(d.toPath())
                        val part = "$d/$FILE.part".toPath()
                        fileSystem.write(part) { write(gz) }
                        fileSystem.atomicMove(part, "$d/$FILE".toPath())
                        fileSystem.write("$d/$MANIFEST".toPath()) { writeUtf8(text) }
                    }
                }
            }
            keptSha = manifest.sha256
            use(feed, json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (current == null) state.value = Status.Failed
        }
    }

    /** A timetable's JSON from elsewhere (the web's tile worker gets the page's): drawn from now on. */
    fun take(json: ByteArray): Boolean {
        current = TransitFeed.parse(ISRAEL, json) ?: return false
        return true
    }

    /** No timetable drawn (for tests). */
    internal fun forget() {
        current = null
    }

    private fun use(feed: TransitFeed, json: ByteArray) {
        current = feed
        // The worker has it before tiles with its key are asked for.
        onLoaded?.invoke(json)
        state.value = Status.Shown(feed.made)
    }

    /** The job's manifest.json: the feed's format, file, size and sha256. */
    private class Manifest(val version: Long, val file: String, val size: Long?, val sha256: String) {
        companion object {
            fun parse(text: String): Manifest? = runCatching {
                val o = Json.parseToJsonElement(text) as JsonObject
                fun s(k: String) = (o[k] as? JsonPrimitive)?.content
                val file = s("file")?.takeIf { it.isNotEmpty() && '/' !in it && ".." !in it } ?: return null
                Manifest((o["version"] as? JsonPrimitive)?.longOrNull ?: return null, file, (o["size"] as? JsonPrimitive)?.longOrNull, s("sha256")?.lowercase() ?: return null)
            }.getOrNull()
        }
    }

    private fun hexOf(b: ByteArray): String = b.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}
