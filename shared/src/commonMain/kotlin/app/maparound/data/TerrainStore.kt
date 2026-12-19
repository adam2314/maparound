package app.maparound.data

import app.maparound.i18n.T
import app.maparound.shared.fileSystem
import app.maparound.shared.gunzipFile
import app.maparound.shared.ioDispatcher
import app.maparound.shared.net.HttpException
import app.maparound.shared.net.httpDownload
import app.maparound.shared.util.Bits
import app.maparound.terrain.DemIndex
import app.maparound.terrain.GeoBounds
import app.maparound.terrain.HgtProcessor
import app.maparound.terrain.ImportedDem
import app.maparound.ui.Fmt
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import kotlin.math.floor
import kotlin.math.roundToInt

/** Cuts elevation at the coastline of the installed maps (one 1° cell at a time). */
interface CoastMasks {
    /** A bit per grid sample set where the maps say sea, or null when there's none. */
    fun build(lat: Int, lon: Int, size: Int): Bits?
    fun close()
}

/**
 * Elevation data (1°×1° .hgt tiles) for contour lines, hill shading, the map tools and the 3D
 * view, on Android and iOS.
 *
 * Source: the open "Terrain Tiles" dataset on AWS (skadi format, ~30 m), see
 * https://registry.opendata.aws/terrain-tiles/. Each tile is unpacked, cut at the coastline of
 * the installed maps where the platform can ([coast]), optionally reduced to ~90 m, and stored in
 * [demDir].
 */
class TerrainStore(
    val demDir: String,
    private val prefs: Prefs,
    private val coast: () -> CoastMasks?,
    private val isMetered: () -> Boolean,
    private val freeBytes: () -> Long,
) : TerrainData {
    private val dir: Path = demDir.toPath()
    private val tmpDir: Path = "$demDir-tmp".toPath()

    private val _state = MutableStateFlow(TerrainState())
    override val state: StateFlow<TerrainState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var job: Job? = null

    init {
        fileSystem.createDirectories(dir)
        fileSystem.createDirectories(tmpDir)
        // Leftovers from an interrupted run.
        fileSystem.list(tmpDir).forEach { fileSystem.delete(it, mustExist = false) }
        refresh()
    }

    fun refresh() {
        val files = fileSystem.list(dir).filter { DemIndex.parseName(it.name) != null }
        val bytes = files.sumOf { fileSystem.metadataOrNull(it)?.size ?: 0L }
        val imported = DemIndex.importedFiles(demDir).mapNotNull { runCatching { describe(ImportedDem.open(it)) }.getOrNull() }
        _state.update { it.copy(tiles = files.size, bytes = bytes, imported = imported, version = it.version + 1) }
    }

    private fun describe(m: ImportedDem) = ImportedElevation(
        path = m.path,
        name = m.path.toPath().name.substringBeforeLast('.'),
        bytes = m.sizeBytes,
        cellMetres = m.cellMetres,
        bounds = m.bounds,
        fileCredit = m.credit,
    )

    /**
     * Keeps an elevation model the user picked, as [name] in the [DemIndex.IMPORTED] folder:
     * [write] copies the picked file to the path it's given ([size] bytes, when known), then it's
     * checked (a GeoTIFF of heights this reads, with cells of 1 to 100 m). One of the same name is
     * replaced. Blocking.
     */
    fun importElevation(name: String, size: Long?, write: (Path) -> Unit): Result<ImportedElevation> = runCatching {
        if (size != null && size > freeBytes()) error(T.offline.noSpaceForElevation(Fmt.fileSize(size)))
        // "israel-dem-10m-itm (1).tif" (a second download) is still that model.
        val base = name.substringBeforeLast('.').replace(Regex("""\s*\(\d+\)$"""), "")
            .replace(Regex("""[^\p{L}\p{N}._-]"""), "_").take(80).ifEmpty { "elevation" }
        val tmp = tmpDir / "$base.tif"
        fileSystem.delete(tmp, mustExist = false)
        try {
            write(tmp)
            val model = try {
                ImportedDem.open(tmp.toString())
            } catch (e: Exception) {
                error(T.offline.notElevationModel(e.message))
            } finally {
                ImportedDem.close(tmp.toString())
            }
            if (model.cellMetres !in 1.0..100.0) error(T.offline.elevationCells(model.cellMetres.roundToInt()))
            val folder = dir / DemIndex.IMPORTED
            fileSystem.createDirectories(folder)
            val target = folder / "$base.tif"
            if (fileSystem.exists(target)) {
                ImportedDem.close(target.toString())
                fileSystem.delete(target)
            }
            fileSystem.atomicMove(tmp, target)
            refresh()
            state.value.imported.first { it.path == target.toString() }
        } finally {
            fileSystem.delete(tmp, mustExist = false)
        }
    }

    /** Removes an imported elevation model (the map layers that used it rebuild: [refresh]). */
    override fun removeImported(model: ImportedElevation) {
        ImportedDem.close(model.path)
        fileSystem.delete(model.path.toPath(), mustExist = false)
        refresh()
    }

    /** All 1° cells overlapping a map's bounding box. */
    override fun cellsFor(bounds: GeoBounds): List<Pair<Int, Int>> {
        val cells = ArrayList<Pair<Int, Int>>()
        for (lat in floor(bounds.minLat).toInt()..floor(bounds.maxLat - 1e-9).toInt()) {
            for (lon in floor(bounds.minLon).toInt()..floor(bounds.maxLon - 1e-9).toInt()) {
                if (lat in -85..84) cells += lat to lon
            }
        }
        return cells
    }

    override fun missingCells(bounds: GeoBounds): List<Pair<Int, Int>> =
        cellsFor(bounds).filterNot { (lat, lon) -> fileSystem.exists(tile(lat, lon)) }

    /** The cells of [bounds] without 1″ heights: missing, or kept at 3″ (a file of under 3 MB). */
    fun missingFine(bounds: GeoBounds): List<Pair<Int, Int>> =
        cellsFor(bounds).filter { (lat, lon) -> (fileSystem.metadataOrNull(tile(lat, lon))?.size ?: 0L) < FINE_MIN_BYTES }

    private fun tile(lat: Int, lon: Int): Path = dir / (DemIndex.nameFor(lat, lon) + ".hgt")

    override val autoHighDetail: Boolean get() = prefs.terrainHighDetail

    override fun estimateBytes(cells: Int, highDetail: Boolean): Long =
        cells * if (highDetail) BYTES_1_ARCSEC else BYTES_3_ARCSEC

    /** Starts downloading the missing tiles for [bounds]. Returns an error message, or null. */
    override fun download(label: String, bounds: GeoBounds, highDetail: Boolean, remember: Boolean): String? =
        start(label, missingCells(bounds), highDetail, remember)

    /**
     * Starts downloading [bounds]' tiles at 1″: those missing, and those kept at 3″, which the
     * 1″ ones replace (drainage basins). Returns an error message, or null.
     */
    fun downloadFine(label: String, bounds: GeoBounds): String? = start(label, missingFine(bounds), highDetail = true, remember = false)

    private fun start(label: String, cells: List<Pair<Int, Int>>, highDetail: Boolean, remember: Boolean): String? {
        if (job?.isActive == true) return T.offline.terrainAlreadyRunning
        if (cells.isEmpty()) return T.offline.terrainAlreadyInstalled(label)
        val needed = estimateBytes(cells.size, highDetail)
        if (needed > MAX_DOWNLOAD_BYTES) {
            return T.offline.terrainTooMuch(Fmt.fileSize(needed), highDetail)
        }
        val free = freeBytes()
        if (free < needed + (64L shl 20)) return T.offline.notEnoughStorageUpTo(Fmt.fileSize(needed), Fmt.fileSize(free))
        if (prefs.wifiOnly.value && isMetered()) return T.offline.wifiOnlyOnMobileData

        if (remember) prefs.terrainHighDetail = highDetail
        // Under way from now, before the job runs: whoever waits for it (a drainage basin) sees it.
        _state.update { it.copy(progress = DownloadProgress(label, 0, cells.size, 0)) }
        val started = scope.launch {
            val done = atomic(0)
            val failed = atomic(0)
            val masks = runCatching { coast() }.getOrNull()
            try {
                val limit = Semaphore(PARALLEL)
                coroutineScope {
                    for ((lat, lon) in cells) {
                        launch {
                            limit.withPermit {
                                if (!fetchCell(lat, lon, highDetail, masks)) failed.incrementAndGet()
                                val d = done.incrementAndGet()
                                _state.update { it.copy(progress = DownloadProgress(label, d, cells.size, failed.value)) }
                            }
                        }
                    }
                }
                val f = failed.value
                _events.tryEmit(
                    if (f == 0) T.offline.terrainReady(label)
                    else T.offline.terrainFailed(label, f, cells.size),
                )
            } catch (e: CancellationException) {
                _events.tryEmit(T.offline.terrainStopped)
                throw e
            } finally {
                masks?.close()
                _state.update { it.copy(progress = null) }
                refresh()
            }
        }
        // Cancelled before it ran: no longer under way.
        started.invokeOnCompletion { if (it != null) _state.update { s -> if (job === started) s.copy(progress = null) else s } }
        job = started
        return null
    }

    override fun cancel() {
        job?.cancel()
    }

    override fun deleteAll() {
        cancel()
        // The 1° tiles; the models the user imported ([DemIndex.IMPORTED]) have their own Remove.
        fileSystem.list(dir).filter { DemIndex.parseName(it.name) != null }.forEach { fileSystem.delete(it, mustExist = false) }
        refresh()
    }

    /** Downloads and prepares one tile. Returns false on failure (true also when the sea has no tile). */
    private suspend fun fetchCell(lat: Int, lon: Int, highDetail: Boolean, coast: CoastMasks?): Boolean {
        val name = DemIndex.nameFor(lat, lon)
        val gz = tmpDir / "$name.gz"
        val raw = tmpDir / "$name.raw"
        val prepared = tmpDir / "$name.hgt"
        val context = currentCoroutineContext()
        try {
            // From the chosen source (Terrain Tiles on AWS unless another was set): gzipped or not.
            val url = ElevationSources.tileUrl(prefs.elevationSource.value, name)
            val gzipped = ElevationSources.isGzip(url)
            try {
                httpDownload(url, (if (gzipped) gz else raw).toString(), 60_000) { context.isActive }
            } catch (e: HttpException) {
                return e.status == 403 || e.status == 404 // no tile for this cell
            }
            context.ensureActive()
            if (gzipped) {
                gunzipFile(gz, raw)
                fileSystem.delete(gz)
            }
            val size = HgtProcessor.sizeForLength(fileSystem.metadata(raw).size ?: 0L) ?: return false
            val mask = coast?.let { runCatching { it.build(lat, lon, HgtProcessor.outputSize(size, highDetail)) }.getOrNull() }
            fileSystem.source(raw).use {
                HgtProcessor.convert(it, size, prepared.toString(), highDetail, HgtProcessor.keepsNegativeHeights(lat, lon), mask)
            }
            fileSystem.atomicMove(prepared, dir / "$name.hgt")
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        } finally {
            for (p in listOf(gz, raw, prepared)) fileSystem.delete(p, mustExist = false)
        }
    }

    companion object {
        private const val PARALLEL = 3
        const val BYTES_1_ARCSEC = 3601L * 3601 * 2
        const val BYTES_3_ARCSEC = 1201L * 1201 * 2
        private const val MAX_DOWNLOAD_BYTES = 4L shl 30

        /** A 1″ file is about 25 MB, a 3″ one 2.9 MB (as [DemIndex] tells them apart). */
        private const val FINE_MIN_BYTES = 3_000_000L
    }
}
