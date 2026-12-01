package app.maparound.stats

import app.maparound.map.maplibre.GeoJson
import app.maparound.routing.GeoPoint
import app.maparound.shared.util.Xml
import app.maparound.shared.util.fixed
import app.maparound.shared.util.isoTime
import app.maparound.tools.Basin
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToLong

// A worked-out drainage basin written out to share (docs/DRAINAGE_BASIN_PLAN.md, step 6): GeoJSON
// for GIS, GPX for GPS units and outdoor apps, KML for Google Earth. Plain Kotlin. Unit-tested.

/** The files a basin can be shared as. */
enum class BasinFormat(val extension: String, val mimeType: String) {
    GEOJSON("geojson", "application/geo+json"),
    GPX("gpx", "application/gpx+xml"),
    KML("kml", "application/vnd.google-earth.kml+xml"),
}

/** What a shared basin says, in the user's language: its name, the card's lines, its parts' names. */
class BasinWords(
    val name: String,
    /** The card's figures and notes, and where it's from: a line each. */
    val description: List<String>,
    val outlet: String,
    val top: String,
    val longest: String,
    val stream: String,
    val streams: String,
    val downstream: String,
    val end: String,
    /** A height as shown (by Settings → Units & formats). */
    val height: (Int) -> String = { "$it m" },
)

object BasinFiles {
    /** "drainage_basin_31.5975_35.3664.kml": plain ASCII, which every platform's files keep. */
    fun fileName(b: Basin, format: BasinFormat): String =
        "drainage_basin_${fixed(b.outlet.lat, 4)}_${fixed(b.outlet.lon, 4)}.${format.extension}"

    /**
     * [b] as [format]. [whole]: nothing cut it off; [down]: where its water goes, when followed;
     * [timeMillis]: when it's written (GPX's metadata).
     */
    fun write(
        format: BasinFormat,
        b: Basin,
        whole: Boolean,
        down: Downstream?,
        words: BasinWords,
        timeMillis: Long,
    ): String = when (format) {
        BasinFormat.GEOJSON -> geoJson(b, whole, down, words)
        BasinFormat.GPX -> gpx(b, down, words, timeMillis)
        BasinFormat.KML -> kml(b, down, words)
    }

    /**
     * A FeatureCollection: the outline (a Polygon, outer ring anticlockwise as RFC 7946 asks, with
     * the figures as properties), the longest flow path, the streams, the way downstream, and the
     * outlet, the highest point and where the water ends. Each feature has a "role", as on the map.
     */
    fun geoJson(b: Basin, whole: Boolean, down: Downstream?, words: BasinWords): String = GeoJson.collection(buildList {
        add(
            GeoJson.polygon(
                b.outline.map(::rounded),
                mapOf(
                    "role" to "basin",
                    "name" to words.name,
                    "description" to words.description.joinToString("\n"),
                    "area_km2" to round3(b.areaM2 / 1e6),
                    "whole" to whole,
                    "outlet_m" to b.outletHeightM,
                    "highest_m" to b.highestM,
                    "relief_m" to b.reliefM,
                    "longest_flow_m" to b.longestFlowM.roundToLong(),
                    "mean_slope_deg" to round(b.meanSlopeDeg * 10) / 10,
                    "cell_m" to b.cellM.roundToLong(),
                ),
            ),
        )
        GeoJson.line(rounded(b.longestFlow), mapOf("role" to "longest", "name" to words.longest, "length_m" to b.longestFlowM.roundToLong()))?.let(::add)
        for (s in b.streams) {
            GeoJson.line(rounded(s.points), mapOf("role" to "stream", "name" to words.stream, "upstream_km2" to round3(s.upstreamM2 / 1e6)))?.let(::add)
        }
        down?.let { d ->
            GeoJson.line(
                rounded(listOf(b.outlet) + d.path),
                mapOf("role" to "downstream", "name" to words.downstream, "length_m" to d.lengthM.roundToLong(), "end" to d.end.name.lowercase()),
            )?.let(::add)
        }
        add(point(b.outlet, "outlet", words.outlet, b.outletHeightM))
        add(point(b.highest, "top", words.top, b.highestM))
        down?.path?.lastOrNull()?.let { add(point(it, "end", words.end, down.endHeightM)) }
    })

    /**
     * GPX 1.1: the outlet, the highest point and where the water ends as waypoints; the outline as
     * a closed track (a segment a ring), then the longest flow path and the way downstream as
     * tracks. Not the streams: GPS units take only so many tracks.
     */
    fun gpx(b: Basin, down: Downstream?, words: BasinWords, timeMillis: Long): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append(
            "<gpx version=\"1.1\" creator=\"MapAround\" xmlns=\"http://www.topografix.com/GPX/1/1\" " +
                "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" " +
                "xsi:schemaLocation=\"http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd\">\n",
        )
        append("  <metadata><name>${esc(words.name)}</name><desc>${esc(words.description.joinToString("\n"))}</desc>")
        append("<time>${isoTime(timeMillis)}</time></metadata>\n")
        fun wpt(p: GeoPoint, name: String, heightM: Int) {
            append("  <wpt lat=\"${deg(p.lat)}\" lon=\"${deg(p.lon)}\"><ele>$heightM</ele><name>${esc(name)}</name></wpt>\n")
        }
        wpt(b.outlet, words.outlet, b.outletHeightM)
        wpt(b.highest, words.top, b.highestM)
        down?.path?.lastOrNull()?.let { wpt(it, words.end, down.endHeightM) }
        fun trk(name: String, type: String, segments: List<List<GeoPoint>>) {
            val parts = segments.filter { it.size >= 2 }
            if (parts.isEmpty()) return
            append("  <trk>\n    <name>${esc(name)}</name>\n    <type>$type</type>\n")
            for (seg in parts) {
                append("    <trkseg>\n")
                for (p in seg) append("      <trkpt lat=\"${deg(p.lat)}\" lon=\"${deg(p.lon)}\"/>\n")
                append("    </trkseg>\n")
            }
            append("  </trk>\n")
        }
        trk(words.name, "drainage-basin", b.outline.filter { it.size >= 3 }.map { it + it.first() })
        trk(words.longest, "longest-flow-path", listOf(b.longestFlow))
        down?.let { trk(words.downstream, "downstream", listOf(listOf(b.outlet) + it.path)) }
        append("</gpx>\n")
    }

    /**
     * KML 2.2 for Google Earth: the outline as a polygon (with its holes), the longest flow path,
     * the way downstream, the points, and the streams in a folder, coloured as on the map.
     */
    fun kml(b: Basin, down: Downstream?, words: BasinWords): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n")
        append("  <name>${esc(words.name)}</name>\n")
        append("  <description>${esc(words.description.joinToString("\n"))}</description>\n")
        // KML colours are aabbggrr. The map's: the outline #0D47A1 over a #1565C0 fill, streams
        // #1E88E5 (wider as they drain more), the longest path #E65100, the way down #0277BD.
        append("  <Style id=\"basin\"><LineStyle><color>ffa1470d</color><width>2.5</width></LineStyle><PolyStyle><color>3dc06515</color></PolyStyle></Style>\n")
        for ((i, w) in STREAM_WIDTHS.withIndex()) {
            append("  <Style id=\"stream$i\"><LineStyle><color>e6e5881e</color><width>$w</width></LineStyle></Style>\n")
        }
        append("  <Style id=\"longest\"><LineStyle><color>e60051e6</color><width>2</width></LineStyle></Style>\n")
        append("  <Style id=\"downstream\"><LineStyle><color>ffbd7702</color><width>3.5</width></LineStyle></Style>\n")
        // The basin.
        val rings = b.outline.filter { it.size >= 3 }
        if (rings.isNotEmpty()) {
            append("  <Placemark>\n    <name>${esc(words.name)}</name>\n    <styleUrl>#basin</styleUrl>\n    <Polygon><tessellate>1</tessellate>\n")
            for ((i, r) in rings.withIndex()) {
                val side = if (i == 0) "outerBoundaryIs" else "innerBoundaryIs"
                append("      <$side><LinearRing><coordinates>${coords(r + r.first())}</coordinates></LinearRing></$side>\n")
            }
            append("    </Polygon>\n  </Placemark>\n")
        }
        fun line(name: String, style: String, points: List<GeoPoint>, indent: String = "  ") {
            if (points.size < 2) return
            append("$indent<Placemark><name>${esc(name)}</name><styleUrl>#$style</styleUrl>")
            append("<LineString><tessellate>1</tessellate><coordinates>${coords(points)}</coordinates></LineString></Placemark>\n")
        }
        line(words.longest, "longest", b.longestFlow)
        down?.let { line(words.downstream, "downstream", listOf(b.outlet) + it.path) }
        fun point(p: GeoPoint, name: String, heightM: Int) {
            append("  <Placemark><name>${esc(name)}</name><description>${esc(words.height(heightM))}</description>")
            append("<Point><coordinates>${deg(p.lon)},${deg(p.lat)}</coordinates></Point></Placemark>\n")
        }
        point(b.outlet, words.outlet, b.outletHeightM)
        point(b.highest, words.top, b.highestM)
        down?.path?.lastOrNull()?.let { point(it, words.end, down.endHeightM) }
        if (b.streams.isNotEmpty()) {
            append("  <Folder>\n    <name>${esc(words.streams)}</name>\n")
            for (s in b.streams) line(words.stream, "stream${streamClass(s.upstreamM2)}", s.points, "    ")
            append("  </Folder>\n")
        }
        append("</Document>\n</kml>\n")
    }

    /** Widths of the streams in KML: draining under 1 km², under 10, under 100, and more. */
    private val STREAM_WIDTHS = listOf("1", "1.6", "2.4", "3.5")

    private fun streamClass(upstreamM2: Double): Int =
        floor(log10(max(upstreamM2 / 1e6, 0.01))).toInt().coerceIn(-1, 2) + 1

    private fun point(p: GeoPoint, role: String, name: String, heightM: Int) =
        GeoJson.point(round6(p.lat), round6(p.lon), mapOf("role" to role, "name" to name, "height_m" to heightM))

    /** Six decimals: 11 cm, well under the 30 m cells. */
    private fun rounded(points: List<GeoPoint>): List<GeoPoint> = points.map { GeoPoint(round6(it.lat), round6(it.lon)) }

    private fun round6(v: Double) = round(v * 1e6) / 1e6

    private fun round3(v: Double) = round(v * 1e3) / 1e3

    private fun deg(v: Double) = fixed(v, 6)

    private fun coords(points: List<GeoPoint>) = points.joinToString(" ") { "${deg(it.lon)},${deg(it.lat)}" }

    private fun esc(s: String) = Xml.escape(s)
}
