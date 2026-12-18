package app.maparound.data

import app.maparound.sources.Sources
import app.maparound.sources.SourceKind
import app.maparound.i18n.T
import app.maparound.search.SearchIndex
import app.maparound.search.SearchText
import app.maparound.shared.net.httpGetText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.concurrent.Volatile

/**
 * MapAround's own maps (github.com/adam2314/my-pipeline): OpenStreetMap data as mapsforge maps with
 * marked trails, cliffs, path and track grades and more, built every month and listed in
 * `catalog.json` on that repository's `maps-latest` release. Regions too big for the free build
 * machines are listed as needing funding. Same paths and file names as the mapsforge.org maps, so
 * maps from there get updated by these. While the list can't be read (offline, or not published
 * yet) the mapsforge.org maps ([fallback]) are offered. In the transition, regions MapAround hasn't
 * built (yet) are offered from mapsforge.org too, as basic maps ([merge]).
 */
class MapAroundCatalog(
    /** Where catalog.json is, tried in turn: the user's first (Settings → Sources), then MapAround's. */
    private val catalogUrls: () -> List<String> = { Sources.addresses(SourceKind.MAP_LIST) },
    private val fallback: CatalogSource = MapCatalog(),
    /**
     * Use the mapsforge.org list: as the fallback, to fill in what MapAround hasn't built, and as
     * the alternative list. Not in the browser, which may not read it (CORS).
     */
    private val useMapsforge: Boolean = true,
) : CatalogSource {
    constructor(catalogUrl: String, fallback: CatalogSource) : this({ listOf(catalogUrl) }, fallback)

    @Volatile
    private var maps: List<CatalogEntry>? = null

    @Volatile
    private var usingFallback = false

    override val attribution: String
        get() = if (usingFallback) fallback.attribution else T.offline.attributionMapAround

    override val alternative: CatalogSource? get() = fallback.takeIf { useMapsforge }

    override suspend fun list(path: String, forceRefresh: Boolean): List<CatalogEntry> {
        val all = try {
            maps.takeUnless { forceRefresh || it == null } ?: parse(fetch()).also { maps = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (all == null) {
            if (!useMapsforge) throw IllegalStateException(T.offline.cantReadMapList)
            usingFallback = true
            return fallback.list(path, forceRefresh)
        }
        if (!useMapsforge) return listing(all, path)
        usingFallback = false
        // The mapsforge.org maps of this folder, for what MapAround doesn't have (yet).
        val basic = try {
            fallback.list(path, forceRefresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        return merge(listing(all, path), basic, fallback::urlFor)
    }

    override fun urlFor(entry: CatalogEntry): String = entry.url ?: fallback.urlFor(entry)

    /**
     * The whole list searched ([find]); null while it can't be read (then the folder at hand is
     * filtered). What MapAround hasn't built gets mapsforge.org's file, as its folder's list shows
     * it (that folder's mapsforge.org listing is read for the first few such folders, and kept).
     */
    override suspend fun search(query: String): List<CatalogEntry>? {
        val all = try {
            maps ?: parse(fetch()).also { maps = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val found = find(all, query)
        if (!useMapsforge) return found
        val folders = found.filter { !it.isDirectory && it.unavailable != null }.map { it.folder }.distinct().take(BASIC_FOLDERS)
        val merged = HashMap<String, CatalogEntry>()
        for (f in folders) {
            val basic = try {
                fallback.list(f)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            for (e in merge(found.filter { it.folder == f }, basic, fallback::urlFor)) merged[e.path] = e
        }
        return found.map { merged[it.path] ?: it }
    }

    /** catalog.json's text, read now; null when it can't be (offline). */
    suspend fun fetchText(): String? = try {
        fetch()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** catalog.json from the first address that answers. */
    private suspend fun fetch(): String {
        var last: Exception? = null
        for (url in catalogUrls()) {
            try {
                return withContext(Dispatchers.Default) { httpGetText(url, timeoutMs = 20_000) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalStateException("No catalog address")
    }

    companion object {
        /**
         * The catalog branch (raw.githubusercontent.com allows browsers, CORS) and the release (the
         * same file; release downloads don't allow browsers).
         */
        val CATALOG_URLS = listOf(
            "https://raw.githubusercontent.com/adam2314/my-pipeline/catalog/catalog.json",
            "https://github.com/adam2314/my-pipeline/releases/download/maps-latest/catalog.json",
        )

        /** The maps in a catalog.json (version 1), as .map entries with their paths. */
        fun parse(json: String): List<CatalogEntry> {
            val root = Json.parseToJsonElement(json).jsonObject
            return root["maps"]!!.jsonArray.mapNotNull { e ->
                val m = e as? JsonObject ?: return@mapNotNull null
                val path = m.string("path") ?: return@mapNotNull null
                val url = m.string("url")
                val size = m["size"]?.jsonPrimitive?.longOrNull
                CatalogEntry(
                    path = "$path.map",
                    isDirectory = false,
                    sizeLabel = size?.let(::sizeLabel),
                    sizeBytes = size,
                    modified = m.string("date")?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() },
                    url = url,
                    transit = (m["transit"] as? JsonObject)?.let { t ->
                        t.string("url")?.let { CatalogEntry.SideFile(it, t["size"]?.jsonPrimitive?.longOrNull, t.string("sha256")) }
                    },
                    // Only a format the app reads: a newer one is left alone.
                    search = (m["search"] as? JsonObject)?.takeIf { it["format"]?.jsonPrimitive?.longOrNull == SearchIndex.FORMAT.toLong() }?.let { t ->
                        t.string("url")?.let { CatalogEntry.SideFile(it, t["size"]?.jsonPrimitive?.longOrNull, t.string("sha256")) }
                    },
                    unavailable = when {
                        url != null -> null
                        m.string("status") == "needs-funding" -> CatalogEntry.Unavailable.NEEDS_FUNDING
                        else -> CatalogEntry.Unavailable.NOT_BUILT
                    },
                )
            }
        }

        /** How many folders' mapsforge.org listings a search reads, for maps MapAround hasn't built. */
        private const val BASIC_FOLDERS = 5

        /**
         * The maps and folders in [all] whose name matches [query], in every continent, best first:
         * how well the name matches ([SearchText.score]), then higher up, then maps before folders
         * (Germany's whole map before its regions). Several words may name the folders too ("germany
         * bay" finds Bayern); one word only the map's or folder's own name ("europe" isn't every map there).
         */
        fun find(all: List<CatalogEntry>, query: String, limit: Int = 60): List<CatalogEntry> {
            val q = SearchText.normalize(query)
            if (q.isEmpty()) return emptyList()
            val folders = LinkedHashMap<String, CatalogEntry>()
            for (m in all) {
                var slash = m.path.indexOf('/')
                while (slash >= 0) {
                    val dir = m.path.substring(0, slash + 1)
                    folders.getOrPut(dir) { CatalogEntry(dir, isDirectory = true, sizeLabel = null, sizeBytes = null, modified = null) }
                    slash = m.path.indexOf('/', slash + 1)
                }
            }
            return (folders.values + all).mapNotNull { e ->
                // Its name, else its other names (in English, its file's), else with its folders' names.
                val score = SearchText.score(e.title, q)
                    ?: MapNames.otherNames(e.path).firstNotNullOfOrNull { SearchText.score(it, q) }
                    ?: if (' ' in q) {
                        SearchText.score(listOfNotNull(e.group, e.title).joinToString(" "), q)?.let { 5 }
                            ?: SearchText.score(listOfNotNull(MapNames.foldersOf(e.path, true), MapNames.titleOf(e.path, true)).joinToString(" "), q)?.let { 5 }
                    } else {
                        null
                    }
                score?.let { e to it }
            }
                .sortedWith(compareBy({ it.second }, { it.first.path.removeSuffix("/").count { c -> c == '/' } }, { it.first.isDirectory }, { it.first.title }))
                .take(limit)
                .map { it.first }
        }

        /** By name in the app's language; a map before its folder of the same name ("germany.map", "germany/"). */
        private val byName = compareBy<CatalogEntry>({ it.title.lowercase() }, { it.path })

        /** What's in folder [path] ("" or e.g. "europe/germany/"): its maps and subfolders, by name (in the app's language). */
        fun listing(all: List<CatalogEntry>, path: String): List<CatalogEntry> {
            val out = LinkedHashMap<String, CatalogEntry>()
            for (m in all) {
                if (!m.path.startsWith(path)) continue
                val rest = m.path.removePrefix(path)
                val slash = rest.indexOf('/')
                if (slash < 0) {
                    out[m.path] = m
                } else {
                    val dir = path + rest.substring(0, slash + 1)
                    out.getOrPut(dir) { CatalogEntry(dir, isDirectory = true, sizeLabel = null, sizeBytes = null, modified = null) }
                }
            }
            return out.values.sortedWith(byName)
        }

        /**
         * MapAround's maps of a folder, with mapsforge.org's where MapAround has none to download:
         * a region it hasn't built gets mapsforge.org's file (keeping why, [CatalogEntry.unavailable]),
         * and regions only mapsforge.org has are listed as basic maps. [urlFor]: mapsforge.org's address.
         */
        fun merge(ours: List<CatalogEntry>, basic: List<CatalogEntry>, urlFor: (CatalogEntry) -> String): List<CatalogEntry> {
            val theirs = basic.associateBy { it.path }
            val out = LinkedHashMap<String, CatalogEntry>()
            for (e in ours) {
                val b = theirs[e.path]
                out[e.path] = if (e.unavailable != null && !e.isDirectory && b != null) {
                    e.copy(url = urlFor(b), sizeLabel = b.sizeLabel, sizeBytes = b.sizeBytes, modified = b.modified, basic = true)
                } else {
                    e
                }
            }
            for (b in basic) {
                if (b.path !in out) out[b.path] = if (b.isDirectory) b else b.copy(url = urlFor(b), basic = true)
            }
            return out.values.sortedWith(byName)
        }

        /** As the mapsforge server prints sizes: "850K", "43M", "1.2G". */
        fun sizeLabel(bytes: Long): String {
            val mb = bytes / (1024.0 * 1024.0)
            return when {
                mb < 1 -> "${(bytes / 1024).coerceAtLeast(1)}K"
                mb < 10 -> "${(mb * 10).toLong() / 10.0}M"
                mb < 1024 -> "${mb.toLong()}M"
                else -> "${(mb / 1024 * 10).toLong() / 10.0}G"
            }
        }

        private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.takeIf { it.isString }?.content
    }
}
