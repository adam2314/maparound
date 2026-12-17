package app.maparound.routing

import app.maparound.i18n.I18n
import app.maparound.i18n.Language
import app.maparound.i18n.T
import app.maparound.search.SearchEngine
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.util.fixed
import app.maparound.shared.util.toRadians
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A road or path as an offline map names it: [name] with its other languages (mapsforge's
 * "local\rlang\bname…"), [ref] its number ("6", "A1;E15"), [highway] its kind ("motorway").
 * All null but [highway]: the route goes along a road without a name.
 *
 * What MapAround's maps also have (older maps and other maps don't), for the way the route goes
 * along the road: [lanes] its turn:lanes ("left|through|through;right"), [destination] where it
 * leads as signposted ("Tel Aviv;Netanya") and [destinationRef] the numbers on the sign ("2;4"),
 * [junctionRef] the number of the exit it leaves by ("21").
 */
data class RoadName(
    val name: String?,
    val ref: String?,
    val highway: String?,
    val lanes: String? = null,
    val destination: String? = null,
    val destinationRef: String? = null,
    val junctionRef: String? = null,
)

/**
 * The names of the roads a route turns onto, read from the offline maps: BRouter's routes have
 * none (its data keeps no names), the maps do. Each turn gets a [Probe], a few points of the
 * route just after it, and the map's road that runs along them is the one turned onto.
 *
 * The platforms read the maps where their tile server does ([NavigationSession.roadSource]
 * asks it for [path]; [app.maparound.map.maplibre.TileService] answers with [read]): plain logic here.
 */
object RoadNames {
    /**
     * Points along a route after a turn; [roundabout]: around a roundabout first, which isn't the
     * road turned onto. [before]: the points lead up to the turn instead, for the lanes of the road
     * it's made from. [exit]: the turn may leave a motorway, whose exit number is looked for.
     */
    class Probe(
        val points: List<GeoPoint>,
        val roundabout: Boolean = false,
        val before: Boolean = false,
        val exit: Boolean = false,
    )

    /** How far along the route a turn's probe looks, metres, and how far apart its points are. */
    private const val PROBE_M = 64.0
    private const val ROUNDABOUT_PROBE_M = 160.0
    private const val STEP_M = 8.0
    private const val ROUNDABOUT_STEP_M = 10.0

    /** A probe shorter than this (the next turn follows at once) says nothing. */
    private const val SHORTEST_M = 10.0

    /** How far before a turn its [Probe.before] starts and ends, metres, and how far apart its points are. */
    private const val BEFORE_M = 30.0
    private const val BEFORE_END_M = 2.0
    private const val BEFORE_STEP_M = 6.0

    /** How near the turn a motorway exit's point (its number) is looked for, metres. */
    private const val EXIT_NEAR_M = 60.0

    /** A road runs along the route where it's this close and this near its direction. */
    private const val NEAR_M = 15.0
    private const val ANGLE_DEG = 35.0

    /** The map's level whose roads are read: every road and path. */
    private const val READ_ZOOM = 17

    /**
     * The probes for the turns among [maneuvers] along [points], each with its maneuver's route
     * point index ([Maneuver.index]): none at stops without a turn or at the arrival, nor where the
     * next turn follows within a few metres. When the route [drives], also each turn's
     * [Probe.before] (for its lanes) and the exits looked for.
     */
    fun probes(points: List<GeoPoint>, maneuvers: List<Maneuver>, drives: Boolean = false): List<Pair<Int, Probe>> {
        if (points.size < 2) return emptyList()
        val cum = Guidance.cumulative(points)
        val end = cum.last()
        val turns = maneuvers.filter { it.turn != Turn.ARRIVE && it.turn != Turn.STOP && it.index in 0 until points.lastIndex }
            .sortedBy { it.index }
        val out = ArrayList<Pair<Int, Probe>>()
        var last = -1
        for ((k, m) in turns.withIndex()) {
            if (last == m.index) continue
            val from = cum[m.index]
            val roundabout = m.turn == Turn.ROUNDABOUT || m.turn == Turn.ROUNDABOUT_CW
            if (drives && !roundabout) {
                val prevAt = turns.getOrNull(k - 1)?.let { cum[it.index] } ?: 0.0
                val a = max(prevAt + 2.0, from - BEFORE_M)
                val b = from - BEFORE_END_M
                if (b - a >= SHORTEST_M) {
                    val n = max(2, floor((b - a) / BEFORE_STEP_M).toInt() + 1)
                    out += m.index to Probe(List(n) { i -> pointAt(points, cum, a + (b - a) * i / (n - 1)) }, before = true)
                }
            }
            val nextAt = turns.getOrNull(k + 1)?.let { cum[it.index] } ?: end
            val length = min(if (roundabout) ROUNDABOUT_PROBE_M else PROBE_M, min(nextAt - 2.0, end) - from)
            if (length < SHORTEST_M) continue
            val step = if (roundabout) ROUNDABOUT_STEP_M else STEP_M
            val n = max(2, floor(length / step).toInt() + 1)
            val start = min(3.0, length / 4)
            val samples = List(n) { i -> pointAt(points, cum, from + start + (length - start) * i / (n - 1)) }
            out += m.index to Probe(samples, roundabout, exit = drives && m.turn in EXITS)
            last = m.index
        }
        return out
    }

    /** Turns that may leave a motorway by a numbered exit. */
    private val EXITS = setOf(
        Turn.EXIT_LEFT, Turn.EXIT_RIGHT, Turn.KEEP_LEFT, Turn.KEEP_RIGHT,
        Turn.SLIGHT_LEFT, Turn.SLIGHT_RIGHT, Turn.LEFT, Turn.RIGHT, Turn.STRAIGHT,
    )

    /** The point [along] metres along the line ([cum]: its cumulative lengths). */
    private fun pointAt(points: List<GeoPoint>, cum: DoubleArray, along: Double): GeoPoint {
        var lo = 0
        var hi = cum.lastIndex
        if (along <= 0) return points[0]
        if (along >= cum[hi]) return points[hi]
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (cum[mid] <= along) lo = mid else hi = mid
        }
        val seg = cum[hi] - cum[lo]
        val t = if (seg <= 0) 0.0 else (along - cum[lo]) / seg
        val a = points[lo]
        val b = points[hi]
        return GeoPoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon))
    }

    // ---- asking the tile service ---------------------------------------------------------------------

    /**
     * The tile service's request for [probes]' roads: `/roads/<probe>;<probe>…`, a probe
     * `[o][b][x]lat,lon,lat,lon…` (o: [Probe.roundabout], b: [Probe.before], x: [Probe.exit]).
     */
    fun path(probes: List<Probe>): String = "/roads/" + probes.joinToString(";") { p ->
        (if (p.roundabout) "o" else "") + (if (p.before) "b" else "") + (if (p.exit) "x" else "") +
            p.points.joinToString(",") { "${fixed(it.lat, 5)},${fixed(it.lon, 5)}" }
    }

    /** The probes in a request's last part ([path]); null when it isn't one. */
    fun parse(part: String): List<Probe>? {
        if (part.isEmpty()) return null
        return part.split(';').map { s ->
            val flags = s.takeWhile { it.isLetter() }
            val numbers = s.drop(flags.length).split(',').map { it.toDoubleOrNull() ?: return null }
            if (numbers.size < 4 || numbers.size % 2 != 0) return null
            val points = numbers.chunked(2) { (lat, lon) -> GeoPoint(lat, lon) }
            if (points.any { it.lat !in -90.0..90.0 || it.lon !in -180.0..180.0 }) return null
            Probe(points, roundabout = 'o' in flags, before = 'b' in flags, exit = 'x' in flags)
        }
    }

    /**
     * The answer: a line a probe, its road's "name␟ref␟highway␟lanes␟destination␟destination
     * ref␟junction ref", empty where none was found.
     */
    fun encode(roads: List<RoadName?>): ByteArray = roads.joinToString("\n") { r ->
        if (r == null) "" else listOf(r.name, r.ref, r.highway, r.lanes, r.destination, r.destinationRef, r.junctionRef)
            .joinToString(SEP) { it.orEmpty().replace("\n", " ").replace(SEP, " ") }
    }.encodeToByteArray()

    /** [encode]'s answer read back; one with only the first three (an older service) too. */
    fun decode(bytes: ByteArray): List<RoadName?> = bytes.decodeToString().split('\n').map { line ->
        val f = line.split(SEP).map { it.ifEmpty { null } }
        if (f.size < 3) null else RoadName(f[0], f[1], f[2], f.getOrNull(3), f.getOrNull(4), f.getOrNull(5), f.getOrNull(6))
    }

    private const val SEP = "\u001F"

    // ---- reading the maps ----------------------------------------------------------------------------

    /** The road each probe runs along in [maps] (blocking; the maps aren't thread safe). */
    fun read(maps: List<MapsforgeFile>, probes: List<Probe>): List<RoadName?> {
        val near = List(probes.size) { ArrayList<MfWay>() }
        for (m in maps) {
            val h = m.header
            val z = h.subFileFor(READ_ZOOM.coerceIn(h.minZoom, h.maxZoom)).baseZoom
            val blocks = HashMap<Long, List<MfWay>>()
            for ((i, p) in probes.withIndex()) {
                val box = box(p) ?: continue
                if (h.minLat > box[2] || h.maxLat < box[0] || h.minLon > box[3] || h.maxLon < box[1]) continue
                for (y in MapsforgeFile.latToTileY(box[2], z)..MapsforgeFile.latToTileY(box[0], z)) {
                    for (x in MapsforgeFile.lonToTileX(box[1], z)..MapsforgeFile.lonToTileX(box[3], z)) {
                        near[i] += blocks.getOrPut((x.toLong() shl 32) or y.toLong()) {
                            // Just inside the block, so only it is read (a way crossing several is in each).
                            val e = 1e-7
                            m.readArea(
                                READ_ZOOM,
                                MapsforgeFile.tileLat(y + 1, z) + e, MapsforgeFile.tileLon(x, z) + e,
                                MapsforgeFile.tileLat(y, z) - e, MapsforgeFile.tileLon(x + 1, z) - e,
                                MfSelector.ROADS,
                            ).ways
                        }
                    }
                }
            }
        }
        val found = probes.mapIndexed { i, p -> match(p, near[i]) }
        return found.mapIndexed { i, r ->
            val p = probes[i]
            if (r == null || !p.exit || r.junctionRef != null || r.highway?.endsWith("_link") != true) r
            else r.copy(junctionRef = exitNumber(maps, p.points[0]))
        }
    }

    /**
     * The number of the motorway exit at [at] (the turn): the map's exit point nearest it, within
     * [EXIT_NEAR_M], has it (MapAround's maps keep it as junction:ref). Null where none is found.
     */
    private fun exitNumber(maps: List<MapsforgeFile>, at: GeoPoint): String? {
        val dLat = EXIT_NEAR_M / 110_540.0
        val dLon = EXIT_NEAR_M / (111_320.0 * cos(toRadians(at.lat)).coerceAtLeast(0.01))
        var best: String? = null
        var bestD = Double.MAX_VALUE
        for (m in maps) {
            val h = m.header
            if (h.minLat > at.lat || h.maxLat < at.lat || h.minLon > at.lon || h.maxLon < at.lon) continue
            val pois = m.readArea(READ_ZOOM, at.lat - dLat, at.lon - dLon, at.lat + dLat, at.lon + dLon, MfSelector.POIS).pois
            for (p in pois) {
                if (p.tags.none { it.key == "highway" && it.value == "motorway_junction" }) continue
                val ref = p.tags.firstOrNull { it.key == "junction:ref" }?.value?.let(::clean) ?: continue
                val dx = (p.lon - at.lon) * 111_320.0 * cos(toRadians(at.lat))
                val dy = (p.lat - at.lat) * 110_540.0
                val d = dx * dx + dy * dy
                if (d < bestD && d <= EXIT_NEAR_M * EXIT_NEAR_M) { bestD = d; best = ref }
            }
        }
        return best
    }

    /** A value as the maps keep it, without the ";" MapAround's maps put after a number. */
    private fun clean(v: String): String? = v.trim().trimEnd(';').trim().takeIf { it.isNotEmpty() }

    /** South, west, north, east around a probe's points, [NEAR_M] wider. */
    private fun box(p: Probe): DoubleArray? {
        if (p.points.isEmpty()) return null
        val dLat = NEAR_M / 110_540.0
        val dLon = NEAR_M / (111_320.0 * cos(toRadians(p.points[0].lat)).coerceAtLeast(0.01))
        return doubleArrayOf(
            p.points.minOf { it.lat } - dLat, p.points.minOf { it.lon } - dLon,
            p.points.maxOf { it.lat } + dLat, p.points.maxOf { it.lon } + dLon,
        )
    }

    /**
     * The road among [ways] that runs along the probe: near most of its legs and in their
     * direction, the nearest when several do (a pavement beside the street, a parallel service
     * road). Roads without a name count too, so the route on one doesn't get its neighbour's.
     * Around a roundabout, closed rings are left out, so the road out of it is found.
     */
    fun match(probe: Probe, ways: List<MfWay>): RoadName? {
        val pts = probe.points
        if (pts.size < 2) return null
        val o = pts[0]
        val kx = 111_320.0 * cos(toRadians(o.lat))
        val ky = 110_540.0
        val legs = pts.size - 1
        val mx = DoubleArray(legs)
        val my = DoubleArray(legs)
        val dir = DoubleArray(legs)
        for (k in 0 until legs) {
            val ax = (pts[k].lon - o.lon) * kx
            val ay = (pts[k].lat - o.lat) * ky
            val bx = (pts[k + 1].lon - o.lon) * kx
            val by = (pts[k + 1].lat - o.lat) * ky
            mx[k] = (ax + bx) / 2
            my[k] = (ay + by) / 2
            dir[k] = atan2(bx - ax, by - ay)
        }
        val box = box(probe) ?: return null
        val need = if (probe.roundabout) min(3, legs) else max(1, (legs + 1) / 2)
        var best: MfWay? = null
        var bestCost = Double.MAX_VALUE
        var bestAlong = 0.0
        val along = DoubleArray(1)
        for (w in ways) {
            if (probe.roundabout && w.rings.any { closed(it) }) continue
            if (!touches(w, box)) continue
            var hits = 0
            var cost = 0.0
            var with = 0.0
            for (k in 0 until legs) {
                // Leading up to a turn, the road nearest it counts most: the one the turn is made
                // from, where a road is cut in two before a junction (for its turn lanes).
                val weight = if (probe.before) k + 1.0 else 1.0
                val d = nearest(w, mx[k], my[k], dir[k], o, kx, ky, along)
                if (d <= NEAR_M) {
                    hits++
                    cost += d * weight
                    with += along[0] * weight
                } else {
                    cost += NEAR_M * weight
                }
            }
            if (hits >= need && cost < bestCost) {
                bestCost = cost
                best = w
                bestAlong = with
            }
        }
        val w = best ?: return null
        return roadOf(w, forward = bestAlong >= 0)
    }

    /**
     * [w] as a [RoadName], for a route along it the way it's drawn ([forward]) or against it: the
     * lanes and signs of that way (turn:lanes:forward or :backward; turn:lanes on a one-way road).
     */
    private fun roadOf(w: MfWay, forward: Boolean): RoadName {
        fun tag(key: String) = w.tags.firstOrNull { it.key == key }?.value?.let(::clean)
        val highway = tag("highway")
        val oneway = when (tag("oneway")) {
            "yes", "1", "true", "-1" -> true
            "no", "0", "false" -> false
            else -> highway == "motorway" || highway == "motorway_link" || tag("junction") == "roundabout"
        }
        val way = if (forward) "forward" else "backward"
        fun directed(key: String) = tag("$key:$way") ?: tag(key)?.takeIf { oneway || (forward && tag("$key:backward") == null) }
        return RoadName(
            w.tags.firstOrNull { it.key == "name" }?.value?.takeIf { it.isNotBlank() },
            w.tags.firstOrNull { it.key == "ref" }?.value?.takeIf { it.isNotBlank() },
            highway,
            lanes = tag("turn:lanes:$way") ?: tag("turn:lanes")?.takeIf { oneway },
            destination = directed("destination"),
            destinationRef = directed("destination:ref"),
            junctionRef = tag("junction:ref"),
        )
    }

    private fun closed(ring: DoubleArray): Boolean =
        ring.size >= 8 && ring[0] == ring[ring.size - 2] && ring[1] == ring[ring.size - 1]

    private fun touches(w: MfWay, box: DoubleArray): Boolean = w.rings.any { r ->
        var s = 90.0; var n = -90.0; var west = 180.0; var e = -180.0
        for (i in r.indices step 2) {
            s = min(s, r[i]); n = max(n, r[i]); west = min(west, r[i + 1]); e = max(e, r[i + 1])
        }
        s <= box[2] && n >= box[0] && west <= box[3] && e >= box[1]
    }

    /**
     * How far the point ([x], [y] metres from [o]) is from [w]'s legs that go its way ([dir]);
     * infinite when none. [along] gets 1 when the nearest goes the way it's drawn, else -1.
     */
    private fun nearest(w: MfWay, x: Double, y: Double, dir: Double, o: GeoPoint, kx: Double, ky: Double, along: DoubleArray): Double {
        var best = Double.POSITIVE_INFINITY
        for (r in w.rings) {
            var i = 0
            while (i + 3 < r.size) {
                val ax = (r[i + 1] - o.lon) * kx
                val ay = (r[i] - o.lat) * ky
                val bx = (r[i + 3] - o.lon) * kx
                val by = (r[i + 2] - o.lat) * ky
                i += 2
                val dx = bx - ax
                val dy = by - ay
                val len2 = dx * dx + dy * dy
                if (len2 < 0.01) continue
                // Either way along the road: the route may go against the way's drawing.
                val turn = abs(atan2(dx, dy) - dir) * 180.0 / kotlin.math.PI % 360.0
                var a = turn % 180.0
                if (a > 90) a = 180 - a
                if (a > ANGLE_DEG) continue
                val t = (((x - ax) * dx + (y - ay) * dy) / len2).coerceIn(0.0, 1.0)
                val cx = ax + t * dx - x
                val cy = ay + t * dy - y
                val d = sqrt(cx * cx + cy * cy)
                if (d < best) {
                    best = d
                    along[0] = if (turn < 90 || turn > 270) 1.0 else -1.0
                }
            }
        }
        return best
    }

    // ---- words ---------------------------------------------------------------------------------------

    /**
     * The road's name for the screen: in [lang] where the map has it, else the local one; a
     * motorway's or trunk road's number first ("Route 6"); the number where it has no name. Null
     * without either.
     */
    fun label(r: RoadName?, lang: String = I18n.contentLanguage): String? {
        r ?: return null
        val name = r.name?.let { SearchEngine.display(it, lang) }?.trim()?.takeIf { it.isNotEmpty() }
        val number = r.ref?.split(';')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let(::number)
        val major = r.highway?.removeSuffix("_link") in setOf("motorway", "trunk")
        return if (major) number ?: name else name ?: number
    }

    /** A road number as it is written and said: "Route 6", but "A1" and "I 95" as they are. */
    private fun number(ref: String): String = if (ref.all { it.isDigit() }) T.nav.routeNumber(ref) else ref

    /**
     * The name to say: [label], when the voice ([voice], the app's language) can read it: a Hebrew
     * voice Hebrew, the others Latin letters. Null otherwise ("Turn left" alone).
     */
    fun spoken(r: RoadName?, lang: String = I18n.contentLanguage, voice: Language = I18n.language): String? =
        label(r, lang)?.takeIf { readable(it, voice) }

    /** Whether [voice] can read [text]: a Hebrew voice Hebrew, the others Latin letters. */
    private fun readable(text: String, voice: Language): Boolean {
        val letters = text.filter { it.isLetter() }
        return when (voice) {
            Language.HE -> letters.isEmpty() || letters.any { it in 'א'..'ת' }
            else -> letters.all { it.code < 0x250 }
        }
    }

    /**
     * The sign where the route leaves by [r]: the exit's number, when [r] is a motorway's link
     * with one, and where it leads ("Netanya, Hadera", else its road numbers: "Route 2"). Null
     * without either. [voice]: only what that voice can read, for saying it.
     */
    fun sign(r: RoadName?, voice: Language? = null): Guidance.Sign? {
        r ?: return null
        val exit = r.junctionRef?.split(';')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() && r.highway?.endsWith("_link") == true }
        val places = r.destination?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.take(2)
        val numbers = r.destinationRef?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.take(2)?.map(::number)
        val toward = (places?.takeIf { it.isNotEmpty() } ?: numbers?.takeIf { it.isNotEmpty() })?.joinToString(", ")
            ?.takeIf { voice == null || readable(it, voice) }
        return if (exit == null && toward == null) null else Guidance.Sign(exit, toward)
    }
}
