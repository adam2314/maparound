package app.maparound.map.maplibre

import app.maparound.map.maplibre.MapStyle.Companion.arr
import app.maparound.map.maplibre.MapStyle.Companion.obj
import app.maparound.shared.mvt.MapsforgeToMvt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * The data layer of public transport: the lines and stops built into MapAround's maps (my-pipeline,
 * maps.py), from the tile service's `/transit/` tiles ([MapsforgeToMvt.TRANSIT_LINES] and
 * [MapsforgeToMvt.TRANSIT_STOPS]).
 *
 * Trains, metros, light rail and trams are drawn in their line's colour (its mode's when OSM has
 * none), the lines of a street side by side (`pt_offset`, as the marked trails), with their numbers
 * on them; ferries dashed; buses thinner, one line for all the buses of a street, with their
 * numbers ("5 · 18 · 61"). Stations are white dots ringed in their mode's colour, bus stops small
 * green ones, with their names closer in.
 */
object TransitStyle {
    /** The modes, the most important first, as `pt` and `pt_stop` have them, and their colours. */
    val MODES: List<Pair<String, String>> = listOf(
        "train" to "#283593",
        "subway" to "#6A1B9A",
        "light_rail" to "#AD1457",
        "tram" to "#E65100",
        "ferry" to "#0277BD",
        "bus" to "#2E7D32",
    )

    /** Below this (MapLibre zoom) there's none: the maps have trains from their zoom 8. */
    const val MIN_ZOOM = 7

    /** Bus lines from this zoom (the maps have them from their zoom 13), their numbers from [BUS_LABELS_ZOOM]. */
    const val BUSES_ZOOM = 12
    const val BUS_LABELS_ZOOM = 14

    /** The source, its tiles at [tiles] (`…/transit/<version>/{z}/{x}/{y}.pbf`). */
    fun source(tiles: String): JsonObject = buildJsonObject {
        put("type", "vector")
        putJsonArray("tiles") { add(JsonPrimitive(tiles)) }
        put("minzoom", MIN_ZOOM)
        put("maxzoom", MapStyle.OSM_MAX_ZOOM)
        put("attribution", "© OpenStreetMap contributors")
    }

    /** The lines, under the base map's labels; the modes in [hidden] left out. */
    fun lines(hidden: Set<String>): List<JsonObject> = listOf(
        layer("data-transit-bus", "line", MapsforgeToMvt.TRANSIT_LINES) {
            put("minzoom", BUSES_ZOOM)
            put("filter", only(hidden, "pt", listOf("bus")))
            put("layout", ROUND)
            put("paint", obj(
                "line-color" to colour("pt"),
                "line-width" to arr("interpolate", arr("linear"), arr("zoom"), 12, 1.2, 14, 2.0, 17, 3.5),
                "line-opacity" to 0.8,
            ))
        },
        layer("data-transit-casing", "line", MapsforgeToMvt.TRANSIT_LINES) {
            put("filter", only(hidden, "pt", RAIL))
            put("layout", ROUND)
            put("paint", obj(
                "line-color" to "#FFFFFF",
                "line-width" to zoomed(CASING),
                "line-offset" to offset(),
                "line-opacity" to 0.9,
            ))
        },
        layer("data-transit-rail", "line", MapsforgeToMvt.TRANSIT_LINES) {
            put("filter", only(hidden, "pt", RAIL))
            put("layout", ROUND)
            put("paint", obj("line-color" to colour("pt"), "line-width" to zoomed(WIDTH), "line-offset" to offset()))
        },
        layer("data-transit-ferry", "line", MapsforgeToMvt.TRANSIT_LINES) {
            put("filter", only(hidden, "pt", listOf("ferry")))
            put("paint", obj(
                "line-color" to colour("pt"),
                "line-width" to zoomed(WIDTH.map { (z, w) -> z to w * 0.7 }),
                "line-offset" to offset(),
                "line-dasharray" to arr(2, 1.5),
            ))
        },
    )

    /** The line numbers along them, the stops and their names, over the other layers. */
    fun points(hidden: Set<String>): List<JsonObject> = listOf(
        layer("data-transit-rail-label", "symbol", MapsforgeToMvt.TRANSIT_LINES) {
            put("minzoom", 9)
            put("filter", arr("all", only(hidden, "pt", RAIL + "ferry"), arr("has", MapsforgeToMvt.TRANSIT_LABEL)))
            put("layout", obj(
                "symbol-placement" to "line",
                "symbol-spacing" to 280,
                "text-field" to arr("get", MapsforgeToMvt.TRANSIT_LABEL),
                "text-font" to arr("Noto Sans Bold"),
                "text-size" to 11,
                "text-padding" to 4,
            ))
            // A badge in the line's colour: white numbers on a wide halo.
            put("paint", obj("text-color" to "#FFFFFF", "text-halo-color" to colour("pt"), "text-halo-width" to 3.0))
        },
        layer("data-transit-bus-label", "symbol", MapsforgeToMvt.TRANSIT_LINES) {
            put("minzoom", BUS_LABELS_ZOOM)
            put("filter", arr("all", only(hidden, "pt", listOf("bus")), arr("has", MapsforgeToMvt.TRANSIT_LABEL)))
            put("layout", obj(
                "symbol-placement" to "line",
                "symbol-spacing" to 320,
                "text-field" to arr("get", MapsforgeToMvt.TRANSIT_LABEL),
                "text-font" to arr("Noto Sans Bold"),
                "text-size" to 10,
                "text-padding" to 4,
            ))
            put("paint", obj("text-color" to "#1B5E20", "text-halo-color" to "#FFFFFF", "text-halo-width" to 1.6))
        },
        layer("data-transit-stations", "circle", MapsforgeToMvt.TRANSIT_STOPS) {
            put("minzoom", 11)
            put("filter", only(hidden, "pt_stop", RAIL + "ferry"))
            put("paint", obj(
                "circle-color" to "#FFFFFF",
                "circle-radius" to arr("interpolate", arr("linear"), arr("zoom"), 11, 2.5, 14, 4.0, 17, 6.0),
                "circle-stroke-color" to colour("pt_stop"),
                "circle-stroke-width" to arr("interpolate", arr("linear"), arr("zoom"), 11, 1.5, 15, 2.5),
            ))
        },
        layer("data-transit-bus-stops", "circle", MapsforgeToMvt.TRANSIT_STOPS) {
            put("minzoom", 14)
            put("filter", only(hidden, "pt_stop", listOf("bus")))
            put("paint", obj(
                "circle-color" to colour("pt_stop"),
                "circle-radius" to arr("interpolate", arr("linear"), arr("zoom"), 14, 2.0, 16, 3.5, 18, 5.0),
                "circle-stroke-color" to "#FFFFFF",
                "circle-stroke-width" to 1.0,
            ))
        },
        stopNames("data-transit-station-names", 13, only(hidden, "pt_stop", RAIL + "ferry")),
        stopNames("data-transit-bus-stop-names", 16, only(hidden, "pt_stop", listOf("bus"))),
    )

    private val RAIL = listOf("train", "subway", "light_rail", "tram")

    /** Line widths by zoom (MapLibre's), and the white casing's under them. */
    private val WIDTH = listOf(7 to 1.6, 10 to 2.4, 13 to 3.4, 16 to 5.0, 18 to 7.0)
    private val CASING = WIDTH.map { (z, w) -> z to w + 2.0 }

    /** How far a line copy lies from the way, in line widths (`pt_offset`: as `trail_offset`). */
    private val SIDE = arr(
        "match", arr("get", "pt_offset"),
        "l05", -0.5, "r05", 0.5, "l1", -1.0, "r1", 1.0, "l15", -1.5, "r15", 1.5,
        0.0,
    )

    private val ROUND = obj("line-join" to "round", "line-cap" to "round")

    private fun zoomed(stops: List<Pair<Int, Double>>): JsonArray =
        arr("interpolate", arr("linear"), arr("zoom"), *stops.flatMap { (z, v) -> listOf(z, v) }.toTypedArray())

    /** The copy's side by side offset: its [SIDE] in line widths, at each zoom of [WIDTH]. */
    private fun offset(): JsonArray =
        arr("interpolate", arr("linear"), arr("zoom"), *WIDTH.flatMap { (z, w) -> listOf(z, arr("*", SIDE, w)) }.toTypedArray())

    /** The line's colour when it has one (`pt_colour`), else its mode's ([key]: `pt` or `pt_stop`). */
    private fun colour(key: String): JsonArray = arr("coalesce", arr("get", "pt_colour"), modeColour(key))

    private fun modeColour(key: String): JsonArray =
        arr("match", arr("get", key), *MODES.flatMap { (m, c) -> listOf(m, c) }.toTypedArray(), "#546E7A")

    /** Features whose [key] is one of [modes], without the [hidden] ones. */
    private fun only(hidden: Set<String>, key: String, modes: List<String>): JsonArray =
        arr("in", arr("get", key), arr("literal", arr(*modes.filter { it !in hidden }.ifEmpty { listOf("") }.toTypedArray())))

    private fun stopNames(id: String, minZoom: Int, filter: JsonArray) = layer(id, "symbol", MapsforgeToMvt.TRANSIT_STOPS) {
        put("minzoom", minZoom)
        put("filter", arr("all", filter, arr("has", "pt_name"), arr("!", arr("has", MapsforgeToMvt.TRANSIT_REPEAT))))
        put("layout", obj(
            "text-field" to arr("get", "pt_name"),
            "text-font" to arr("Noto Sans Regular"),
            "text-size" to 11,
            "text-anchor" to "top",
            "text-offset" to arr(0, 0.7),
            "text-optional" to true,
            "text-padding" to 2,
            "text-max-width" to 8,
        ))
        put("paint", obj("text-color" to "#263238", "text-halo-color" to "#FFFFFF", "text-halo-width" to 1.4))
    }

    private fun layer(id: String, type: String, sourceLayer: String, body: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("id", id)
        put("type", type)
        put("source", MapStyle.DATA_TRANSIT)
        put("source-layer", sourceLayer)
        body()
    }
}
