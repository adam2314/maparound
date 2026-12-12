package app.maparound.shared

import app.maparound.shared.mvt.MvtTile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sinh
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Lines and areas reaching far past a tile are cut at [MvtTile.reach]: MapLibre on the phones keeps
 * a line's points as 16-bit numbers (twice 8192 a tile), so a point over 2 tiles off wrapped round and a
 * road to it crossed the tile in a straight piece.
 */
class MvtReachTest {
    private val t = MvtTile(16, 39132, 26434)
    private val n = 1 shl t.z

    /** Latitude and longitude of a point in tile units from the tile's corner (1 = a tile). */
    private fun at(tx: Double, ty: Double): Pair<Double, Double> {
        val lon = (t.x + tx) / n * 360.0 - 180.0
        val lat = atan(sinh(PI * (1 - 2.0 * (t.y + ty) / n))) * 180 / PI
        return lat to lon
    }

    private fun coords(vararg pts: Pair<Double, Double>): DoubleArray =
        pts.flatMap { (tx, ty) -> at(tx, ty).toList() }.toDoubleArray()

    /** The first feature's geometry in [layer]: its parts (MoveTo each), points in tile coordinates. */
    private fun parts(layer: String): List<List<Pair<Long, Long>>> {
        val geom = features(t.encode())[layer]?.firstOrNull() ?: return emptyList()
        val out = ArrayList<MutableList<Pair<Long, Long>>>()
        var x = 0L
        var y = 0L
        var i = 0
        while (i < geom.size) {
            val cmd = geom[i++]
            val id = (cmd and 7).toInt()
            val count = (cmd shr 3).toInt()
            if (id == 7) continue
            repeat(count) {
                x += unzig(geom[i++])
                y += unzig(geom[i++])
                if (id == 1) out += mutableListOf<Pair<Long, Long>>()
                out.last() += x to y
            }
        }
        return out
    }

    private fun assertInReach(parts: List<List<Pair<Long, Long>>>) {
        for (p in parts) for ((x, y) in p) assertTrue(abs(x) <= t.reach && abs(y) <= t.reach, "($x, $y) within ${t.reach}")
    }

    @Test
    fun aLineRunningFarOffIsCutWhereItLeaves() {
        // From the tile's middle east 6 tiles: as it was up to 1¾ tiles, then no more.
        t.layer("line").line(coords(0.5 to 0.5, 6.5 to 0.5), mapOf("highway" to "primary"))
        val parts = parts("line")
        assertEquals(1, parts.size)
        assertInReach(parts)
        assertEquals(2048L to 2048L, parts[0].first())
        assertEquals(t.reach, parts[0].last().first)
        assertTrue(abs(parts[0].last().second - 2048L) <= 1, "along the line: ${parts[0].last()}")
    }

    @Test
    fun aLineGoingOutAndBackIsInTwoPieces() {
        t.layer("line").line(coords(0.5 to 0.5, 5.0 to 0.5, 5.0 to 1.0, 0.5 to 1.0), mapOf("highway" to "track"))
        val parts = parts("line")
        assertEquals(2, parts.size)
        assertInReach(parts)
        assertEquals(2048L to 2048L, parts[0].first())
        assertEquals(2048L to 4096L, parts[1].last())
    }

    @Test
    fun aLineWithinReachIsAsItWas() {
        val line = coords(-1.5 to -1.5, 0.5 to 0.5, 1.7 to 1.0)
        t.layer("line").line(line, mapOf("highway" to "path"))
        val p = parts("line").single()
        assertEquals(3, p.size)
        assertEquals(t.px(line[1]) to t.py(line[0]), p[0])
    }

    @Test
    fun aBigAreaIsCutToTheSquare() {
        // 12 tiles across around this one: cut to the 3½-tile square, still clockwise.
        t.layer("area").polygon(listOf(coords(-6.0 to -6.0, 6.0 to -6.0, 6.0 to 6.0, -6.0 to 6.0, -6.0 to -6.0)), mapOf("landuse" to "forest"))
        val ring = parts("area").single()
        assertInReach(listOf(ring))
        assertEquals(4, ring.size)
        assertEquals(setOf(-t.reach, t.reach), ring.map { it.first }.toSet())
        var area = 0L
        for (i in ring.indices) {
            val j = (i + 1) % ring.size
            area += ring[i].first * ring[j].second - ring[j].first * ring[i].second
        }
        assertTrue(area > 0, "clockwise: $area")
    }

    @Test
    fun whatIsAllOutOfReachIsLeftOut() {
        t.layer("poi").point(at(5.0, 0.5).first, at(5.0, 0.5).second, mapOf("name" to "Far"))
        t.layer("line").line(coords(5.0 to 0.0, 6.0 to 1.0), mapOf("highway" to "track"))
        assertTrue(t.isEmpty)
    }

    private fun unzig(v: Long) = (v ushr 1) xor -(v and 1)

    /** Layer name → its features' geometry commands (a tiny protobuf reader). */
    private fun features(bytes: ByteArray): Map<String, List<List<Long>>> {
        val out = HashMap<String, List<List<Long>>>()
        for ((f, v) in fields(bytes)) {
            if (f != 3) continue
            var name = ""
            val feats = ArrayList<List<Long>>()
            for ((lf, lv) in fields(v as ByteArray)) {
                if (lf == 1) name = (lv as ByteArray).decodeToString()
                if (lf == 2) fields(lv as ByteArray).firstOrNull { it.first == 4 }?.let { feats += packed(it.second as ByteArray) }
            }
            out[name] = feats
        }
        return out
    }

    private fun fields(b: ByteArray): List<Pair<Int, Any>> {
        val out = ArrayList<Pair<Int, Any>>()
        var p = 0
        fun varint(): Long {
            var v = 0L
            var s = 0
            while (true) {
                val x = b[p++].toLong() and 0xFF
                v = v or ((x and 0x7F) shl s)
                if (x and 0x80 == 0L) return v
                s += 7
            }
        }
        while (p < b.size) {
            val key = varint()
            when ((key and 7).toInt()) {
                0 -> out += (key shr 3).toInt() to varint()
                1 -> { out += (key shr 3).toInt() to 0L; p += 8 }
                2 -> { val len = varint().toInt(); out += (key shr 3).toInt() to b.copyOfRange(p, p + len); p += len }
                else -> error("wire type")
            }
        }
        return out
    }

    private fun packed(b: ByteArray): List<Long> {
        val out = ArrayList<Long>()
        var p = 0
        while (p < b.size) {
            var v = 0L
            var s = 0
            while (true) {
                val x = b[p++].toLong() and 0xFF
                v = v or ((x and 0x7F) shl s)
                if (x and 0x80 == 0L) break
                s += 7
            }
            out += v
        }
        return out
    }
}
