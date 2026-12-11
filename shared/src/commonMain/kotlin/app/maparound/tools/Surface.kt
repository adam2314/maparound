package app.maparound.tools

import app.maparound.routing.Geo
import app.maparound.routing.GeoPoint
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfPoi
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.shared.util.toRadians
import app.maparound.three.Buildings
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What stands on the ground along the straight line from A to B, from the offline maps:
 * buildings, woods, orchards, scrub and single trees, each as a stretch of the line with a height.
 * The line of sight counts them as obstacles and draws them in its side view. Plain Kotlin,
 * unit-tested; read where the maps are ([MapTiles.surface][app.maparound.shared.MapTiles.surface]).
 */
class SurfaceAlong(
    /** Sorted by where they start. */
    val items: List<Item>,
    /** Whether an offline map reaches the line at all (else nothing on it says nothing). */
    val covered: Boolean = true,
) {
    enum class Kind { BUILDING, FOREST, ORCHARD, SCRUB, TREE }

    /**
     * [fromM]..[toM]: where it crosses the line, in metres from A. [heightM] above the ground; from
     * the map when [tagged] (a height or a number of floors), else a usual height for the [kind].
     */
    class Item(val kind: Kind, val fromM: Double, val toM: Double, val heightM: Double, val tagged: Boolean)

    val isEmpty: Boolean get() = items.isEmpty()

    /** For each of the [distances] (metres from A, ascending): the tallest item there, or null. */
    fun coverAt(distances: DoubleArray): Array<Item?> {
        val out = arrayOfNulls<Item>(distances.size)
        for (item in items) {
            var i = firstAtOrAfter(distances, item.fromM)
            while (i < distances.size && distances[i] <= item.toM) {
                if ((out[i]?.heightM ?: -1.0) < item.heightM) out[i] = item
                i++
            }
        }
        return out
    }

    /**
     * Where the line of sight should look at what's here: just inside each item's two ends, its
     * middle, and just outside its ends (so the side view's walls stand straight).
     */
    fun edges(): List<Double> = items.flatMap { item ->
        val e = min(0.25, (item.toM - item.fromM) / 4)
        listOf(item.fromM - e, item.fromM + e, (item.fromM + item.toM) / 2, item.toM - e, item.toM + e)
    }

    /** As bytes for the web's tile worker: [decode] reads them. */
    fun encode(): ByteArray {
        val out = ByteArray(HEAD_BYTES + items.size * ITEM_BYTES)
        putInt(out, 0, items.size)
        out[4] = if (covered) 1 else 0
        items.forEachIndexed { i, it ->
            val at = HEAD_BYTES + i * ITEM_BYTES
            out[at] = it.kind.ordinal.toByte()
            out[at + 1] = if (it.tagged) 1 else 0
            putInt(out, at + 2, it.fromM.toFloat().toRawBits())
            putInt(out, at + 6, it.toM.toFloat().toRawBits())
            putInt(out, at + 10, it.heightM.toFloat().toRawBits())
        }
        return out
    }

    companion object {
        /** The read zoom: the maps' most detailed data (buildings and trees appear at 16–17). */
        const val READ_ZOOM = 17

        /** Woods, orchards and scrub this close to A or B don't block it: one stands at their edge or in a clearing. */
        const val CLEAR_M = 20.0

        /** Usual heights when the map gives none. */
        const val FOREST_M = 15.0
        const val ORCHARD_M = 4.0
        const val SCRUB_M = 2.0
        const val TREE_M = 8.0

        /** A single tree's crown, and a row of trees' width, across. */
        const val CROWN_M = 6.0

        /** At most this many, the nearest A first (a long line through a city). */
        const val MAX_ITEMS = 20_000

        /** Lines longer than this get none: too much to read, and too small to see in the side view. */
        const val MAX_LINE_M = 100_000.0

        private const val HEAD_BYTES = 5
        private const val ITEM_BYTES = 14

        /** The request for them from the tile service: `/surface/<lat>,<lon>/<lat>,<lon>`. */
        fun path(a: GeoPoint, b: GeoPoint): String = "/surface/${a.lat},${a.lon}/${b.lat},${b.lon}"

        /** A and B from a [path]'s parts after "surface", or null. */
        fun parse(a: String, b: String): Pair<GeoPoint, GeoPoint>? {
            fun point(s: String): GeoPoint? {
                val lat = s.substringBefore(',').toDoubleOrNull() ?: return null
                val lon = s.substringAfter(',', "").toDoubleOrNull() ?: return null
                return if (lat in -90.0..90.0 && lon in -180.0..180.0) GeoPoint(lat, lon) else null
            }
            return (point(a) ?: return null) to (point(b) ?: return null)
        }

        fun decode(bytes: ByteArray): SurfaceAlong? = runCatching {
            val n = getInt(bytes, 0)
            require(n in 0..MAX_ITEMS && bytes.size == HEAD_BYTES + n * ITEM_BYTES)
            SurfaceAlong(List(n) { i ->
                val at = HEAD_BYTES + i * ITEM_BYTES
                Item(
                    Kind.entries[bytes[at].toInt()],
                    Float.fromBits(getInt(bytes, at + 2)).toDouble(),
                    Float.fromBits(getInt(bytes, at + 6)).toDouble(),
                    Float.fromBits(getInt(bytes, at + 10)).toDouble(),
                    bytes[at + 1].toInt() != 0,
                )
            }, covered = bytes[4].toInt() != 0)
        }.getOrNull()

        /**
         * What [maps] have along A–B. Reads the blocks the line crosses at [READ_ZOOM], in each map
         * that reaches it. Blocking.
         */
        fun read(maps: List<MapsforgeFile>, a: GeoPoint, b: GeoPoint): SurfaceAlong {
            if (Geo.distance(a, b) > MAX_LINE_M) return SurfaceAlong(emptyList(), covered = false)
            var covered = false
            val ways = ArrayList<MfWay>()
            val pois = ArrayList<MfPoi>()
            val south = min(a.lat, b.lat)
            val north = max(a.lat, b.lat)
            val west = min(a.lon, b.lon)
            val east = max(a.lon, b.lon)
            for (m in maps) {
                val h = m.header
                if (h.minLat > north || h.maxLat < south || h.minLon > east || h.maxLon < west) continue
                covered = true
                val z = m.header.subFileFor(READ_ZOOM.coerceIn(h.minZoom, h.maxZoom)).baseZoom
                for ((x, y) in blocksAlong(a, b, z)) {
                    // Just inside the block, so only it is read (a way crossing several is in each).
                    val e = 1e-7
                    val data = m.readArea(
                        READ_ZOOM,
                        MapsforgeFile.tileLat(y + 1, z) + e, MapsforgeFile.tileLon(x, z) + e,
                        MapsforgeFile.tileLat(y, z) - e, MapsforgeFile.tileLon(x + 1, z) - e,
                    )
                    for (w in data.ways) if (kindOf(w.tags.associate { it.key to it.value }, w) != null) ways += w
                    for (p in data.pois) if (p.tags.any { it.key == "natural" && it.value == "tree" }) pois += p
                }
            }
            return SurfaceAlong(along(ways, pois, a, b), covered)
        }

        /** The map blocks (x, y at zoom [z]) the line A–B goes through. */
        fun blocksAlong(a: GeoPoint, b: GeoPoint, z: Int): Set<Pair<Int, Int>> {
            val out = LinkedHashSet<Pair<Int, Int>>()
            // Every ~20 m, and the neighbours where the line passes near a block's corner.
            val n = (Geo.distance(a, b) / 20).toInt().coerceIn(1, 50_000)
            for (i in 0..n) {
                val t = i.toDouble() / n
                val lat = a.lat + (b.lat - a.lat) * t
                val lon = a.lon + (b.lon - a.lon) * t
                out += MapsforgeFile.lonToTileX(lon, z) to MapsforgeFile.latToTileY(lat, z)
            }
            return out
        }

        /** What these [ways] and tree [pois] put on the line A–B (see [SurfaceAlong]). */
        fun along(ways: List<MfWay>, pois: List<MfPoi>, a: GeoPoint, b: GeoPoint): List<Item> {
            val dist = Geo.distance(a, b)
            if (dist < 1) return emptyList()
            val line = Line(a, b)
            // From the line's plane units (metres in a flat frame) to metres along the great circle.
            val scale = dist / line.length
            val out = ArrayList<Item>()
            for (w in ways) {
                val tags = w.tags.associate { it.key to it.value }
                val kind = kindOf(tags, w) ?: continue
                val (height, tagged) = heightOf(kind, tags)
                if (kind == Kind.TREE) {
                    // A row of trees: where the line crosses it.
                    for (ring in w.rings) for (t in line.crossings(ring, closed = false)) {
                        out += Item(kind, t * dist - CROWN_M / 2, t * dist + CROWN_M / 2, height, tagged)
                    }
                    continue
                }
                for ((t0, t1) in line.inside(w.rings)) out += Item(kind, t0 * dist, t1 * dist, height, tagged)
            }
            for (p in pois) {
                val tags = p.tags.associate { it.key to it.value }
                val (t, off) = line.nearest(p.lat, p.lon)
                val r = (tags["diameter_crown"]?.let(::number) ?: CROWN_M) / 2
                if (off >= r || t < 0 || t > 1) continue
                val half = sqrt(r * r - off * off) * scale
                val (height, tagged) = heightOf(Kind.TREE, tags)
                out += Item(Kind.TREE, t * dist - half, t * dist + half, height, tagged)
            }
            return cleared(out, dist)
        }

        /**
         * Leaves out the building A or B stands on (its height is what one gives as the eye's or
         * target's), what's this close to A or B of woods and such ([CLEAR_M]), and the same thing
         * twice (overlapping maps, a way stored in several blocks).
         */
        private fun cleared(items: List<Item>, dist: Double): List<Item> {
            val seen = HashSet<String>()
            val out = ArrayList<Item>()
            for (it in items.sortedBy { it.fromM }) {
                val from = it.fromM.coerceAtLeast(0.0)
                val to = it.toM.coerceAtMost(dist)
                if (to <= from) continue
                val kept = if (it.kind == Kind.BUILDING) {
                    if (from <= 0.5 || to >= dist - 0.5) continue
                    Item(it.kind, from, to, it.heightM, it.tagged)
                } else {
                    val f = max(from, CLEAR_M)
                    val t = min(to, dist - CLEAR_M)
                    if (t <= f) continue
                    Item(it.kind, f, t, it.heightM, it.tagged)
                }
                val key = "${kept.kind}|${(kept.fromM * 10).toLong()}|${(kept.toM * 10).toLong()}|${kept.heightM}"
                if (seen.add(key)) out += kept
                if (out.size >= MAX_ITEMS) break
            }
            return out
        }

        /** What a way is for the line of sight, or null when it's nothing that stands up. */
        fun kindOf(tags: Map<String, String>, w: MfWay): Kind? {
            val building = tags["building"] ?: tags["building:part"]
            return when {
                tags["natural"] == "tree_row" -> Kind.TREE
                !MapsforgeToMvt.isArea(w) -> null
                building != null && building != "no" -> Kind.BUILDING
                tags["landuse"] == "forest" || tags["natural"] == "wood" -> Kind.FOREST
                tags["landuse"] == "orchard" -> Kind.ORCHARD
                tags["natural"] == "scrub" -> Kind.SCRUB
                else -> null
            }
        }

        /** Height in metres, and whether it's from the map. */
        fun heightOf(kind: Kind, tags: Map<String, String>): Pair<Double, Boolean> {
            if (kind == Kind.BUILDING) {
                val tagged = tags["height"]?.let(::number) != null || tags["building:levels"]?.let(::number) != null
                return Buildings.heightOf(tags).toDouble() to tagged
            }
            tags["height"]?.let(::number)?.takeIf { it in 0.3..150.0 }?.let { return it to true }
            return when (kind) {
                Kind.FOREST -> FOREST_M
                Kind.ORCHARD -> ORCHARD_M
                Kind.SCRUB -> SCRUB_M
                else -> TREE_M
            } to false
        }

        private fun number(s: String): Double? = Regex("""^\s*([0-9]+(?:\.[0-9]+)?)""").find(s)?.groupValues?.get(1)?.toDoubleOrNull()

        private fun firstAtOrAfter(a: DoubleArray, v: Double): Int {
            var lo = 0
            var hi = a.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (a[mid] < v) lo = mid + 1 else hi = mid
            }
            return lo
        }

        private fun putInt(b: ByteArray, at: Int, v: Int) {
            b[at] = (v ushr 24).toByte(); b[at + 1] = (v ushr 16).toByte(); b[at + 2] = (v ushr 8).toByte(); b[at + 3] = v.toByte()
        }

        private fun getInt(b: ByteArray, at: Int): Int =
            ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
                ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
    }

    /**
     * The line A–B in a flat frame around A (metres east and north), where t = 0 at A and 1 at B,
     * as the line of sight samples it (straight in latitude and longitude).
     */
    private class Line(a: GeoPoint, b: GeoPoint) {
        private val lat0 = a.lat
        private val lon0 = a.lon
        private val kx = 111_320.0 * cos(toRadians((a.lat + b.lat) / 2))
        private val ky = 110_574.0
        val dx = (b.lon - a.lon) * kx
        val dy = (b.lat - a.lat) * ky
        val length = hypot(dx, dy)

        fun x(lon: Double) = (lon - lon0) * kx
        fun y(lat: Double) = (lat - lat0) * ky

        /** Where along the line (t) it crosses a ring's edges ([closed]: also the last point to the first). */
        fun crossings(ring: DoubleArray, closed: Boolean): List<Double> {
            val out = ArrayList<Double>()
            val n = ring.size / 2
            if (n < 2) return out
            for (i in 0 until (if (closed) n else n - 1)) {
                val j = (i + 1) % n
                val qx = x(ring[2 * i + 1])
                val qy = y(ring[2 * i])
                val ex = x(ring[2 * j + 1]) - qx
                val ey = y(ring[2 * j]) - qy
                val den = dx * ey - dy * ex
                if (abs(den) < 1e-12) continue
                val t = (qx * ey - qy * ex) / den
                val s = (qx * dy - qy * dx) / den
                if (t in 0.0..1.0 && s >= 0 && s < 1) out += t
            }
            return out
        }

        /** The stretches (t from, t to) of the line inside an area of these rings (even-odd, so holes stay open). */
        fun inside(rings: List<DoubleArray>): List<Pair<Double, Double>> {
            // A quick look at the outline's box first: most ways are nowhere near.
            var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
            for (r in rings) for (i in r.indices step 2) {
                val px = x(r[i + 1]); val py = y(r[i])
                minX = min(minX, px); maxX = max(maxX, px); minY = min(minY, py); maxY = max(maxY, py)
            }
            if (maxX < min(0.0, dx) || minX > max(0.0, dx) || maxY < min(0.0, dy) || minY > max(0.0, dy)) return emptyList()
            val ts = rings.flatMap { crossings(it, closed = true) }.sorted()
            var inside = contains(rings, 0.0, 0.0)
            val out = ArrayList<Pair<Double, Double>>()
            var from = if (inside) 0.0 else Double.NaN
            for (t in ts) {
                if (inside) out += from to t else from = t
                inside = !inside
            }
            if (inside) out += from to 1.0
            return out.filter { it.second > it.first }
        }

        /** Whether the point (px, py) is inside the rings (even-odd). */
        private fun contains(rings: List<DoubleArray>, px: Double, py: Double): Boolean {
            var c = false
            for (r in rings) {
                val n = r.size / 2
                var j = n - 1
                for (i in 0 until n) {
                    val xi = x(r[2 * i + 1]); val yi = y(r[2 * i])
                    val xj = x(r[2 * j + 1]); val yj = y(r[2 * j])
                    if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) c = !c
                    j = i
                }
            }
            return c
        }

        /** The nearest point of the (endless) line to lat/lon, as t, and how far off it is in metres. */
        fun nearest(lat: Double, lon: Double): Pair<Double, Double> {
            val px = x(lon)
            val py = y(lat)
            val t = (px * dx + py * dy) / (length * length)
            return t to abs(px * dy - py * dx) / length
        }
    }
}
