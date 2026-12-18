package app.maparound.search

import app.maparound.data.CatalogSource
import app.maparound.data.LocalMap
import app.maparound.data.MapAroundMaps
import app.maparound.map.MapRegions
import app.maparound.shared.fileSystem
import app.maparound.shared.ioDispatcher
import app.maparound.shared.net.httpDownload
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.HashingSource
import okio.Path.Companion.toPath
import okio.blackholeSink
import okio.buffer
import okio.use

/**
 * The search indexes of MapAround's maps (from their version 3), next to the installed map they
 * belong to ([SearchIndex]): fetched a moment after the map is ([sync]), as public transport's
 * details are. An index goes with one build of its map, so it's kept under the map's size
 * ("asia__israel-and-palestine.101263568.search") and only fetched when the catalog's map is the
 * installed one. Not on the web (its maps' server doesn't let the browser fetch them).
 */
object SearchIndexFiles {
    private val lock = Mutex()
    private val failedAt = HashMap<String, Long>()

    /** The folders maps were in: an index stays there after its map is gone, until it's removed. */
    private val dirs = HashSet<String>()

    /** Where an installed map's index is kept. */
    fun pathFor(map: LocalMap): String = pathFor(map.path, map.sizeBytes)

    private fun pathFor(mapPath: String, size: Long): String = mapPath.removeSuffix(".map") + ".$size.search"

    /** The index of the map at [mapPath], when it has one (blocking: looks at the files). */
    fun indexFor(mapPath: String): String? = runCatching {
        val size = fileSystem.metadata(mapPath.toPath()).size ?: return null
        pathFor(mapPath, size).takeIf { fileSystem.exists(it.toPath()) }
    }.getOrNull()

    /**
     * Fetches the indexes the installed maps of MapAround's (from version 3) don't have yet, and
     * removes those of maps that were replaced or deleted. [fetch]: whether fetching may happen
     * now (not on mobile data when maps wait for Wi‑Fi); the removing does anyway.
     */
    suspend fun sync(installed: List<LocalMap>, catalog: CatalogSource, fetch: Boolean) = lock.withLock {
        for (m in installed) {
            if (m.isWorld) continue
            dirs += m.path.substringBeforeLast('/', "")
            if (!fetch || !currentCoroutineContext().isActive) continue
            val have = withContext(ioDispatcher) { fileSystem.exists(pathFor(m).toPath()) || MapAroundMaps.version(m.path) < MapAroundMaps.SEARCH }
            if (!have) fetchFor(m, catalog)
        }
        // Indexes whose map is gone, or was replaced by another build; downloads left half done.
        val keep = installed.map { pathFor(it).substringAfterLast('/') }.toSet()
        withContext(ioDispatcher) {
            for (d in dirs) {
                val list = runCatching { fileSystem.list(d.toPath()) }.getOrNull() ?: continue
                for (p in list) {
                    val stale = (p.name.endsWith(".search") && p.name !in keep) || p.name.endsWith(".search.part")
                    if (stale) runCatching { fileSystem.delete(p) }
                }
            }
        }
    }

    /**
     * [local]'s index as the catalog lists it, downloaded next to it and checked against its size
     * and sha256; only for the build that's installed. Tried again a while after it fails.
     */
    private suspend fun fetchFor(local: LocalMap, catalog: CatalogSource) {
        val region = withContext(ioDispatcher) { MapRegions.bundled }?.byFileName(local.fileName) ?: return
        if (nowMillis() - (failedAt[region.path] ?: 0L) < RETRY_MS) return
        val target = pathFor(local)
        val part = "$target.part"
        try {
            val folder = region.path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val entry = catalog.list(folder).firstOrNull { it.path == "${region.path}.map" && !it.basic } ?: return
            val side = entry.search ?: return
            if (entry.sizeBytes != local.sizeBytes) return
            val active = currentCoroutineContext()
            withContext(ioDispatcher) {
                httpDownload(side.url, part, timeoutMs = 60_000, isActive = { active.isActive })
                val path = part.toPath()
                if (side.size != null && fileSystem.metadata(path).size != side.size) error("size")
                if (side.sha256 != null && sha256(part) != side.sha256.lowercase()) error("sha256")
                // A file that isn't an index of a format the app reads isn't kept.
                SearchIndex.open(part).close()
                fileSystem.atomicMove(path, target.toPath())
            }
        } catch (e: CancellationException) {
            runCatching { fileSystem.delete(part.toPath()) }
            throw e
        } catch (e: Exception) {
            failedAt[region.path] = nowMillis()
            runCatching { fileSystem.delete(part.toPath()) }
        }
    }

    /** The file's sha256, lower-case hex, read through without holding it all. */
    private fun sha256(path: String): String {
        val hashing = HashingSource.sha256(fileSystem.source(path.toPath()))
        hashing.buffer().use { it.readAll(blackholeSink()) }
        return hashing.hash.hex()
    }

    /** Forgets the failed fetches, so they're tried again at once: for the tests. */
    internal fun forgetFailures() = failedAt.clear()

    private const val RETRY_MS = 10 * 60_000L
}
