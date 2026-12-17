package app.maparound.map.maplibre

import app.maparound.data.Prefs
import app.maparound.map.BaseMap
import app.maparound.map.MapThemes
import app.maparound.stats.TransitPick
import app.maparound.stats.TransitShown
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
        val json = style.build(offline, tiles, transit = TransitShown())
        val src = parse(json)["sources"]!!.jsonObject[MapStyle.DATA_TRANSIT]!!.jsonObject
        assertEquals("http://127.0.0.1:5000/transit/0-p2/{z}/{x}/{y}.pbf", src["tiles"]!!.jsonArray[0].jsonPrimitive.content)
        val all = layers(json)
        val ids = all.map { it.id }
        // The lines over the base map, under its first label; the stops and numbers over the map's own.
        val firstLabel = all.indexOfFirst { it.type == "symbol" && it.source == MapStyle.OSM_SOURCE }
        assertTrue(firstLabel > 0)
        for (id in listOf("tap-data-transit-bus", "data-transit-casing", "tap-data-transit-rail", "tap-data-transit-ferry")) {
            assertTrue(ids.indexOf(id) in 1 until firstLabel, id)
        }
        assertTrue(ids.indexOf("data-transit-casing") < ids.indexOf("tap-data-transit-rail"))
        for (id in listOf("data-transit-rail-label", "tap-data-transit-stations", "tap-data-transit-bus-stops", "data-transit-station-names")) {
            assertTrue(ids.indexOf(id) > ids.indexOf("roads"), id)
        }
        // Every one of them from the transit tiles; no line picked, none of the picked one's.
        val mine = all.filter { "data-transit" in it.id }
        assertTrue(mine.all { it.source == MapStyle.DATA_TRANSIT })
        assertTrue(mine.none { "picked" in it.id })
    }

    @Test
    fun linesAndStopsCanBeTapped() {
        val ids = layers(style.build(offline, tiles, transit = TransitShown())).map { it.id }
        for (id in listOf("bus", "rail", "ferry", "stations", "bus-stops")) assertTrue("${MapStyle.TAP_PREFIX}data-transit-$id" in ids, id)
        // Not the casing nor the names: a tap goes to what's under them.
        assertTrue(ids.filter { it.startsWith(MapStyle.TAP_PREFIX + "data-transit") }.none { "casing" in it || "names" in it || "label" in it })
    }

    @Test
    fun aPickedLineOverTheOthersInItsColourTheRestFaded() {
        val shown = TransitShown(line = TransitPick("asia__israel-and-palestine", "2s"), colour = "#E30613")
        val all = layers(style.build(offline, tiles, transit = shown))
        val ids = all.map { it.id }
        val picked = all.first { it.id == "tap-data-transit-picked" }
        assertTrue(ids.indexOf("data-transit-picked-casing") < ids.indexOf("tap-data-transit-picked"))
        assertTrue(ids.indexOf("tap-data-transit-rail") < ids.indexOf("data-transit-picked-casing"))
        // Its map's, with its place among the copy's lines.
        val filter = picked["filter"].toString()
        assertTrue("asia__israel-and-palestine" in filter && "\";2s;\"" in filter, filter)
        assertEquals("\"#E30613\"", picked["paint"]!!.jsonObject["line-color"].toString())
        // Its stops and their names; the other lines faded.
        assertTrue("tap-data-transit-picked-stops" in ids && "data-transit-picked-names" in ids)
        val rail = all.first { it.id == "tap-data-transit-rail" }["paint"]!!.jsonObject["line-opacity"].toString()
        assertTrue(rail.startsWith("[\"case\""), rail)
    }

    @Test
    fun notThereUnlessOn() {
        for (json in listOf(style.build(offline, tiles), style.build(offline, tiles, transit = TransitShown(), forTextures = true))) {
            assertFalse(MapStyle.DATA_TRANSIT in parse(json)["sources"]!!.jsonObject)
            assertTrue(layers(json).none { "data-transit" in it.id })
        }
        // Over an online map too: the lines go over it.
        val online = style.build(BaseMap.Online(app.maparound.map.TileSources.builtIn.first()), tiles, transit = TransitShown())
        assertTrue(layers(online).any { it.id == "tap-data-transit-rail" })
    }

    @Test
    fun modesTakenOffAreLeftOut() {
        fun filter(hidden: Set<String>, id: String) =
            layers(style.build(offline, tiles, transit = TransitShown(hidden))).first { it.id == id }["filter"].toString()
        assertTrue("\"bus\"" in filter(emptySet(), "tap-data-transit-bus"))
        assertFalse("\"bus\"" in filter(setOf("bus"), "tap-data-transit-bus"))
        assertTrue("\"train\"" in filter(setOf("bus"), "tap-data-transit-rail"))
        assertFalse("\"train\"" in filter(setOf("train"), "tap-data-transit-rail"))
        assertTrue("\"tram\"" in filter(setOf("train"), "tap-data-transit-rail"))
    }

    @Test
    fun aColourForEveryMode() {
        assertEquals(listOf("train", "subway", "light_rail", "tram", "ferry", "bus"), TransitStyle.MODES.map { it.first })
        assertEquals(TransitStyle.MODES.size, app.maparound.i18n.T.live.transitModes.size)
        assertEquals(TransitStyle.MODES.size, app.maparound.i18n.LiveTextsHe.transitModes.size)
    }
}
