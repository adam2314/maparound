package app.maparound.stats

import app.maparound.shared.MapTiles
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfData
import app.maparound.shared.mapsforge.MfPoi
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.shared.mvt.MvtTile
import kotlin.math.roundToInt
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Israel's buses from the Ministry's timetable (my-pipeline's transit_il.py, format 1). */
class TransitFeedTest {
    /**
     * Line 5 (Dan, in Tel Aviv) both ways: A → B every day, B → A on day 0; line 18 C, Ramat
     * Gan → D, Tel Aviv on day 1. Way 0 has all three routes, way 1 line 5's, way 2 line 18's; two
     * stops of the same name across the street, and one of line 18's.
     */
    private val json = """
        {"version":1,"feed":"2026-12-16T19:34","start":"2026-12-17","days":14,
         "lines":[
          {"id":"0","mode":"bus","ref":"5","operator":"דן","routes":[
            {"from":"A","to":"B","fromTown":"Tel Aviv","toTown":"Tel Aviv","days":16383,"trips":80,"gtfs":"100"},
            {"from":"B","to":"A","fromTown":"Tel Aviv","toTown":"Tel Aviv","days":1,"trips":70,"gtfs":"101"}],
           "bbox":[32.08,34.78,32.084,34.784]},
          {"id":"1","mode":"bus","ref":"18","operator":"אגד","colour":"FF9933","routes":[
            {"from":"C","to":"D","fromTown":"Ramat Gan","toTown":"Tel Aviv","days":2,"trips":40,"gtfs":"200"}],
           "bbox":[32.08,34.78,32.082,34.786]}],
         "sets":[[0,1,2],[0,1],[2]],
         "ways":[[0,"${polyline(32.070, 34.770, 32.072, 34.772)}"],[1,"${polyline(32.072, 34.772, 32.074, 34.774)}"],[2,"${polyline(32.072, 34.772, 32.070, 34.776)}"]],
         "stops":[[0,32.0705,34.7705,"21520","כיכר רבין","Rabin Square"],[0,32.0706,34.7707,"21521","כיכר רבין",""],[2,32.071,34.775,"30000","Far",""]]}
    """.trimIndent()

    private val feed = assertNotNull(TransitFeed.parse(TransitFeeds.ISRAEL, json.encodeToByteArray()))

    private val z = 14
    private val x = MapsforgeFile.lonToTileX(34.772, z)
    private val y = MapsforgeFile.latToTileY(32.072, z)

    private fun tile(day: Int?): String = MvtTile(z, x, y).also { feed.addTo(it, z, x, y, day) }.encode().decodeToString()

    @Test
    fun itsLinesForTheCards() {
        assertEquals("2026-12-16T19:34", feed.made)
        assertEquals(TransitFeed.epochDay("2026-12-17"), feed.firstDay)
        val all = feed.lines(null)
        assertEquals(listOf("0", "1"), all.keys.toList())
        val five = all.getValue("0")
        assertEquals("5", five.ref)
        assertEquals("דן", five.operator)
        // Within one town: named after it.
        assertEquals("Tel Aviv", five.name)
        assertNull(all.getValue("1").name)
        assertEquals("#FF9933", all.getValue("1").colour)
        assertEquals(listOf("100", "101"), five.routes.map { it.gtfs })
        assertNull(Transit.osmUrl(five))
        assertEquals(listOf("A → B", "B → A"), Transit.directions(five))
        assertEquals(listOf("C, Ramat Gan → D, Tel Aviv"), Transit.directions(all.getValue("1")))
        assertEquals(listOf(32.08, 34.78, 32.084, 34.784), five.bbox)
    }

    @Test
    fun theRoutesOfTheDay() {
        // Day 1: line 5 only A → B.
        assertEquals(listOf("A → B"), Transit.directions(feed.lines(1).getValue("0")))
        // Day 0: line 18 doesn't run; its card has its routes all the same.
        assertEquals(1, feed.lines(0).getValue("1").routes.size)
        assertEquals(2, feed.lines(0).getValue("0").routes.size)
        assertEquals(0, feed.dayOf(feed.firstDay))
        assertEquals(13, feed.dayOf(feed.firstDay + 13))
        assertNull(feed.dayOf(feed.firstDay + 14))
        assertNull(feed.dayOf(feed.firstDay - 1))
    }

    @Test
    fun itsTilesAsTheMaps() {
        val t = tile(null)
        assertTrue(MapsforgeToMvt.TRANSIT_LINES in t && MapsforgeToMvt.TRANSIT_STOPS in t)
        assertTrue(TransitFeeds.ISRAEL in t && MapsforgeToMvt.TRANSIT_TAP in t)
        // A way with both lines: their numbers as shown, and its set of routes for the picked line and the tap.
        assertTrue("5 · 18" in t && MapsforgeToMvt.TRANSIT_SET in t)
        assertFalse("pt_ids" in t)
        assertTrue("כיכר רבין" in t && "Rabin Square" in t && "21520" in t && "Far" in t)
        // The second stop of the name across the street: without it.
        assertTrue(MapsforgeToMvt.TRANSIT_REPEAT in t)
        // No line colour on a street's buses (one line for them all).
        assertFalse("FF9933" in t)
    }

    @Test
    fun theLinesOfASetAndTheSetsOfALine() {
        assertEquals(listOf("0", "1"), feed.linesOf(0, null))
        assertEquals(listOf("0"), feed.linesOf(0, 0))
        assertEquals(emptyList(), feed.linesOf(2, 0))
        assertEquals(listOf("1"), feed.linesOf(2, 1))
        assertEquals(emptyList(), feed.linesOf(99, null))
        assertEquals(listOf(0, 1), feed.setsOf("0", null))
        assertEquals(listOf(0, 2), feed.setsOf("1", null))
        assertEquals(emptyList(), feed.setsOf("1", 0))
        assertEquals(listOf(0, 1), feed.setsOf("0", 1))
        assertEquals(emptyList(), feed.setsOf("nope", null))
    }

    @Test
    fun aPickedLineAtAnyZoom() {
        fun parts(id: String, day: Int?): Pair<List<List<List<Double>>>, List<String?>> {
            val all = kotlinx.serialization.json.Json.parseToJsonElement(assertNotNull(feed.lineGeoJson(id, day)))
                .jsonObject.getValue("features").jsonArray.map { it.jsonObject }
            val ways = all.first().getValue("geometry").jsonObject.getValue("coordinates").jsonArray
                .map { w -> w.jsonArray.map { p -> p.jsonArray.map { it.jsonPrimitive.double } } }
            val stops = all.drop(1).map {
                assertEquals("Point", it.getValue("geometry").jsonObject.getValue("type").jsonPrimitive.content)
                it.getValue("properties").jsonObject["pt_name"]?.jsonPrimitive?.content
            }
            return ways to stops
        }
        // Line 5 on day 1 (A → B): ways 0 and 1, longitude first; the two stops of set 0.
        val (five, fiveStops) = parts("0", 1)
        assertEquals(listOf(listOf(listOf(34.77, 32.07), listOf(34.772, 32.072)), listOf(listOf(34.772, 32.072), listOf(34.774, 32.074))), five)
        assertEquals(listOf("כיכר רבין", "כיכר רבין"), fiveStops)
        // Line 18 doesn't run on day 0: all its routes all the same.
        val (eighteen, eighteenStops) = parts("1", 0)
        assertEquals(2, eighteen.size)
        assertEquals(listOf("כיכר רבין", "כיכר רבין", "Far"), eighteenStops)
        assertNull(feed.lineGeoJson("nope", null))
    }

    @Test
    fun noNumbersBelowWhereTheyreShown() {
        val zoom = 13
        val tx = MapsforgeFile.lonToTileX(34.772, zoom)
        val ty = MapsforgeFile.latToTileY(32.072, zoom)
        val t = MvtTile(zoom, tx, ty).also { feed.addTo(it, zoom, tx, ty, null) }.encode().decodeToString()
        assertTrue(MapsforgeToMvt.TRANSIT_SET in t)
        assertFalse(MapsforgeToMvt.TRANSIT_LABEL in t)
    }

    @Test
    fun onlyTheLinesRunningThatDay() {
        // Day 0: line 18 doesn't run, so its way and its stop aren't there.
        val d0 = tile(0)
        assertFalse("5;18" in d0 || "5 · 18" in d0 || "Far" in d0)
        assertTrue("21520" in d0)
        val d1 = tile(1)
        assertTrue("5 · 18" in d1 && "Far" in d1)
    }

    @Test
    fun busesFromZoom12AndStopsFrom14() {
        for (zoom in listOf(11, 13)) {
            val tx = MapsforgeFile.lonToTileX(34.772, zoom)
            val ty = MapsforgeFile.latToTileY(32.072, zoom)
            val t = MvtTile(zoom, tx, ty).also { feed.addTo(it, zoom, tx, ty, null) }
            if (zoom == 11) {
                assertTrue(t.isEmpty)
            } else {
                val s = t.encode().decodeToString()
                assertTrue(MapsforgeToMvt.TRANSIT_SET in s)
                assertFalse("21520" in s)
            }
        }
        // Far from it: nothing, and it doesn't reach there.
        val fx = MapsforgeFile.lonToTileX(13.4, z)
        val fy = MapsforgeFile.latToTileY(52.5, z)
        assertFalse(feed.reaches(z, fx, fy))
        assertTrue(MvtTile(z, fx, fy).also { feed.addTo(it, z, fx, fy, null) }.isEmpty)
        assertTrue(feed.reaches(z, x, y))
    }

    @Test
    fun theMapsBusesGiveWayWhereItHasThem() {
        assertTrue(feed.covers(32.071, 34.771))
        assertFalse(feed.covers(32.5, 34.9))
        assertFalse(feed.covers(52.5, 13.4))
        val line = doubleArrayOf(32.0711, 34.7711, 32.0719, 34.7719)
        val elsewhere = doubleArrayOf(32.5, 34.9, 32.501, 34.901)
        val data = MfData(
            listOf(
                MfPoi(32.0712, 34.7712, 5, listOf(MfTag("pt_stop", "bus"), MfTag("pt_name", "OsmStop"))),
                MfPoi(32.0713, 34.7713, 5, listOf(MfTag("pt_stop", "train"), MfTag("pt_name", "OsmStation"))),
            ),
            listOf(
                MfWay(5, listOf(MfTag("pt", "bus"), MfTag("pt_ref", "OsmBus")), listOf(line), null, null),
                MfWay(5, listOf(MfTag("pt", "train"), MfTag("pt_ref", "OsmTrain")), listOf(line), null, null),
                MfWay(5, listOf(MfTag("pt", "bus"), MfTag("pt_ref", "OsmFarBus")), listOf(elsewhere), null, null),
            ),
            false,
        )
        val t = MvtTile(13, MapsforgeFile.lonToTileX(34.772, 13), MapsforgeFile.latToTileY(32.072, 13))
            .also { MapsforgeToMvt.addTransit(it, data, busesElsewhere = feed::covers) }.encode().decodeToString()
        assertFalse("OsmBus" in t || "OsmStop" in t)
        assertTrue("OsmTrain" in t && "OsmStation" in t)
        val far = MvtTile(13, MapsforgeFile.lonToTileX(34.9, 13), MapsforgeFile.latToTileY(32.5, 13))
            .also { MapsforgeToMvt.addTransit(it, data, busesElsewhere = feed::covers) }.encode().decodeToString()
        assertTrue("OsmFarBus" in far)
    }

    @Test
    fun theTilesHaveItWhenItsTheCurrentOne() {
        assertTrue(TransitFeeds.take(json.encodeToByteArray()))
        try {
            assertTrue(TransitFeeds.tileKey().startsWith("-b"))
            val t = MapTiles(emptyList()).transit(z, x, y).decodeToString()
            assertTrue(TransitFeeds.ISRAEL in t && "כיכר רבין" in t)
            val lines = assertNotNull(TransitFeeds.current?.lines(null))
            assertEquals("5", lines.getValue("0").ref)
            // A tap on a way of line 5's (set 1, A → B runs every day): its lines from the feed.
            val way = app.maparound.map.MapFeature(
                "data-transit-bus", "line", "s", MapsforgeToMvt.TRANSIT_LINES, "LineString",
                mapOf(MapsforgeToMvt.TRANSIT_MAP to TransitFeeds.ISRAEL, MapsforgeToMvt.TRANSIT_SET to "1", "pt" to "bus"),
            )
            assertEquals(listOf(TransitPick(TransitFeeds.ISRAEL, "0")), Transit.placeFrom(listOf(way), "s").lines)
            // Line 5 picked: its ways and stops by their sets.
            val style = app.maparound.map.maplibre.TransitStyle.lines(TransitShown(line = TransitPick(TransitFeeds.ISRAEL, "0"))).toString()
            assertTrue("\"match\",[\"get\",\"pt_set\"],[\"0\",\"1\"]" in style, style)
            // And further out from its file, up to where the tiles have its ways and stops.
            val shown = TransitShown(line = TransitPick(TransitFeeds.ISRAEL, "0"))
            val far = (app.maparound.map.maplibre.TransitStyle.lines(shown) + app.maparound.map.maplibre.TransitStyle.points(shown))
                .filter { it["source"]?.jsonPrimitive?.content == app.maparound.map.maplibre.MapStyle.DATA_TRANSIT_PICK }
            assertEquals(
                listOf("data-transit-picked-far-casing" to 12, "data-transit-picked-far" to 12, "data-transit-picked-far-stops" to 14, "data-transit-picked-far-names" to 14),
                far.map { it["id"]!!.jsonPrimitive.content to it["maxzoom"]!!.jsonPrimitive.int },
            )
            assertTrue(far.none { "source-layer" in it })
            // A map's line too (read from its map, TransitShape); with none picked, none.
            val mapsLine = TransitShown(line = TransitPick("israel.map", "123"))
            assertEquals(4, (app.maparound.map.maplibre.TransitStyle.lines(mapsLine) + app.maparound.map.maplibre.TransitStyle.points(mapsLine)).count { "-far" in it.toString() })
            assertTrue((app.maparound.map.maplibre.TransitStyle.lines(TransitShown()) + app.maparound.map.maplibre.TransitStyle.points(TransitShown())).none { "-far" in it.toString() })
        } finally {
            TransitFeeds.forget()
        }
        assertEquals("", TransitFeeds.tileKey())
    }

    @Test
    fun notAFeed() {
        assertNull(TransitFeed.parse("x", json.replace("\"version\":1", "\"version\":2").encodeToByteArray()))
        assertNull(TransitFeed.parse("x", "{\"version\":1,\"lines\":[".encodeToByteArray()))
        assertNull(TransitFeed.parse("x", "<html>".encodeToByteArray()))
    }

    @Test
    fun polylinesAndDays() {
        // Google's example.
        val out = Ints()
        TransitFeed.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", out)
        assertEquals(listOf(3850000, -12020000, 4070000, -12095000, 4325200, -12645300), out.toArray().toList())
        assertEquals(0, TransitFeed.epochDay("1970-01-01"))
        assertEquals(-1, TransitFeed.epochDay("1969-12-31"))
        assertEquals(11016, TransitFeed.epochDay("2000-02-29"))
        assertEquals(20804, TransitFeed.epochDay("2026-12-17"))
        assertNull(TransitFeed.epochDay("17/12/2026"))
    }

    private companion object {
        /** Points (latitude, longitude, …) as Google's encoded polyline, as transit_il.py writes them. */
        fun polyline(vararg c: Double): String {
            val sb = StringBuilder()
            var pLat = 0
            var pLon = 0
            for (i in c.indices step 2) {
                val lat = (c[i] * 1e5).roundToInt()
                val lon = (c[i + 1] * 1e5).roundToInt()
                for (d in listOf(lat - pLat, lon - pLon)) {
                    var v = if (d < 0) (d shl 1).inv() else d shl 1
                    while (v >= 0x20) {
                        sb.append(((0x20 or (v and 0x1F)) + 63).toChar())
                        v = v shr 5
                    }
                    sb.append((v + 63).toChar())
                }
                pLat = lat
                pLon = lon
            }
            // As JSON has it.
            return sb.toString().replace("\\", "\\\\")
        }
    }
}

/** The job's real file (TRANSIT_FEED=<israel.transit.json>, unpacked): read whole, and Tel Aviv's tiles from it. */
class RealTransitFeedTest {
    @Test
    fun aRealFeed() {
        val path = app.maparound.shared.testEnv("TRANSIT_FEED") ?: return
        val bytes = app.maparound.shared.fileSystem.read(path.toPath()) { readByteArray() }
        val started = app.maparound.shared.util.nowMillis()
        val feed = assertNotNull(TransitFeed.parse(TransitFeeds.ISRAEL, bytes))
        val read = app.maparound.shared.util.nowMillis() - started
        val lines = feed.lines(null)
        assertTrue(lines.size > 2_500, "${lines.size} lines")
        // Namir Road at Rokach, Tel Aviv: dozens of lines.
        val z = 15
        val x = MapsforgeFile.lonToTileX(34.7915, z)
        val y = MapsforgeFile.latToTileY(32.0985, z)
        val t = MvtTile(z, x, y).also { feed.addTo(it, z, x, y, null) }
        assertFalse(t.isEmpty)
        assertTrue(feed.covers(32.0985, 34.7915))
        // Dozens of lines on a street: a few numbers, and how many more.
        assertTrue(" · +" in t.encode().decodeToString())
        val sizes = (12..16).map { zz ->
            val tx = MapsforgeFile.lonToTileX(34.7915, zz)
            val ty = MapsforgeFile.latToTileY(32.0985, zz)
            val started2 = app.maparound.shared.util.nowMillis()
            val bytes = MvtTile(zz, tx, ty).also { feed.addTo(it, zz, tx, ty, null) }.encode().size
            "z$zz ${bytes / 1024} KB ${app.maparound.shared.util.nowMillis() - started2} ms"
        }
        println("Read ${lines.size} lines in $read ms; at Namir: $sizes")
    }
}
