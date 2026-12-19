package app.maparound.stats

import app.maparound.data.CatalogSource
import app.maparound.data.LocalMap
import app.maparound.data.MapAroundMaps
import app.maparound.map.MapFeature
import app.maparound.map.MapRegions
import app.maparound.map.RemoteMap
import app.maparound.routing.GeoPoint
import app.maparound.shared.crypto.PureCrypto
import app.maparound.shared.fileSystem
import app.maparound.shared.util.Caches
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.shared.net.httpGetAsync
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okio.Path.Companion.toPath

// Public transport's details, for what's tapped on its data layer: the side file next to each of
// MapAround's maps (`<map>.transit.json`, my-pipeline's maps.py), with each line's number, name,
// colour, operator, network and routes. The tiles' lines and stops carry their lines' places in it
// (`pt_ids`) and their map's name (MapsforgeToMvt.TRANSIT_MAP). Plain Kotlin but the files.

/** A line of a map: its map's name ("asia__israel-and-palestine") and its place in its side file. */
data class TransitPick(val map: String, val id: String)

/** What the public transport layer shows: the modes taken off, and the line picked, in its colour. */
data class TransitShown(val hidden: Set<String> = emptySet(), val line: TransitPick? = null, val colour: String? = null)

/**
 * A route of a line (one direction, or a variant): as OpenStreetMap has it ([osm]: its relation),
 * or as a timetable has it ([TransitFeed]: its ends' towns, and its route id there, [gtfs]).
 */
data class TransitRoute(
    val osm: Long?,
    val name: String?,
    val from: String?,
    val to: String?,
    val fromTown: String? = null,
    val toTown: String? = null,
    val gtfs: String? = null,
)

/** A line, from its map's side file. */
data class TransitLine(
    val id: String,
    /** "train", "subway", "light_rail", "tram", "ferry" or "bus" (TransitStyle.MODES). */
    val mode: String,
    val ref: String?,
    val name: String?,
    val colour: String?,
    val operator: String?,
    val network: String?,
    val routes: List<TransitRoute>,
    /** South, west, north, east; null when its map holds none of it. */
    val bbox: List<Double>?,
)

/** A stop under a tap: its name and code, and its lines (their places in [map]'s side file). */
data class TransitStop(val map: String, val name: String?, val code: String?, val mode: String, val ids: List<String>, val refs: String?)

/** What's under a tap: the nearest stop, and the lines of the streets there (with their numbers as shown). */
data class TransitPlace(val stop: TransitStop?, val lines: List<TransitPick>, val refs: List<String>) {
    val isEmpty: Boolean get() = stop == null && lines.isEmpty()
}

object Transit {
    /** The tiles' tap key, and a tapped place's: "data:t:@32.08,34.78". */
    const val TAP = "data:t:"

    /** A line's key: "data:t:l:<map>:<id>". */
    const val LINE = "data:t:l:"

    /** How far round a tap its lines and stops are looked for, dp. */
    const val TAP_RADIUS_DP = 14.0

    fun placeKey(lat: Double, lon: Double): String = "$TAP@${r5(lat)},${r5(lon)}"

    fun placeOf(key: String): GeoPoint? {
        if (!key.startsWith("$TAP@")) return null
        val (a, b) = key.removePrefix("$TAP@").split(',').takeIf { it.size == 2 } ?: return null
        return GeoPoint(a.toDoubleOrNull() ?: return null, b.toDoubleOrNull() ?: return null)
    }

    fun lineKey(pick: TransitPick): String = "$LINE${pick.map}:${pick.id}"

    fun lineOf(key: String): TransitPick? {
        if (!key.startsWith(LINE)) return null
        val rest = key.removePrefix(LINE)
        val i = rest.lastIndexOf(':')
        if (i <= 0 || i == rest.length - 1) return null
        return TransitPick(rest.substring(0, i), rest.substring(i + 1))
    }

    /** The lines and stops under a tap ([features]: the map's, topmost first), from the transit tiles. */
    fun placeFrom(features: List<MapFeature>, source: String): TransitPlace {
        val mine = features.filter { it.source == source }
        val stop = mine.firstOrNull { it.sourceLayer == MapsforgeToMvt.TRANSIT_STOPS && it.props[MfSelector.TRANSIT_STOP] != null }?.let { f ->
            TransitStop(
                map = f.props[MapsforgeToMvt.TRANSIT_MAP].orEmpty(),
                name = f.props["pt_name"],
                code = f.props["pt_code"],
                mode = f.props[MfSelector.TRANSIT_STOP].orEmpty(),
                ids = ids(f.props["pt_ids"]).ifEmpty { feedIds(f) },
                refs = f.props[MapsforgeToMvt.TRANSIT_LABEL],
            )
        }
        val lines = LinkedHashSet<TransitPick>()
        val refs = LinkedHashSet<String>()
        for (f in mine) {
            if (f.sourceLayer != MapsforgeToMvt.TRANSIT_LINES) continue
            val map = f.props[MapsforgeToMvt.TRANSIT_MAP] ?: continue
            for (id in ids(f.props["pt_ids"]).ifEmpty { feedIds(f) }) lines += TransitPick(map, id)
            f.props[MapsforgeToMvt.TRANSIT_LABEL]?.let { refs += it }
        }
        return TransitPlace(stop, lines.toList(), refs.toList())
    }

    private fun ids(s: String?): List<String> = s?.split(';')?.filter { it.isNotEmpty() }.orEmpty()

    /** A timetable's line copy's or stop's lines running today, from its set (TransitFeed). */
    private fun feedIds(f: MapFeature): List<String> {
        val set = f.props[MapsforgeToMvt.TRANSIT_SET]?.toIntOrNull() ?: return emptyList()
        val feed = TransitFeeds.current?.takeIf { it.map == f.props[MapsforgeToMvt.TRANSIT_MAP] } ?: return emptyList()
        return feed.linesOf(set, TransitFeeds.today())
    }

    /** A map's side file (version 1), its lines by id; null when it isn't one. */
    fun parse(json: String): Map<String, TransitLine>? = runCatching {
        val root = Json.parseToJsonElement(json) as JsonObject
        if ((root["version"] as? JsonPrimitive)?.longOrNull != 1L) return null
        (root["lines"] as JsonArray).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String, from: JsonObject = o) = (from[k] as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }
            val id = s("id") ?: return@mapNotNull null
            TransitLine(
                id = id,
                mode = s("mode") ?: return@mapNotNull null,
                ref = s("ref"),
                name = s("name"),
                colour = s("colour"),
                operator = s("operator"),
                network = s("network"),
                routes = (o["routes"] as? JsonArray).orEmpty().mapNotNull { r ->
                    val ro = r as? JsonObject ?: return@mapNotNull null
                    TransitRoute((ro["osm"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null, s("name", ro), s("from", ro), s("to", ro))
                },
                bbox = (o["bbox"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }?.takeIf { it.size == 4 },
            )
        }.associateBy { it.id }
    }.getOrNull()

    /**
     * A route's directions, each once: "Nahariya → Be'er Sheva"; a timetable's with their towns
     * when it goes from one to another ("Ayalon Mall, Bnei Brak → Binyanei HaUma, Jerusalem").
     */
    fun directions(line: TransitLine): List<String> =
        line.routes.mapNotNull { r ->
            when {
                r.from == null || r.to == null -> r.name
                r.fromTown != null && r.toTown != null && r.fromTown != r.toTown -> "${r.from}, ${r.fromTown} → ${r.to}, ${r.toTown}"
                else -> "${r.from} → ${r.to}"
            }
        }.distinct()

    /** The line's OpenStreetMap page (its first route there); null for a timetable's line. */
    fun osmUrl(line: TransitLine): String? = line.routes.firstNotNullOfOrNull { it.osm }?.let { "https://www.openstreetmap.org/relation/$it" }

    private fun r5(v: Double): String = (kotlin.math.round(v * 1e5) / 1e5).toString()
}

/**
 * The side files: next to the installed map they belong to, fetched with it (see [sync]); a
 * streamed map's fetched when asked for and kept while the app runs. A side file goes with one
 * build of its map (its lines' places change from build to build), so it's kept under the map's
 * size ("asia__israel-and-palestine.96123456.transit.json") and only fetched when the catalog's map
 * is the installed one.
 */
object TransitFiles {
    private val lock = Mutex()
    private val loaded = HashMap<String, Map<String, TransitLine>>()
    private val failedAt = HashMap<String, Long>()

    // Read again from their files when wanted; not while they're being read.
    init {
        Caches.add { if (lock.tryLock()) try { loaded.clear() } finally { lock.unlock() } }
    }

    /** Where an installed map's side file is kept. */
    fun pathFor(map: LocalMap): String = map.path.removeSuffix(".map") + ".${map.sizeBytes}.transit.json"

    /**
     * The lines of the map named [map] ("asia__israel-and-palestine"): from its side file, read
     * or fetched now; null when there's none (an older map, offline, or the browser, [fetch] off).
     */
    suspend fun lines(map: String, installed: List<LocalMap>, streamed: List<RemoteMap>, catalog: CatalogSource, fetch: Boolean): Map<String, TransitLine>? {
        // A timetable's lines (TransitFeeds), with their routes running today.
        if (map == TransitFeeds.ISRAEL) return TransitFeeds.current?.let { f -> withContext(Dispatchers.Default) { f.lines(TransitFeeds.today()) } }
        return lock.withLock {
            val file = "$map.map"
            val local = installed.firstOrNull { it.fileName == file }
            // Kept by build: an updated map's lines have other places.
            val key = local?.let(::pathFor) ?: "streamed:$map"
            loaded[key]?.let { return@withLock it }
            val got = when {
                local != null -> read(pathFor(local)) ?: if (fetch) fetchFor(local, catalog) else null
                fetch -> streamed.firstOrNull { it.fileName == file }?.let { r -> fetchText(r.path, null, catalog) }?.let(Transit::parse)
                else -> null
            }
            got?.also { loaded[key] = it }
        }
    }

    /**
     * Fetches the side files the installed maps of MapAround's (from version 2) don't have yet,
     * and removes those of maps that were replaced or deleted. When the maps change: a map's
     * comes a moment after it's downloaded, for when there's no signal later.
     */
    suspend fun sync(installed: List<LocalMap>, catalog: CatalogSource) {
        val dirs = HashSet<String>()
        for (m in installed) {
            if (m.isWorld) continue
            dirs += m.path.substringBeforeLast('/', "")
            if (withContext(Dispatchers.Default) { fileSystem.exists(pathFor(m).toPath()) }) continue
            if (withContext(Dispatchers.Default) { MapAroundMaps.version(m.path) } < MapAroundMaps.TRANSIT) continue
            lock.withLock { fetchFor(m, catalog) }
        }
        // Side files whose map is gone, or was replaced by another build.
        val keep = installed.map { pathFor(it).substringAfterLast('/') }.toSet()
        withContext(Dispatchers.Default) {
            for (d in dirs) {
                val list = runCatching { fileSystem.list(d.toPath()) }.getOrNull() ?: continue
                for (p in list) if (p.name.endsWith(".transit.json") && p.name !in keep) runCatching { fileSystem.delete(p) }
            }
        }
    }

    private suspend fun read(path: String): Map<String, TransitLine>? = withContext(Dispatchers.Default) {
        runCatching { fileSystem.read(path.toPath()) { readUtf8() } }.getOrNull()?.let(Transit::parse)
    }

    /** [local]'s side file from the catalog, kept next to it; only for the build that's installed. */
    private suspend fun fetchFor(local: LocalMap, catalog: CatalogSource): Map<String, TransitLine>? {
        val region = withContext(Dispatchers.Default) { MapRegions.bundled }?.byFileName(local.fileName) ?: return null
        val text = fetchText(region.path, local.sizeBytes, catalog) ?: return null
        val lines = Transit.parse(text) ?: return null
        withContext(Dispatchers.Default) { runCatching { fileSystem.write(pathFor(local).toPath()) { writeUtf8(text) } } }
        return lines
    }

    /**
     * The side file of the region at [path] ("asia/israel-and-palestine") as the catalog lists it,
     * checked against its sha256; null when there's none, or it's for another build than the map
     * of [mapSize] bytes, or it can't be fetched (tried again a minute later).
     */
    private suspend fun fetchText(path: String, mapSize: Long?, catalog: CatalogSource): String? {
        if (nowMillis() - (failedAt[path] ?: 0L) < RETRY_MS) return null
        return try {
            val folder = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val entry = catalog.list(folder).firstOrNull { it.path == "$path.map" && !it.basic }
            val side = entry?.transit
            if (side == null || (mapSize != null && entry.sizeBytes != mapSize)) {
                null
            } else {
                val bytes = httpGetAsync(side.url, 60_000)
                if (side.sha256 != null && hexOf(PureCrypto.sha256(bytes)) != side.sha256.lowercase()) error("sha256")
                bytes.decodeToString()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failedAt[path] = nowMillis()
            null
        }
    }

    private fun hexOf(b: ByteArray): String = b.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private const val RETRY_MS = 60_000L
}
