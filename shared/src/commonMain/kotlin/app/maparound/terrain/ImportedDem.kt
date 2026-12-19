package app.maparound.terrain

import app.maparound.raster.GeoTiff
import app.maparound.raster.Pixels
import app.maparound.raster.RandomRead
import app.maparound.raster.TiffCodecs
import app.maparound.raster.TiffException
import app.maparound.raster.TiffFile
import app.maparound.raster.TiffImage
import app.maparound.routing.GeoPoint
import app.maparound.shared.MappedFile
import app.maparound.shared.fileSystem
import app.maparound.shared.mapFile
import app.maparound.shared.util.Caches
import app.maparound.shared.zlibInflate
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import okio.Path.Companion.toPath
import kotlin.concurrent.Volatile
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

// Plain Kotlin (Android and iOS): an elevation model the user imported, read in blocks on demand.
// Unit-tested.

/**
 * An elevation model imported by the user: a one-band GeoTIFF of heights in metres, in any
 * projection the raster map reader knows (omap.org.il's Israel model: ITM, 10 m cells), with the
 * reduced copies in the file ([levels]). Heights are interpolated between the 4 cells around a
 * point; where the nearest cell has no data (sea, lakes, outside the survey) there's none, so the
 * 1° tiles take over there.
 */
class ImportedDem private constructor(val path: String, private val id: Int, file: MappedFile) {
    /**
     * One copy of the model: the full one, then each overview, finer first. [fx], [fy]: how many
     * of the full model's cells one of its cells spans, across and down.
     */
    class Level internal constructor(val image: TiffImage, val fx: Double, val fy: Double, val cellMetres: Double) {
        /** The cell's size in degrees of latitude (what [elevation]'s step is in). */
        val cellDegrees: Double = cellMetres / METRES_PER_DEGREE
    }

    private val geo = GeoTiff(TiffFile(RandomRead { pos, len -> file.read(pos, len) }, file.size, heights = true))

    /** The full model's cell, in metres (at its middle). */
    val cellMetres: Double = cellSize()

    val levels: List<Level> = buildList {
        val full = geo.image
        add(Level(full, 1.0, 1.0, cellMetres))
        for (o in geo.overviews) {
            val fx = full.width.toDouble() / o.width
            val fy = full.height.toDouble() / o.height
            if (fx > last().fx * 1.5) add(Level(o, fx, fy, cellMetres * fx))
        }
    }

    /** The full model's cell in degrees of latitude: the finest step it serves. */
    val step: Double = levels[0].cellDegrees

    /** Where it lies (with a cell of margin), in WGS 84. */
    val bounds: GeoBounds = boundsOf()

    /** The size of the file, in bytes. */
    val sizeBytes: Long = file.size

    /** Who made it, as the file says (its Copyright, else its ImageDescription), or null. */
    val credit: String? = listOf(COPYRIGHT, DESCRIPTION).firstNotNullOfOrNull { tag ->
        geo.image.text(tag)?.trim()?.takeIf { it.isNotEmpty() && it.length <= 200 && it.none { c -> c < ' ' } }
    }

    fun contains(lat: Double, lon: Double): Boolean =
        lat >= bounds.minLat && lat <= bounds.maxLat && lon >= bounds.minLon && lon <= bounds.maxLon

    fun overlaps(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double): Boolean =
        maxLat >= bounds.minLat && minLat <= bounds.maxLat && maxLon >= bounds.minLon && minLon <= bounds.maxLon

    /**
     * The height in metres at [lat], [lon] (bilinear), or NaN where the model has none (the
     * nearest cell has none). [step] is
     * the spacing (degrees of latitude) of the grid the point is part of: the coarsest copy whose
     * cells are no bigger serves it, so a far-out view reads few blocks. 0: the full model.
     */
    fun elevation(lat: Double, lon: Double, step: Double = 0.0): Float {
        if (!contains(lat, lon)) return Float.NaN
        var li = 0
        while (li + 1 < levels.size && levels[li + 1].cellDegrees <= step) li++
        val level = levels[li]
        val p = geo.calibration.latLonToPixel(lat, lon)
        val u = p[0] / level.fx - 0.5
        val v = p[1] / level.fy - 0.5
        if (u.isNaN() || v.isNaN()) return Float.NaN
        val img = level.image
        val i = floor(u).toInt()
        val j = floor(v).toInt()
        if (i < -1 || j < -1 || i >= img.width || j >= img.height) return Float.NaN
        // At the outer half cell, the edge cell's height.
        val i0 = i.coerceIn(0, img.width - 1)
        val i1 = (i + 1).coerceIn(0, img.width - 1)
        val j0 = j.coerceIn(0, img.height - 1)
        val j1 = (j + 1).coerceIn(0, img.height - 1)
        val dx = (u - i).toFloat().coerceIn(0f, 1f)
        val dy = (v - j).toFloat().coerceIn(0f, 1f)
        val h00 = cell(li, img, i0, j0)
        val h01 = cell(li, img, i1, j0)
        val h10 = cell(li, img, i0, j1)
        val h11 = cell(li, img, i1, j1)
        if (h00.isNaN() || h01.isNaN() || h10.isNaN() || h11.isNaN()) {
            // At the edge of the data (a coast): none where the nearest cell has none, else the
            // cells that have, by their weights (as omap.org.il's own file was made).
            val nearest = if (dy < 0.5f) (if (dx < 0.5f) h00 else h01) else (if (dx < 0.5f) h10 else h11)
            if (nearest.isNaN()) return Float.NaN
            var sum = 0f
            var weight = 0f
            fun add(h: Float, w: Float) { if (!h.isNaN()) { sum += h * w; weight += w } }
            add(h00, (1 - dx) * (1 - dy)); add(h01, dx * (1 - dy)); add(h10, (1 - dx) * dy); add(h11, dx * dy)
            return if (weight > 0f) sum / weight else nearest
        }
        val top = h00 + (h01 - h00) * dx
        val bottom = h10 + (h11 - h10) * dx
        return top + (bottom - top) * dy
    }

    /** The height of one cell of [level]'s [img], NaN where none. */
    private fun cell(level: Int, img: TiffImage, x: Int, y: Int): Float {
        val bx = x / img.blockWidth
        val by = y / img.blockHeight
        val block = Blocks.get(id, level, by * img.blocksAcross + bx) { decode(img, bx, by) } ?: return Float.NaN
        val k = (y - by * img.blockHeight) * img.blockWidth + (x - bx * img.blockWidth)
        return if (k < block.size) block[k] else Float.NaN
    }

    private fun decode(img: TiffImage, bx: Int, by: Int): FloatArray? = img.heights(bx, by, Codecs)

    private fun cellSize(): Double {
        val img = geo.image
        val c = geo.calibration
        val x = img.width / 2.0
        val y = img.height / 2.0
        val a = c.pixelToLatLon(x, y)
        val b = c.pixelToLatLon(x + 1, y)
        val d = c.pixelToLatLon(x, y + 1)
        fun metres(p: GeoPoint, q: GeoPoint): Double {
            val dy = (q.lat - p.lat) * METRES_PER_DEGREE
            val dx = (q.lon - p.lon) * METRES_PER_DEGREE * cos(p.lat * kotlin.math.PI / 180)
            return sqrt(dx * dx + dy * dy)
        }
        val m = (metres(a, b) + metres(a, d)) / 2
        if (!m.isFinite() || m <= 0) throw TiffException("No size for the model's cells")
        return m
    }

    private fun boundsOf(): GeoBounds {
        val img = geo.image
        val c = geo.calibration
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        // The edges, not only the corners: a projection's straight edge is curved in lat/lon.
        val n = 16
        for (k in 0..n) {
            for ((px, py) in listOf(
                img.width * k / n.toDouble() to 0.0, img.width * k / n.toDouble() to img.height.toDouble(),
                0.0 to img.height * k / n.toDouble(), img.width.toDouble() to img.height * k / n.toDouble(),
            )) {
                val g = c.pixelToLatLon(px, py)
                if (g.lat.isNaN() || g.lon.isNaN()) continue
                minLat = minOf(minLat, g.lat); maxLat = maxOf(maxLat, g.lat)
                minLon = minOf(minLon, g.lon); maxLon = maxOf(maxLon, g.lon)
            }
        }
        if (minLat > maxLat || minLat < -90 || maxLat > 90 || minLon < -180 || maxLon > 180) {
            throw TiffException("The model's place is outside the world")
        }
        return GeoBounds(minLat - step, minLon - step, maxLat + step, maxLon + step)
    }

    /** zlib through the platform; no pictures in an elevation model. */
    private object Codecs : TiffCodecs {
        override fun inflate(data: ByteArray, size: Int): ByteArray = zlibInflate(data)
        override fun decode(data: ByteArray): Pixels? = null
    }

    /**
     * Decoded blocks of every model, one cache for the whole app: Android runs several tile
     * workers, each with its own [DemIndex], and their own caches would multiply the memory.
     * Read without a lock (the map is replaced whole); the oldest-used block goes first.
     */
    internal object Blocks {
        /** About 24 MB of heights (lowered by tests). */
        internal var maxCells = 6_000_000

        private class Entry(val heights: FloatArray?) {
            var used = 0L
        }

        private val lock = SynchronizedObject()

        @Volatile
        private var blocks: Map<Long, Entry> = emptyMap()

        private var clock = 0L

        init {
            Caches.add(::clear)
        }

        private fun key(id: Int, level: Int, block: Int): Long = (id.toLong() shl 48) or (level.toLong() shl 40) or block.toLong()

        fun get(id: Int, level: Int, block: Int, decode: () -> FloatArray?): FloatArray? {
            val k = key(id, level, block)
            blocks[k]?.let { it.used = ++clock; return it.heights }
            // Two threads may decode the same block at once; both results are the same.
            val e = Entry(decode())
            synchronized(lock) {
                e.used = ++clock
                val next = LinkedHashMap(blocks)
                next[k] = e
                var cells = next.values.sumOf { (it.heights?.size ?: 0).toLong() }
                while (cells > maxCells && next.size > 1) {
                    val oldest = next.entries.filter { it.key != k }.minBy { it.value.used }
                    cells -= oldest.value.heights?.size ?: 0
                    next.remove(oldest.key)
                }
                blocks = next
            }
            return e.heights
        }

        /** Forgets [id]'s blocks (its file was removed or replaced). */
        fun forget(id: Int) = synchronized(lock) { blocks = blocks.filterKeys { (it ushr 48).toInt() != id } }

        /** Forgets every block (Android asked for memory). */
        fun clear() = synchronized(lock) { blocks = emptyMap() }

        internal val size: Int get() = blocks.size
    }

    companion object {
        const val METRES_PER_DEGREE = 111_320.0

        // TIFF tags.
        private const val DESCRIPTION = 270
        private const val COPYRIGHT = 33432

        private val lock = SynchronizedObject()

        @Volatile
        private var opened: Map<String, ImportedDem> = emptyMap()
        private var ids = 0

        /**
         * The model in [path], opened once for the app (a new file at the same path, by its size
         * and time, opens anew).
         * @throws TiffException when it isn't an elevation model this reads, or has no place.
         */
        fun open(path: String): ImportedDem {
            val meta = runCatching { fileSystem.metadata(path.toPath()) }.getOrNull()
            val stamp = "$path|${meta?.size}|${meta?.lastModifiedAtMillis}"
            opened[stamp]?.let { return it }
            return synchronized(lock) {
                opened[stamp] ?: run {
                    opened.entries.firstOrNull { it.key.substringBefore('|') == path }?.let { old ->
                        Blocks.forget(old.value.id)
                        opened = opened - old.key
                    }
                    ImportedDem(path, ++ids, mapFile(path)).also { opened = opened + (stamp to it) }
                }
            }
        }

        /** Forgets the model in [path] (removed). */
        fun close(path: String) = synchronized(lock) {
            opened.entries.filter { it.key.substringBefore('|') == path }.forEach { Blocks.forget(it.value.id) }
            opened = opened.filterKeys { it.substringBefore('|') != path }
        }

    }
}
