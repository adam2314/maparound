package app.maparound.map.maplibre

import app.maparound.data.Prefs
import app.maparound.map.BaseMap
import app.maparound.map.MapThemes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TransitStyleTest {
    private val style = MapStyle(BasicLayers.layers, BasicLayers.GLYPHS)
    private val tiles = TileService().apply { baseUrl = "http://127.0.0.1:5000" }
    private val offline = BaseMap.Offline(
        maps = emptyList(), theme = MapThemes.TOPO, categories = null, contours = false, hillshade = false, terrainVersion = 0,
        trails = false, background = Prefs.BACKGROUND_NONE, vectorOnTop = true, rasterMaps = emptyList(),
    )

    private fun parse(json: String) = Json.parseToJsonElement(json).jsonObject
    private fun layers(json: String) = parse(json)["layers"]!!.jsonArray.map { it.jsonObject }
    private val JsonObject.id get() = this["id"]!!.jsonPrimitive.content
    private val JsonObject.type get() = this["type"]!!.jsonPrimitive.content
    private val JsonObject.source get() = this["source"]?.jsonPrimitive?.content

    @Test
    fun itsOwnTilesLinesUnderTheLabelsStopsOverAll() {
        val json = style.build(offline, tiles, transit = emptySet())
        val src = parse(json)["sources"]!!.jsonObject[MapStyle.DATA_TRANSIT]!!.jsonObject
        assertEquals("http://127.0.0.1:5000/transit/0-p2/{z}/{x}/{y}.pbf", src["tiles"]!!.jsonArray[0].jsonPrimitive.content)
        val all = layers(json)
        val ids = all.map { it.id }
        // The lines over the base map, under its first label; the stops and numbers over the map's own.
        val firstLabel = all.indexOfFirst { it.type == "symbol" && it.source == MapStyle.OSM_SOURCE }
        assertTrue(firstLabel > 0)
        for (id in listOf("data-transit-bus", "data-transit-casing", "data-transit-rail", "data-transit-ferry")) {
            assertTrue(ids.indexOf(id) in 1 until firstLabel, id)
        }
        assertTrue(ids.indexOf("data-transit-casing") < ids.indexOf("data-transit-rail"))
        for (id in listOf("data-transit-rail-label", "data-transit-stations", "data-transit-bus-stops", "data-transit-station-names")) {
            assertTrue(ids.indexOf(id) > ids.indexOf("roads"), id)
        }
        // Every one of them from the transit tiles.
        assertTrue(all.filter { it.id.startsWith("data-transit") }.all { it.source == MapStyle.DATA_TRANSIT })
    }

    @Test
    fun notThereUnlessOn() {
        for (json in listOf(style.build(offline, tiles), style.build(offline, tiles, transit = emptySet(), forTextures = true))) {
            assertFalse(MapStyle.DATA_TRANSIT in parse(json)["sources"]!!.jsonObject)
            assertTrue(layers(json).none { it.id.startsWith("data-transit") })
        }
        // Over an online map too: the lines go over it.
        val online = style.build(BaseMap.Online(app.maparound.map.TileSources.builtIn.first()), tiles, transit = emptySet())
        assertTrue(layers(online).any { it.id == "data-transit-rail" })
    }

    @Test
    fun modesTakenOffAreLeftOut() {
        fun filter(hidden: Set<String>, id: String) = layers(style.build(offline, tiles, transit = hidden)).first { it.id == id }["filter"].toString()
        assertTrue("\"bus\"" in filter(emptySet(), "data-transit-bus"))
        assertFalse("\"bus\"" in filter(setOf("bus"), "data-transit-bus"))
        assertTrue("\"train\"" in filter(setOf("bus"), "data-transit-rail"))
        assertFalse("\"train\"" in filter(setOf("train"), "data-transit-rail"))
        assertTrue("\"tram\"" in filter(setOf("train"), "data-transit-rail"))
    }

    @Test
    fun aColourForEveryMode() {
        assertEquals(listOf("train", "subway", "light_rail", "tram", "ferry", "bus"), TransitStyle.MODES.map { it.first })
        assertEquals(TransitStyle.MODES.size, app.maparound.i18n.T.live.transitModes.size)
        assertEquals(TransitStyle.MODES.size, app.maparound.i18n.LiveTextsHe.transitModes.size)
    }
}
