package app.maparound.shared.mvt

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlin.math.tan

// Mapbox Vector Tile (MVT 2.1) writer: the format MapLibre draws. Plain Kotlin, unit-tested.

/** One MVT tile being built; add features to layers, then [encode]. */
class MvtTile(val z: Int, val x: Int, val y: Int, val extent: Int = 4096) {
    private val layers = LinkedHashMap<String, Layer>()

    fun layer(name: String): Layer = layers.getOrPut(name) { Layer(name) }

    val isEmpty: Boolean get() = layers.values.all { it.featureCount == 0 }

    /** Tile-local coordinates (0..extent across the tile) of a lat/lon. */
    fun px(lon: Double): Long = floor(((lon + 180.0) / 360.0 * (1L shl z) - x) * extent + 0.5).toLong()
    fun py(lat: Double): Long {
        val r = lat.coerceIn(-85.05112877980659, 85.05112877980659) * PI / 180.0
        val v = (1.0 - ln(tan(r) + 1.0 / kotlin.math.cos(r)) / PI) / 2.0 * (1L shl z)
        return floor((v - y) * extent + 0.5).toLong()
    }

    inner class Layer(val name: String) {
        /** The features, each written as the layer's field 2 straight away (no array of its own). */
        private val features = Pb()
        internal var featureCount = 0
            private set
        private val keys = LinkedHashMap<String, Int>()
        private val values = LinkedHashMap<Any, Int>()

        // Made again for each feature: a tile has thousands (docs/PERFORMANCE_PLAN.md).
        private val geometry = Geometry()
        private val tags = Pb()
        private val feature = Pb()

        /** A point; [props] values may be String, Int, Long, Double, Float or Boolean. Left out beyond [reach]. */
        fun point(lat: Double, lon: Double, props: Map<String, Any>) {
            val x = px(lon)
            val y = py(lat)
            if (!inReach(x, y)) return
            val g = geometry.start()
            g.moveTo(x, y)
            add(TYPE_POINT, g, props)
        }

        /** A line from [lat0, lon0, lat1, lon1, …], cut at [reach] (in pieces where it leaves and comes back). */
        fun line(coords: DoubleArray, props: Map<String, Any>) {
            val parts = cutLine(quantize(coords))
            if (parts.isEmpty()) return
            val g = geometry.start()
            for (p in parts) g.path(p, closed = false)
            add(TYPE_LINE, g, props)
        }

        /**
         * A polygon: outer ring first, then holes, each [lat0, lon0, …]. Winding is fixed as MVT
         * requires (outer rings positive area in tile coordinates, holes negative).
         */
        fun polygon(rings: List<DoubleArray>, props: Map<String, Any>) {
            val g = geometry.start()
            var any = false
            rings.forEachIndexed { i, ring ->
                var pts = quantize(ring)
                // Drop the closing point; ClosePath closes the ring.
                if (pts.size >= 4 && pts[0] == pts[pts.size - 2] && pts[1] == pts[pts.size - 1]) pts = pts.copyOf(pts.size - 2)
                pts = cutRing(pts)
                if (pts.size < 6) return@forEachIndexed
                val area = area(pts)
                if (area == 0L) return@forEachIndexed
                val outer = i == 0
                if ((outer && area < 0) || (!outer && area > 0)) pts = reverse(pts)
                g.path(pts, closed = true)
                any = true
            }
            if (any) add(TYPE_POLYGON, g, props)
        }

        private fun add(type: Int, g: Geometry, props: Map<String, Any>) {
            val f = feature.apply { reset() }
            tags.reset()
            for ((k, v) in props) {
                val key = keys.getOrPut(k) { keys.size }
                val value = values.getOrPut(normalize(v)) { values.size }
                tags.rawVarint(key.toLong())
                tags.rawVarint(value.toLong())
            }
            if (props.isNotEmpty()) f.bytes(2, tags) // tags (packed)
            f.varint(3, type.toLong())
            f.bytes(4, g.out) // geometry (packed)
            features.bytes(2, f)
            featureCount++
        }

        internal fun encode(): ByteArray {
            val l = Pb()
            l.varint(15, 2) // version
            l.string(1, name)
            l.raw(features)
            for (k in keys.keys) l.string(3, k)
            for (v in values.keys) l.bytes(4, valueMessage(v))
            l.varint(5, extent.toLong())
            return l.toByteArray()
        }
    }

    fun encode(): ByteArray {
        val t = Pb()
        for (l in layers.values) if (l.featureCount > 0) t.bytes(3, l.encode())
        return t.toByteArray()
    }

    private fun quantize(coords: DoubleArray): LongArray {
        val out = LongArray(coords.size)
        var n = 0
        var i = 0
        while (i < coords.size) {
            val xx = px(coords[i + 1])
            val yy = py(coords[i])
            if (n == 0 || xx != out[n - 2] || yy != out[n - 1]) {
                out[n++] = xx
                out[n++] = yy
            }
            i += 2
        }
        return out.copyOf(n)
    }

    /**
     * How far from the tile's corner its coordinates go, either way: 1¾ tiles. MapLibre on the
     * phones keeps a tile's points as 16-bit numbers at 8192 a tile, a line's at twice that (a bit
     * for its corners), so a line's point more than 2 tiles off wraps round to the other side, and
     * the line to it drew a straight piece across the tile. The maps' ways reach that far: a map
     * file gives a way whole to every tile of its zoom-14 one, 4 of our zoom-16 tiles across.
     */
    val reach: Long = extent * 7L / 4

    private fun inReach(x: Long, y: Long) = x in -reach..reach && y in -reach..reach

    /** Line [p]'s pieces within [reach]: as it is when all of it is. */
    private fun cutLine(p: LongArray): List<LongArray> {
        val n = p.size / 2
        if (n < 2) return emptyList()
        if ((0 until n).all { inReach(p[2 * it], p[2 * it + 1]) }) return listOf(p)
        val parts = ArrayList<LongArray>()
        val part = Longs()
        fun end() {
            if (part.size >= 4) parts += part.toLongArray()
            part.clear()
        }
        fun add(x: Long, y: Long) {
            if (part.size < 2 || part[part.size - 2] != x || part[part.size - 1] != y) {
                part += x
                part += y
            }
        }
        for (i in 0 until n - 1) {
            val bx = p[2 * i + 2]
            val by = p[2 * i + 3]
            val s = cutSegment(p[2 * i], p[2 * i + 1], bx, by)
            if (s == null) {
                end()
                continue
            }
            // Coming back in: a new piece.
            if (part.isNotEmpty() && (part[part.size - 2] != s[0] || part[part.size - 1] != s[1])) end()
            add(s[0], s[1])
            add(s[2], s[3])
            // Going out: this piece ends.
            if (s[2] != bx || s[3] != by) end()
        }
        end()
        return parts
    }

    /** The part of segment A–B within [reach] (Liang–Barsky), or null when none is. */
    private fun cutSegment(ax: Long, ay: Long, bx: Long, by: Long): LongArray? {
        val dx = (bx - ax).toDouble()
        val dy = (by - ay).toDouble()
        val r = reach.toDouble()
        var t0 = 0.0
        var t1 = 1.0
        val ps = doubleArrayOf(-dx, dx, -dy, dy)
        val qs = doubleArrayOf(ax + r, r - ax, ay + r, r - ay)
        for (k in 0..3) {
            val pk = ps[k]
            val qk = qs[k]
            if (pk == 0.0) {
                if (qk < 0) return null
            } else {
                val t = qk / pk
                if (pk < 0) {
                    if (t > t1) return null
                    if (t > t0) t0 = t
                } else {
                    if (t < t0) return null
                    if (t < t1) t1 = t
                }
            }
        }
        fun at(a: Long, d: Double, t: Double): Long = if (t == 0.0) a else (a + t * d).roundToLong().coerceIn(-reach, reach)
        return longArrayOf(at(ax, dx, t0), at(ay, dy, t0), if (t1 == 1.0) bx else at(ax, dx, t1), if (t1 == 1.0) by else at(ay, dy, t1))
    }

    /** Ring [p] (without its closing point) cut at [reach] (Sutherland–Hodgman): as it is when all of it is within. */
    private fun cutRing(p: LongArray): LongArray {
        val n = p.size / 2
        if ((0 until n).all { inReach(p[2 * it], p[2 * it + 1]) }) return p
        var pts = p
        for (side in 0..3) {
            pts = cutRingAt(pts, side)
            if (pts.isEmpty()) return pts
        }
        // Without repeated points (the cut can round two to one).
        val out = Longs(pts.size)
        for (i in 0 until pts.size / 2) {
            val x = pts[2 * i]
            val y = pts[2 * i + 1]
            if (out.size >= 2 && out[out.size - 2] == x && out[out.size - 1] == y) continue
            out += x
            out += y
        }
        if (out.size >= 4 && out[0] == out[out.size - 2] && out[1] == out[out.size - 1]) {
            out.drop(2)
        }
        return out.toLongArray()
    }

    /** Ring [p] cut at one side of the square: 0 west, 1 east, 2 north, 3 south. */
    private fun cutRingAt(p: LongArray, side: Int): LongArray {
        val n = p.size / 2
        if (n == 0) return p
        val limit = if (side % 2 == 0) -reach else reach
        fun inside(x: Long, y: Long): Boolean {
            val v = if (side < 2) x else y
            return if (side % 2 == 0) v >= limit else v <= limit
        }
        val out = Longs(p.size + 8)
        fun crossing(ax: Long, ay: Long, bx: Long, by: Long) {
            if (side < 2) {
                val t = (limit - ax).toDouble() / (bx - ax)
                out += limit
                out += (ay + t * (by - ay)).roundToLong()
            } else {
                val t = (limit - ay).toDouble() / (by - ay)
                out += (ax + t * (bx - ax)).roundToLong()
                out += limit
            }
        }
        var px = p[2 * n - 2]
        var py = p[2 * n - 1]
        var pIn = inside(px, py)
        for (i in 0 until n) {
            val x = p[2 * i]
            val y = p[2 * i + 1]
            val cIn = inside(x, y)
            if (cIn) {
                if (!pIn) crossing(px, py, x, y)
                out += x
                out += y
            } else if (pIn) {
                crossing(px, py, x, y)
            }
            px = x
            py = y
            pIn = cIn
        }
        return out.toLongArray()
    }

    /** Twice the signed area (tile coordinates, y down): positive = clockwise on screen. */
    private fun area(p: LongArray): Long {
        var a = 0L
        val n = p.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            a += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1]
        }
        return a
    }

    private fun reverse(p: LongArray): LongArray {
        val n = p.size / 2
        return LongArray(p.size) { k -> val i = n - 1 - k / 2; p[2 * i + k % 2] }
    }

    /** A feature's geometry; one per layer, [start]ed again for each feature. */
    private class Geometry {
        val out = Pb()
        private var cx = 0L
        private var cy = 0L

        fun start(): Geometry {
            out.reset()
            cx = 0L
            cy = 0L
            return this
        }

        fun moveTo(x: Long, y: Long) {
            out.rawVarint(command(1, 1))
            delta(x, y)
        }

        fun path(p: LongArray, closed: Boolean) {
            out.rawVarint(command(1, 1))
            delta(p[0], p[1])
            val n = p.size / 2 - 1
            if (n > 0) {
                out.rawVarint(command(2, n))
                for (i in 1..n) delta(p[2 * i], p[2 * i + 1])
            }
            if (closed) out.rawVarint(command(7, 1))
        }

        private fun delta(x: Long, y: Long) {
            out.rawVarint(zigzag(x - cx))
            out.rawVarint(zigzag(y - cy))
            cx = x
            cy = y
        }

        private fun command(id: Int, count: Int): Long = ((id and 7) or (count shl 3)).toLong()
        private fun zigzag(v: Long): Long = (v shl 1) xor (v shr 63)
    }

    companion object {
        const val TYPE_POINT = 1
        const val TYPE_LINE = 2
        const val TYPE_POLYGON = 3

        private fun normalize(v: Any): Any = when (v) {
            is Int -> v.toLong()
            is Float -> v.toDouble()
            else -> v
        }

        private fun valueMessage(v: Any): ByteArray {
            val m = Pb()
            when (v) {
                is String -> m.string(1, v)
                is Double -> m.fixed64(3, v.toRawBits())
                is Long -> if (v >= 0) m.varint(5, v) else m.varint(6, (v shl 1) xor (v shr 63)) // uint / sint
                is Boolean -> m.varint(7, if (v) 1 else 0)
                else -> m.string(1, v.toString())
            }
            return m.toByteArray()
        }
    }
}

/** Minimal protobuf writer. */
internal class Pb {
    private var buf = ByteArray(256)
    private var n = 0

    private fun ensure(k: Int) {
        if (n + k > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + k))
    }

    fun rawVarint(v: Long) {
        ensure(10)
        var x = v
        while (x and 0x7FL.inv() != 0L) {
            buf[n++] = ((x and 0x7F) or 0x80).toByte()
            x = x ushr 7
        }
        buf[n++] = x.toByte()
    }

    fun varint(field: Int, v: Long) {
        rawVarint((field shl 3).toLong())
        rawVarint(v)
    }

    fun fixed64(field: Int, v: Long) {
        rawVarint(((field shl 3) or 1).toLong())
        ensure(8)
        for (i in 0 until 8) buf[n++] = (v ushr (8 * i)).toByte()
    }

    fun bytes(field: Int, b: ByteArray) {
        rawVarint(((field shl 3) or 2).toLong())
        rawVarint(b.size.toLong())
        ensure(b.size)
        b.copyInto(buf, n)
        n += b.size
    }

    /** [b]'s bytes as field [field], copied from its buffer. */
    fun bytes(field: Int, b: Pb) {
        rawVarint(((field shl 3) or 2).toLong())
        rawVarint(b.n.toLong())
        raw(b)
    }

    /** [b]'s bytes as they are (fields it already holds). */
    fun raw(b: Pb) {
        ensure(b.n)
        b.buf.copyInto(buf, n, 0, b.n)
        n += b.n
    }

    /** Empty again, its buffer kept. */
    fun reset() {
        n = 0
    }

    fun string(field: Int, s: String) = bytes(field, s.encodeToByteArray())

    fun toByteArray(): ByteArray = buf.copyOf(n)
}


/** A growing list of coordinates, in a LongArray (an ArrayList<Long> boxes each one). */
private class Longs(capacity: Int = 16) {
    private var a = LongArray(maxOf(capacity, 4))
    var size = 0
        private set

    operator fun get(i: Int): Long = a[i]

    operator fun plusAssign(v: Long) {
        if (size == a.size) a = a.copyOf(size * 2)
        a[size++] = v
    }

    fun isNotEmpty() = size > 0

    /** The last [n] taken off. */
    fun drop(n: Int) {
        size -= n
    }

    fun clear() {
        size = 0
    }

    fun toLongArray(): LongArray = a.copyOf(size)
}
