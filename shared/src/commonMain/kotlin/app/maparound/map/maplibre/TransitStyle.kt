package app.maparound.map.maplibre

import app.maparound.map.maplibre.MapStyle.Companion.arr
import app.maparound.map.maplibre.MapStyle.Companion.obj
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.stats.TransitPick
import app.maparound.stats.TransitShown
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
 *
 * A picked line ([TransitShown.line]) is drawn wider in its colour, with its stops and their names
 * from further out; the rest fades. The lines and stops can be tapped (their `tap` key).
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

    /** A mode's colour ([MODES]). */
    fun colourOf(mode: String): String = MODES.firstOrNull { it.first == mode }?.second ?: OTHER

    /** Below this (MapLibre zoom) there's none: the maps have trains from their zoom 8. */
    const val MIN_ZOOM = 7

    /** Bus lines from this zoom (the maps have them from their zoom 13), their numbers from [BUS_LABELS_ZOOM]. */
    const val BUSES_ZOOM = 12
    const val BUS_LABELS_ZOOM = 14

    /** Bus stops from this zoom. */
    const val BUS_STOPS_ZOOM = 14

    /** The source, its tiles at [tiles] (`…/transit/<version>/{z}/{x}/{y}.pbf`). */
    fun source(tiles: String): JsonObject = buildJsonObject {
        put("type", "vector")
        putJsonArray("tiles") { add(JsonPrimitive(tiles)) }
        put("minzoom", MIN_ZOOM)
        put("maxzoom", MapStyle.OSM_MAX_ZOOM)
        put("attribution", "© OpenStreetMap contributors")
    }

    /** The lines, under the base map's labels; the modes taken off left out. */
    fun lines(shown: TransitShown): List<JsonObject> {
        val hidden = shown.hidden
        val on = shown.line?.let(::picked)
        val far = farPick(shown)
        return listOfNotNull(
            layer("${MapStyle.TAP_PREFIX}data-transit-bus", "line", MapsforgeToMvt.TRANSIT_LINES) {
                put("minzoom", BUSES_ZOOM)
                put("filter", only(hidden, "pt", listOf("bus")))
                put("layout", ROUND)
                put("paint", obj(
                    "line-color" to colour("pt"),
                    "line-width" to arr("interpolate", arr("linear"), arr("zoom"), 12, 1.2, 14, 2.0, 17, 3.5),
                    "line-opacity" to fade(on, 0.8),
                ))
            },
            layer("data-transit-casing", "line", MapsforgeToMvt.TRANSIT_LINES) {
                put("filter", only(hidden, "pt", RAIL))
                put("layout", ROUND)
                put("paint", obj(
                    "line-color" to "#FFFFFF",
                    "line-width" to zoomed(CASING),
                    "line-offset" to offset(),
                    "line-opacity" to fade(on, 0.9),
                ))
            },
            layer("${MapStyle.TAP_PREFIX}data-transit-rail", "line", MapsforgeToMvt.TRANSIT_LINES) {
                put("filter", only(hidden, "pt", RAIL))
                put("layout", ROUND)
                put("paint", obj("line-color" to colour("pt"), "line-width" to zoomed(WIDTH), "line-offset" to offset(), "line-opacity" to fade(on, 1.0)))
            },
            layer("${MapStyle.TAP_PREFIX}data-transit-ferry", "line", MapsforgeToMvt.TRANSIT_LINES) {
                put("filter", only(hidden, "pt", listOf("ferry")))
                put("paint", obj(
                    "line-color" to colour("pt"),
                    "line-width" to zoomed(WIDTH.map { (z, w) -> z to w * 0.7 }),
                    "line-offset" to offset(),
                    "line-dasharray" to arr(2, 1.5),
                    "line-opacity" to fade(on, 1.0),
                ))
            },
            // The picked line: wider, in its colour, over the others.
            on?.let {
                layer("data-transit-picked-casing", "line", MapsforgeToMvt.TRANSIT_LINES) {
                    put("filter", on)
                    put("layout", ROUND)
                    put("paint", obj("line-color" to "#FFFFFF", "line-width" to zoomed(PICKED.map { (z, w) -> z to w + 3.0 }), "line-offset" to offset()))
                }
            },
            on?.let {
                layer("${MapStyle.TAP_PREFIX}data-transit-picked", "line", MapsforgeToMvt.TRANSIT_LINES) {
                    put("filter", on)
                    put("layout", ROUND)
                    put("paint", obj("line-color" to (shown.colour?.let(::JsonPrimitive) ?: colour("pt")), "line-width" to zoomed(PICKED), "line-offset" to offset()))
                }
            },
            // The picked line further out, where its tiles have no buses: from its file or its map.
            far?.let {
                layer("data-transit-picked-far-casing", "line", null) {
                    put("maxzoom", BUSES_ZOOM)
                    put("layout", ROUND)
                    put("paint", obj("line-color" to "#FFFFFF", "line-width" to zoomed(PICKED.map { (z, w) -> z to w + 3.0 })))
                }
            },
            far?.let {
                layer("data-transit-picked-far", "line", null) {
                    put("maxzoom", BUSES_ZOOM)
                    put("layout", ROUND)
                    put("paint", obj("line-color" to (shown.colour ?: colourOf("bus")), "line-width" to zoomed(PICKED)))
                }
            },
        )
    }

    /**
     * The picked line, drawn further out than the tiles have it from [MapStyle.DATA_TRANSIT_PICK]
     * (app.maparound.stats.TransitShape: a bus or tram line's; empty for the others).
     */
    private fun farPick(shown: TransitShown): TransitPick? = shown.line

    /** The line numbers along them, the stops and their names, over the other layers. */
    fun points(shown: TransitShown): List<JsonObject> {
        val hidden = shown.hidden
        val on = shown.line?.let(::picked)
        val far = farPick(shown)
        return listOfNotNull(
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
                put("paint", obj("text-color" to "#FFFFFF", "text-halo-color" to colour("pt"), "text-halo-width" to 3.0, "text-opacity" to fade(on, 1.0)))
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
                put("paint", obj("text-color" to "#1B5E20", "text-halo-color" to "#FFFFFF", "text-halo-width" to 1.6, "text-opacity" to fade(on, 1.0)))
            },
            layer("${MapStyle.TAP_PREFIX}data-transit-stations", "circle", MapsforgeToMvt.TRANSIT_STOPS) {
                put("minzoom", 11)
                put("filter", only(hidden, "pt_stop", RAIL + "ferry"))
                put("paint", obj(
                    "circle-color" to "#FFFFFF",
                    "circle-radius" to arr("interpolate", arr("linear"), arr("zoom"), 11, 2.5, 14, 4.0, 17, 6.0),
                    "circle-stroke-color" to colour("pt_stop"),
                    "circle-stroke-width" to arr("interpolate", arr("linear"), arr("zoom"), 11, 1.5, 15, 2.5),
                    "circle-opacity" to fade(on, 1.0),
                    "circle-stroke-opacity" to fade(on, 1.0),
                ))
            },
            layer("${MapStyle.TAP_PREFIX}data-transit-bus-stops", "circle", MapsforgeToMvt.TRANSIT_STOPS) {
                put("minzoom", BUS_STOPS_ZOOM)
                put("filter", only(hidden, "pt_stop", listOf("bus")))
                put("paint", obj(
                    "circle-color" to colour("pt_stop"),
                    "circle-radius" to arr("interpolate", arr("linear"), arr("zoom"), 14, 2.0, 16, 3.5, 18, 5.0),
                    "circle-stroke-color" to "#FFFFFF",
                    "circle-stroke-width" to 1.0,
                    "circle-opacity" to fade(on, 1.0),
                    "circle-stroke-opacity" to fade(on, 1.0),
                ))
            },
            stopNames("data-transit-station-names", 13, only(hidden, "pt_stop", RAIL + "ferry"), on),
            stopNames("data-transit-bus-stop-names", 16, only(hidden, "pt_stop", listOf("bus")), on),
            // The picked line's stops, from further out, their names placed first (the top layer's are).
            on?.let {
                layer("${MapStyle.TAP_PREFIX}data-transit-picked-stops", "circle", MapsforgeToMvt.TRANSIT_STOPS) {
                    put("filter", on)
                    put("paint", obj(
                        "circle-color" to "#FFFFFF",
                        "circle-radius" to arr("interpolate", arr("linear"), arr("zoom"), 9, 2.5, 13, 4.5, 17, 7.0),
                        "circle-stroke-color" to (shown.colour?.let(::JsonPrimitive) ?: colour("pt_stop")),
                        "circle-stroke-width" to arr("interpolate", arr("linear"), arr("zoom"), 9, 1.5, 14, 3.0),
                    ))
                }
            },
            on?.let { stopNames("data-transit-picked-names", 11, on, null, bold = true) },
            // The picked line's stops further out than its tiles have them: from its file or its map.
            far?.let {
                layer("data-transit-picked-far-stops", "circle", null) {
                    put("maxzoom", BUS_STOPS_ZOOM)
                    put("filter", POINTS)
                    put("paint", obj(
                        "circle-color" to "#FFFFFF",
                        "circle-radius" to arr("interpolate", arr("linear"), arr("zoom"), 9, 2.5, 13, 4.5, 17, 7.0),
                        "circle-stroke-color" to (shown.colour ?: colourOf("bus")),
                        "circle-stroke-width" to arr("interpolate", arr("linear"), arr("zoom"), 9, 1.5, 14, 3.0),
                    ))
                }
            },
            far?.let { stopNames("data-transit-picked-far-names", 11, POINTS, null, bold = true, sourceLayer = null, maxZoom = BUS_STOPS_ZOOM) },
        )
    }

    /** The picked line's file's stops (its ways are lines). */
    private val POINTS = arr("==", arr("geometry-type"), "Point")

    private val RAIL = listOf("train", "subway", "light_rail", "tram")

    /** A mode the app doesn't know (a newer map's): grey. */
    private const val OTHER = "#546E7A"

    /** Line widths by zoom (MapLibre's), and the white casing's under them; a picked line's. */
    private val WIDTH = listOf(7 to 1.6, 10 to 2.4, 13 to 3.4, 16 to 5.0, 18 to 7.0)
    private val CASING = WIDTH.map { (z, w) -> z to w + 2.0 }
    private val PICKED = WIDTH.map { (z, w) -> z to w * 1.6 + 1.0 }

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
        arr("match", arr("get", key), *MODES.flatMap { (m, c) -> listOf(m, c) }.toTypedArray(), OTHER)

    /** Features whose [key] is one of [modes], without the [hidden] ones. */
    private fun only(hidden: Set<String>, key: String, modes: List<String>): JsonArray =
        arr("in", arr("get", key), arr("literal", arr(*modes.filter { it !in hidden }.ifEmpty { listOf("") }.toTypedArray())))

    /**
     * The picked line's copies and stops: of its map, with its place among their `pt_ids`
     * (";"-joined); a timetable's, with one of the line's sets of routes running today
     * ([MapsforgeToMvt.TRANSIT_SET], app.maparound.stats.TransitFeed.setsOf).
     */
    private fun picked(p: TransitPick): JsonArray {
        val feed = app.maparound.stats.TransitFeeds.current?.takeIf { it.map == p.map }
        val its = if (feed == null) {
            arr("in", ";${p.id};", arr("concat", ";", arr("get", "pt_ids"), ";"))
        } else {
            // A line on a thousand streets: "match" looks its labels up, where "in" would go through them all.
            val sets = feed.setsOf(p.id, app.maparound.stats.TransitFeeds.today()).map { it.toString() }.ifEmpty { listOf("-") }
            arr("match", arr("get", MapsforgeToMvt.TRANSIT_SET), arr(*sets.toTypedArray()), true, false)
        }
        return arr("all", arr("==", arr("get", MapsforgeToMvt.TRANSIT_MAP), p.map), its)
    }

    /** [full] as it is with no line picked ([on] null); faded but for the picked line's. */
    private fun fade(on: JsonArray?, full: Double): JsonElement =
        if (on == null) JsonPrimitive(full) else arr("case", on, full, full * 0.25)

    private fun stopNames(
        id: String, minZoom: Int, filter: JsonArray, on: JsonArray?, bold: Boolean = false,
        sourceLayer: String? = MapsforgeToMvt.TRANSIT_STOPS, maxZoom: Int? = null,
    ) =
        layer(id, "symbol", sourceLayer) {
            put("minzoom", minZoom)
            if (maxZoom != null) put("maxzoom", maxZoom)
            put("filter", arr("all", filter, arr("has", "pt_name"), arr("!", arr("has", MapsforgeToMvt.TRANSIT_REPEAT))))
            put("layout", obj(
                "text-field" to arr("get", "pt_name"),
                "text-font" to arr(if (bold) "Noto Sans Bold" else "Noto Sans Regular"),
                "text-size" to if (bold) 12 else 11,
                "text-anchor" to "top",
                "text-offset" to arr(0, 0.7),
                "text-optional" to true,
                "text-padding" to 2,
                "text-max-width" to 8,
            ))
            put("paint", obj("text-color" to "#263238", "text-halo-color" to "#FFFFFF", "text-halo-width" to 1.4, "text-opacity" to fade(on, 1.0)))
        }

    /** A layer of the transit tiles' [sourceLayer]; null: of the picked line's file ([MapStyle.DATA_TRANSIT_PICK]). */
    private fun layer(id: String, type: String, sourceLayer: String?, body: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("id", id)
        put("type", type)
        if (sourceLayer != null) {
            put("source", MapStyle.DATA_TRANSIT)
            put("source-layer", sourceLayer)
        } else {
            put("source", MapStyle.DATA_TRANSIT_PICK)
        }
        body()
    }
}
