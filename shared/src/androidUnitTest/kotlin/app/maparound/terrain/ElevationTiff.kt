package app.maparound.terrain

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

/** A grid of heights for [ElevationTiff]: NaN where there's none. */
internal class Grid(val width: Int, val height: Int, val at: (Int, Int) -> Double)

/**
 * Writes small elevation GeoTIFFs the way GDAL and omap.org.il's script do: one band, tiled or in
 * strips, whole or floating-point numbers, each predictor, Deflate or none, either byte order, a
 * pixel scale and tie point in [epsg], GDAL's no-data, and overviews after the model.
 */
internal class ElevationTiff(
    private val little: Boolean = true,
    private val tile: Int? = 16,
    private val rowsPerStrip: Int = 5,
    private val format: Int = 3,
    private val bits: Int = 32,
    private val predictor: Int = 3,
    private val compression: Int = 8,
    private val noData: String? = "nan",
    private val epsg: Int = 2039,
    private val x0: Double = 200_000.0,
    private val y0: Double = 630_000.0,
    private val cell: Double = 10.0,
) {
    private val size = bits / 8

    fun write(full: Grid, overviews: List<Grid> = emptyList()): ByteArray {
        val o = Out(little)
        o.b.write(if (little) 'I'.code else 'M'.code); o.b.write(if (little) 'I'.code else 'M'.code)
        o.n(42, 2)
        var patchAt = o.size
        o.n(0, 4)
        val patches = ArrayList<Pair<Int, Long>>()
        for ((index, g) in (listOf(full) + overviews).withIndex()) {
            val blocks = blocks(g)
            o.pad()
            val offsets = blocks.map { b -> o.size.toLong().also { o.b.write(b) } }
            val tags = ArrayList<Tag>()
            if (index > 0) tags += Tag(254, 4, longArrayOf(1))
            tags += Tag(256, 4, longArrayOf(g.width.toLong()))
            tags += Tag(257, 4, longArrayOf(g.height.toLong()))
            tags += Tag(258, 3, longArrayOf(bits.toLong()))
            tags += Tag(259, 3, longArrayOf(compression.toLong()))
            tags += Tag(262, 3, longArrayOf(1))
            tags += Tag(277, 3, longArrayOf(1))
            tags += Tag(284, 3, longArrayOf(1))
            tags += Tag(317, 3, longArrayOf(predictor.toLong()))
            tags += Tag(339, 3, longArrayOf(format.toLong()))
            if (tile != null) {
                tags += Tag(322, 3, longArrayOf(tile.toLong()))
                tags += Tag(323, 3, longArrayOf(tile.toLong()))
                tags += Tag(324, 4, offsets.toLongArray())
                tags += Tag(325, 4, blocks.map { it.size.toLong() }.toLongArray())
            } else {
                tags += Tag(273, 4, offsets.toLongArray())
                tags += Tag(278, 4, longArrayOf(rowsPerStrip.toLong()))
                tags += Tag(279, 4, blocks.map { it.size.toLong() }.toLongArray())
            }
            if (index == 0) {
                tags += Tag(33550, 12, doubles = doubleArrayOf(cell, cell, 0.0))
                tags += Tag(33922, 12, doubles = doubleArrayOf(0.0, 0.0, 0.0, x0, y0, 0.0))
                val geo = if (epsg == 4326) longArrayOf(1, 1, 0, 2, 1024, 0, 1, 2, 2048, 0, 1, 4326)
                else longArrayOf(1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 1, 3072, 0, 1, epsg.toLong())
                tags += Tag(34735, 3, geo)
                noData?.let { tags += Tag(42113, 2, text = it) }
            }
            val (at, next) = ifd(o, tags)
            patches += patchAt to at.toLong()
            patchAt = next
        }
        val bytes = o.b.toByteArray()
        for ((at, v) in patches) for (i in 0 until 4) bytes[at + i] = (v shr (8 * if (little) i else 3 - i)).toByte()
        return bytes
    }

    /** Each block's bytes, encoded and compressed. */
    private fun blocks(g: Grid): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        if (tile != null) {
            for (by in 0 until (g.height + tile - 1) / tile) for (bx in 0 until (g.width + tile - 1) / tile) {
                out += compress(encode(g, bx * tile, by * tile, tile, tile))
            }
        } else {
            for (y in 0 until g.height step rowsPerStrip) out += compress(encode(g, 0, y, g.width, minOf(rowsPerStrip, g.height - y)))
        }
        return out
    }

    private fun value(g: Grid, x: Int, y: Int): Double {
        val v = if (x < g.width && y < g.height) g.at(x, y) else Double.NaN
        return if (v.isNaN() && format != 3) noData!!.toDouble() else v
    }

    private fun raw(v: Double): Long = when (format) {
        3 -> if (bits == 32) java.lang.Float.floatToRawIntBits(v.toFloat()).toLong() and 0xFFFFFFFFL else java.lang.Double.doubleToRawLongBits(v)
        else -> v.toLong()
    }

    private fun encode(g: Grid, x0: Int, y0: Int, w: Int, h: Int): ByteArray {
        val rowBytes = w * size
        val out = ByteArray(rowBytes * h)
        for (r in 0 until h) {
            val row = ByteArray(rowBytes)
            when (predictor) {
                3 -> {
                    // Planes of bytes, most significant first, then each byte less the one before.
                    for (x in 0 until w) {
                        val v = raw(value(g, x0 + x, y0 + r))
                        for (k in 0 until size) row[k * w + x] = (v shr (8 * (size - 1 - k))).toByte()
                    }
                    for (i in rowBytes - 1 downTo 1) row[i] = (row[i] - row[i - 1]).toByte()
                }
                else -> {
                    var prev = 0L
                    for (x in 0 until w) {
                        val v = raw(value(g, x0 + x, y0 + r))
                        val s = if (predictor == 2 && x > 0) v - prev else v
                        prev = v
                        for (k in 0 until size) row[x * size + k] = (s shr (8 * if (little) k else size - 1 - k)).toByte()
                    }
                }
            }
            row.copyInto(out, r * rowBytes)
        }
        return out
    }

    private fun compress(b: ByteArray): ByteArray {
        if (compression == 1) return b
        val d = Deflater()
        d.setInput(b)
        d.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    private class Tag(val tag: Int, val type: Int, val longs: LongArray = LongArray(0), val doubles: DoubleArray = DoubleArray(0), val text: String? = null) {
        val count: Int get() = text?.let { it.length + 1 } ?: if (type == 12) doubles.size else longs.size
    }

    private class Out(val little: Boolean) {
        val b = ByteArrayOutputStream()
        val size: Int get() = b.size()
        fun n(v: Long, bytes: Int) { for (i in 0 until bytes) b.write((v shr (8 * if (little) i else bytes - 1 - i)).toInt() and 0xFF) }
        fun pad() { if (b.size() % 2 != 0) b.write(0) }
    }

    /** One directory and its values; where it starts and where its "next" field is. */
    private fun ifd(o: Out, tags: List<Tag>): Pair<Int, Int> {
        o.pad()
        val at = o.size
        val sorted = tags.sortedBy { it.tag }
        val extraAt = at + 2 + sorted.size * 12 + 4
        val extra = Out(little)
        o.n(sorted.size.toLong(), 2)
        for (t in sorted) {
            val raw = Out(little)
            when (t.type) {
                2 -> { raw.b.write(t.text!!.toByteArray()); raw.b.write(0) }
                3 -> t.longs.forEach { raw.n(it, 2) }
                4 -> t.longs.forEach { raw.n(it, 4) }
                12 -> t.doubles.forEach { raw.n(java.lang.Double.doubleToRawLongBits(it), 8) }
            }
            val bytes = raw.b.toByteArray()
            o.n(t.tag.toLong(), 2); o.n(t.type.toLong(), 2); o.n(t.count.toLong(), 4)
            if (bytes.size <= 4) {
                o.b.write(bytes + ByteArray(4 - bytes.size))
            } else {
                o.n((extraAt + extra.size).toLong(), 4)
                extra.b.write(bytes)
                extra.pad()
            }
        }
        val next = o.size
        o.n(0, 4)
        o.b.write(extra.b.toByteArray())
        return at to next
    }
}
