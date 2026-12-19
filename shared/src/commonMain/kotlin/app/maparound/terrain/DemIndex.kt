package app.maparound.terrain

import app.maparound.shared.MappedFile
import app.maparound.shared.fileSystem
import app.maparound.shared.mapFile
import app.maparound.shared.util.padded
import okio.Path.Companion.toPath
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

// Plain Kotlin (Android and iOS); files through Okio, tiles memory-mapped.

/** A 1° tile's heights, however they're kept. */
interface HeightTile {
    /** Samples per side: 3601 (1 arc-second, ~30 m) or 1201 (3 arc-second, ~90 m). */
    val size: Int

    /** The height at a sample (row 0 = north), as stored: whole metres, or [HgtTile.VOID]. */
    fun sample(row: Int, col: Int): Int

    /** Interpolated height in metres, or NaN where there's none. */
    fun elevation(lat: Double, lon: Double): Float
}

/** One SRTM-style .hgt file: a square grid of big-endian 16-bit heights covering 1°×1°. */
class HgtTile(path: String, val south: Int, val west: Int) : HeightTile {
    private val heights: MappedFile = mapFile(path)

    override val size: Int = sqrt((heights.size / 2).toDouble()).toInt()

    init {
        require(size.toLong() * size * 2 == heights.size && size >= 2) { "Not an HGT file: $path" }
    }

    private fun raw(row: Int, col: Int): Int = heights.shortBE(2L * (row * size + col)).toInt()

    override fun sample(row: Int, col: Int): Int = raw(row, col)

    /** Bilinearly interpolated height in metres, or NaN over data voids. */
    override fun elevation(lat: Double, lon: Double): Float {
        val n = size - 1
        val fy = (south + 1 - lat) * n // rows run north -> south
        val fx = (lon - west) * n
        val r = floor(fy).toInt().coerceIn(0, n - 1)
        val c = floor(fx).toInt().coerceIn(0, n - 1)
        val dy = (fy - r).toFloat().coerceIn(0f, 1f)
        val dx = (fx - c).toFloat().coerceIn(0f, 1f)
        val v00 = raw(r, c)
        val v01 = raw(r, c + 1)
        val v10 = raw(r + 1, c)
        val v11 = raw(r + 1, c + 1)
        if (v00 == VOID || v01 == VOID || v10 == VOID || v11 == VOID) {
            // Fall back to the nearest valid corner so small voids don't punch holes.
            val nearest = listOf(v00, v01, v10, v11).firstOrNull { it != VOID } ?: return Float.NaN
            return nearest.toFloat()
        }
        val top = v00 + (v01 - v00) * dx
        val bottom = v10 + (v11 - v10) * dx
        return top + (bottom - top) * dy
    }

    companion object {
        const val VOID = -32768
    }
}

/** South-west and north-east corners of an area, in degrees. */
data class GeoBounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double) {
    val centerLat: Double get() = (minLat + maxLat) / 2
    val centerLon: Double get() = (minLon + maxLon) / 2
}

/**
 * All .hgt tiles in a folder (named like N46E007.hgt), and the finer models the user imported
 * into its `imported` folder ([imported]: GeoTIFFs, which come first where they have heights). Files are
 * opened lazily on first use; safe to use from several threads.
 */
class DemIndex(val dir: String) {
    private class Entry(val path: String, val name: String, val bytes: Long)

    private val files: Map<Long, Entry>

    /** Opened tiles; replaced whole (copy on write) so readers never lock. */
    @Volatile
    private var open: Map<Long, HgtTile> = emptyMap()

    @Volatile
    private var broken: Set<Long> = emptySet()

    /** Finest sample spacing among the .hgt files, in degrees ([stepIn]: with the finer models). */
    val finestStep: Double

    /** The models the user imported ([IMPORTED] folder), newest first; ones that can't be read are left out. */
    val imported: List<ImportedDem>

    init {
        val found = HashMap<Long, Entry>()
        var finest = 1.0 / 1200
        val listed = runCatching { fileSystem.list(dir.toPath()) }.getOrDefault(emptyList())
        for (p in listed) {
            val (lat, lon) = parseName(p.name) ?: continue
            val bytes = runCatching { fileSystem.metadata(p).size }.getOrNull() ?: continue
            found[key(lat, lon)] = Entry(p.toString(), p.name, bytes)
            if (bytes > 3_000_000L) finest = 1.0 / 3600 // a 1" file is ~25 MB, a 3" one ~2.9 MB
        }
        files = found
        finestStep = finest
        imported = importedFiles(dir).mapNotNull { runCatching { ImportedDem.open(it) }.getOrNull() }
    }

    val isEmpty: Boolean get() = files.isEmpty() && imported.isEmpty()
    val tileCount: Int get() = files.size

    /** Changes whenever the set of files changes; used to know when to rebuild map layers. */
    val fingerprint: String = files.values.sortedBy { it.name }.joinToString("|") { "${it.name}:${it.bytes}" } +
        imported.joinToString("") { "|imported:${it.path.substringAfterLast('/')}:${it.sizeBytes}" }

    fun bounds(): GeoBounds? {
        val boxes = imported.map { it.bounds } + if (files.isEmpty()) emptyList() else {
            val lats = files.keys.map { (it shr 32).toInt() }
            val lons = files.keys.map { it.toInt() }
            listOf(GeoBounds(lats.min().toDouble(), lons.min().toDouble(), (lats.max() + 1).toDouble(), (lons.max() + 1).toDouble()))
        }
        if (boxes.isEmpty()) return null
        return GeoBounds(
            boxes.minOf { it.minLat }.coerceAtLeast(-85.0),
            boxes.minOf { it.minLon },
            boxes.maxOf { it.maxLat }.coerceAtMost(85.0),
            boxes.maxOf { it.maxLon },
        )
    }

    /** Whether the 1° tile at [lat], [lon] is downloaded (the finer models aside). */
    fun covers(lat: Int, lon: Int): Boolean = files.containsKey(key(lat, lon))

    /** Whether one of the finer models reaches [lat], [lon] (it may still have no heights there). */
    fun importedAt(lat: Double, lon: Double): Boolean = imported.any { it.contains(lat, lon) }

    /** True if any 1° tile or finer model overlapping the box has data. */
    fun hasDataIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double): Boolean {
        if (imported.any { it.overlaps(minLat, minLon, maxLat, maxLon) }) return true
        for (lat in floor(minLat).toInt()..floor(maxLat).toInt()) {
            for (lon in floor(minLon).toInt()..floor(maxLon).toInt()) {
                if (covers(lat, lon)) return true
            }
        }
        return false
    }

    /** The finest sample spacing (degrees) in the box: a finer model's where one reaches it. */
    fun stepIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double): Double =
        imported.filter { it.overlaps(minLat, minLon, maxLat, maxLon) }.minOfOrNull { it.step }?.coerceAtMost(finestStep) ?: finestStep

    /**
     * The height in metres at [lat], [lon] (bilinear), or NaN where there's none. A finer model
     * answers first where it has heights; [step] (degrees) is the spacing of the grid the point is
     * part of, so it reads a reduced copy for a far-out view (0: a single point, full detail).
     */
    fun elevation(lat: Double, lon: Double, step: Double = 0.0): Float {
        for (f in imported) {
            if (!f.contains(lat, lon)) continue
            val h = f.elevation(lat, lon, step)
            if (!h.isNaN()) return h
        }
        val k = key(floor(lat).toInt(), floor(lon).toInt())
        val tile = open[k] ?: load(k) ?: return Float.NaN
        return tile.elevation(lat, lon)
    }

    /** The tile whose south-west corner is at [lat], [lon], or null when there's none. */
    fun tile(lat: Int, lon: Int): HgtTile? {
        val k = key(lat, lon)
        return open[k] ?: load(k)
    }

    private fun load(k: Long): HgtTile? {
        if (k in broken) return null
        val file = files[k] ?: return null
        // Two threads may map the same file at once; both mappings are valid and one is kept.
        return try {
            val tile = HgtTile(file.path, (k shr 32).toInt(), k.toInt())
            open = open + (k to tile)
            tile
        } catch (e: Exception) {
            broken = broken + k
            null
        }
    }

    companion object {
        /** The folder in the elevation folder for the models the user imported. */
        const val IMPORTED = "imported"

        /** The models in [dir]'s [IMPORTED] folder (.tif, .tiff), newest first. */
        fun importedFiles(dir: String): List<String> {
            val folder = dir.toPath() / IMPORTED
            val listed = runCatching { fileSystem.list(folder) }.getOrDefault(emptyList())
            return listed.filter { it.name.endsWith(".tif", true) || it.name.endsWith(".tiff", true) }
                .map { it to (runCatching { fileSystem.metadata(it).lastModifiedAtMillis }.getOrNull() ?: 0L) }
                .sortedByDescending { it.second }
                .map { it.first.toString() }
        }

        private val NAME = Regex("""^([NS])(\d{1,2})([EW])(\d{1,3})\.hgt$""", RegexOption.IGNORE_CASE)

        fun key(lat: Int, lon: Int): Long = (lat.toLong() shl 32) or (lon.toLong() and 0xFFFFFFFFL)

        /** "N46E007.hgt" -> (46, 7); "S05W078.hgt" -> (-5, -78). */
        fun parseName(name: String): Pair<Int, Int>? {
            val m = NAME.matchEntire(name) ?: return null
            val lat = m.groupValues[2].toInt() * if (m.groupValues[1].equals("S", true)) -1 else 1
            val lon = m.groupValues[4].toInt() * if (m.groupValues[3].equals("W", true)) -1 else 1
            return lat to lon
        }

        fun nameFor(lat: Int, lon: Int): String =
            (if (lat >= 0) "N" else "S") + padded(abs(lat), 2) + (if (lon >= 0) "E" else "W") + padded(abs(lon), 3)
    }
}
