package app.maparound.routing

import app.maparound.shared.util.toRadians
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// Plain Kotlin: route B, a second route beside the planned one. Unit-tested.

/**
 * Route B: whether a second route (BRouter's alternative, [PlannerSession]) is really another way
 * worth offering ([worth]), the stretch where it leaves the route ([apart]), and the road it goes
 * by there ([via]), for its label: "+6 min · via Route 6". docs/TRAFFIC_ROUTES_PLAN.md, step 1.
 */
object Alternatives {
    /** B runs along A where it's this close to it. */
    const val ALONG_M = 25.0

    /** B is offered when at most this share of it runs along A… */
    const val MOST_SHARED = 0.7

    /** …and it takes at most this many times A's time. */
    const val MOST_SLOWER = 1.5

    /** B is measured at points this far apart. */
    private const val STEP_M = 20.0

    /** Probes for the road B goes by: how many, how long, their points this far apart. */
    private const val PROBES = 5
    private const val PROBE_M = 40.0
    private const val PROBE_STEP_M = 8.0

    /** Whether [b] is worth offering beside [a]: another way, not much slower. */
    fun worth(a: RouteResult, b: RouteResult): Boolean {
        if (a.points.size < 2 || b.points.size < 2) return false
        if (shared(a.points, b.points) > MOST_SHARED) return false
        val ta = a.durationS
        val tb = b.durationS
        return if (ta != null && tb != null && ta > 0) tb <= ta * MOST_SLOWER
        else b.stats.distanceM <= a.stats.distanceM * MOST_SLOWER
    }

    /** The share of [b]'s length (0 to 1) that runs along [a], within [ALONG_M]. */
    fun shared(a: List<GeoPoint>, b: List<GeoPoint>): Double {
        val near = Near(a)
        val samples = Geo.densify(b, STEP_M)
        var along = 0.0
        var total = 0.0
        for (i in 1 until samples.size) {
            val p = samples[i - 1]
            val q = samples[i]
            val d = Geo.distance(p, q)
            total += d
            if (near.isNear(GeoPoint((p.lat + q.lat) / 2, (p.lon + q.lon) / 2))) along += d
        }
        return if (total <= 0.0) 1.0 else along / total
    }

    /** The longest stretch of [b] away from [a] (its points, [STEP_M] apart); empty when it never leaves it. */
    fun apart(a: List<GeoPoint>, b: List<GeoPoint>): List<GeoPoint> {
        val near = Near(a)
        val samples = Geo.densify(b, STEP_M)
        var best = IntRange.EMPTY
        var bestLength = -1.0
        var start = -1
        var length = 0.0
        for (i in samples.indices) {
            if (near.isNear(samples[i])) {
                start = -1
                continue
            }
            if (start < 0) {
                start = i
                length = 0.0
            } else {
                length += Geo.distance(samples[i - 1], samples[i])
            }
            if (length > bestLength) {
                bestLength = length
                best = start..i
            }
        }
        return if (best.isEmpty()) emptyList() else samples.subList(best.first, best.last + 1)
    }

    /** Where B's label goes: the middle of its stretch away from [a]; null when it has none. */
    fun labelAt(a: List<GeoPoint>, b: List<GeoPoint>): GeoPoint? {
        val stretch = apart(a, b)
        if (stretch.isEmpty()) return null
        return pointAt(stretch, Guidance.cumulative(stretch).last() / 2)
    }

    /** Short runs along [stretch] (away from its ends) to read the road there ([RoadNames.read]). */
    fun probes(stretch: List<GeoPoint>): List<RoadNames.Probe> {
        if (stretch.size < 2) return emptyList()
        val length = Guidance.cumulative(stretch).last()
        if (length < PROBE_M * 2) return emptyList()
        // One every 500 m or so, evenly spread, at most [PROBES].
        val n = min(PROBES, max(1, (length / 500).toInt()))
        val steps = (PROBE_M / PROBE_STEP_M).toInt()
        return List(n) { k ->
            val start = (length * (k + 1) / (n + 1) - PROBE_M / 2).coerceIn(0.0, length - PROBE_M)
            RoadNames.Probe(List(steps + 1) { s -> pointAt(stretch, start + PROBE_M * s / steps) })
        }
    }

    /**
     * The road B goes by, among those read along its stretch away from A ([probes]): the most
     * important kind of road (a motorway before a street), then the one met most often.
     */
    fun via(roads: List<RoadName?>): RoadName? {
        val named = roads.filterNotNull().filter { it.name != null || it.ref != null }
        if (named.isEmpty()) return null
        val count = named.groupingBy { it.name to it.ref }.eachCount()
        return named.minWith(compareBy<RoadName> { rank(it.highway) }.thenByDescending { count[it.name to it.ref] ?: 0 })
    }

    /** The road [b] goes by where it leaves [a], read by [source] (the tile service's /roads); null: none, or no maps. */
    suspend fun via(a: List<GeoPoint>, b: List<GeoPoint>, source: (suspend (path: String) -> ByteArray?)?): RoadName? {
        source ?: return null
        val probes = probes(apart(a, b))
        if (probes.isEmpty()) return null
        val bytes = source(RoadNames.path(probes)) ?: return null
        return via(RoadNames.decode(bytes))
    }

    private val ORDER = listOf("motorway", "trunk", "primary", "secondary", "tertiary")

    private fun rank(highway: String?): Int {
        val h = highway?.removeSuffix("_link") ?: return ORDER.size + 1
        val i = ORDER.indexOf(h)
        return if (i >= 0) i else ORDER.size
    }

    /** The point [along] metres along [points]. */
    private fun pointAt(points: List<GeoPoint>, along: Double): GeoPoint {
        val cum = Guidance.cumulative(points)
        if (along <= 0) return points.first()
        if (along >= cum.last()) return points.last()
        var i = 1
        while (cum[i] < along) i++
        val seg = cum[i] - cum[i - 1]
        val t = if (seg <= 0) 0.0 else (along - cum[i - 1]) / seg
        val p = points[i - 1]
        val q = points[i]
        return GeoPoint(p.lat + t * (q.lat - p.lat), p.lon + t * (q.lon - p.lon))
    }

    /** Whether points are within [ALONG_M] of a line: its segments in cells of a local metric grid. */
    private class Near(line: List<GeoPoint>) {
        private val lat0 = line.firstOrNull()?.lat ?: 0.0
        private val kx = M_PER_DEGREE * cos(toRadians(lat0))
        private val xs = DoubleArray(line.size) { line[it].lon * kx }
        private val ys = DoubleArray(line.size) { line[it].lat * M_PER_DEGREE }
        private val cells = HashMap<Long, MutableList<Int>>()

        init {
            for (i in 1 until line.size) {
                val x0 = floor(min(xs[i - 1], xs[i]) / CELL_M).toInt()
                val x1 = floor(max(xs[i - 1], xs[i]) / CELL_M).toInt()
                val y0 = floor(min(ys[i - 1], ys[i]) / CELL_M).toInt()
                val y1 = floor(max(ys[i - 1], ys[i]) / CELL_M).toInt()
                // A long straight segment covers many cells: its bounding box's, at most a few thousand.
                if ((x1 - x0 + 1).toLong() * (y1 - y0 + 1) > 4000) {
                    addAlong(i)
                    continue
                }
                for (cx in x0..x1) for (cy in y0..y1) cells.getOrPut(key(cx, cy)) { ArrayList(2) } += i
            }
        }

        /** A long diagonal segment: only the cells along it. */
        private fun addAlong(i: Int) {
            val dx = xs[i] - xs[i - 1]
            val dy = ys[i] - ys[i - 1]
            val steps = (sqrt(dx * dx + dy * dy) / (CELL_M / 2)).toInt() + 1
            val seen = HashSet<Long>()
            for (s in 0..steps) {
                val cx = floor((xs[i - 1] + dx * s / steps) / CELL_M).toInt()
                val cy = floor((ys[i - 1] + dy * s / steps) / CELL_M).toInt()
                for (ox in -1..1) for (oy in -1..1) {
                    val k = key(cx + ox, cy + oy)
                    if (seen.add(k)) cells.getOrPut(k) { ArrayList(2) } += i
                }
            }
        }

        fun isNear(p: GeoPoint): Boolean {
            val x = p.lon * kx
            val y = p.lat * M_PER_DEGREE
            val cx = floor(x / CELL_M).toInt()
            val cy = floor(y / CELL_M).toInt()
            for (ox in -1..1) for (oy in -1..1) {
                val segs = cells[key(cx + ox, cy + oy)] ?: continue
                for (i in segs) if (distance(x, y, i) <= ALONG_M) return true
            }
            return false
        }

        /** Metres from (x, y) to segment [i] (from point i − 1 to point i). */
        private fun distance(x: Double, y: Double, i: Int): Double {
            val ax = xs[i - 1]
            val ay = ys[i - 1]
            val dx = xs[i] - ax
            val dy = ys[i] - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0) 0.0 else (((x - ax) * dx + (y - ay) * dy) / len2).coerceIn(0.0, 1.0)
            val ex = ax + t * dx - x
            val ey = ay + t * dy - y
            return sqrt(ex * ex + ey * ey)
        }

        private fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) xor (cy.toLong() and 0xFFFFFFFFL)

        companion object {
            const val M_PER_DEGREE = 111_195.0

            /** Bigger than [ALONG_M]: a point's own cell and its neighbours hold every segment near it. */
            const val CELL_M = 100.0
        }
    }
}
