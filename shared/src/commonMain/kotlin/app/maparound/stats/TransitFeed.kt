package app.maparound.stats

import app.maparound.map.maplibre.TransitStyle
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.shared.mvt.MvtTile
import app.maparound.shared.util.JsonBytes
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max

/**
 * A country's buses from its official timetable (GTFS), as my-pipeline's transit_il.py makes them
 * every night (format 1): the lines, and the ways and stops of their routes, each way and stop with
 * a set of the routes along it. The tiles get them as a map's public transport ([addTo]: their map
 * is [map]), but with their set ([MapsforgeToMvt.TRANSIT_SET]) instead of their lines' ids: a
 * street in Tel Aviv has 80 lines. A tap's lines come from [linesOf], the picked line's ways and
 * stops from [setsOf], the cards' details from [lines]. Only the routes running on the day asked
 * for are drawn. Where the feed has buses ([covers]), the maps' own bus lines give way to its. Read
 * once, then only read: safe from several threads (the tile makers).
 */
class TransitFeed private constructor(
    /** Its tiles' map ([MapsforgeToMvt.TRANSIT_MAP]) and its lines' in the cards ([TransitPick.map]). */
    val map: String,
    /** When the timetable was published ("2026-12-16T19:34"). */
    val made: String,
    /** Its first day, in days since 1970, and how many days it has. */
    val firstDay: Int,
    val days: Int,
    private val lineList: List<TransitLine>,
    /** Each line's first route's place (the routes are numbered through all the lines). */
    private val firstRoute: IntArray,
    /** Each route's line, and the days it runs (bit i: [firstDay] + i). */
    private val routeLine: IntArray,
    private val routeDays: IntArray,
    /** The sets of routes the ways and stops have. */
    private val sets: Array<IntArray>,
    private val waySet: IntArray,
    /** Way i's points are [wayStart] i until i + 1, each a latitude and longitude in 1e-5 degrees in [wayPoints]. */
    private val wayStart: IntArray,
    private val wayPoints: IntArray,
    private val stopSet: IntArray,
    private val stopLat: DoubleArray,
    private val stopLon: DoubleArray,
    private val stopCode: Array<String?>,
    private val stopName: Array<String?>,
    private val stopNameEn: Array<String?>,
) {
    /** Changes with the timetable, for the tiles' addresses. */
    val key: String = ((made + firstDay).hashCode().toLong() and 0xFFFFFFFFL).toString(16)

    // A grid of cells [CELL] degrees across over all of it: the ways through each and the stops in it.
    private val south: Double
    private val west: Double
    private val north: Double
    private val east: Double
    private val rows: Int
    private val cols: Int
    private val wayCells: Cells
    private val stopCells: Cells

    /** The cells with a way or a stop of the feed's. */
    private val covered: BooleanArray

    init {
        var s = 90.0
        var w = 180.0
        var n = -90.0
        var e = -180.0
        for (i in 0 until wayPoints.size / 2) {
            val lat = wayPoints[2 * i] * 1e-5
            val lon = wayPoints[2 * i + 1] * 1e-5
            if (lat < s) s = lat
            if (lat > n) n = lat
            if (lon < w) w = lon
            if (lon > e) e = lon
        }
        for (i in stopLat.indices) {
            if (stopLat[i] < s) s = stopLat[i]
            if (stopLat[i] > n) n = stopLat[i]
            if (stopLon[i] < w) w = stopLon[i]
            if (stopLon[i] > e) e = stopLon[i]
        }
        if (s > n) {
            s = 0.0
            n = 0.0
            w = 0.0
            e = 0.0
        }
        south = s
        west = w
        north = n
        east = e
        rows = floor((n - s) / CELL).toInt() + 1
        cols = floor((e - w) / CELL).toInt() + 1
        wayCells = Cells(rows * cols, waySet.size) { i, f -> forWayCells(i, f) }
        stopCells = Cells(rows * cols, stopSet.size) { i, f -> f(cellOf(stopLat[i], stopLon[i])) }
        covered = BooleanArray(rows * cols) { c -> wayCells.count(c) > 0 || stopCells.count(c) > 0 }
    }

    /** South, west, north and east of all its ways and stops. */
    val bbox: List<Double> get() = listOf(south, west, north, east)

    /** The day [epochDay] (days since 1970) in its timetable, or null outside it (all its routes are drawn then). */
    fun dayOf(epochDay: Int): Int? = (epochDay - firstDay).takeIf { it in 0 until days }

    /** Whether the tile z/x/y has some of it. */
    fun reaches(z: Int, x: Int, y: Int): Boolean =
        MapsforgeFile.tileLat(y + 1, z) <= north && MapsforgeFile.tileLat(y, z) >= south &&
            MapsforgeFile.tileLon(x, z) <= east && MapsforgeFile.tileLon(x + 1, z) >= west

    /** Whether it has buses at [lat], [lon] (within a cell of [CELL] degrees): the maps' give way to its there. */
    fun covers(lat: Double, lon: Double): Boolean {
        if (lat < south || lat > north || lon < west || lon > east) return false
        return covered[cellOf(lat, lon)]
    }

    /**
     * Its lines by id, with their routes running on [day] (a day of [dayOf]; null: all of them).
     * A line that doesn't run that day keeps all its routes.
     */
    fun lines(day: Int?): Map<String, TransitLine> {
        linesOfDay?.takeIf { it.first == day }?.let { return it.second }
        val bit = day?.let { 1 shl it }
        val out = LinkedHashMap<String, TransitLine>(lineList.size * 2)
        for ((i, line) in lineList.withIndex()) {
            val running = if (bit == null) line.routes else line.routes.filterIndexed { j, _ -> routeDays[firstRoute[i] + j] and bit != 0 }
            out[line.id] = if (running.isEmpty() || running.size == line.routes.size) line else line.copy(routes = running)
        }
        linesOfDay = day to out
        return out
    }

    @kotlin.concurrent.Volatile
    private var linesOfDay: Pair<Int?, Map<String, TransitLine>>? = null

    /**
     * Its ways and stops in the tile z/x/y into [t]'s [MapsforgeToMvt.TRANSIT_LINES] and
     * [MapsforgeToMvt.TRANSIT_STOPS], as the maps' are, with the lines running on [day] (null:
     * all of them): bus lines from [TransitStyle.BUSES_ZOOM], stops from [TransitStyle.BUS_STOPS_ZOOM].
     */
    fun addTo(t: MvtTile, z: Int, x: Int, y: Int, day: Int?) {
        if (z < TransitStyle.BUSES_ZOOM) return
        val tw = MapsforgeFile.tileLon(x, z)
        val te = MapsforgeFile.tileLon(x + 1, z)
        val tn = MapsforgeFile.tileLat(y, z)
        val ts = MapsforgeFile.tileLat(y + 1, z)
        // A little around the tile: what crosses its edge, and the stops whose names reach into it.
        val m = (te - tw) / 8
        if (ts - m > north || tn + m < south || tw - m > east || te + m < west) return
        val today = today(day)
        // In 1e-5 degrees, as the ways' points.
        val s5 = ((ts - m) * 1e5).toInt()
        val w5 = ((tw - m) * 1e5).toInt()
        val n5 = ((tn + m) * 1e5).toInt() + 1
        val e5 = ((te + m) * 1e5).toInt() + 1
        val ways = wayCells.within(rangeOf(ts - m, tw - m, tn + m, te + m))
        if (ways.isNotEmpty()) {
            val layer = t.layer(MapsforgeToMvt.TRANSIT_LINES)
            for (w in ways) {
                val from = wayStart[w]
                val to = wayStart[w + 1]
                // The grid's cells reach further than the tile: only the ways that come near it.
                var ws = Int.MAX_VALUE
                var ww = Int.MAX_VALUE
                var wn = Int.MIN_VALUE
                var we = Int.MIN_VALUE
                for (i in from until to) {
                    val lat = wayPoints[2 * i]
                    val lon = wayPoints[2 * i + 1]
                    if (lat < ws) ws = lat
                    if (lat > wn) wn = lat
                    if (lon < ww) ww = lon
                    if (lon > we) we = lon
                }
                if (ws > n5 || wn < s5 || ww > e5 || we < w5) continue
                val on = lines(today, waySet[w]) ?: continue
                // Their numbers only where the style shows them.
                val props = if (z >= TransitStyle.BUS_LABELS_ZOOM) on.wayProps else on.bareProps
                val coords = DoubleArray((to - from) * 2)
                for (i in from until to) {
                    coords[2 * (i - from)] = wayPoints[2 * i] * 1e-5
                    coords[2 * (i - from) + 1] = wayPoints[2 * i + 1] * 1e-5
                }
                layer.line(coords, props)
            }
        }
        if (z < TransitStyle.BUS_STOPS_ZOOM) return
        val stops = stopCells.within(rangeOf(ts - m, tw - m, tn + m, te + m))
        if (stops.isEmpty()) return
        val layer = t.layer(MapsforgeToMvt.TRANSIT_STOPS)
        // A stop's name once where the stops on both sides of a street share it.
        val named = HashMap<String, MutableList<Int>>()
        for (i in stops) {
            if (stopLat[i] < ts - m || stopLat[i] > tn + m || stopLon[i] < tw - m || stopLon[i] > te + m) continue
            val on = lines(today, stopSet[i]) ?: continue
            val p = LinkedHashMap<String, Any>()
            p[MfSelector.TRANSIT_STOP] = "bus"
            val name = stopName[i]
            name?.let { p["pt_name"] = it }
            stopNameEn[i]?.let { p["pt_name_en"] = it }
            stopCode[i]?.let { p["pt_code"] = it }
            if (on.label.isNotEmpty()) p[MapsforgeToMvt.TRANSIT_LABEL] = on.label
            p[MapsforgeToMvt.TRANSIT_SET] = stopSet[i].toString()
            p[MapsforgeToMvt.TRANSIT_MAP] = map
            p["tap"] = MapsforgeToMvt.TRANSIT_TAP
            if (name != null) {
                val same = named.getOrPut(name) { ArrayList() }
                val cos = cos(stopLat[i] * kotlin.math.PI / 180)
                if (same.any { o -> abs(stopLat[o] - stopLat[i]) < SAME_STOP && abs(stopLon[o] - stopLon[i]) * cos < SAME_STOP }) {
                    p[MapsforgeToMvt.TRANSIT_REPEAT] = "1"
                } else {
                    same += i
                }
            }
            layer.point(stopLat[i], stopLon[i], p)
        }
    }

    /**
     * The lines of a set of routes running on a day: their numbers as shown and their ids, and the
     * props of a way of theirs, with the numbers and without.
     */
    private class SetLines(val label: String, val ids: List<String>, val wayProps: Map<String, Any>, val bareProps: Map<String, Any>)

    /** The ids of the lines running on [day] (null: all of them) whose routes have the set [set] (a tile's [MapsforgeToMvt.TRANSIT_SET]). */
    fun linesOf(set: Int, day: Int?): List<String> = lines(today(day), set)?.ids.orEmpty()

    /** The sets with the routes of line [id] running on [day] (null: all of them): its ways and stops. */
    fun setsOf(id: String, day: Int?): List<Int> {
        setsOfLine?.takeIf { it.first == id && it.second == day }?.let { return it.third }
        val l = lineList.indexOfFirst { it.id == id }
        if (l < 0) return emptyList()
        // A line's routes are numbered one after another.
        val from = firstRoute[l]
        val to = from + lineList[l].routes.size
        val bit = day?.let { 1 shl it }
        val got = ArrayList<Int>()
        for (s in sets.indices) {
            if (sets[s].any { r -> r in from until to && (bit == null || routeDays[r] and bit != 0) }) got += s
        }
        setsOfLine = Triple(id, day, got)
        return got
    }

    @kotlin.concurrent.Volatile
    private var setsOfLine: Triple<String, Int?, List<Int>>? = null

    /**
     * Line [id]'s ways and stops on [day] (null: all its routes; also when none runs that day) as
     * GeoJSON ([TransitShape.geoJson]): the picked line, drawn further out than its tiles have
     * buses. Null for a line it hasn't.
     */
    fun lineGeoJson(id: String, day: Int?): String? {
        val its = setsOf(id, day).ifEmpty { if (day != null) setsOf(id, null) else emptyList() }
        if (its.isEmpty()) return null
        val on = BooleanArray(sets.size)
        for (s in its) on[s] = true
        val ways = ArrayList<DoubleArray>()
        for (w in waySet.indices) {
            if (waySet[w] !in on.indices || !on[waySet[w]]) continue
            ways += DoubleArray(2 * (wayStart[w + 1] - wayStart[w])) { wayPoints[2 * wayStart[w] + it] * 1e-5 }
        }
        val stops = stopSet.indices.filter { stopSet[it] in on.indices && on[stopSet[it]] }
            .map { TransitShape.Stop(stopLat[it], stopLon[it], stopName[it]) }
        return TransitShape.geoJson(ways, stops)
    }

    /** What's worked out for one day, a set at a time as the tiles need them: [SetLines], or [NONE] for none running. */
    private class Today(val day: Int?, sets: Int) {
        val lines = arrayOfNulls<Any>(sets)
    }

    @kotlin.concurrent.Volatile
    private var cache: Today? = null

    private fun today(day: Int?): Today = cache?.takeIf { it.day == day } ?: Today(day, sets.size).also { cache = it }

    private fun lines(today: Today, set: Int): SetLines? {
        if (set !in sets.indices) return null
        when (val got = today.lines[set]) {
            NONE -> return null
            is SetLines -> return got
        }
        val bit = today.day?.let { 1 shl it }
        val ls = ArrayList<Int>()
        for (r in sets[set]) {
            if (r !in routeLine.indices || (bit != null && routeDays[r] and bit == 0)) continue
            val l = routeLine[r]
            if (l !in ls) ls += l
        }
        if (ls.isEmpty()) {
            today.lines[set] = NONE
            return null
        }
        // In the feed's order: by their numbers.
        ls.sort()
        val refs = ls.mapNotNull { lineList[it].ref }.distinct()
        // A street with dozens of lines: the first few numbers, and how many more (a tap lists them all).
        val label = if (refs.size <= MAX_LABEL) refs.joinToString(" · ") else refs.take(MAX_LABEL - 1).joinToString(" · ") + " · +${refs.size - MAX_LABEL + 1}"
        val bare = LinkedHashMap<String, Any>()
        bare[MfSelector.TRANSIT_LINE] = "bus"
        bare[MapsforgeToMvt.TRANSIT_SET] = set.toString()
        bare[MapsforgeToMvt.TRANSIT_MAP] = map
        bare["tap"] = MapsforgeToMvt.TRANSIT_TAP
        val props = if (label.isEmpty()) bare else LinkedHashMap(bare).also { it[MapsforgeToMvt.TRANSIT_LABEL] = label }
        return SetLines(label, ls.map { lineList[it].id }, props, bare).also { today.lines[set] = it }
    }

    private fun cellOf(lat: Double, lon: Double): Int {
        val r = floor((lat - south) / CELL).toInt().coerceIn(0, rows - 1)
        val c = floor((lon - west) / CELL).toInt().coerceIn(0, cols - 1)
        return r * cols + c
    }

    /** The cells from south-west to north-east, as (first row, last row, first column, last column). */
    private fun rangeOf(s: Double, w: Double, n: Double, e: Double): IntArray = intArrayOf(
        floor((s - south) / CELL).toInt().coerceIn(0, rows - 1), floor((n - south) / CELL).toInt().coerceIn(0, rows - 1),
        floor((w - west) / CELL).toInt().coerceIn(0, cols - 1), floor((e - west) / CELL).toInt().coerceIn(0, cols - 1),
    )

    /** The cells way [w] goes through, walked along each piece in steps of half a cell. */
    private fun forWayCells(w: Int, f: (Int) -> Unit) {
        var last = -1
        val from = wayStart[w]
        val to = wayStart[w + 1]
        for (i in from until to) {
            val lat = wayPoints[2 * i] * 1e-5
            val lon = wayPoints[2 * i + 1] * 1e-5
            if (i == from) {
                last = cellOf(lat, lon).also(f)
                continue
            }
            val pLat = wayPoints[2 * i - 2] * 1e-5
            val pLon = wayPoints[2 * i - 1] * 1e-5
            val steps = max(1, ceil(max(abs(lat - pLat), abs(lon - pLon)) / (CELL / 2)).toInt())
            for (k in 1..steps) {
                val c = cellOf(pLat + (lat - pLat) * k / steps, pLon + (lon - pLon) * k / steps)
                if (c != last) {
                    f(c)
                    last = c
                }
            }
        }
    }

    /** What's in each of [count] cells: item i in those [each] gives it. */
    private inner class Cells(count: Int, items: Int, each: (Int, (Int) -> Unit) -> Unit) {
        private val start = IntArray(count + 1)
        private val list: IntArray

        init {
            for (i in 0 until items) each(i) { c -> start[c + 1]++ }
            for (c in 0 until count) start[c + 1] += start[c]
            list = IntArray(start[count])
            val fill = start.copyOf()
            for (i in 0 until items) each(i) { c -> list[fill[c]++] = i }
        }

        fun count(c: Int): Int = start[c + 1] - start[c]

        /** The items in the cells of [range] (from [rangeOf]), each once, in order. */
        fun within(range: IntArray): IntArray {
            var n = 0
            for (r in range[0]..range[1]) n += start[r * cols + range[3] + 1] - start[r * cols + range[2]]
            if (n == 0) return IntArray(0)
            val got = IntArray(n)
            var k = 0
            for (r in range[0]..range[1]) {
                val a = start[r * cols + range[2]]
                val b = start[r * cols + range[3] + 1]
                list.copyInto(got, k, a, b)
                k += b - a
            }
            got.sort()
            var d = 0
            for (i in got.indices) if (i == 0 || got[i] != got[i - 1]) got[d++] = got[i]
            return got.copyOf(d)
        }
    }

    companion object {
        /** The grid's cells, degrees (about 1 km). */
        private const val CELL = 0.01

        /** The most line numbers shown on a street (the last one says how many more). */
        private const val MAX_LABEL = 8

        /** How close (degrees of latitude, about 200 m) a same-named stop counts as the same place. */
        private const val SAME_STOP = 0.0018

        private val NONE = Any()

        /** The feed in [json] (format 1) as [map]; null when it isn't one (or of a newer format). */
        fun parse(map: String, json: ByteArray): TransitFeed? = runCatching { read(map, JsonBytes(json)) }.getOrNull()

        private fun read(map: String, r: JsonBytes): TransitFeed? {
            var version = 0
            var made = ""
            var firstDay: Int? = null
            var days = 0
            val lines = ArrayList<TransitLine>()
            val firstRoute = Ints()
            val routeLine = Ints()
            val routeDays = Ints()
            val sets = ArrayList<IntArray>()
            val waySet = Ints()
            val wayStart = Ints().apply { add(0) }
            val wayPoints = Ints()
            val stopSet = Ints()
            val stopLat = ArrayList<Double>()
            val stopLon = ArrayList<Double>()
            val stopCode = ArrayList<String?>()
            val stopName = ArrayList<String?>()
            val stopNameEn = ArrayList<String?>()
            r.beginObject()
            while (true) {
                when (r.nextName() ?: break) {
                    "version" -> {
                        version = r.int()
                        if (version != 1) return null
                    }
                    "feed" -> made = r.string()
                    "start" -> firstDay = epochDay(r.string())
                    "days" -> days = r.int()
                    "lines" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            val line = readLine(r, routeDays) ?: continue
                            firstRoute.add(routeLine.size)
                            repeat(line.routes.size) { routeLine.add(lines.size) }
                            lines += line
                        }
                    }
                    "sets" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            val s = Ints()
                            r.beginArray()
                            while (r.hasNext()) s.add(r.int())
                            sets += s.toArray()
                        }
                    }
                    "ways" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            r.beginArray()
                            r.hasNext()
                            val set = r.int()
                            r.hasNext()
                            val polyline = r.string()
                            while (r.hasNext()) r.skip()
                            waySet.add(set)
                            decodePolyline(polyline, wayPoints)
                            wayStart.add(wayPoints.size / 2)
                        }
                    }
                    "stops" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            // [set, lat, lon, code, name, English name or ""]
                            r.beginArray()
                            r.hasNext()
                            stopSet.add(r.int())
                            r.hasNext()
                            stopLat += r.double()
                            r.hasNext()
                            stopLon += r.double()
                            val texts = ArrayList<String?>()
                            while (r.hasNext()) texts += if (r.peek() == '"') r.string().takeIf { it.isNotEmpty() } else null.also { r.skip() }
                            stopCode += texts.getOrNull(0)
                            stopName += texts.getOrNull(1)
                            stopNameEn += texts.getOrNull(2)
                        }
                    }
                    else -> r.skip()
                }
            }
            if (version != 1 || firstDay == null) return null
            // Way i ends where way i + 1 starts: the last start is the end of the last way.
            return TransitFeed(
                map, made, firstDay, days, lines, firstRoute.toArray(), routeLine.toArray(), routeDays.toArray(),
                sets.toTypedArray(), waySet.toArray(), wayStart.toArray(), wayPoints.toArray(),
                stopSet.toArray(), stopLat.toDoubleArray(), stopLon.toDoubleArray(),
                stopCode.toTypedArray(), stopName.toTypedArray(), stopNameEn.toTypedArray(),
            )
        }

        /** A line; its routes' days go to [routeDays]. */
        private fun readLine(r: JsonBytes, routeDays: Ints): TransitLine? {
            var id: String? = null
            var mode = "bus"
            var ref: String? = null
            var operator: String? = null
            var colour: String? = null
            var bbox: List<Double>? = null
            val routes = ArrayList<TransitRoute>()
            val days = Ints()
            r.beginObject()
            while (true) {
                when (r.nextName() ?: break) {
                    "id" -> id = r.string()
                    "mode" -> mode = r.string()
                    "ref" -> ref = r.stringOrNull()?.takeIf { it.isNotEmpty() }
                    "operator" -> operator = r.stringOrNull()?.takeIf { it.isNotEmpty() }
                    "colour" -> colour = r.stringOrNull()?.takeIf { it.isNotEmpty() }?.let { if (it.startsWith("#")) it else "#$it" }
                    "bbox" -> {
                        val b = ArrayList<Double>()
                        r.beginArray()
                        while (r.hasNext()) b += r.double()
                        bbox = b.takeIf { it.size == 4 }
                    }
                    "routes" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            var from: String? = null
                            var to: String? = null
                            var fromTown: String? = null
                            var toTown: String? = null
                            var gtfs: String? = null
                            var runs = 0
                            r.beginObject()
                            while (true) {
                                when (r.nextName() ?: break) {
                                    "from" -> from = r.stringOrNull()
                                    "to" -> to = r.stringOrNull()
                                    "fromTown" -> fromTown = r.stringOrNull()
                                    "toTown" -> toTown = r.stringOrNull()
                                    "gtfs" -> gtfs = r.stringOrNull()
                                    "days" -> runs = r.int()
                                    else -> r.skip()
                                }
                            }
                            routes += TransitRoute(null, null, from, to, fromTown, toTown, gtfs)
                            days.add(runs)
                        }
                    }
                    else -> r.skip()
                }
            }
            // Every route has a place, so the ways' and stops' sets keep counting right.
            for (i in 0 until days.size) routeDays.add(days[i])
            // A line within one town is named after it ("Karmiel"); the others by their routes.
            val towns = routes.flatMap { listOf(it.fromTown, it.toTown) }.distinct()
            return TransitLine(
                id = id ?: "?",
                mode = mode,
                ref = ref,
                name = towns.singleOrNull(),
                colour = colour,
                operator = operator,
                network = null,
                routes = routes,
                bbox = bbox,
            )
        }

        /** Google's encoded polyline (1e-5 degrees, latitude first) into [out]'s pairs. */
        internal fun decodePolyline(s: String, out: Ints) {
            var i = 0
            var lat = 0
            var lon = 0
            while (i < s.length) {
                for (k in 0..1) {
                    var result = 0
                    var shift = 0
                    var b: Int
                    do {
                        if (i >= s.length) return
                        b = s[i++].code - 63
                        result = result or ((b and 0x1F) shl shift)
                        shift += 5
                    } while (b >= 0x20)
                    val d = if (result and 1 != 0) (result shr 1).inv() else result shr 1
                    if (k == 0) lat += d else lon += d
                }
                out.add(lat)
                out.add(lon)
            }
        }

        /** "2026-12-17" as days since 1970; null when it isn't a date. */
        internal fun epochDay(date: String): Int? {
            val p = date.split('-')
            if (p.size != 3) return null
            val y = p[0].toIntOrNull() ?: return null
            val m = p[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
            val d = p[2].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
            // Howard Hinnant's days_from_civil.
            val yy = if (m <= 2) y - 1 else y
            val era = (if (yy >= 0) yy else yy - 399) / 400
            val yoe = yy - era * 400
            val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }
    }
}

/** A growing list of ints, without boxing them. */
internal class Ints(capacity: Int = 16) {
    private var a = IntArray(capacity)
    var size = 0
        private set

    fun add(v: Int) {
        if (size == a.size) a = a.copyOf(a.size * 2)
        a[size++] = v
    }

    operator fun get(i: Int): Int = a[i]

    fun toArray(): IntArray = a.copyOf(size)
}
