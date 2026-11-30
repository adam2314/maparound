package app.maparound.web

import app.maparound.data.DownloadProgress
import app.maparound.data.ElevationSources
import app.maparound.data.Prefs
import app.maparound.data.TerrainData
import app.maparound.data.TerrainState
import app.maparound.i18n.T
import app.maparound.stats.BasinTerrain
import app.maparound.shared.fileSystem
import app.maparound.shared.toByteArray
import app.maparound.terrain.DemGrid
import app.maparound.terrain.DemIndex
import app.maparound.terrain.GeoBounds
import app.maparound.terrain.HeightTile
import app.maparound.terrain.HgtProcessor
import app.maparound.terrain.SampleBlock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okio.Buffer
import okio.Path.Companion.toPath
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Fetches an elevation tile ([url]: 1″ or 3″ .hgt, [gzip]ped or not) and unpacks it with the
 * browser's own gzip. [done] gets every third sample of a 1″ tile (3″, 1201 × 1201, big-endian),
 * or the 3″ tile as it is; with [keepFull], also a 1″ tile whole (else null); or nulls and the HTTP
 * status (404: no tile there, the sea) or a negative number for a failure.
 */
private fun fetchHgt(url: String, gzip: Boolean, keepFull: Boolean, done: (JsAny?, JsAny?, Int) -> Unit): Unit = js(
    """{
    fetch(url).then((r) => {
        if (!r.ok) { done(null, null, r.status); return; }
        return new Response(gzip ? r.body.pipeThrough(new DecompressionStream('gzip')) : r.body).arrayBuffer().then((buf) => {
            const src = new Uint8Array(buf);
            const n = Math.round(Math.sqrt(src.length / 2));
            if (n === 1201) { done(src, null, 200); return; }
            if (n !== 3601) { done(null, null, -2); return; }
            const out = new Uint8Array(1201 * 1201 * 2);
            for (let row = 0; row < 1201; row++) {
                for (let col = 0; col < 1201; col++) {
                    const s = (row * 3 * 3601 + col * 3) * 2, d = (row * 1201 + col) * 2;
                    out[d] = src[s];
                    out[d + 1] = src[s + 1];
                }
            }
            done(out, keepFull ? src : null, 200);
        });
    }).catch(() => done(null, null, -1));
}""",
)

// The 1″ tiles in the browser's file storage: dem.js.
private fun demAvailable(): Boolean = js("typeof MapAroundDem !== 'undefined' && MapAroundDem.available()")
private fun demList(done: (String?) -> Unit): Unit = js("{ MapAroundDem.list().then((s) => done(s), () => done(null)); }")
private fun demWrite(name: String, bytes: JsAny, keepNegative: Boolean, done: (Boolean) -> Unit): Unit =
    js("{ MapAroundDem.write(name, bytes, keepNegative).then(() => done(true), () => done(false)); }")
private fun demReadBlock(name: String, size: Int, rowFrom: Int, rows: Int, colFrom: Int, cols: Int, step: Int, done: (JsAny?) -> Unit): Unit =
    js("{ MapAroundDem.readBlock(name, size, rowFrom, rows, colFrom, cols, step).then((b) => done(b), () => done(null)); }")
private fun demClear(done: () -> Unit): Unit = js("{ MapAroundDem.clear().then(() => done(), () => done()); }")

/** The 1° cells overlapping an area. */
private fun cellsOf(bounds: GeoBounds): List<Pair<Int, Int>> {
    val out = ArrayList<Pair<Int, Int>>()
    for (lat in kotlin.math.floor(bounds.minLat).toInt()..kotlin.math.floor(bounds.maxLat - 1e-9).toInt()) {
        for (lon in kotlin.math.floor(bounds.minLon).toInt()..kotlin.math.floor(bounds.maxLon - 1e-9).toInt()) {
            if (lat in -85..84) out += lat to lon
        }
    }
    return out
}

/**
 * Elevation data in the browser: the apps' 1° tiles (from [source], Terrain Tiles on Amazon's
 * servers unless another was set), fetched and unpacked by the browser as they're needed.
 * - At standard detail (3″, about 90 m, 2.9 MB a tile) with the app's files, in memory: contours,
 *   hill shading, line of sight, the viewshed.
 * - At high detail (1″, about 30 m, 25 MB a tile) too, when chosen and the browser can keep them
 *   ([keepFine]: not in a map on another website), in its file storage (dem.js): drainage basins,
 *   through [readGrid].
 */
class WebTerrain(
    demDir: String,
    private val prefs: Prefs,
    keepFine: Boolean,
    private val source: () -> String?,
) : TerrainData, BasinTerrain {
    override val data: TerrainData get() = this
    override val fine: Boolean get() = fineStorage
    override fun missingFine(bounds: GeoBounds) = missingFineCells(bounds)
    override suspend fun read(bounds: GeoBounds, perDegree: Int) = readGrid(bounds, perDegree)

    private val dir = demDir.toPath()
    private val _state = MutableStateFlow(TerrainState())
    override val state: StateFlow<TerrainState> = _state.asStateFlow()
    private var run = 0

    /** Whether 1″ tiles can be kept here. */
    private var fineStorage = keepFine && demAvailable()

    /** The 1″ tiles kept in the browser's file storage: file name → bytes. */
    private val fineTiles = HashMap<String, Long>()

    /** Called when the files changed (a download, a deletion), before [state] says so. */
    var onFilesChanged: (() -> Unit)? = null

    init {
        fileSystem.createDirectories(dir)
        refresh()
        if (fineStorage) {
            demList { listed ->
                if (listed == null) {
                    fineStorage = false
                } else {
                    for (line in listed.lineSequence()) {
                        val (name, size) = line.split('\t').takeIf { it.size == 2 } ?: continue
                        fineTiles[name] = size.toLongOrNull() ?: continue
                    }
                }
                refresh()
            }
        }
    }

    private fun refresh() {
        onFilesChanged?.invoke()
        val files = fileSystem.list(dir).filter { DemIndex.parseName(it.name) != null }
        val names = files.map { it.name }.toSet() + fineTiles.keys
        val bytes = files.sumOf { fileSystem.metadataOrNull(it)?.size ?: 0L } + fineTiles.values.sum()
        _state.update { s -> s.copy(tiles = names.size, bytes = bytes, version = s.version + 1) }
    }

    private fun nameOf(lat: Int, lon: Int) = DemIndex.nameFor(lat, lon) + ".hgt"
    private fun file(lat: Int, lon: Int) = dir / nameOf(lat, lon)

    /** Whether the cell's 1″ heights are kept. */
    fun hasFine(lat: Int, lon: Int): Boolean = nameOf(lat, lon) in fineTiles

    override fun cellsFor(bounds: GeoBounds) = cellsOf(bounds)
    override fun missingCells(bounds: GeoBounds) = cellsOf(bounds).filterNot { (lat, lon) -> fileSystem.exists(file(lat, lon)) }

    /** The cells of [bounds] without their 1″ heights; none where they can't be kept. */
    fun missingFineCells(bounds: GeoBounds): List<Pair<Int, Int>> =
        if (fineStorage) cellsOf(bounds).filterNot { (lat, lon) -> hasFine(lat, lon) } else emptyList()

    /** What's kept: a 3″ tile, and at high detail the 1″ one too. Without file storage, what's downloaded. */
    override fun estimateBytes(cells: Int, highDetail: Boolean): Long = when {
        !fineStorage -> cells * DOWNLOAD_BYTES
        highDetail -> cells * (KEPT_3_BYTES + KEPT_1_BYTES)
        else -> cells * KEPT_3_BYTES
    }

    override val offersHighDetail: Boolean get() = fineStorage
    override val autoHighDetail: Boolean get() = fineStorage && prefs.terrainHighDetail

    /**
     * Downloads the cells of [bounds] it hasn't got: at [highDetail], those without 1″ heights,
     * keeping the 1″ tile beside the 3″ one ([remember]ed as the user's choice, as on phones).
     */
    override fun download(label: String, bounds: GeoBounds, highDetail: Boolean, remember: Boolean): String? {
        if (_state.value.progress != null) return T.offline.terrainAlreadyRunning
        val fineToo = highDetail && fineStorage
        if (fineStorage && remember) prefs.terrainHighDetail = highDetail
        val cells = if (fineToo) {
            cellsOf(bounds).filter { (lat, lon) -> !hasFine(lat, lon) || !fileSystem.exists(file(lat, lon)) }
        } else {
            missingCells(bounds)
        }
        if (cells.isEmpty()) return T.offline.terrainAlreadyInstalled(label)
        val id = ++run
        var failed = 0
        _state.update { it.copy(progress = DownloadProgress(label, 0, cells.size, 0)) }
        // One tile after another (each is a 25 MB file to unpack).
        fun next(i: Int) {
            if (id != run) return
            if (i == cells.size) {
                _state.update { it.copy(progress = null) }
                refresh()
                return
            }
            val (lat, lon) = cells[i]
            // From the chosen source (Terrain Tiles on AWS unless another was set; it has to allow other sites).
            val url = ElevationSources.tileUrl(source(), DemIndex.nameFor(lat, lon))
            fetchHgt(url, ElevationSources.isGzip(url), fineToo) { data, full, status ->
                if (id != run) return@fetchHgt
                val ok = when {
                    data != null -> runCatching { store(lat, lon, data.toByteArray()) }.isSuccess
                    else -> status == 403 || status == 404 // no tile for this cell: the sea
                }
                if (!ok) failed++
                _state.update { it.copy(progress = DownloadProgress(label, i + 1, cells.size, failed)) }
                if (ok && full != null) {
                    val name = nameOf(lat, lon)
                    demWrite(name, full, HgtProcessor.keepsNegativeHeights(lat, lon)) { written ->
                        // Not kept (no room in the browser's storage?): the 3″ tile still is, and
                        // no more 1″ tiles are fetched this visit.
                        if (written) fineTiles[name] = KEPT_1_BYTES else fineStorage = false
                        if (id == run) next(i + 1)
                    }
                } else {
                    next(i + 1)
                }
            }
        }
        next(0)
        return null
    }

    private fun store(lat: Int, lon: Int, samples: ByteArray) {
        val tmp = dir / (DemIndex.nameFor(lat, lon) + ".part")
        HgtProcessor.convert(Buffer().write(samples), HgtProcessor.SIZE_3_ARCSEC, tmp.toString(), highDetail = false, keepNegative = HgtProcessor.keepsNegativeHeights(lat, lon))
        fileSystem.atomicMove(tmp, file(lat, lon))
    }

    /**
     * The heights of [bounds] on the lattice of [perDegree] (3600: 30 m, 1200: 90 m): from the 1″
     * tiles where they're kept, reading only the samples needed; else from the 3″ ones.
     */
    suspend fun readGrid(bounds: GeoBounds, perDegree: Int): DemGrid {
        val blocks = HashMap<Long, HeightTile>()
        for (span in DemGrid.spans(bounds, perDegree, HgtProcessor.SIZE_1_ARCSEC)) {
            val name = nameOf(span.lat, span.lon)
            if (name !in fineTiles) continue
            val bytes = suspendCoroutine { cont ->
                demReadBlock(name, span.size, span.rowFrom, span.rows, span.colFrom, span.cols, span.step) { cont.resume(it?.toByteArray()) }
            }
            if (bytes != null && bytes.size == span.rows * span.cols * 2) blocks[DemIndex.key(span.lat, span.lon)] = SampleBlock(span, bytes)
        }
        val coarse = DemIndex(dir.toString())
        return DemGrid.read(bounds, perDegree) { lat, lon -> blocks[DemIndex.key(lat, lon)] ?: coarse.tile(lat, lon) }
    }

    override fun cancel() {
        if (_state.value.progress == null) return
        run++
        _state.update { it.copy(progress = null) }
        refresh()
    }

    override fun deleteAll() {
        cancel()
        fileSystem.list(dir).forEach { fileSystem.delete(it, mustExist = false) }
        fineTiles.clear()
        refresh()
        if (fineStorage) demClear { refresh() }
    }

    private companion object {
        /** About what one tile's download is (1″, gzipped). */
        const val DOWNLOAD_BYTES = 12_000_000L

        /** What a tile takes kept: 3″ in the app's files, 1″ in the browser's file storage. */
        const val KEPT_3_BYTES = 1201L * 1201 * 2
        const val KEPT_1_BYTES = 3601L * 3601 * 2
    }
}
