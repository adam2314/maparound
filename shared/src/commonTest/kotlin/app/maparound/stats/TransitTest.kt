package app.maparound.stats

import app.maparound.map.MapFeature
import app.maparound.map.maplibre.MapStyle
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.ui.parseColour
import app.maparound.ui.styleColour
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What's tapped on the public transport layer, and the lines' side files. */
class TransitTest {
    private val map = "asia__israel-and-palestine"

    @Test
    fun keysGoBothWays() {
        val place = Transit.placeKey(32.0801234, 34.7812345)
        assertEquals("data:t:@32.08012,34.78123", place)
        assertEquals(32.08012, Transit.placeOf(place)!!.lat)
        assertEquals(34.78123, Transit.placeOf(place)!!.lon)
        assertNull(Transit.lineOf(place))

        val line = Transit.lineKey(TransitPick(map, "2s"))
        assertEquals("data:t:l:asia__israel-and-palestine:2s", line)
        assertEquals(TransitPick(map, "2s"), Transit.lineOf(line))
        assertNull(Transit.placeOf(line))
        // Both of the tap's prefix, for MapScreen's cards.
        assertTrue(place.startsWith(Transit.TAP) && line.startsWith(Transit.TAP))
        assertEquals(Transit.TAP, MapsforgeToMvt.TRANSIT_TAP)

        for (bad in listOf("data:t:", "data:t:@1", "data:t:@a,b", "data:t:l:", "data:t:l:map:", "data:t:l::3")) {
            assertNull(Transit.placeOf(bad) ?: Transit.lineOf(bad), bad)
        }
    }

    @Test
    fun aSideFile() {
        val lines = Transit.parse(SIDE)!!
        assertEquals(setOf("0", "2s"), lines.keys)
        val red = lines.getValue("0")
        assertEquals("light_rail", red.mode)
        assertEquals("R", red.ref)
        assertEquals("#E30613", red.colour)
        assertEquals("NTA", red.operator)
        assertEquals(listOf(32.0, 34.7, 32.1, 34.9), red.bbox)
        assertEquals(listOf("Petah Tikva → Bat Yam", "Bat Yam → Petah Tikva"), Transit.directions(red))
        assertEquals("https://www.openstreetmap.org/relation/1234", Transit.osmUrl(red))
        // Only what's there: no number, no colour, no box; a route without its ends by its name.
        val bus = lines.getValue("2s")
        assertNull(bus.colour)
        assertNull(bus.bbox)
        assertEquals(listOf("Bus 18: Central"), Transit.directions(bus))
        // Another version, or not a side file at all.
        assertNull(Transit.parse(SIDE.replace("\"version\":1", "\"version\":2")))
        assertNull(Transit.parse("<html>"))
    }

    @Test
    fun whatsUnderATap() {
        fun f(layer: String, props: Map<String, String>) =
            MapFeature("tap-x", "Point", MapStyle.DATA_TRANSIT, layer, "", props + (MapsforgeToMvt.TRANSIT_MAP to map))
        val features = listOf(
            MapFeature("roads", "LineString", MapStyle.OSM_SOURCE, "transportation", "", mapOf("pt_ids" to "zz")),
            f(MapsforgeToMvt.TRANSIT_STOPS, mapOf("pt_stop" to "bus", "pt_name" to "Central", "pt_code" to "21512", "pt_ids" to "a;2s", MapsforgeToMvt.TRANSIT_LABEL to "5 · 18")),
            f(MapsforgeToMvt.TRANSIT_LINES, mapOf("pt" to "bus", "pt_ids" to "a;2s;c", MapsforgeToMvt.TRANSIT_LABEL to "5 · 18 · 61")),
            f(MapsforgeToMvt.TRANSIT_LINES, mapOf("pt" to "light_rail", "pt_ids" to "0", MapsforgeToMvt.TRANSIT_LABEL to "R")),
        )
        val p = Transit.placeFrom(features, MapStyle.DATA_TRANSIT)
        val stop = p.stop!!
        assertEquals("Central", stop.name)
        assertEquals("21512", stop.code)
        assertEquals("bus", stop.mode)
        assertEquals(listOf("a", "2s"), stop.ids)
        assertEquals(map, stop.map)
        // The streets' lines once each, not the base map's.
        assertEquals(listOf("a", "2s", "c", "0"), p.lines.map { it.id })
        assertEquals(listOf("5 · 18 · 61", "R"), p.refs)
        assertTrue(Transit.placeFrom(features.take(1), MapStyle.DATA_TRANSIT).isEmpty)
    }

    @Test
    fun colours() {
        assertEquals(0xE30613L, parseColour("#E30613"))
        assertEquals(0xFF0000L, parseColour(" #f00 "))
        assertEquals(0x008000L, parseColour("Green"))
        assertNull(parseColour("#12345"))
        assertNull(parseColour("blue;red"))
        assertNull(parseColour("rgb(1,2,3)"))
        val red = Transit.parse(SIDE)!!.getValue("0")
        assertEquals("#e30613", styleColour(red))
        // None of its own, or one that can't be read: its mode's.
        assertEquals("#2E7D32", styleColour(red.copy(mode = "bus", colour = null)))
        assertEquals("#2E7D32", styleColour(red.copy(mode = "bus", colour = "very red")))
    }

    private companion object {
        val SIDE = """
            {"version":1,"lines":[
              {"id":"0","mode":"light_rail","ref":"R","name":"Red line","colour":"#E30613","operator":"NTA","network":"Tel Aviv",
               "routes":[{"osm":1234,"from":"Petah Tikva","to":"Bat Yam"},{"osm":1235,"from":"Bat Yam","to":"Petah Tikva"},
                         {"osm":1236,"from":"Petah Tikva","to":"Bat Yam"}],
               "bbox":[32.0,34.7,32.1,34.9]},
              {"id":"2s","mode":"bus","ref":"18","routes":[{"osm":99,"name":"Bus 18: Central"}],"bbox":[1,2]},
              {"mode":"bus","ref":"no id"},
              {"id":"x","ref":"no mode"}
            ]}
        """.trimIndent()
    }
}
