package app.maparound.stats

import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfData
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.util.urlDecode
import app.maparound.shared.util.urlEncode
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.roundToLong

/**
 * A picked line drawn further out than the transit tiles have it (buses from zoom 12, their stops
 * from 14): its ways and stops as GeoJSON for MapStyle.DATA_TRANSIT_PICK. A timetable's line from
 * its file ([TransitFeed.lineGeoJson]); a map's from its map, read over the line's box ([read]) by
 * the tile service, which has the maps on every platform (`/transitline/…`, [path]).
 */
object TransitShape {
    /** A line's stop: where it is and its name. */
    class Stop(val lat: Double, val lon: Double, val name: String?)

    /** The modes whose lines the tiles have only closer in (MapAround's maps: from zoom 13, read at 12). */
    val FAR_MODES = setOf("bus", "tram")

    /**
     * The zoom a map is read at: its bus stops appear at 15, their ways at 13 (my-pipeline's
     * tag-mapping.xml), both in the maps' 12–21 part, so one read has both. From a map on the
     * phone a line across Israel (Haifa–Eilat) reads in a fifth of a second on a PC.
     */
    const val READ_ZOOM = 15

    /**
     * The biggest box (square degrees, about 10 × 10 km) read from a streamed map: every block of
     * the map in it is downloaded, its buildings too.
     */
    const val STREAMED_MAX_AREA = 0.01

    /** A box's size, for [STREAMED_MAX_AREA]. */
    fun area(box: List<Double>): Double = (box[2] - box[0]) * (box[3] - box[1])

    /** Asks the tile service for a [path], answering its bytes (null: it can't). Set by the platform. */
    var source: (suspend (path: String) -> ByteArray?)? = null

    /** The tile service's request for map [map]'s line [id] in [bbox] (south, west, north, east). */
    fun path(map: String, id: String, bbox: List<Double>): String =
        "/transitline/${urlEncode(map)}/${urlEncode(id)}/${bbox.joinToString(",")}"

    /** Map, line and box from a [path]'s parts after "transitline", or null. */
    fun parse(map: String, id: String, box: String): Triple<String, String, DoubleArray>? {
        val b = box.split(',').mapNotNull { it.toDoubleOrNull() }
        if (b.size != 4 || b[0] > b[2] || b[1] > b[3] || b[0] < -90 || b[2] > 90 || b[1] < -180 || b[3] > 180) return null
        val m = urlDecode(map)
        val i = urlDecode(id)
        if (m.isEmpty() || i.isEmpty() || '/' in m || ".." in m) return null
        return Triple(m, i, b.toDoubleArray())
    }

    /**
     * Line [id]'s ways (of [FAR_MODES]) and stops in [map] within [box], as GeoJSON ([geoJson]);
     * null when it has none there.
     */
    fun read(map: MapsforgeFile, id: String, box: DoubleArray): String? {
        val data = map.readArea(READ_ZOOM, box[0], box[1], box[2], box[3], MfSelector.TRANSIT)
        return of(data, data, id)
    }

    /** Line [id]'s ways (of [FAR_MODES]) in [ways] and its stops in [stops] as GeoJSON; null when it has no ways there. */
    internal fun of(ways: MfData, stops: MfData?, id: String): String? {
        val its = ways.ways
            .filter { w -> w.tags.any { it.key == MfSelector.TRANSIT_LINE && it.value in FAR_MODES } && has(w.tags, id) }
            .flatMap { it.rings }
        if (its.isEmpty()) return null
        val at = stops?.pois.orEmpty()
            .filter { p -> p.tags.any { it.key == MfSelector.TRANSIT_STOP } && has(p.tags, id) }
            .map { p -> Stop(p.lat, p.lon, p.tags.firstOrNull { it.key == "pt_name" }?.value?.removeSuffix(";")?.ifEmpty { null }) }
        return geoJson(its, at)
    }

    /** Whether line [id] is among the `pt_ids` (a value the map writer took for a number has a ";" after it). */
    private fun has(tags: List<MfTag>, id: String): Boolean =
        tags.any { t -> t.key == "pt_ids" && t.value.split(';').any { it == id } }

    /**
     * The [ways] (each latitude, longitude, latitude… in degrees) as one MultiLineString, and the
     * [stops] as points with their names (`pt_name`).
     */
    fun geoJson(ways: List<DoubleArray>, stops: List<Stop>): String {
        val sb = StringBuilder("""{"type":"FeatureCollection","features":[{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":[""")
        for ((n, w) in ways.withIndex()) {
            if (n > 0) sb.append(',')
            sb.append('[')
            for (i in 0 until w.size / 2) {
                if (i > 0) sb.append(',')
                point(sb, w[2 * i], w[2 * i + 1])
            }
            sb.append(']')
        }
        sb.append("]}}")
        for (s in stops) {
            sb.append(""",{"type":"Feature","properties":{""")
            s.name?.let { sb.append("\"pt_name\":").append(JsonPrimitive(it).toString()) }
            sb.append("""},"geometry":{"type":"Point","coordinates":""")
            point(sb, s.lat, s.lon)
            sb.append("}}")
        }
        return sb.append("]}").toString()
    }

    /** [lon,lat] to 1e-5 degrees (about a metre). */
    private fun point(sb: StringBuilder, lat: Double, lon: Double) {
        sb.append('[').append(round5(lon)).append(',').append(round5(lat)).append(']')
    }

    private fun round5(v: Double): Double = (v * 1e5).roundToLong() / 1e5
}
