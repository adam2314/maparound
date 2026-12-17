package app.maparound.shared.mvt

import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfData
import app.maparound.shared.mapsforge.MfPoi
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay

/**
 * Turns mapsforge map data into vector tiles for MapLibre. Layers: "poi" (points), "line",
 * "area" (polygons), "sea" (whole water blocks) and "trails" (marked trail lines, `trail=*`, in
 * MapAround's own maps). Every OSM tag becomes a property; names are split into `name` (the local
 * one) and `name_<lang>` (other languages mapsforge stores).
 *
 * Public transport in MapAround's maps (lines `pt=*`, stops `pt_stop=*`) has tiles of its own
 * ([fill] with transit): layers [TRANSIT_LINES] and [TRANSIT_STOPS].
 */
object MapsforgeToMvt {
    /** The layer of marked trail lines built into the maps. */
    const val TRAILS = "trails"

    /** The layer of polygons (buildings among them). */
    const val AREA = "area"

    /** Public transport's tiles' layers: its lines (a copy per colour, or the buses') and its stops. */
    const val TRANSIT_LINES = "lines"
    const val TRANSIT_STOPS = "stops"

    /** A line copy's or stop's line numbers as shown ("5 · 18 · 61"): its `pt_ref` (";"-separated). */
    const val TRANSIT_LABEL = "label"

    /**
     * On a stop whose name another stop of its mode close by already shows (a station's stop on
     * each track, a bus stop on each side of the road): shown without its name.
     */
    const val TRANSIT_REPEAT = "repeat"

    /**
     * A line copy's or stop's map ("asia__israel-and-palestine"): its `pt_ids` are places in that
     * map's side file. The tiles mix the maps that reach them.
     */
    const val TRANSIT_MAP = "map"

    /**
     * Instead of `pt_ids`, a timetable's line copies and stops have the place of their set of routes
     * in it (app.maparound.stats.TransitFeed): their lines come from there.
     */
    const val TRANSIT_SET = "pt_set"

    /** Public transport's tap key, on its lines and stops (app.maparound.stats.Transit.TAP). */
    const val TRANSIT_TAP = "data:t:"

    /** How close (degrees of latitude, about 200 m) a same-named stop counts as the same place. */
    private const val SAME_STOP = 0.0018

    /**
     * The vector tile z/x/y from several maps (a world overview and country maps). MapLibre's
     * tiles are 512 px, so data is read one zoom deeper than the tile, like a 256 px map would.
     */
    fun tile(maps: List<MapsforgeFile>, z: Int, x: Int, y: Int, maxReadZoom: Int = 17): ByteArray {
        val t = MvtTile(z, x, y)
        fill(t, maps, z, x, y, maxReadZoom)
        return t.encode()
    }

    /**
     * Adds the maps' data for the tile to [t] (z/x/y as in [tile]). With [ground] (heights in
     * metres, NaN where unknown), buildings get how their ground varies, for the 3D view: see
     * [RELIEF_UP] and [RELIEF_DOWN]. [transit]: public transport alone, which the map's tiles
     * leave out (only its lines and stops are read, see [MfSelector.TRANSIT]); [names]: the maps'
     * names, for its [TRANSIT_MAP]; [busesElsewhere]: where the maps' buses are left out (another
     * source has them there: app.maparound.stats.TransitFeed).
     */
    fun fill(
        t: MvtTile, maps: List<MapsforgeFile>, z: Int, x: Int, y: Int, maxReadZoom: Int = 17,
        ground: ((Double, Double) -> Float)? = null,
        transit: Boolean = false,
        names: List<String>? = null,
        busesElsewhere: ((lat: Double, lon: Double) -> Boolean)? = null,
    ) {
        val selector = if (transit) MfSelector.TRANSIT else MfSelector.BASE
        val readZoom = minOf(z + 1, maxReadZoom)
        val shift = readZoom - z
        var water = maps.isNotEmpty()
        var anyCovered = false
        val named = ArrayList<MfPoi>()
        for ((i, m) in maps.withIndex()) {
            val name = names?.getOrNull(i)
            val h = m.header
            if (!overlaps(h.minLat, h.minLon, h.maxLat, h.maxLon, z, x, y)) continue
            anyCovered = true
            if (shift > 0 && z >= h.subFileFor(readZoom.coerceIn(h.minZoom, h.maxZoom)).baseZoom) {
                // The tile lies within one stored block: read it once, with the read zoom's data.
                // (Its four sub-tiles would each read that block again, and every way they share
                // would be in the tile once per sub-tile: four times over at z16.)
                val data = m.read(z, x, y, selector, dataZoom = readZoom)
                if (transit) addTransit(t, data, named, name, busesElsewhere) else add(t, data, ground.takeIf { z >= RELIEF_MIN_ZOOM })
                if (!data.isWater) water = false
                continue
            }
            // Read the four (or one) sub-tiles at the read zoom.
            val n = 1 shl shift
            for (dy in 0 until n) for (dx in 0 until n) {
                val data = m.read(readZoom, (x shl shift) + dx, (y shl shift) + dy, selector)
                if (transit) addTransit(t, data, named, name, busesElsewhere) else add(t, data, ground.takeIf { z >= RELIEF_MIN_ZOOM })
                if (!data.isWater) water = false
            }
        }
        if (anyCovered && water && !transit) {
            t.layer("sea").polygon(listOf(tileRing(z, x, y)), mapOf("natural" to "sea"))
        }
    }

    fun add(t: MvtTile, data: MfData, ground: ((Double, Double) -> Float)? = null) {
        val poi = t.layer("poi")
        for (p in data.pois) {
            // Public transport has tiles of its own (data read with MfSelector.ALL still has it).
            if (p.tags.any { it.key == MfSelector.TRANSIT_STOP }) continue
            poi.point(p.lat, p.lon, props(p.tags, p.layer))
        }
        for (w in data.ways) {
            if (w.tags.any { it.key == MfSelector.TRANSIT_LINE }) continue
            val props = props(w.tags, w.layer)
            if (w.tags.any { it.key == "trail" }) {
                // Marked trail lines built into MapAround's maps (my-pipeline): their own layer, so
                // the trail switch and the styles' trail rules apply.
                for (ring in w.rings) t.layer(TRAILS).line(ring, props)
            } else if (isArea(w)) {
                val relief = if (ground != null && w.tags.any { it.key == "building" || it.key == "building:part" }) relief(w.rings[0], ground) else null
                t.layer(AREA).polygon(w.rings, if (relief != null) props + relief else props)
                // Labels and symbols of areas (names, a parking's P, a hut…) go in the point
                // layer, at mapsforge's label position or else the middle of the outline; only in
                // the tile that holds that point (the area itself is in every tile it crosses).
                if (props.containsKey("name") || props.keys.any { it in POI_KEYS }) {
                    val (lat, lon) = if (w.labelLat != null && w.labelLon != null) w.labelLat to w.labelLon else middle(w.rings[0])
                    if (inside(t, lat, lon)) poi.point(lat, lon, props + ("label_of" to "area"))
                }
            } else {
                for (ring in w.rings) t.layer("line").line(ring, props)
            }
        }
    }

    /**
     * Public transport's lines and stops in [data] into [t]'s [TRANSIT_LINES] and [TRANSIT_STOPS],
     * with their line numbers as shown ([TRANSIT_LABEL]), the [map] they're from ([TRANSIT_MAP])
     * and the tap key. [named]: the tile's stops so far that show their names (see [TRANSIT_REPEAT]);
     * [busesElsewhere]: where buses are left out (by a line's middle point).
     */
    fun addTransit(
        t: MvtTile, data: MfData, named: MutableList<MfPoi> = ArrayList(), map: String? = null,
        busesElsewhere: ((lat: Double, lon: Double) -> Boolean)? = null,
    ) {
        if (data.ways.isNotEmpty()) {
            val lines = t.layer(TRANSIT_LINES)
            for (w in data.ways) {
                if (w.tags.none { it.key == MfSelector.TRANSIT_LINE }) continue
                if (busesElsewhere != null && w.tags.any { it.key == MfSelector.TRANSIT_LINE && it.value == "bus" }) {
                    val ring = w.rings.firstOrNull()
                    if (ring != null && ring.size >= 2) {
                        val mid = (ring.size / 4) * 2
                        if (busesElsewhere(ring[mid], ring[mid + 1])) continue
                    }
                }
                val props = transitProps(w.tags, map)
                for (ring in w.rings) lines.line(ring, props)
            }
        }
        if (data.pois.isNotEmpty()) {
            val stops = t.layer(TRANSIT_STOPS)
            for (p in data.pois) {
                if (p.tags.none { it.key == MfSelector.TRANSIT_STOP }) continue
                if (busesElsewhere != null && p.tags.any { it.key == MfSelector.TRANSIT_STOP && it.value == "bus" } && busesElsewhere(p.lat, p.lon)) continue
                val props = transitProps(p.tags, map)
                val name = props["pt_name"]
                if (name != null) {
                    val cos = kotlin.math.cos(p.lat * kotlin.math.PI / 180)
                    val same = named.any { o ->
                        kotlin.math.abs(o.lat - p.lat) < SAME_STOP && kotlin.math.abs(o.lon - p.lon) * cos < SAME_STOP &&
                            o.tags.any { it.key == "pt_name" && it.value == name } &&
                            o.tags.any { it.key == MfSelector.TRANSIT_STOP && it.value == props[MfSelector.TRANSIT_STOP] }
                    }
                    if (same) props[TRANSIT_REPEAT] = "1" else named += p
                }
                stops.point(p.lat, p.lon, props)
            }
        }
    }

    private fun transitProps(tags: List<MfTag>, map: String?): MutableMap<String, Any> {
        val p = LinkedHashMap<String, Any>()
        // A value the map writer would have taken for a number ("21512", "174", a line id "3") comes
        // with a ";" after it (my-pipeline's maps.py, as_text): left out.
        for (t in tags) p[t.key] = if (t.key.startsWith("pt_")) t.value.removeSuffix(";") else t.value
        (p["pt_ref"] as? String)?.takeIf { it.isNotEmpty() }?.let { p[TRANSIT_LABEL] = it.replace(";", " · ") }
        if (map != null) p[TRANSIT_MAP] = map
        p["tap"] = TRANSIT_TAP
        return p
    }

    /** Closed ways that are surfaces (building, landuse, water…) rather than lines (roundabouts, fences…). */
    fun isArea(w: MfWay): Boolean {
        val outer = w.rings.firstOrNull() ?: return false
        val n = outer.size / 2
        // Like mapsforge: closed if the ends meet within ~1 cm (decoded coordinates carry rounding).
        val closed = n >= 4 && kotlin.math.abs(outer[0] - outer[2 * n - 2]) < 1e-7 && kotlin.math.abs(outer[1] - outer[2 * n - 1]) < 1e-7
        if (!closed && w.rings.size == 1) return false
        val tags = w.tags.associate { it.key to it.value }
        if (tags["area"] == "no") return false
        if (tags["area"] == "yes") return true
        if (tags.keys.any { it in AREA_KEYS }) {
            // Linear features that share those keys.
            val natural = tags["natural"]
            if (natural in setOf("coastline", "cliff", "ridge", "arete", "tree_row")) return false
            val barrier = tags["barrier"]
            if (barrier != null && tags.size <= 2) return false
            return true
        }
        return tags["highway"] == "pedestrian" || tags["natural"] == "issea" || tags["natural"] == "nosea"
    }

    /**
     * How the ground under a building's corners varies from the ground at their middle (where
     * MapLibre stands a building on terrain): [RELIEF_UP] to the highest corner, [RELIEF_DOWN] to
     * the lowest, in metres (one decimal). Null when the ground there isn't known.
     */
    internal fun relief(ring: DoubleArray, ground: (Double, Double) -> Float): Map<String, Any>? {
        val n = ring.size / 2
        if (n < 3) return null
        var sLat = 0.0
        var sLon = 0.0
        var low = Float.MAX_VALUE
        var high = -Float.MAX_VALUE
        for (i in 0 until n) {
            val h = ground(ring[2 * i], ring[2 * i + 1])
            if (h.isNaN()) return null
            low = minOf(low, h)
            high = maxOf(high, h)
            sLat += ring[2 * i]
            sLon += ring[2 * i + 1]
        }
        val mid = ground(sLat / n, sLon / n)
        if (mid.isNaN()) return null
        val up = kotlin.math.round((high - mid) * 10) / 10.0
        val down = kotlin.math.round((mid - low) * 10) / 10.0
        if (up <= 0.0 && down <= 0.0) return null
        return mapOf(RELIEF_UP to up, RELIEF_DOWN to down)
    }

    /** Metres from the ground at a building's middle up to its highest corner. */
    const val RELIEF_UP = "relief_up"

    /** Metres from the ground at a building's middle down to its lowest corner. */
    const val RELIEF_DOWN = "relief_down"

    /** From this tile zoom on (the 3D view's buildings start at 14). */
    private const val RELIEF_MIN_ZOOM = 13

    /** Areas that get a point for their symbol even without a name. */
    private val POI_KEYS = setOf("amenity", "tourism", "shop", "historic", "leisure", "sport", "man_made")

    private fun inside(t: MvtTile, lat: Double, lon: Double): Boolean =
        lat <= MapsforgeFile.tileLat(t.y, t.z) && lat > MapsforgeFile.tileLat(t.y + 1, t.z) &&
            lon >= MapsforgeFile.tileLon(t.x, t.z) && lon < MapsforgeFile.tileLon(t.x + 1, t.z)

    /** Middle of a ring's bounding box ([lat0, lon0, …]). */
    private fun middle(ring: DoubleArray): Pair<Double, Double> {
        var minLat = 90.0
        var maxLat = -90.0
        var minLon = 180.0
        var maxLon = -180.0
        for (i in 0 until ring.size / 2) {
            minLat = minOf(minLat, ring[2 * i]); maxLat = maxOf(maxLat, ring[2 * i])
            minLon = minOf(minLon, ring[2 * i + 1]); maxLon = maxOf(maxLon, ring[2 * i + 1])
        }
        return (minLat + maxLat) / 2 to (minLon + maxLon) / 2
    }

    private val AREA_KEYS = setOf(
        "building", "building:part", "landuse", "landcover", "natural", "leisure", "amenity", "tourism",
        "man_made", "military", "aeroway", "water", "waterway_area", "wetland", "place", "shop", "historic",
        "boundary_area", "sea", "parking",
    )

    private fun props(tags: List<MfTag>, layer: Int): Map<String, Any> {
        val p = LinkedHashMap<String, Any>()
        for (t in tags) {
            if (t.key == "name") {
                val parts = t.value.split('\r')
                p["name"] = parts[0]
                for (part in parts.drop(1)) {
                    val sep = part.indexOf('\b')
                    if (sep > 0) p["name_" + part.substring(0, sep)] = part.substring(sep + 1)
                }
            } else {
                p[t.key] = numberOrString(t.key, t.value)
            }
        }
        if (layer != 5) p["layer"] = (layer - 5).toLong() // mapsforge stores OSM layer + 5
        return p
    }

    private val NUMERIC = setOf("ele", "building:levels", "roof:levels", "height", "min_height", "level")
    private fun numberOrString(key: String, v: String): Any =
        if (key in NUMERIC) v.toLongOrNull() ?: v.toDoubleOrNull() ?: v else v

    private fun overlaps(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, z: Int, x: Int, y: Int): Boolean {
        val north = MapsforgeFile.tileLat(y, z)
        val south = MapsforgeFile.tileLat(y + 1, z)
        val west = MapsforgeFile.tileLon(x, z)
        val east = MapsforgeFile.tileLon(x + 1, z)
        return minLat <= north && maxLat >= south && minLon <= east && maxLon >= west
    }

    private fun tileRing(z: Int, x: Int, y: Int): DoubleArray {
        val n = MapsforgeFile.tileLat(y, z)
        val s = MapsforgeFile.tileLat(y + 1, z)
        val w = MapsforgeFile.tileLon(x, z)
        val e = MapsforgeFile.tileLon(x + 1, z)
        return doubleArrayOf(n, w, n, e, s, e, s, w, n, w)
    }
}
