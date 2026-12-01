package app.maparound.stats

import app.maparound.routing.GeoPoint
import app.maparound.shared.util.Xml
import app.maparound.shared.util.XmlHandler
import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.tools.Basin
import app.maparound.tools.FlowEnd
import app.maparound.tracks.Gpx
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test

class BasinFilesTest {
    // A square basin with a square hole, two streams, its longest path, and a way down to a closed basin.
    private val outer = listOf(GeoPoint(31.0, 35.0), GeoPoint(31.0, 35.1), GeoPoint(31.1, 35.1), GeoPoint(31.1, 35.0))
    private val hole = listOf(GeoPoint(31.04, 35.04), GeoPoint(31.06, 35.04), GeoPoint(31.06, 35.06), GeoPoint(31.04, 35.06))
    private val basin = Basin(
        outlet = GeoPoint(31.000123456789, 35.05),
        outletHeightM = -21,
        cells = 1000,
        areaM2 = 75_012_345.6,
        highest = GeoPoint(31.09, 35.02),
        highestM = 821,
        longestFlowM = 14_321.7,
        longestFlow = listOf(GeoPoint(31.09, 35.02), GeoPoint(31.05, 35.03), GeoPoint(31.000123456789, 35.05)),
        meanSlopeDeg = 12.345,
        nearEdges = 0,
        besideNoData = 0,
        outline = listOf(outer, hole),
        streams = listOf(
            Basin.Stream(listOf(GeoPoint(31.08, 35.08), GeoPoint(31.05, 35.07)), 500_000.0),
            Basin.Stream(listOf(GeoPoint(31.05, 35.07), GeoPoint(31.0, 35.05)), 50_000_000.0),
        ),
        window = GeoBounds(30.9, 34.9, 31.2, 35.2),
        cellM = 30.9,
    )
    private val down = Downstream(
        path = listOf(GeoPoint(30.99, 35.06), GeoPoint(30.98, 35.08)),
        lengthM = 10_300.4,
        end = FlowEnd.CLOSED,
        endHeightM = -456,
        startHeightM = -21,
    )
    private val words = BasinWords(
        name = "Drainage basin, 75.0 km² & more <of it>",
        description = listOf("Area: 75.0 km²", "From 30 m heights"),
        outlet = "Outlet",
        top = "Highest point",
        longest = "Longest flow path",
        stream = "Stream",
        streams = "Streams",
        downstream = "Where the water goes",
        end = "Where the water ends",
        height = { "$it m" },
    )

    @Test
    fun fileNamesAreAsciiWithTheOutlet() {
        assertEquals("drainage_basin_31.0001_35.0500.geojson", BasinFiles.fileName(basin, BasinFormat.GEOJSON))
        assertEquals("drainage_basin_31.0001_35.0500.kml", BasinFiles.fileName(basin, BasinFormat.KML))
    }

    @Test
    fun geoJsonHasThePolygonTheLinesAndThePoints() {
        val json = Json.parseToJsonElement(BasinFiles.write(BasinFormat.GEOJSON, basin, whole = true, down, words, 0)).jsonObject
        assertEquals("FeatureCollection", json["type"]!!.jsonPrimitive.content)
        val features = json["features"]!!.jsonArray.map { it.jsonObject }
        fun role(f: JsonObject) = f["properties"]!!.jsonObject["role"]!!.jsonPrimitive.content
        assertEquals(listOf("basin", "longest", "stream", "stream", "downstream", "outlet", "top", "end"), features.map(::role))

        // The outline: an outer ring and its hole, each closed, the figures with it.
        val poly = features[0]
        val rings = poly["geometry"]!!.jsonObject["coordinates"]!!.jsonArray
        assertEquals(2, rings.size)
        for (r in rings) assertEquals(r.jsonArray.first(), r.jsonArray.last())
        assertEquals(5, rings[0].jsonArray.size)
        val props = poly["properties"]!!.jsonObject
        assertEquals(words.name, props["name"]!!.jsonPrimitive.content)
        assertEquals("Area: 75.0 km²\nFrom 30 m heights", props["description"]!!.jsonPrimitive.content)
        assertEquals(75.012, props["area_km2"]!!.jsonPrimitive.double, 1e-9)
        assertTrue(props["whole"]!!.jsonPrimitive.boolean)
        assertEquals(-21, props["outlet_m"]!!.jsonPrimitive.int)
        assertEquals(842, props["relief_m"]!!.jsonPrimitive.int)
        assertEquals(14_322L, props["longest_flow_m"]!!.jsonPrimitive.long)
        assertEquals(12.3, props["mean_slope_deg"]!!.jsonPrimitive.double, 1e-9)
        assertEquals(31L, props["cell_m"]!!.jsonPrimitive.long)

        // Positions are lon, lat, to six decimals.
        val outlet = features[5]["geometry"]!!.jsonObject["coordinates"]!!.jsonArray
        assertEquals(35.05, outlet[0].jsonPrimitive.double, 1e-12)
        assertEquals(31.000123, outlet[1].jsonPrimitive.double, 1e-12)

        // The way down starts at the outlet and says how it ends.
        val way = features[4]
        assertEquals("closed", way["properties"]!!.jsonObject["end"]!!.jsonPrimitive.content)
        assertEquals(3, (way["geometry"]!!.jsonObject["coordinates"] as JsonArray).size)
        assertEquals(-456, features[7]["properties"]!!.jsonObject["height_m"]!!.jsonPrimitive.int)

        // Cut off: said so; not followed: no way down.
        val cut = Json.parseToJsonElement(BasinFiles.geoJson(basin, whole = false, down = null, words)).jsonObject
        val cutFeatures = cut["features"]!!.jsonArray.map { it.jsonObject }
        assertTrue(!cutFeatures[0]["properties"]!!.jsonObject["whole"]!!.jsonPrimitive.boolean)
        assertTrue(cutFeatures.none { role(it) == "downstream" || role(it) == "end" })
    }

    @Test
    fun gpxHasTheWaypointsAndTheTracks() {
        val xml = BasinFiles.write(BasinFormat.GPX, basin, whole = true, down, words, 1_764_547_200_000)
        val c = Gpx.parse(xml)
        // The outline's track comes first, so it names the file.
        assertEquals(words.name, c.name)
        assertEquals(listOf("Outlet", "Highest point", "Where the water ends"), c.waypoints.map { it.name })
        assertEquals(31.000123, c.waypoints[0].lat, 1e-12)
        // Every track's points: the outer ring and the hole closed, the longest path, the way down.
        assertEquals(5 + 5 + 3 + 3, c.trackPoints.size)
        assertEquals(c.trackPoints[0], c.trackPoints[4])
        assertTrue("<ele>821</ele>" in xml)
        assertTrue("<time>2025-12-01T00:00:00Z</time>" in xml)
        // Not the streams.
        assertTrue("Stream" !in xml)
        // Without the way down: two waypoints, two tracks.
        val alone = Gpx.parse(BasinFiles.gpx(basin, null, words, 0))
        assertEquals(2, alone.waypoints.size)
        assertEquals(5 + 5 + 3, alone.trackPoints.size)
    }

    @Test
    fun kmlHasThePolygonTheLinesThePointsAndTheStreams() {
        val xml = BasinFiles.write(BasinFormat.KML, basin, whole = true, down, words, 0)
        val seen = ArrayList<String>()
        val texts = HashMap<String, MutableList<String>>()
        var current: String? = null
        Xml.parse(xml, object : XmlHandler {
            override fun start(name: String, attrs: Map<String, String>) {
                seen += name
                current = name
            }
            override fun text(text: String) {
                current?.let { texts.getOrPut(it) { ArrayList() } += text }
            }
            override fun end(name: String) {
                current = null
            }
        })
        // The basin, the longest path, the way down, three points, two streams.
        assertEquals(1 + 1 + 1 + 3 + 2, seen.count { it == "Placemark" })
        assertEquals(1, seen.count { it == "outerBoundaryIs" })
        assertEquals(1, seen.count { it == "innerBoundaryIs" })
        assertEquals(1, seen.count { it == "Folder" })
        // The outer ring, lon,lat and closed.
        val ring = texts["coordinates"]!!.first().trim().split(' ')
        assertEquals(5, ring.size)
        assertEquals("35.000000,31.000000", ring.first())
        assertEquals(ring.first(), ring.last())
        // Names escaped and read back whole; heights as shown.
        assertEquals(words.name, texts["name"]!!.first())
        assertTrue("-456 m" in texts["description"]!!)
        // Streams wider as they drain more: 0.5 km² and 50 km².
        val styles = texts["styleUrl"]!!
        assertTrue("#stream0" in styles)
        assertTrue("#stream2" in styles)
        assertNull(styles.firstOrNull { it == "#stream1" || it == "#stream3" })
    }
}
