package app.maparound.map

import app.maparound.data.MapNames
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfData
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.openFile
import app.maparound.three.Buildings
import okio.FileHandle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Plain Kotlin: the house numbers round us, written on their buildings while navigating and in the 3D view.
// Unit-tested (the picking; the reading on a real map where one is given).

/**
 * A house number on the map: a building's or an address point's (OpenStreetMap's addr:housenumber).
 * [heightM]: a building's height, as the 3D view stands it up ([Buildings.heightOf]); 0 for a point.
 */
data class HouseNumber(val lat: Double, val lon: Double, val number: String, val heightM: Float = 0f)

/**
 * How navigation's map shows the way ahead: [metresPerDp] across, the way ahead tilted [pitchDeg]
 * away (foreshortened), so the numbers ahead can keep clear of our marker.
 */
data class AheadView(val metresPerDp: Double, val pitchDeg: Double) {
    private val foreshortened = cos(pitchDeg * PI / 180)

    /** How far from our marker (dp) a place [alongM] ahead and [sideM] to the side shows. */
    fun dpFrom(alongM: Double, sideM: Double): Double = hypot(sideM, alongM * foreshortened) / metresPerDp

    /** How far ahead to look: [HouseNumbers.AHEAD_DP] up the view, [HouseNumbers.AHEAD_M] to [HouseNumbers.AHEAD_MAX_M]. */
    val reachM: Double get() = (HouseNumbers.AHEAD_DP * metresPerDp / foreshortened).coerceIn(HouseNumbers.AHEAD_M, HouseNumbers.AHEAD_MAX_M)

    companion object {
        /** MapLibre's map at [zoom] (512-point tiles) round [lat], tilted [pitchDeg]. */
        fun of(zoom: Double, lat: Double, pitchDeg: Double) =
            AheadView(EARTH_CIRCUMFERENCE_M * cos(lat * PI / 180) / (512 * 2.0.pow(zoom)), pitchDeg)

        private const val EARTH_CIRCUMFERENCE_M = 40_075_016.686
    }
}

/**
 * The house numbers round a place, from the offline maps at [paths]: their buildings' and address
 * points' numbers, as mapsforge keeps them (with no street). An area round the place is read once
 * and picked from while we stay well inside it. Reads files: call off the main thread, from one
 * thread at a time; [close] when done.
 */
class HouseNumbers(paths: List<String>) {
    private val files: List<FileHandle> = paths
        .filterNot { MapNames.isWorld(it.substringAfterLast('/').substringAfterLast('\\')) }
        .mapNotNull { runCatching { openFile(it) }.getOrNull() }
    private val maps: List<MapsforgeFile> = files.mapNotNull { runCatching { MapsforgeFile(it) }.getOrNull() }

    /** What's read: south, west, north, east, and the numbers in it. */
    private var area: DoubleArray? = null
    private var inArea: List<HouseNumber> = emptyList()

    /** The [MAX] numbers nearest to ([lat], [lon]) within [RADIUS_M], nearest first. */
    fun near(lat: Double, lon: Double): List<HouseNumber> {
        if (!readFor(lat, lon, RADIUS_M)) return emptyList()
        return pick(inArea, lat, lon, RADIUS_M, MAX)
    }

    /**
     * The [MAX] numbers nearest ahead of ([lat], [lon]) going [heading] (degrees from north), up to
     * [AHEAD_DEG] either side; nearest first. Navigation's: the houses beside us are under our
     * marker, the next ones are what we look for. Where the map shows them ([view]): clear of our
     * marker, up to its [AheadView.reachM]; else [AHEAD_FROM_M] to [AHEAD_M] on.
     */
    fun ahead(lat: Double, lon: Double, heading: Double, view: AheadView? = null): List<HouseNumber> {
        val reach = view?.reachM ?: AHEAD_M
        if (!readFor(lat, lon, reach)) return emptyList()
        return pick(inArea, lat, lon, reach, MAX, heading, AHEAD_FROM_M, view)
    }

    /** Reads round ([lat], [lon]) unless what's read reaches [reachM] beyond it; false without maps. */
    private fun readFor(lat: Double, lon: Double, reachM: Double): Boolean {
        if (maps.isEmpty()) return false
        val a = area
        if (a == null || !inside(a, lat, lon, reachM)) read(lat, lon)
        return true
    }

    fun close() {
        for (f in files) runCatching { f.close() }
    }

    private fun read(lat: Double, lon: Double) {
        val dLat = AREA_M / M_PER_DEG
        val dLon = AREA_M / (M_PER_DEG * cos(lat * PI / 180).coerceAtLeast(0.01))
        val box = doubleArrayOf(lat - dLat, lon - dLon, lat + dLat, lon + dLon)
        val out = ArrayList<HouseNumber>()
        for (m in maps) {
            val h = m.header
            if (box[0] > h.maxLat || box[2] < h.minLat || box[1] > h.maxLon || box[3] < h.minLon) continue
            val data = runCatching {
                m.readArea(QUERY_ZOOM, box[0], box[1], box[2], box[3], keep = { tags -> tags.any { it.key == KEY } })
            }.getOrNull() ?: continue
            out += from(data)
        }
        area = box
        inArea = out
    }

    companion object {
        /** How far round us numbers are shown, and how many. */
        const val RADIUS_M = 40.0
        const val MAX = 4

        /** Ahead of us (navigating): from this far on, to that far, this many degrees either side of our way. */
        const val AHEAD_FROM_M = 15.0
        const val AHEAD_M = 120.0
        const val AHEAD_DEG = 50.0

        /**
         * On navigation's map ([AheadView]): this far (dp) from our marker's middle at least, clear
         * of it (its pointer reaches 23 dp ahead, a number is about 9 dp from its middle), and looking up
         * to this far up the view, at most [AHEAD_MAX_M] on.
         */
        const val CLEAR_DP = 32.0
        const val AHEAD_DP = 150.0
        const val AHEAD_MAX_M = 300.0

        /** Half the side of the square read at once (read again when what we look at nears its edge). */
        const val AREA_M = 500.0

        /** The zoom whose data is read: buildings are in it. */
        const val QUERY_ZOOM = 17

        /** The same number this close is one (a building and its address point). */
        const val SAME_M = 30.0

        private const val KEY = "addr:housenumber"
        private const val M_PER_DEG = 111_320.0

        /** The numbers in [data]: a point's where it is, an outline's at its label position, else its middle. */
        fun from(data: MfData): List<HouseNumber> {
            val out = ArrayList<HouseNumber>()
            for (p in data.pois) numberOf(p.tags)?.let { out += HouseNumber(p.lat, p.lon, it) }
            for (w in data.ways) {
                val n = numberOf(w.tags) ?: continue
                val ring = w.rings.firstOrNull() ?: continue
                val tags = w.tags.associate { it.key to it.value }
                val height = if ("building" in tags || "building:part" in tags) Buildings.heightOf(tags) else 0f
                if (w.labelLat != null && w.labelLon != null) {
                    out += HouseNumber(w.labelLat, w.labelLon, n, height)
                } else if (ring.size >= 2) {
                    // The outline's points (a closed one's first point counted once).
                    var count = ring.size / 2
                    if (count > 1 && ring[0] == ring[ring.size - 2] && ring[1] == ring[ring.size - 1]) count--
                    var sLat = 0.0
                    var sLon = 0.0
                    for (i in 0 until count) {
                        sLat += ring[2 * i]
                        sLon += ring[2 * i + 1]
                    }
                    out += HouseNumber(sLat / count, sLon / count, n, height)
                }
            }
            return out
        }

        private fun numberOf(tags: List<MfTag>): String? =
            tags.firstOrNull { it.key == KEY }?.value?.trim()?.takeIf { it.isNotEmpty() && it.length <= 12 }

        /**
         * The [max] of [all] nearest to ([lat], [lon]) within [radiusM], nearest first, each number
         * once where it's [SAME_M] apart or less (the building, where it's an address point's too,
         * so the number stands on it); with a [heading], only those ahead ([fromM] on or more, up to
         * [AHEAD_DEG] either side of it, and [CLEAR_DP] from our marker on [view]).
         */
        fun pick(
            all: List<HouseNumber>, lat: Double, lon: Double, radiusM: Double, max: Int,
            heading: Double? = null, fromM: Double = 0.0, view: AheadView? = null,
        ): List<HouseNumber> {
            val k = cos(lat * PI / 180)
            fun dist(a: Double, b: Double, c: Double, d: Double): Double {
                val dy = (c - a) * M_PER_DEG
                val dx = (d - b) * M_PER_DEG * k
                return sqrt(dx * dx + dy * dy)
            }
            fun ahead(h: HouseNumber, d: Double): Boolean {
                if (heading == null) return true
                val bearing = atan2((h.lon - lon) * k, h.lat - lat) * 180 / PI
                val off = abs(((bearing - heading) % 360 + 540) % 360 - 180)
                if (off > AHEAD_DEG) return false
                val rad = off * PI / 180
                return view == null || view.dpFrom(d * cos(rad), d * sin(rad)) >= CLEAR_DP
            }
            val out = ArrayList<HouseNumber>()
            val within = all.map { it to dist(lat, lon, it.lat, it.lon) }.filter { it.second in fromM..radiusM && ahead(it.first, it.second) }
            for ((h, _) in within.sortedBy { it.second }) {
                val same = out.indexOfFirst { it.number == h.number && dist(it.lat, it.lon, h.lat, h.lon) <= SAME_M }
                if (same >= 0) {
                    if (out[same].heightM == 0f && h.heightM > 0f) out[same] = h
                    continue
                }
                if (out.size >= max) continue
                out += h
            }
            return out
        }

        /** Whether ([lat], [lon]) is at least [margin] m inside [box] (south, west, north, east). */
        private fun inside(box: DoubleArray, lat: Double, lon: Double, margin: Double): Boolean {
            val dLat = margin / M_PER_DEG
            val dLon = margin / (M_PER_DEG * cos(lat * PI / 180).coerceAtLeast(0.01))
            return lat - dLat >= box[0] && lat + dLat <= box[2] && lon - dLon >= box[1] && lon + dLon <= box[3]
        }
    }
}
