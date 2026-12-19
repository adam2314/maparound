package app.maparound.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.maparound.i18n.T
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.openFile
import app.maparound.terrain.GeoBounds
import kotlinx.coroutines.flow.StateFlow
import okio.use

// What the Offline maps screen works with: installed maps, downloads, the catalog, terrain
// and routing data. Android implements these with its repositories
// (DownloadManager, files in the app's folder); iOS with URLSession downloads (phase 3).

/** A mapsforge map on the device. */
data class LocalMap(val path: String, val sizeBytes: Long, val modified: Long) {
    val fileName: String get() = path.substringAfterLast('/').substringAfterLast('\\')
    val title: String get() = MapNames.title(fileName)
    val region: String? get() = MapNames.region(fileName)
    val isWorld: Boolean get() = MapNames.isWorld(fileName)
}

/** The area a map covers, from its header; null if it isn't a readable mapsforge map. */
fun mapBounds(path: String): GeoBounds? = runCatching {
    openFile(path).use { h -> MapsforgeFile(h).header.let { GeoBounds(it.minLat, it.minLon, it.maxLat, it.maxLon) } }
}.getOrNull()

/** A map download in progress. */
data class DownloadInfo(
    val id: Long,
    val fileName: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    /** "Downloading", "Queued", "Waiting for Wi‑Fi"… */
    val statusText: String,
) {
    val title: String get() = MapNames.title(fileName)
    val progress: Float? get() = if (totalBytes > 0) downloadedBytes.toFloat() / totalBytes else null
}

/** Progress of a terrain download (1° cells). */
data class DownloadProgress(val label: String, val done: Int, val total: Int, val failed: Int) {
    val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
}

/**
 * An elevation model the user imported ([app.maparound.terrain.ImportedDem]): a GeoTIFF of heights
 * in the elevation folder, used first where it has heights. [fileCredit]: who made it, as the file
 * says (its Copyright or ImageDescription tag), when it does.
 */
data class ImportedElevation(
    val path: String,
    val name: String,
    val bytes: Long,
    val cellMetres: Double,
    val bounds: GeoBounds,
    val fileCredit: String? = null,
) {
    /** The credit to show: the file's own, else its name (omap.org.il's model of Israel carries none). */
    val credit: String get() = fileCredit ?: name
}

data class TerrainState(
    val tiles: Int = 0,
    val bytes: Long = 0,
    /** The elevation models the user imported, newest first. */
    val imported: List<ImportedElevation> = emptyList(),
    /** Bumped whenever the set of tiles changes, so map layers know to rebuild. */
    val version: Int = 0,
    val progress: DownloadProgress? = null,
)

data class RoutingSegment(val name: String, val bytes: Long)

data class RoutingDownload(val id: Long, val name: String, val done: Long, val total: Long) {
    val fraction: Float? get() = if (total > 0) done.toFloat() / total else null
}

data class RoutingDataState(val installed: List<RoutingSegment> = emptyList(), val downloads: List<RoutingDownload> = emptyList())

interface InstalledMaps {
    val files: StateFlow<List<LocalMap>>
    fun delete(map: LocalMap)

    /** Free space where maps are stored, bytes. */
    fun freeBytes(): Long

    /** The platform's file picker for a .map file, which is copied into the app's map folder. */
    @Composable
    fun rememberImporter(onStart: () -> Unit, onResult: (Result<LocalMap>) -> Unit): () -> Unit

    /** Whether [rememberAnyImporter] also takes raster maps (.rmap, .mbtiles, .sqlitedb). */
    val importsRasters: Boolean get() = false

    /**
     * One file picker for every kind of map this platform can add: a vector map (copied in) and,
     * where [importsRasters], a raster map (read where it is). Vector maps only by default.
     */
    @Composable
    fun rememberAnyImporter(onStart: () -> Unit, onResult: (Result<ImportedMap>) -> Unit): () -> Unit =
        rememberImporter(onStart) { r -> onResult(r.map { ImportedMap.Vector(it) }) }
}

/** What an import added: a vector map (copied into the app) or a raster map (read where it is). */
sealed interface ImportedMap {
    data class Vector(val map: LocalMap) : ImportedMap
    data class Raster(val map: app.maparound.raster.RasterMap) : ImportedMap
}

interface MapDownloads {
    /** Returns an error message, or null if the download was queued. */
    fun enqueue(entry: CatalogEntry, url: String, wifiOnly: Boolean): String?
    fun cancel(id: Long)

    /** Downloads can wait for Wi‑Fi (not the browser's: it downloads at once). */
    val canWaitForWifi: Boolean get() = true

    /** Current downloads (also finishes completed ones). Blocking. */
    fun poll(): List<DownloadInfo>
}

interface CatalogSource {
    suspend fun list(path: String, forceRefresh: Boolean = false): List<CatalogEntry>
    fun urlFor(entry: CatalogEntry): String

    /** Where the listed maps come from, for the list's heading (after [list]). */
    val attribution: String get() = T.offline.attributionMapsforge

    /** Another list to offer instead (MapAround's catalog: the mapsforge.org maps), or null. */
    val alternative: CatalogSource? get() = null

    /**
     * The maps and folders anywhere in the list (every continent) whose name matches [query], best
     * first; null when the list is read a folder at a time and can't be searched whole.
     */
    suspend fun search(query: String): List<CatalogEntry>? = null
}

/**
 * MapAround's own maps (github.com/adam2314/my-pipeline) say so in their header comment, with what
 * they have built in: the marked trails, and from [TRANSIT] on, public transport. [MARKER] is the
 * pipeline's MARKER (maps.py), and the number after it its maps' version: keep them the same.
 */
object MapAroundMaps {
    const val MARKER = "MapAround maps"

    /** The version whose maps have public transport's lines and stops ("MapAround maps 2: …"). */
    const val TRANSIT = 2

    /** The version whose maps have lanes and signposts, and a search index beside them ("MapAround maps 3: …"). */
    const val SEARCH = 3

    /** Whether the map at [path] is one of MapAround's, with marked trails (reads its header). */
    fun hasTrails(path: String): Boolean = version(path) >= 1

    /** The version of MapAround's map at [path] (reads its header); 0: not one of MapAround's. */
    fun version(path: String): Int = runCatching {
        openFile(path).use { h -> versionIn(MapsforgeFile(h).header.comment) }
    }.getOrDefault(0)

    /**
     * The version a map's header [comment] says: the number after [MARKER], 1 without one (the
     * first maps, "MapAround maps: marked trails…"), 0 without the marker.
     */
    fun versionIn(comment: String?): Int {
        val at = comment?.indexOf(MARKER) ?: -1
        if (at < 0) return 0
        return comment!!.substring(at + MARKER.length).trimStart().takeWhile { it.isDigit() }.toIntOrNull() ?: 1
    }
}

interface TerrainData {
    val state: StateFlow<TerrainState>

    /** All 1° cells overlapping an area. */
    fun cellsFor(bounds: GeoBounds): List<Pair<Int, Int>>
    fun missingCells(bounds: GeoBounds): List<Pair<Int, Int>>
    fun estimateBytes(cells: Int, highDetail: Boolean): Long

    /**
     * Starts downloading the missing tiles. Returns an error message, or null. [remember]: the
     * detail is the user's choice, kept for downloads nobody asked for ([autoHighDetail]); not for
     * those.
     */
    fun download(label: String, bounds: GeoBounds, highDetail: Boolean, remember: Boolean = true): String?
    fun cancel()
    fun deleteAll()

    /**
     * The platform's file picker for an elevation model (a GeoTIFF of heights), copied into the
     * elevation folder and checked ([TerrainState.imported]); null where it can't be imported.
     */
    @Composable
    fun rememberElevationImporter(onStart: () -> Unit, onResult: (Result<ImportedElevation>) -> Unit): (() -> Unit)? = null

    /** Removes an imported elevation model. */
    fun removeImported(model: ImportedElevation) = Unit

    /** The detail of downloads nobody asked for ([ensure]): the user's last choice where there is one. */
    val autoHighDetail: Boolean get() = false

    /** Whether high detail (1″, ~30 m) can be had here, or standard (3″, ~90 m) only. */
    val offersHighDetail: Boolean get() = true

    /**
     * Gets the elevation data [bounds] needs without asking (the 3D view, line of sight, viewshed):
     * starts downloading its missing cells, a few at most. Null when that's under way (or nothing's
     * missing); otherwise why not (Wi‑Fi only, no space, too big an area…). The data's [state]
     * version changes when it arrives.
     */
    fun ensure(label: String, bounds: GeoBounds): String? {
        val missing = missingCells(bounds)
        if (missing.isEmpty() || state.value.progress != null) return null
        if (missing.size > AUTO_MAX_CELLS) {
            return T.offline.areaNeedsTiles(missing.size)
        }
        return download(label, bounds, autoHighDetail, remember = false)
    }

    companion object {
        /** The most 1° cells [ensure] downloads at a time. */
        const val AUTO_MAX_CELLS = 6
    }
}

interface RoutingData {
    val state: StateFlow<RoutingDataState>
    fun isInstalled(name: String): Boolean
    fun segmentsFor(bounds: GeoBounds): List<String>

    /** File sizes on the server; names without data (sea) are missing. */
    suspend fun remoteSizes(): Map<String, Long>

    /** Returns an error message, or null if queued. */
    fun download(names: List<String>, wifiOnly: Boolean): String?
    fun cancel(id: Long)
    fun delete(name: String)

    /** Updates download progress (and finishes completed ones). Blocking. */
    fun poll()
}

/** Everything the Offline maps screen needs from the platform. */
class OfflineData(
    val maps: InstalledMaps,
    val downloads: MapDownloads,
    val catalog: CatalogSource,
    val terrain: TerrainData,
    val routing: RoutingData,
    /**
     * The app has its own world map (land and sea, lakes, rivers, borders, names), so mapsforge's
     * world overview map isn't needed (Android).
     */
    val builtInWorld: Boolean = false,
    /** Offline routing can be added to a map (not in the web app yet). */
    val addOns: Boolean = true,
    /** Terrain (contour lines & hill shading) can be added to a map. */
    val terrainAddOn: Boolean = addOns,
    /**
     * The 3D view reads its own terrain image tiles (the web app), whose source can be set beside
     * the 1° tiles'; and those are read by the browser, so their server has to allow it (CORS).
     */
    val webTerrain: Boolean = false,
    /** The maps the vector map streams where no installed map reaches; null: no streaming here. */
    val streamed: StateFlow<List<app.maparound.map.RemoteMap>>? = null,
    /**
     * The app fetches the files that go with MapAround's maps (public transport's details) from
     * where the maps are; the browser can't (their server doesn't allow it, CORS).
     */
    val sideFiles: Boolean = true,
    /** Whether the phone is on a network that may cost (mobile data): the bigger side files wait for another. */
    val metered: () -> Boolean = { false },
)

val LocalOfflineData = staticCompositionLocalOf<OfflineData> { error("No OfflineData provided") }
