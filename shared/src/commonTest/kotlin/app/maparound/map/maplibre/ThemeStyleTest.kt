package app.maparound.map.maplibre

import app.maparound.shared.fileSystem
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.shared.testEnv
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ThemeStyleTest {
    /** The Android app's theme (THEME_FILE on the iOS simulator). */
    private fun topo(): String? {
        val path = (testEnv("THEME_FILE") ?: "../app/src/main/assets/themes/topo.xml").toPath()
        return if (fileSystem.exists(path)) fileSystem.read(path) { readUtf8() } else null
    }

    /** The built-in Topo v2 (TOPO2_FILE on the iOS simulator). */
    private fun topo2(): String? {
        val path = (testEnv("TOPO2_FILE") ?: "../app/src/main/assets/themes/topo2.xml").toPath()
        return if (fileSystem.exists(path)) fileSystem.read(path) { readUtf8() } else null
    }

    private val JsonObject.id get() = this["id"]!!.jsonPrimitive.content
    private val JsonObject.type get() = this["type"]!!.jsonPrimitive.content
    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content

    /** Evaluates the filter expressions the converter writes, like MapLibre would. */
    private fun eval(e: JsonElement?, props: Map<String, String>): Any? {
        if (e == null) return true
        if (e is JsonPrimitive) return e.booleanOrNull ?: e.doubleOrNull ?: e.content
        val a = e.jsonArray
        val op = a[0].jsonPrimitive.content
        return when (op) {
            "all" -> a.drop(1).all { eval(it, props) == true }
            "any" -> a.drop(1).any { eval(it, props) == true }
            "!" -> eval(a[1], props) != true
            "has" -> a[1].jsonPrimitive.content in props
            "get" -> props[a[1].jsonPrimitive.content]
            "==" -> eval(a[1], props) == eval(a[2], props)
            "match" -> {
                // ["match", input, labels, output, labels, output, …, fallback]
                val v = eval(a[1], props)
                val case = (2 until a.size - 1 step 2).firstOrNull { i ->
                    v in ((a[i] as? JsonArray)?.map { it.jsonPrimitive.content } ?: listOf(a[i].jsonPrimitive.content))
                }
                eval(if (case != null) a[case + 1] else a[a.size - 1], props)
            }
            else -> error("Unexpected operator $op")
        }
    }

    private fun matches(layer: JsonObject, props: Map<String, String>) = eval(layer["filter"], props) == true

    /** The colour a line layer draws a feature in (a merged layer's depends on it). */
    private fun lineColour(layer: JsonObject, props: Map<String, String>) = eval(layer["paint"]?.jsonObject?.get("line-color"), props)

    /** Whether a layer draws at MapLibre zoom [z]. */
    private fun at(layer: JsonObject, z: Double) =
        (layer["minzoom"]?.jsonPrimitive?.doubleOrNull ?: 0.0) <= z && z < (layer["maxzoom"]?.jsonPrimitive?.doubleOrNull ?: 99.0)

    @Test
    fun topo2Converts() {
        val xml = topo2() ?: return
        val layers = ThemeStyle.convert(xml).layers
        assertTrue(layers.size > 100, "${layers.size} layers")
        fun drawing(type: String, props: Map<String, String>, z: Double) =
            layers.filter { it.type == type && at(it, z) && it.str("source") == MapStyle.OSM_SOURCE && matches(it, props) }
        // Tracestrack's pale lime forest and a residential street's casing as wide as theirs at zoom 15 (5 px).
        val forest = drawing("fill", mapOf("natural" to "wood"), 12.0).map { it["paint"]!!.jsonObject.str("fill-color") }
        assertTrue("rgb(220,244,167)" in forest, forest.toString())
        val street = mapOf("highway" to "residential")
        assertTrue(drawing("line", street, 14.0).any { lineColour(it, street) == "rgb(187,187,187)" && it["paint"]!!.jsonObject["line-width"].toString() == "5.0" })
        // Topo's dirt roads (their edges) and bike paths (blue).
        val track = mapOf("highway" to "track", "tracktype" to "grade1")
        assertTrue(drawing("line", track, 14.0).any { lineColour(it, track) == "rgb(59,46,36)" })
        val bike = mapOf("highway" to "cycleway")
        assertTrue(drawing("line", bike, 14.0).any { lineColour(it, bike) == "rgb(30,99,214)" })
        // Flash-flood rivers dashed here too.
        val zin = mapOf("waterway" to "river", "intermittent" to "yes")
        assertTrue(layers.any { it.type == "line" && matches(it, zin) && it["paint"]?.jsonObject?.containsKey("line-dasharray") == true })
        // Where roads meet, the bigger one is drawn over the smaller (OpenStreetMap Carto's order):
        // the last layer drawing each class at zoom 17, a link under its streets.
        fun top(v: String) = layers.indexOfLast { it.type == "line" && at(it, 17.0) && matches(it, mapOf("highway" to v)) }
        val order = listOf("service", "secondary_link", "residential", "tertiary", "secondary", "primary", "trunk", "motorway")
        assertTrue(order.zipWithNext().all { (a, b) -> top(a) in 0 until top(b) }, order.map { it to top(it) }.toString())
        // Its own peak icon, and Topo's bike signs.
        assertTrue(layers.any { it.toString().contains(ThemeStyle.SYMBOL_PREFIX + "symbols/tracestrack/mountain.svg") })
        assertTrue(layers.any { it.toString().contains(ThemeStyle.SYMBOL_PREFIX + "symbols/maparound/bicycle.svg") })
        // Topo's options, by the same ids (their names come from the texts).
        val topoMenu = topo()?.let { app.maparound.map.StyleMenu.parse(it) } ?: return
        val menu = assertNotNull(app.maparound.map.StyleMenu.parse(xml))
        assertEquals(topoMenu.styles.single().overlays, menu.styles.single().overlays)
    }

    @Test
    fun coloursOfOneKeyAreOneLayer() {
        val xml = """
            <rendertheme xmlns="http://mapsforge.org/renderTheme" map-background="#FFFFFF" version="5">
              <rule e="way" k="trail" v="hiking">
                <rule e="way" k="trail_colour" v="red"><line stroke="#FF0000" stroke-width="2" scale="none" /></rule>
                <rule e="way" k="trail_colour" v="blue"><line stroke="#0000FF" stroke-width="2" scale="none" /></rule>
                <rule e="way" k="trail_colour" v="green|lime"><line stroke="#00FF00" stroke-width="2" scale="none" /></rule>
                <rule e="way" k="trail_colour" v="white"><line stroke="#FFFFFF" stroke-width="3" scale="none" /></rule>
              </rule>
              <rule e="way" k="highway" v="primary"><line stroke="#FF0000" stroke-width="2" /></rule>
              <rule e="way" k="highway" v="secondary"><line stroke="#FF0000" stroke-width="2" /></rule>
              <rule e="way" k="highway" v="tertiary"><line stroke="#FF0000" stroke-width="2" dy="1" /></rule>
            </rendertheme>
        """.trimIndent()
        val layers = ThemeStyle.convert(xml).layers.drop(1)
        // Red, blue and green: one layer; white, wider, its own.
        val trails = layers.filter { it.str("source-layer") == MapsforgeToMvt.TRAILS }
        assertEquals(2, trails.size, trails.toString())
        val trail = mapOf("trail" to "hiking")
        assertEquals("rgb(0,0,255)", lineColour(trails[0], trail + ("trail_colour" to "blue")))
        assertEquals("rgb(0,255,0)", lineColour(trails[0], trail + ("trail_colour" to "lime")))
        assertEquals("rgb(255,0,0)", lineColour(trails[0], trail + ("trail_colour" to "red")))
        assertTrue(matches(trails[0], trail + ("trail_colour" to "green")))
        assertFalse(matches(trails[0], trail + ("trail_colour" to "white")))
        assertFalse(matches(trails[0], mapOf("trail_colour" to "red")))
        assertTrue(matches(trails[1], trail + ("trail_colour" to "white")))
        // The built-in trail lines the same way.
        assertEquals(2, layers.count { it.str("source") == MapStyle.OSM_SOURCE && it.str("source-layer") == MapsforgeToMvt.TRAILS })
        // Roads drawn alike for two values: one layer; one drawn otherwise (offset) stays apart.
        val roads = layers.filter { it.str("source-layer") == "line" }
        assertEquals(2, roads.size)
        assertTrue(matches(roads[0], mapOf("highway" to "primary")) && matches(roads[0], mapOf("highway" to "secondary")))
        assertEquals("rgb(255,0,0)", roads[0]["paint"]!!.jsonObject.str("line-color"))
        assertFalse(matches(roads[0], mapOf("highway" to "tertiary")))
    }

    @Test
    fun lineSymbolsAreIconsAlongTheLine() {
        val xml = """
            <rendertheme xmlns="http://mapsforge.org/renderTheme" map-background="#FFFFFF" version="5">
              <rule e="way" k="highway" v="cycleway" zoom-min="15">
                <lineSymbol src="file:symbols/maparound/bicycle.svg" repeat="true" repeat-gap="250" rotate="false" symbol-height="16" />
              </rule>
              <rule e="way" k="oneway" v="yes" zoom-min="16">
                <lineSymbol src="jar:symbols/oneway.svg" repeat="true" display="always" priority="-50" />
              </rule>
            </rendertheme>
        """.trimIndent()
        val (bike, oneway) = ThemeStyle.convert(xml).layers.drop(1)
        assertEquals("symbol", bike.type)
        assertEquals("line", bike.str("source-layer"))
        assertEquals(14.0, bike["minzoom"]!!.jsonPrimitive.doubleOrNull)
        val b = bike["layout"]!!.jsonObject
        assertEquals("line", b.str("symbol-placement"))
        assertEquals(250.0, b["symbol-spacing"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("sym:symbols/maparound/bicycle.svg", b.str("icon-image"))
        assertEquals(0.8, b["icon-size"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("viewport", b.str("icon-rotation-alignment")) // upright
        val o = oneway["layout"]!!.jsonObject
        assertEquals("map", o.str("icon-rotation-alignment")) // along the line
        assertEquals(200.0, o["symbol-spacing"]!!.jsonPrimitive.doubleOrNull)
        assertEquals(true, o["icon-allow-overlap"]!!.jsonPrimitive.booleanOrNull)
    }

    @Test
    fun colours() {
        assertEquals("rgb(250,247,225)", ThemeStyle.color("#FAF7E1"))
        assertEquals("rgba(145,230,145,0.502)", ThemeStyle.color("#8091E691"))
    }

    @Test
    fun rulesBecomeFiltersAndZoomRanges() {
        val xml = """
            <rendertheme xmlns="http://mapsforge.org/renderTheme" map-background="#FFFFFF" version="5">
              <rule e="way" k="tunnel" v="~|no">
                <rule e="way" k="highway" v="primary|secondary" zoom-min="12" zoom-max="15">
                  <line stroke="#FF0000" stroke-width="2" />
                  <line stroke="#00FF00" stroke-width="1" scale="none" stroke-dasharray="4,2" dy="1.5" />
                </rule>
              </rule>
              <rule e="node" k="place" v="town" zoom-min="9">
                <caption k="name" fill="#404040" font-size="15" font-style="bold" stroke="#FFFFFF" stroke-width="2.5" priority="30" />
              </rule>
              <rule e="way" k="natural" v="sea|water">
                <area fill="#8EBDF0" stroke="#000000" stroke-width="0.5" />
              </rule>
              <rule e="node" k="highway" v="*">
                <line stroke="#000000" stroke-width="1" />
              </rule>
            </rendertheme>
        """.trimIndent()
        val layers = ThemeStyle.convert(xml).layers
        // Labels above everything else, like mapsforge draws them.
        assertEquals(listOf("background", "line", "line", "fill", "line", "fill", "line", "symbol"), layers.map { it.type })

        val road = layers[1]
        assertEquals("line", road.str("source-layer"))
        assertEquals(11, road["minzoom"]!!.jsonPrimitive.content.toInt())
        assertEquals(15, road["maxzoom"]!!.jsonPrimitive.content.toInt())
        assertTrue(matches(road, mapOf("highway" to "primary")))
        assertTrue(matches(road, mapOf("highway" to "secondary", "tunnel" to "no")))
        assertFalse(matches(road, mapOf("highway" to "secondary", "tunnel" to "yes")))
        assertFalse(matches(road, mapOf("highway" to "track")))
        // Widths grow with zoom unless scale="none"; dashes are in line widths.
        assertTrue(road["paint"]!!.jsonObject["line-width"] is JsonArray)
        val thin = layers[2]["paint"]!!.jsonObject
        assertEquals(1.0, thin["line-width"]!!.jsonPrimitive.doubleOrNull)
        assertEquals(listOf(4.0, 2.0), thin["line-dasharray"]!!.jsonArray.map { it.jsonPrimitive.doubleOrNull })
        assertEquals(1.5, thin["line-offset"]!!.jsonPrimitive.doubleOrNull)

        val town = layers[7]
        assertEquals("poi", town.str("source-layer"))
        assertEquals(8, town["minzoom"]!!.jsonPrimitive.content.toInt())
        assertTrue(matches(town, mapOf("place" to "town", "name" to "Vaduz")))
        assertFalse(matches(town, mapOf("place" to "town", "label_of" to "area")))
        assertEquals(-30.0, town["layout"]!!.jsonObject["symbol-sort-key"]!!.jsonPrimitive.doubleOrNull)
        assertEquals(1.25, town["paint"]!!.jsonObject["text-halo-width"]!!.jsonPrimitive.doubleOrNull)

        // Water: on areas, and on whole-sea tiles; marked as land cover for hybrid maps.
        val water = layers.subList(3, 7)
        assertEquals(listOf("area", "area", "sea", "sea"), water.map { it.str("source-layer") })
        assertTrue(water.all { it["metadata"]?.jsonObject?.get(ThemeStyle.AREA_FLAG) != null })
    }

    @Test
    fun topoThemeConverts() {
        val xml = topo() ?: return
        val result = ThemeStyle.convert(xml)
        val layers = result.layers
        assertTrue(layers.size > 300, "${layers.size} layers")
        assertEquals(layers.size, layers.map { it.id }.toSet().size, "unique ids")
        // All labels and symbols come after the last area or line.
        assertTrue(layers.indexOfLast { it.type != "symbol" } < layers.indexOfFirst { it.type == "symbol" })
        assertEquals("background", layers[0].type)
        assertNotNull(result.hillshade)
        assertEquals(8, result.hillshade!!.minZoom)

        // Every layer is on a known source and its filter only uses what the evaluator knows.
        val sources = setOf(MapStyle.OSM_SOURCE, ThemeStyle.CONTOURS)
        for (l in layers.drop(1)) {
            assertTrue(l.str("source") in sources, l.id)
            eval(l["filter"], emptyMap())
        }

        fun drawn(props: Map<String, String>, type: String, sourceLayer: String) =
            layers.filter { it.type == type && it.str("source-layer") == sourceLayer && matches(it, props) }

        // A secondary road: grey casing under a coloured core, both growing with zoom.
        val secondary = drawn(mapOf("highway" to "secondary"), "line", "line")
        assertTrue(secondary.size >= 2, secondary.map { it.id }.toString())
        assertTrue(secondary.none { it.id.contains("tunnel") })
        // In a tunnel it's drawn dashed instead.
        val tunnel = drawn(mapOf("highway" to "secondary", "tunnel" to "yes"), "line", "line")
        assertTrue(tunnel.any { it["paint"]!!.jsonObject.containsKey("line-dasharray") })
        assertTrue(tunnel.size < secondary.size)

        // Forest, sea, contours and trails.
        assertTrue(drawn(mapOf("landuse" to "forest"), "fill", "area").isNotEmpty())
        assertTrue(drawn(mapOf("natural" to "sea"), "fill", "sea").isNotEmpty())
        assertTrue(layers.any { it.str("source") == ThemeStyle.CONTOURS && matches(it, mapOf("contour" to "major", "ele" to "1500")) })
        val trail = mapOf("trail" to "hiking", "trail_n" to "1", "trail_colour" to "red", "trail_offset" to "0")
        // The trail lines built into the map (MapAround's maps).
        assertTrue(drawn(trail, "line", MapsforgeToMvt.TRAILS).any { it.str("source") == MapStyle.OSM_SOURCE })

        // On a dirt road (the trail line knows: trail_track), from zoom 12 (MapLibre 11): the road's
        // edges in the trail's colour, dashed as the road's, the road's own edges rubbed out under
        // the dashes; no waymark dots.
        val onRoad = trail + ("trail_track" to "4x4")
        val roadTrail = layers.filter { it.type == "line" && it.str("source-layer") == MapsforgeToMvt.TRAILS && matches(it, onRoad) && at(it, 14.5) }
        val red = roadTrail.filter { lineColour(it, onRoad) == "rgb(211,47,47)" }
        assertEquals(setOf(-3.9, 3.9), red.map { it["paint"]!!.jsonObject["line-offset"]!!.jsonPrimitive.doubleOrNull }.toSet())
        assertTrue(red.all { it["paint"]!!.jsonObject.containsKey("line-dasharray") })
        assertEquals(2, roadTrail.count { lineColour(it, onRoad) == "rgb(255,255,255)" })
        assertTrue(roadTrail.none { it["paint"]!!.jsonObject["line-offset"] == null })
        // Two colours on a dirt road: one on each edge.
        val second = mapOf("trail" to "hiking", "trail_track" to "any", "trail_offset" to "r05", "trail_colour" to "blue")
        val blue = layers.filter { it.str("source-layer") == MapsforgeToMvt.TRAILS && matches(it, second) && at(it, 14.5) && lineColour(it, second) == "rgb(30,99,214)" }
        assertEquals(listOf(3.9), blue.map { it["paint"]!!.jsonObject["line-offset"]!!.jsonPrimitive.doubleOrNull })
        // From zoom 12, where dirt roads are a double line already: the edges there too, no dots.
        val roadTrail12 = layers.filter { it.type == "line" && it.str("source-layer") == MapsforgeToMvt.TRAILS && matches(it, onRoad) && at(it, 11.5) }
        assertTrue(roadTrail12.isNotEmpty())
        assertTrue(roadTrail12.none { it["paint"]!!.jsonObject["line-offset"] == null })
        // On a path at zoom 12: the dots (the most important colour).
        assertTrue(layers.any { it.str("source-layer") == MapsforgeToMvt.TRAILS && matches(it, trail) && at(it, 11.5) && it["paint"]!!.jsonObject["line-offset"] == null })
        // A trail's colours draw as one layer: the trail lines stay few.
        val trailLayers = layers.count { it.str("source-layer") == MapsforgeToMvt.TRAILS }
        assertTrue(trailLayers < 300, "$trailLayers trail layers")

        // A bike every so often along bike paths, from zoom 15 (MapLibre 14).
        val bikes = drawn(mapOf("highway" to "cycleway"), "symbol", "line").filter { it["layout"]!!.jsonObject.str("icon-image") == "sym:symbols/maparound/bicycle.svg" }
        assertEquals(listOf(14.0), bikes.map { it["minzoom"]!!.jsonPrimitive.doubleOrNull })
        assertTrue(drawn(mapOf("highway" to "path", "bicycle" to "designated", "surface" to "dirt"), "symbol", "line").isNotEmpty())
        assertTrue(drawn(mapOf("highway" to "path", "surface" to "asphalt"), "symbol", "line").none { it["layout"]!!.jsonObject.containsKey("icon-image") })

        // Paths by difficulty come from the map's own paths: a path's trail_visibility (an
        // OpenStreetMap tag) isn't a marked trail's key, whatever the rule's other conditions.
        fun colours(props: Map<String, String>) = drawn(props, "line", "line").map { lineColour(it, props) }
        // Black, told apart by their dashes, not by colour: marked trails are the colours on paths.
        val black = "rgb(34,34,34)"
        val easy = mapOf("highway" to "path", "sac_scale" to "hiking")
        val plain = mapOf("highway" to "path")
        val hard = mapOf("highway" to "path", "sac_scale" to "demanding_mountain_hiking")
        val sand = mapOf("highway" to "path", "surface" to "sand")
        for (p in listOf(easy, plain, hard, sand)) {
            assertTrue(black in colours(p), "$p: ${colours(p)}")
            assertTrue(colours(p).none { it == "rgb(46,158,62)" || it == "rgb(30,99,214)" || it == "rgb(224,123,0)" }, "$p: ${colours(p)}")
        }
        // A bike trail: its difficulty the same way, with its blue line along.
        assertTrue(black in colours(mapOf("highway" to "path", "bicycle" to "designated", "mtb:scale" to "0")))
        assertTrue(black in colours(mapOf("highway" to "path", "trail_visibility" to "bad")))
        // A flash-flood river (intermittent or seasonal) dashed like a dry stream; one flowing all year solid.
        fun dashed(props: Map<String, String>) =
            layers.filter { it.type == "line" && matches(it, props) }.map { it["paint"]?.jsonObject?.containsKey("line-dasharray") == true }
        assertTrue(true in dashed(mapOf("waterway" to "river", "intermittent" to "yes", "name" to "Zin")))
        assertTrue(true in dashed(mapOf("waterway" to "river", "seasonal" to "yes")))
        assertTrue(dashed(mapOf("waterway" to "river")).let { it.isNotEmpty() && true !in it })
        // Sand: on a pale sand band.
        assertTrue("rgb(232,201,122)" in colours(sand), colours(sand).toString())
        fun dashes(props: Map<String, String>) =
            drawn(props, "line", "line").mapNotNull { it["paint"]?.jsonObject?.get("line-dasharray")?.toString() }.toSet()
        assertTrue(dashes(easy).isNotEmpty() && dashes(plain).isNotEmpty() && dashes(hard).isNotEmpty())
        assertTrue((dashes(easy) intersect dashes(plain)).isEmpty(), "easy and plain dashed alike")
        assertTrue((dashes(plain) intersect dashes(hard)).isEmpty(), "plain and hard dashed alike")
        assertTrue((dashes(easy) intersect dashes(hard)).isEmpty(), "easy and hard dashed alike")

        // Town names on points; peaks' names above the (later) symbol.
        assertTrue(drawn(mapOf("place" to "town", "name" to "Vaduz"), "symbol", "poi").isNotEmpty())
        val peak = drawn(mapOf("natural" to "peak", "name" to "Naafkopf"), "symbol", "poi")
        assertTrue(peak.any { it["layout"]!!.jsonObject.str("text-anchor") == "bottom" })
        // The peak's triangle, smaller than the default symbol size.
        val icon = peak.first { it["layout"]!!.jsonObject.containsKey("icon-image") }["layout"]!!.jsonObject
        assertEquals("sym:symbols/peak.svg", icon.str("icon-image"))
        assertEquals(0.65, icon["icon-size"]!!.jsonPrimitive.doubleOrNull)
        // Every symbol image the theme uses has an SVG path.
        val images = layers.mapNotNull { it["layout"]?.jsonObject?.str("icon-image") }.toSet()
        assertTrue(images.size > 50 && images.all { it.startsWith(ThemeStyle.SYMBOL_PREFIX) && it.endsWith(".svg") }, images.toString())
    }

    @Test
    fun builtInTrailsFollowTheTrailSwitch() {
        val xml = topo() ?: return
        val style = MapStyle(ThemeStyle.convert(xml).layers, BasicLayers.GLYPHS)
        fun layers(trails: Boolean): List<JsonObject> {
            val base = app.maparound.map.BaseMap.Offline(
                maps = emptyList(), theme = app.maparound.map.MapThemes.TOPO, categories = null, contours = false, hillshade = false, terrainVersion = 0,
                trails = trails, background = app.maparound.data.Prefs.BACKGROUND_NONE, vectorOnTop = true, rasterMaps = emptyList(),
            )
            val json = kotlinx.serialization.json.Json.parseToJsonElement(style.build(base, TileService())).jsonObject
            return json["layers"]!!.jsonArray.map { it.jsonObject }
        }
        fun builtIn(l: List<JsonObject>) = l.filter { it.str("source") == MapStyle.OSM_SOURCE && it.str("source-layer") == MapsforgeToMvt.TRAILS }
        assertTrue(builtIn(layers(trails = true)).isNotEmpty())
        assertTrue(builtIn(layers(trails = false)).isEmpty())
    }

    @Test
    fun onlineTrailOverlayOnlyZoomedIn() {
        val style = MapStyle(BasicLayers.layers, BasicLayers.GLYPHS)
        val base = app.maparound.map.BaseMap.Online(app.maparound.map.TileSources.builtIn.first())
        val json = kotlinx.serialization.json.Json.parseToJsonElement(style.build(base, TileService(), trailOverlay = true)).jsonObject
        val overlay = json["layers"]!!.jsonArray.map { it.jsonObject }.first { it.id == "trails-online" }
        assertEquals(MapStyle.TRAILS_MIN_ZOOM.toDouble(), overlay["minzoom"]!!.jsonPrimitive.doubleOrNull)
    }

    @Test
    fun hybridDropsLandCover() {
        val xml = topo() ?: return
        val style = MapStyle(ThemeStyle.convert(xml).layers, BasicLayers.GLYPHS)
        val base = app.maparound.map.BaseMap.Offline(
            maps = emptyList(), theme = app.maparound.map.MapThemes.TOPO, categories = null, contours = false, hillshade = false, terrainVersion = 0, trails = false,
            background = app.maparound.data.Prefs.BACKGROUND_SATELLITE, vectorOnTop = true, rasterMaps = emptyList(),
        )
        val json = kotlinx.serialization.json.Json.parseToJsonElement(style.build(base, TileService())).jsonObject
        val layers = json["layers"]!!.jsonArray.map { it.jsonObject }
        assertTrue(layers.none { it["metadata"]?.jsonObject?.get(ThemeStyle.AREA_FLAG) != null })
        assertTrue(layers.any { it.type == "line" && it.str("source") == MapStyle.OSM_SOURCE })
        // Sources not in the style (contours, trails) have no layers.
        val sources = json["sources"]!!.jsonObject.keys
        assertTrue(layers.all { it.str("source") == null || it.str("source") in sources })
    }
}
