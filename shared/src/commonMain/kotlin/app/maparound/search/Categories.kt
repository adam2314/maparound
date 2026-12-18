package app.maparound.search

import app.maparound.i18n.T
import app.maparound.map.PoiKinds
import app.maparound.routing.Geo
import app.maparound.routing.GeoPoint
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.util.fixed
import app.maparound.shared.util.toRadians
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Plain Kotlin: the search screen's categories (fuel, water…), read from the offline maps near
// you or along the route. The maps are read where the platform's tile service reads them
// (app.maparound.routing.NavigationSession.roadSource), so streamed maps and the web's count too.
// Unit-tested.

/** What the search screen's chips find: places the maps keep and draw. */
enum class SearchCategory(val id: String) {
    FUEL("fuel"), WATER("water"), FOOD("food"), PARKING("parking"), CAMPING("camping"), TOILETS("toilets"), VIEWPOINTS("viewpoints");

    /** What a place with [tags] is in this category, as "key=value" ("amenity=fuel"); null when it isn't one. */
    fun kindOf(tags: List<MfTag>): String? {
        fun v(key: String) = tags.firstOrNull { it.key == key }?.value
        val amenity = v("amenity")
        return when (this) {
            FUEL -> "amenity=fuel".takeIf { amenity == "fuel" }
            WATER -> when {
                amenity == "drinking_water" || amenity == "water_point" -> "amenity=$amenity"
                v("drinking_water") == "no" -> null
                v("natural") == "spring" -> "natural=spring"
                // A well, a fountain, a hut… that says it has drinking water.
                v("drinking_water") == "yes" ->
                    WATER_KEYS.firstNotNullOfOrNull { k -> v(k)?.let { "$k=$it" } } ?: "amenity=drinking_water"
                else -> null
            }
            FOOD -> when {
                amenity in FOOD_AMENITIES -> "amenity=$amenity"
                v("shop") in FOOD_SHOPS -> "shop=${v("shop")}"
                else -> null
            }
            PARKING -> "amenity=parking".takeIf { amenity == "parking" }
            CAMPING -> v("tourism")?.takeIf { it == "camp_site" || it == "caravan_site" }?.let { "tourism=$it" }
            TOILETS -> "amenity=toilets".takeIf { amenity == "toilets" }
            VIEWPOINTS -> "tourism=viewpoint".takeIf { v("tourism") == "viewpoint" }
        }
    }

    /** Its chip's words, in the app's language. */
    val label: String get() = T.poi.category(id)

    companion object {
        fun of(id: String): SearchCategory? = entries.firstOrNull { it.id == id }

        private val FOOD_AMENITIES = setOf("restaurant", "cafe", "fast_food", "pub", "food_court")
        private val FOOD_SHOPS = setOf("supermarket", "bakery", "convenience")

        /** What a place with drinking water is, the most telling first. */
        private val WATER_KEYS = listOf("amenity", "man_made", "tourism", "leisure", "natural")
    }
}

/**
 * A place a category found: where, what it is ([kind], "amenity=fuel"), its name as the map
 * keeps it (its languages too: [SearchEngine.display]), its height, and whether it says it has
 * drinking water ([drinkable]).
 */
data class CategoryPlace(
    val lat: Double,
    val lon: Double,
    val kind: String,
    val name: String? = null,
    val ele: Int? = null,
    val drinkable: Boolean = false,
) {
    val point: GeoPoint get() = GeoPoint(lat, lon)
}

/**
 * A place as the search screen lists it: [result] (its name, or what it is), how far it is from
 * where the search was made ([distanceM]); along a route, how far ahead along it ([aheadM]) and how
 * far off it ([offM]).
 */
data class CategoryHit(val result: SearchResult, val distanceM: Double, val aheadM: Double? = null, val offM: Double? = null)

object Categories {
    /** An area to read, in degrees. */
    data class Box(val south: Double, val west: Double, val north: Double, val east: Double) {
        fun contains(lat: Double, lon: Double): Boolean = lat in south..north && lon in west..east

        /** Whether it and [other] overlap or touch (pieces of an area cut at a block's edge). */
        fun touches(other: Box): Boolean {
            val e = 1e-6
            return south <= other.north + e && north >= other.south - e && west <= other.east + e && east >= other.west - e
        }

        companion object {
            /** The box [m] metres around [p] each way. */
            fun around(p: GeoPoint, m: Double): Box {
                val dLat = m / METRES_PER_DEGREE
                val dLon = m / (METRES_PER_DEGREE * cos(toRadians(p.lat)).coerceAtLeast(0.05))
                return Box(
                    (p.lat - dLat).coerceAtLeast(-85.0), (p.lon - dLon).coerceAtLeast(-180.0),
                    (p.lat + dLat).coerceAtMost(85.0), (p.lon + dLon).coerceAtMost(180.0),
                )
            }
        }
    }

    // ---- asking the tile service ---------------------------------------------------------------------

    /** The tile service's request for [category] in [boxes]: `/category/<id>/<south,west,north,east;…>`. */
    fun path(category: SearchCategory, boxes: List<Box>): String =
        "/category/${category.id}/" + boxes.joinToString(";") { b ->
            listOf(b.south, b.west, b.north, b.east).joinToString(",") { fixed(it, 5) }
        }

    /** A request's category and boxes ([path]'s last two parts); null when it isn't one. */
    fun parse(id: String, part: String): Pair<SearchCategory, List<Box>>? {
        val category = SearchCategory.of(id) ?: return null
        if (part.isEmpty()) return null
        val boxes = part.split(';').map { s ->
            val n = s.split(',').map { it.toDoubleOrNull() ?: return null }
            if (n.size != 4 || n[0] > n[2] || n[1] > n[3]) return null
            if (n[0] < -90.0 || n[2] > 90.0 || n[1] < -180.0 || n[3] > 180.0) return null
            Box(n[0], n[1], n[2], n[3])
        }
        if (boxes.size > MAX_BOXES) return null
        return category to boxes
    }

    /** The answer: a line a place, "lat,lon␟kind␟name␟ele␟d" (d: [CategoryPlace.drinkable]). */
    fun encode(places: List<CategoryPlace>): ByteArray = places.joinToString("\n") { p ->
        listOf(
            "${fixed(p.lat, 6)},${fixed(p.lon, 6)}", p.kind,
            p.name.orEmpty().replace("\n", " ").replace(SEP, " "),
            p.ele?.toString().orEmpty(), if (p.drinkable) "d" else "",
        ).joinToString(SEP)
    }.encodeToByteArray()

    /** [encode]'s answer read back (lines it can't read left out). */
    fun decode(bytes: ByteArray): List<CategoryPlace> = bytes.decodeToString().split('\n').mapNotNull { line ->
        val f = line.split(SEP)
        if (f.size < 2) return@mapNotNull null
        val lat = f[0].substringBefore(',').toDoubleOrNull() ?: return@mapNotNull null
        val lon = f[0].substringAfter(',').toDoubleOrNull() ?: return@mapNotNull null
        CategoryPlace(lat, lon, f[1], f.getOrNull(2)?.ifEmpty { null }, f.getOrNull(3)?.toIntOrNull(), f.getOrNull(4) == "d")
    }

    private const val SEP = "\u001F"

    /** At most this many boxes in a request, and places in an answer. */
    const val MAX_BOXES = 16
    const val MAX_PLACES = 2_000

    // ---- reading the maps ----------------------------------------------------------------------------

    /**
     * [category]'s places in [boxes] in [maps]: points, and areas (a car park, a camp site) at their
     * label or their middle; each once, also when two maps have it, or a point and the area it's
     * in (a fuel station's point in its forecourt: the point). Blocking; the maps aren't thread safe.
     */
    fun read(maps: List<MapsforgeFile>, category: SearchCategory, boxes: List<Box>): List<CategoryPlace> {
        val points = ArrayList<CategoryPlace>()
        val areas = ArrayList<Area>()
        val keep: (List<MfTag>) -> Boolean = { category.kindOf(it) != null }
        fun place(lat: Double, lon: Double, tags: List<MfTag>): CategoryPlace? {
            if (boxes.none { it.contains(lat, lon) }) return null
            val kind = category.kindOf(tags) ?: return null
            return CategoryPlace(
                lat, lon, kind,
                tags.firstOrNull { it.key == "name" }?.value?.takeIf { it.isNotBlank() },
                tags.firstOrNull { it.key == "ele" }?.value?.toDoubleOrNull()?.roundToInt(),
                tags.any { it.key == "drinking_water" && it.value == "yes" },
            )
        }
        for (m in maps) {
            val h = m.header
            val z = h.subFileFor(READ_ZOOM.coerceIn(h.minZoom, h.maxZoom)).baseZoom
            val done = HashSet<Long>()
            for (b in boxes) {
                if (points.size + areas.size >= MAX_PLACES) break
                val s = maxOf(b.south, h.minLat)
                val w = maxOf(b.west, h.minLon)
                val n = minOf(b.north, h.maxLat)
                val e = minOf(b.east, h.maxLon)
                if (s > n || w > e) continue
                for (y in MapsforgeFile.latToTileY(n, z)..MapsforgeFile.latToTileY(s, z)) {
                    for (x in MapsforgeFile.lonToTileX(w, z)..MapsforgeFile.lonToTileX(e, z)) {
                        // Each block once, also where boxes overlap; just inside it, so only it is read.
                        if (!done.add((x.toLong() shl 32) or y.toLong())) continue
                        val inside = 1e-7
                        val data = m.readArea(
                            READ_ZOOM,
                            MapsforgeFile.tileLat(y + 1, z) + inside, MapsforgeFile.tileLon(x, z) + inside,
                            MapsforgeFile.tileLat(y, z) - inside, MapsforgeFile.tileLon(x + 1, z) - inside,
                            MfSelector.ALL, keep,
                        )
                        for (p in data.pois) place(p.lat, p.lon, p.tags)?.let { points += it }
                        for (way in data.ways) {
                            val ring = way.rings.firstOrNull() ?: continue
                            val at = middle(ring)
                            place(way.labelLat ?: at.lat, way.labelLon ?: at.lon, way.tags)?.let {
                                areas += Area(it, bounds(ring), labelled = way.labelLat != null)
                            }
                        }
                    }
                }
            }
        }
        val out = Places()
        for (p in points) out.add(p)
        for (a in whole(areas)) {
            if (points.none { it.kind == a.place.kind && it.name == a.place.name && a.box.contains(it.lat, it.lon) }) out.add(a.place)
        }
        return out.list.take(MAX_PLACES)
    }

    /** An area found: where it's listed ([place]), the box around it, and whether that's its label. */
    private class Area(val place: CategoryPlace, val box: Box, val labelled: Boolean)

    /**
     * The map writer cuts areas at its blocks' edges: pieces of the same kind and name that touch
     * are one area, at its label if a piece has it, else the middle of the box around them.
     */
    private fun whole(areas: List<Area>): List<Area> {
        val parent = IntArray(areas.size) { it }
        fun root(i: Int): Int {
            var r = i
            while (parent[r] != r) r = parent[r]
            return r
        }
        for (i in areas.indices) for (j in i + 1 until areas.size) {
            val a = areas[i]
            val b = areas[j]
            if (a.place.kind == b.place.kind && a.place.name == b.place.name && a.box.touches(b.box)) parent[root(j)] = root(i)
        }
        return areas.indices.groupBy(::root).values.map { group ->
            val pieces = group.map { areas[it] }
            if (pieces.size == 1) return@map pieces[0]
            val box = Box(pieces.minOf { it.box.south }, pieces.minOf { it.box.west }, pieces.maxOf { it.box.north }, pieces.maxOf { it.box.east })
            val label = pieces.firstOrNull { it.labelled }?.place
            val at = label?.point ?: GeoPoint((box.south + box.north) / 2, (box.west + box.east) / 2)
            Area(pieces[0].place.copy(lat = at.lat, lon = at.lon), box, label != null)
        }
    }

    /** The box around a line or area's points (lat, lon pairs). */
    private fun bounds(ring: DoubleArray): Box {
        var s = 90.0
        var w = 180.0
        var n = -90.0
        var e = -180.0
        for (i in ring.indices step 2) {
            s = minOf(s, ring[i]); n = maxOf(n, ring[i])
            w = minOf(w, ring[i + 1]); e = maxOf(e, ring[i + 1])
        }
        return Box(s, w, n, e)
    }

    /** The zoom the maps are read at: every place the categories have appears by then (toilets at 17). */
    private const val READ_ZOOM = 17

    /** The middle of a line or area's points (lat, lon pairs), its closing point counted once. */
    private fun middle(ring: DoubleArray): GeoPoint {
        var n = ring.size / 2
        if (n > 1 && ring[0] == ring[ring.size - 2] && ring[1] == ring[ring.size - 1]) n--
        var lat = 0.0
        var lon = 0.0
        for (i in 0 until n) {
            lat += ring[2 * i]
            lon += ring[2 * i + 1]
        }
        return GeoPoint(lat / n, lon / n)
    }

    /**
     * Places, each once: one of the same kind and name within [SAME_M] of another counts as it (an
     * area read from each block it crosses; a car park drawn as a point and an area).
     */
    private class Places {
        val list = ArrayList<CategoryPlace>()
        private val cells = HashMap<String, MutableList<CategoryPlace>>()

        fun add(p: CategoryPlace) {
            val cx = floor(p.lon * CELLS).toInt()
            val cy = floor(p.lat * CELLS).toInt()
            for (dx in -1..1) for (dy in -1..1) {
                val near = cells[key(p, cx + dx, cy + dy)] ?: continue
                if (near.any { Geo.distance(it.lat, it.lon, p.lat, p.lon) < SAME_M }) return
            }
            list += p
            cells.getOrPut(key(p, cx, cy)) { ArrayList() } += p
        }

        private fun key(p: CategoryPlace, cx: Int, cy: Int) = "${p.kind}|${p.name}|$cx|$cy"
    }

    /** Cells of 1/[CELLS] of a degree (about 110 m north to south) for [Places]. */
    private const val CELLS = 1000.0
    private const val SAME_M = 60.0

    // ---- searching -----------------------------------------------------------------------------------

    /**
     * [category]'s places near [from], nearest first: within [NEAR_M]'s first distance, and further
     * ([NEAR_M]'s next) while fewer than [ENOUGH] are found. [source] asks the tile service ([path]).
     * Names in [lang] where the maps have it. Empty when the maps can't be read.
     */
    suspend fun near(
        category: SearchCategory,
        from: GeoPoint,
        lang: String,
        source: suspend (String) -> ByteArray?,
    ): List<CategoryHit> {
        var hits = emptyList<CategoryHit>()
        for (m in NEAR_M) {
            val places = source(path(category, listOf(Box.around(from, m))))?.let(::decode) ?: return hits
            hits = places.map { hit(it, category, lang, Geo.distance(from, it.point)) }
                .filter { it.distanceM <= m }
                .sortedBy { it.distanceM }
            if (hits.size >= ENOUGH) break
        }
        return hits.take(MAX_HITS)
    }

    /** How far [near] looks: first, then further while it finds too few. */
    val NEAR_M = listOf(2_000.0, 6_000.0, 20_000.0)

    /** Enough places found by [near] not to look further. */
    const val ENOUGH = 12

    /** At most this many places listed: near you, and along a route (a long one through towns has many). */
    const val MAX_HITS = 150
    const val MAX_ALONG = 400

    /**
     * [category]'s places within [bufferM] of [route] ahead of [fromM] (metres along it: where you
     * are), in order along it. The route is read in pieces of [PIECE_M], [BATCH] at a time, the
     * nearest first: each batch's places come as they're read, with those before. Names in [lang].
     */
    fun along(
        category: SearchCategory,
        route: List<GeoPoint>,
        fromM: Double,
        bufferM: Double,
        lang: String,
        source: suspend (String) -> ByteArray?,
    ): Flow<List<CategoryHit>> = flow {
        if (route.size < 2) {
            emit(emptyList())
            return@flow
        }
        val cum = cumulative(route)
        val pieces = pieces(cum, fromM)
        val boxes = pieces.map { (a, b) -> box(route.subList(a, b + 1), bufferM) }
        // Each place once, where it's nearest the route (two pieces' boxes can both hold it).
        val found = HashMap<String, CategoryHit>()
        for (batch in pieces.indices.chunked(BATCH)) {
            val places = source(path(category, batch.map { boxes[it] }))?.let(::decode) ?: break
            for (p in places) {
                var best: Located? = null
                for (k in batch) {
                    if (!boxes[k].contains(p.lat, p.lon)) continue
                    val l = locate(route, cum, pieces[k], p.point)
                    if (best == null || l.offM < best.offM) best = l
                }
                if (best == null || best.offM > bufferM || best.alongM < fromM - BEHIND_M) continue
                val key = "${p.kind}|${p.name}|${fixed(p.lat, 4)}|${fixed(p.lon, 4)}"
                val old = found[key]
                if (old != null && old.offM!! <= best.offM) continue
                val ahead = (best.alongM - fromM).coerceAtLeast(0.0)
                found[key] = hit(p, category, lang, ahead).copy(aheadM = ahead, offM = best.offM)
            }
            // Those as far ahead (beside the start), nearest the route first.
            emit(found.values.sortedWith(compareBy<CategoryHit>({ it.aheadM }, { it.offM })).take(MAX_ALONG))
        }
    }

    /** How long a piece of the route read at once is, and how many pieces a request has. */
    const val PIECE_M = 5_000.0
    const val BATCH = 8

    /** A place this far behind you along the route still counts (you're at it). */
    private const val BEHIND_M = 50.0

    /** How far off the route places are looked for: [drives] (a car's) or not. */
    fun bufferFor(drives: Boolean): Double = if (drives) 2_000.0 else 1_000.0

    /** Metres along [points] at each point. */
    internal fun cumulative(points: List<GeoPoint>): DoubleArray {
        val cum = DoubleArray(points.size)
        for (i in 1 until points.size) cum[i] = cum[i - 1] + Geo.distance(points[i - 1], points[i])
        return cum
    }

    /**
     * The route from [fromM] on, in pieces of about [PIECE_M]: each the indices of its first and last
     * points (a piece's last is the next one's first).
     */
    internal fun pieces(cum: DoubleArray, fromM: Double): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var a = 0
        while (a < cum.size - 2 && cum[a + 1] <= fromM) a++
        while (a < cum.size - 1) {
            var b = a + 1
            while (b < cum.size - 1 && cum[b] - cum[a] < PIECE_M) b++
            out += a to b
            a = b
        }
        return out
    }

    private fun box(points: List<GeoPoint>, bufferM: Double): Box {
        val mid = GeoPoint((points.minOf { it.lat } + points.maxOf { it.lat }) / 2, (points.minOf { it.lon } + points.maxOf { it.lon }) / 2)
        val pad = Box.around(mid, bufferM)
        val dLat = (pad.north - pad.south) / 2
        val dLon = (pad.east - pad.west) / 2
        return Box(
            (points.minOf { it.lat } - dLat).coerceAtLeast(-85.0), (points.minOf { it.lon } - dLon).coerceAtLeast(-180.0),
            (points.maxOf { it.lat } + dLat).coerceAtMost(85.0), (points.maxOf { it.lon } + dLon).coerceAtMost(180.0),
        )
    }

    private class Located(val alongM: Double, val offM: Double)

    /** Where [p] is nearest [piece] of the route: how far along it, and how far off it. */
    private fun locate(route: List<GeoPoint>, cum: DoubleArray, piece: Pair<Int, Int>, p: GeoPoint): Located {
        val kx = METRES_PER_DEGREE * cos(toRadians(p.lat))
        val ky = METRES_PER_DEGREE
        var bestD = Double.MAX_VALUE
        var bestAlong = cum[piece.first]
        for (i in piece.first until piece.second) {
            val ax = (route[i].lon - p.lon) * kx
            val ay = (route[i].lat - p.lat) * ky
            val dx = (route[i + 1].lon - p.lon) * kx - ax
            val dy = (route[i + 1].lat - p.lat) * ky - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val qx = ax + t * dx
            val qy = ay + t * dy
            val d = sqrt(qx * qx + qy * qy)
            if (d < bestD) {
                bestD = d
                bestAlong = cum[i] + t * (cum[i + 1] - cum[i])
            }
        }
        return Located(bestAlong, bestD)
    }

    /** [p] as a search result: its name (else what it is) and what it is, its height, drinking water. */
    internal fun hit(p: CategoryPlace, category: SearchCategory, lang: String, distanceM: Double): CategoryHit {
        val (key, value) = p.kind.substringBefore('=') to p.kind.substringAfter('=')
        val kind = PoiKinds.label(mapOf(key to value)) ?: value
        val name = p.name?.let { SearchEngine.display(it, lang) }
        val water = p.drinkable && category == SearchCategory.WATER && p.kind != "amenity=drinking_water"
        val detail = listOfNotNull(
            kind.takeIf { name != null },
            p.ele?.let { app.maparound.ui.Fmt.height(it) },
            T.poi.drinkingWater.takeIf { water },
        ).joinToString(" · ")
        return CategoryHit(SearchResult(name ?: kind, detail, p.lat, p.lon, SearchResult.Source.MAP, kind = p.kind), distanceM)
    }

    private const val METRES_PER_DEGREE = 111_320.0
}
