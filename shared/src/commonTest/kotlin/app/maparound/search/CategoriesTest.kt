package app.maparound.search

import app.maparound.i18n.I18n
import app.maparound.map.maplibre.TileService
import app.maparound.routing.Geo
import app.maparound.routing.GeoPoint
import app.maparound.shared.fileSystem
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.openFile
import app.maparound.shared.openTestFile
import app.maparound.shared.tempDir
import app.maparound.shared.testEnv
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The search screen's categories: what's in each, reading them from a map, near you and along a route. */
class CategoriesTest {
    private val file = "${tempDir.trimEnd('/', '\\')}/maparound-categories-${kotlin.random.Random.nextInt(1_000_000)}.map"

    init {
        I18n.apply("en")
    }

    @AfterTest
    fun tearDown() {
        I18n.apply("en")
        // Still open where the map was read (Windows keeps it then): left in the temp folder.
        runCatching { fileSystem.delete(file.toPath(), mustExist = false) }
    }

    private fun tags(vararg kv: Pair<String, String>) = kv.map { (k, v) -> MfTag(k, v) }

    @Test
    fun whatEachCategoryHas() {
        assertEquals("amenity=fuel", SearchCategory.FUEL.kindOf(tags("amenity" to "fuel")))
        assertNull(SearchCategory.FUEL.kindOf(tags("amenity" to "charging_station")))
        assertEquals("amenity=drinking_water", SearchCategory.WATER.kindOf(tags("amenity" to "drinking_water")))
        assertEquals("natural=spring", SearchCategory.WATER.kindOf(tags("natural" to "spring", "name" to "Ein")))
        // A spring that isn't for drinking isn't water to find; a well that is, is.
        assertNull(SearchCategory.WATER.kindOf(tags("natural" to "spring", "drinking_water" to "no")))
        assertEquals("man_made=water_well", SearchCategory.WATER.kindOf(tags("man_made" to "water_well", "drinking_water" to "yes")))
        assertEquals("amenity=toilets", SearchCategory.WATER.kindOf(tags("amenity" to "toilets", "drinking_water" to "yes")))
        assertNull(SearchCategory.WATER.kindOf(tags("man_made" to "water_well")))
        assertEquals("shop=bakery", SearchCategory.FOOD.kindOf(tags("shop" to "bakery")))
        assertEquals("amenity=cafe", SearchCategory.FOOD.kindOf(tags("amenity" to "cafe")))
        assertNull(SearchCategory.FOOD.kindOf(tags("amenity" to "bar")))
        assertEquals("tourism=caravan_site", SearchCategory.CAMPING.kindOf(tags("tourism" to "caravan_site")))
        assertNull(SearchCategory.CAMPING.kindOf(tags("tourism" to "hotel")))
        assertEquals("amenity=parking", SearchCategory.PARKING.kindOf(tags("amenity" to "parking")))
        assertEquals("amenity=toilets", SearchCategory.TOILETS.kindOf(tags("amenity" to "toilets")))
        assertEquals("tourism=viewpoint", SearchCategory.VIEWPOINTS.kindOf(tags("tourism" to "viewpoint")))
        assertEquals(SearchCategory.WATER, SearchCategory.of("water"))
        assertNull(SearchCategory.of("shoes"))
    }

    @Test
    fun theRequestAndTheAnswerReadBack() {
        val boxes = listOf(Categories.Box(32.0, 35.0, 32.1, 35.1), Categories.Box(-33.5, -70.7, -33.4, -70.6))
        val path = Categories.path(SearchCategory.WATER, boxes)
        assertEquals("/category/water/32.00000,35.00000,32.10000,35.10000;-33.50000,-70.70000,-33.40000,-70.60000", path)
        val parts = path.trim('/').split('/')
        assertEquals(SearchCategory.WATER to boxes, Categories.parse(parts[1], parts[2]))
        assertNull(Categories.parse("shoes", parts[2]))
        assertNull(Categories.parse("water", "32,35,31,36")) // south of its south
        assertNull(Categories.parse("water", "32,35,33"))
        assertNull(Categories.parse("water", ""))
        assertNull(Categories.parse("water", List(Categories.MAX_BOXES + 1) { "1,1,2,2" }.joinToString(";")))

        val places = listOf(
            CategoryPlace(32.0, 35.0, "amenity=fuel", "פז\ren\bPaz"),
            CategoryPlace(32.1, 35.1, "man_made=water_well", drinkable = true),
            CategoryPlace(32.2, 35.2, "tourism=viewpoint", "Mitzpe", ele = 512),
        )
        assertEquals(places, Categories.decode(Categories.encode(places)))
        assertEquals(emptyList(), Categories.decode(Categories.encode(emptyList())))
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun map(): MapsforgeFile {
        fileSystem.write(file.toPath()) { write(Base64.decode(WRITTEN)) }
        return MapsforgeFile(openTestFile(file))
    }

    private val everywhere = listOf(Categories.Box(31.99, 34.99, 32.03, 35.09))

    @Test
    fun theMapsPlacesAreRead() {
        val m = map()
        fun read(c: SearchCategory, boxes: List<Categories.Box> = everywhere) = Categories.read(listOf(m), c, boxes)

        val fuel = read(SearchCategory.FUEL).single()
        assertEquals("amenity=fuel", fuel.kind)
        assertEquals("Paz", SearchEngine.display(fuel.name!!, "en"))
        assertEquals("פז", SearchEngine.display(fuel.name!!, "he"))

        // The spring that isn't for drinking is left out; the well that is comes in, saying so.
        val water = read(SearchCategory.WATER).sortedBy { it.lon }
        assertEquals(listOf("amenity=drinking_water", "natural=spring", "man_made=water_well"), water.map { it.kind })
        assertEquals("Ein Good", water[1].name)
        assertTrue(water[2].drinkable)

        // The car park drawn as an area and as a point in it: once.
        val parking = read(SearchCategory.PARKING)
        assertEquals(1, parking.size, "$parking")
        assertTrue(abs(parking[0].lat - 32.011) < 0.002 && abs(parking[0].lon - 35.0015) < 0.002)

        // An area at its middle.
        val camp = read(SearchCategory.CAMPING).single()
        assertEquals("Chanyon", camp.name)
        assertTrue(abs(camp.lat - 32.0215) < 0.002 && abs(camp.lon - 35.052) < 0.003, "$camp")

        assertEquals(512, read(SearchCategory.VIEWPOINTS).single().ele)
        assertEquals("shop=bakery", read(SearchCategory.FOOD).single().kind)
        assertEquals(1, read(SearchCategory.TOILETS).size)

        // Only what's in the boxes.
        assertEquals(emptyList(), read(SearchCategory.FUEL, listOf(Categories.Box(32.002, 35.002, 32.03, 35.09))))
        assertEquals(1, read(SearchCategory.WATER, listOf(Categories.Box(32.0, 35.005, 32.0015, 35.015), Categories.Box(-1.0, -1.0, 1.0, 1.0))).size)
    }

    @Test
    fun theTileServiceAnswersWithThem() {
        map()
        val service = TileService().apply { setMaps(listOf(file)) }
        val answer = service.respond(Categories.path(SearchCategory.WATER, everywhere))
        assertNotNull(answer)
        assertEquals(3, Categories.decode(answer.bytes).size)
        assertNull(service.respond("/category/shoes/31.99,34.99,32.03,35.09"))
    }

    @Test
    fun resultsSayWhatTheyAre() {
        val c = SearchCategory.WATER
        val unnamed = Categories.hit(CategoryPlace(32.0, 35.0, "amenity=drinking_water", drinkable = true), c, "en", 0.0).result
        assertEquals("Drinking water", unnamed.name)
        assertEquals("", unnamed.detail)
        val well = Categories.hit(CategoryPlace(32.0, 35.0, "man_made=water_well", drinkable = true), c, "en", 0.0).result
        assertEquals("Well", well.name)
        assertEquals("Drinking water", well.detail)
        val view = Categories.hit(CategoryPlace(32.0, 35.0, "tourism=viewpoint", "Mitzpe\rhe\bמצפה", ele = 512), SearchCategory.VIEWPOINTS, "en", 0.0).result
        assertEquals("Mitzpe", view.name)
        assertEquals("Viewpoint · 512 m", view.detail)
        assertEquals("tourism=viewpoint", view.kind)
        I18n.apply("he")
        val fuel = Categories.hit(CategoryPlace(32.0, 35.0, "amenity=fuel", "פז\ren\bPaz"), SearchCategory.FUEL, "he", 0.0).result
        assertEquals("פז", fuel.name)
        assertEquals("תחנת דלק", fuel.detail)
        assertEquals("דלק", SearchCategory.FUEL.label)
    }

    /** A tile service with [places]: those in the request's boxes, and the requests it had. */
    private class Service(val places: List<CategoryPlace>) {
        val asked = ArrayList<String>()

        suspend fun answer(path: String): ByteArray? {
            asked += path
            val parts = path.trim('/').split('/')
            val (_, boxes) = Categories.parse(parts[1], parts[2]) ?: return null
            return Categories.encode(places.filter { p -> boxes.any { it.contains(p.lat, p.lon) } })
        }
    }

    /** [m] metres north (or south) and [e] east of [from], roughly. */
    private fun offset(from: GeoPoint, n: Double, e: Double) =
        GeoPoint(from.lat + n / 111_320.0, from.lon + e / (111_320.0 * kotlin.math.cos(from.lat * kotlin.math.PI / 180)))

    @Test
    fun nearbyLooksFurtherWhenItFindsTooFew() = runTest {
        val me = GeoPoint(32.0, 35.0)
        val close = List(3) { i -> CategoryPlace(offset(me, 500.0 * (i + 1), 0.0).lat, me.lon, "amenity=toilets") }
        val further = List(20) { i -> offset(me, 0.0, 3_000.0 + 50 * i).let { CategoryPlace(it.lat, it.lon, "amenity=toilets") } }
        val far = offset(me, 15_000.0, 0.0).let { CategoryPlace(it.lat, it.lon, "amenity=toilets") }
        val service = Service(close + further + far)
        val hits = Categories.near(SearchCategory.TOILETS, me, "en", service::answer)
        // 3 within 2 km: too few; 23 within 6 km: enough, so not as far as 20 km.
        assertEquals(2, service.asked.size)
        assertEquals(23, hits.size)
        assertEquals(hits.map { it.distanceM }.sorted(), hits.map { it.distanceM })
        assertTrue(abs(hits[0].distanceM - 500) < 5)

        // Plenty within 2 km: asked once.
        val busy = Service(List(15) { i -> CategoryPlace(offset(me, 100.0 * i, 0.0).lat, me.lon, "amenity=toilets") })
        assertEquals(15, Categories.near(SearchCategory.TOILETS, me, "en", busy::answer).size)
        assertEquals(1, busy.asked.size)

        // None anywhere: up to 20 km, then nothing; no maps (no answer): nothing.
        val none = Service(emptyList())
        assertEquals(emptyList(), Categories.near(SearchCategory.TOILETS, me, "en", none::answer))
        assertEquals(3, none.asked.size)
        assertEquals(emptyList(), Categories.near(SearchCategory.TOILETS, me, "en") { null })
    }

    @Test
    fun alongTheRouteAheadInOrder() = runTest {
        // 50 km east along 32°N.
        val start = GeoPoint(32.0, 35.0)
        val route = (0..50).map { offset(start, 0.0, 1_002.0 * it) } // pieces of just over 5 km
        fun at(alongM: Double, offM: Double, kind: String = "amenity=fuel", name: String? = null) =
            offset(start, offM, alongM).let { CategoryPlace(it.lat, it.lon, kind, name) }
        val places = listOf(
            at(30_000.0, 500.0, name = "B"),
            at(9_000.0, -300.0, name = "A"),
            at(20_000.0, 1_500.0, name = "Off for a hike"),
            at(45_000.0, 5_000.0, name = "Far off"),
            at(2_000.0, 0.0, name = "Behind"),
            // The same place in two pieces' boxes (at 25 km, where they meet): once.
            at(25_000.0, 100.0, name = "C"),
        )
        val hike = Service(places)
        val emitted = Categories.along(SearchCategory.FUEL, route, 5_000.0, Categories.bufferFor(drives = false), "en", hike::answer).toList()
        // 45 km ahead in pieces of 5 km, 8 a request: two requests, each one's places as they come.
        assertEquals(2, hike.asked.size)
        assertEquals(2, emitted.size)
        val hits = emitted.last()
        assertEquals(listOf("A", "C", "B"), hits.map { it.result.name })
        assertTrue(abs(hits[0].aheadM!! - 4_000) < 50, "${hits[0].aheadM}")
        assertTrue(abs(hits[0].offM!! - 300) < 10, "${hits[0].offM}")
        assertTrue(abs(hits[2].aheadM!! - 25_000) < 50)
        // The first request's: those in its first 40 km.
        assertEquals(listOf("A", "C", "B"), emitted.first().map { it.result.name })

        // A car's route looks 2 km off it.
        val car = Service(places)
        val driven = Categories.along(SearchCategory.FUEL, route, 0.0, Categories.bufferFor(drives = true), "en", car::answer).toList().last()
        assertEquals(listOf("Behind", "A", "Off for a hike", "C", "B"), driven.map { it.result.name })

        assertEquals(listOf(emptyList()), Categories.along(SearchCategory.FUEL, route.take(1), 0.0, 1_000.0, "en", car::answer).toList())
    }

    @Test
    fun theRouteInPieces() {
        val start = GeoPoint(32.0, 35.0)
        val route = (0..24).map { offset(start, 0.0, 510.0 * it) } // 12 km
        val cum = Categories.cumulative(route)
        assertTrue(cum.last() in 12_000.0..12_300.0, "${cum.last()}")
        val pieces = Categories.pieces(cum, 0.0)
        assertEquals(listOf(0 to 10, 10 to 20, 20 to 24), pieces)
        // From 6.2 km on: from the point before it.
        assertEquals(listOf(12 to 22, 22 to 24), Categories.pieces(cum, 6_200.0))
        // Past the end: the last leg.
        assertEquals(listOf(23 to 24), Categories.pieces(cum, 50_000.0))
        assertTrue(Geo.distance(route[10], route[20]) >= Categories.PIECE_M)
    }

    /**
     * With MAP_FILE=<a region's map>: prints what each category finds around a city's middle and in
     * the desert (Israel's map: Tel Aviv, Mitzpe Ramon), and how long it took; with ROUTE_FILE=<a
     * BRouter GeoJSON route> as well, along it, as a car's and a hike's. To look over (few checks).
     */
    @Test
    fun aRealMap() = runTest(timeout = kotlin.time.Duration.parse("10m")) {
        val path = testEnv("MAP_FILE") ?: return@runTest
        val service = TileService().apply { setMaps(listOf(path)) }
        val source: suspend (String) -> ByteArray? = { service.respond(it)?.bytes }
        fun show(h: CategoryHit) = "${h.result.name} (${h.result.detail}) ${app.maparound.shared.util.fixed(h.result.lat, 5)},${app.maparound.shared.util.fixed(h.result.lon, 5)} " +
            (h.aheadM?.let { "in ${(it / 100).toInt() / 10.0} km, ${h.offM!!.toInt()} m off" } ?: "${h.distanceM.toInt()} m")
        for ((where, at) in listOf("Tel Aviv" to GeoPoint(32.0809, 34.7806), "Mitzpe Ramon" to GeoPoint(30.6100, 34.8010))) {
            for (c in SearchCategory.entries) {
                val started = nowMillis()
                val hits = Categories.near(c, at, "en", source)
                val ms = nowMillis() - started
                println("CategoriesTest: $where ${c.id}: ${hits.size} in $ms ms; ${hits.take(3).joinToString("; ", transform = ::show)}")
                assertEquals(hits.map { it.distanceM }.sorted(), hits.map { it.distanceM })
            }
        }
        val file = testEnv("ROUTE_FILE") ?: return@runTest
        val geojson = openFile(file).use { it.source().buffer().readUtf8() }
        val feature = (Json.parseToJsonElement(geojson).jsonObject["features"] as JsonArray)[0].jsonObject
        val route = (feature["geometry"] as JsonObject)["coordinates"]!!.jsonArray.map { c ->
            GeoPoint(c.jsonArray[1].jsonPrimitive.double, c.jsonArray[0].jsonPrimitive.double)
        }
        println("CategoriesTest: route of ${route.size} points, ${Categories.cumulative(route).last().toInt()} m")
        for (c in listOf(SearchCategory.FUEL, SearchCategory.WATER, SearchCategory.TOILETS, SearchCategory.VIEWPOINTS)) {
            for (drives in listOf(true, false)) {
                val started = nowMillis()
                var batches = 0
                var first = 0L
                var hits = emptyList<CategoryHit>()
                Categories.along(c, route, 0.0, Categories.bufferFor(drives), "en", source).collect {
                    if (batches++ == 0) first = nowMillis() - started
                    hits = it
                }
                val ms = nowMillis() - started
                println(
                    "CategoriesTest: along ${c.id} (${if (drives) "car" else "hike"}): ${hits.size} in $ms ms, first of $batches batches in $first ms; " +
                        hits.take(4).joinToString("; ", transform = ::show),
                )
                assertEquals(hits.map { it.aheadM }.sortedBy { it }, hits.map { it.aheadM })
            }
        }
    }

    companion object {
        /**
         * my-pipeline's map writer (mapsforge 0.25, its tag-mapping.xml and tag-transform.xml) for
         * a few places near 32°N 35°E: a fuel station (פז, Paz), drinking water, a spring not for
         * drinking (Ein Bad) and one that is (Ein Good), a well with drinking water, toilets, a
         * viewpoint (Mitzpe, 512 m), a bakery (Lechem), a bench, a car park drawn as an area with a
         * point in it, a camp site area (Chanyon) and a road.
         */
        const val WRITTEN =
            "bWFwc2ZvcmdlIGJpbmFyeSBPU00AAAGgAAAABQAAAAAAAASJAAABooeqSZkB6CDwAhXnsAHovTACF25QAQAITWVyY2F0b3J8AehvDwIWqwAIEW" +
            "VuLG5sLGZyLGRlLGl0LGVzEE1hcEFyb3VuZCBtYXBzIDMbbWFwc2ZvcmdlLW1hcC13cml0ZXItMC4yNS4wAAsMYW1lbml0eT1mdWVsEXRvdXJp" +
            "c209dmlld3BvaW50FmFtZW5pdHk9ZHJpbmtpbmdfd2F0ZXIObmF0dXJhbD1zcHJpbmcNYW1lbml0eT1iZW5jaA9hbWVuaXR5PXBhcmtpbmcPYW" +
            "1lbml0eT10b2lsZXRzC3Nob3A9YmFrZXJ5E21hbl9tYWRlPXdhdGVyX3dlbGwSZHJpbmtpbmdfd2F0ZXI9eWVzEWRyaW5raW5nX3dhdGVyPW5v" +
            "AAMPaGlnaHdheT1wcmltYXJ5D2FtZW5pdHk9cGFya2luZxF0b3VyaXNtPWNhbXBfc2l0ZQMFAAcAAAAAAAABuAAAAAAAAAAFCggLAAAAAAAAAb" +
            "0AAAAAAAAAVw4MFQAAAAAAAAIUAAAAAAAAAnUAAAAABQAAAAAFAAEAAAMAAAAw9qBP8fULUQCAC9ek15YNZW4IUGF6j5lPgcQMUQIAhvJO0coP" +
            "UQGgBk1pdHpwZYAEGAADUQCABFJvYWQBAv7HT+nOC7DqAZC/BQAAAABLAAAAAEsAAAAASwAAAABLAAAAAEsAAAAASwAAAACDAAAAALEAAAAA3g" +
            "AAAAEqAAAAAVUAAAABlQAAAAHZAAAAAh0AAAACSgAAAAABAQAAAAAAAAAAAAAAAAAACdr6QKikAVEFABkAAVEBAAEF8vJAqa0B0U8AAN1U0Q8A" +
            "AN0UAAAAAAABAAAAAAAAAAAAAAAAAAAAGAAIUQEAAQXDgkHUQdEPAACDBtFPAACDRgABAAAAAAAAAAAAAAAAAAAAAAAAABcAB1EAgARSb2FkAQ" +
            "L6kkG6yADPIe7kAAACAAAAAAAAAAAAAAAAAAAAAAAAAB/MAFECgAdDaGFueW9uAQWydJ4cuBcAAKAfuFcAAKBfFgP4UQCABFJvYWQBArjyQNRB" +
            "qTr9rgEAAQAAAAAAAAAAAAAAAAAAAAAAAAAVfABRAIAEUm9hZAECnHnUQfIr1YMBAQEAAAAAAAAAAAAAAAAAAAAAAAAUi3/MmAFRAIAL16TXlg" +
            "1lbghQYXoWADBRAIAEUm9hZAECk+ZAxPEA9xPlOwEBAAABAAAAAAAAAAAAAAAAAAAAGKR3hztRAgC7b5eJAVIDCoAHRWluIEJhZBYfgFEAgARS" +
            "b2FkAQKq00DUQao6/K4BAAEAAAEAAQAAAAAAAAAAAAAAAAAZ02fSK1EDgAhFaW4gR29vZOxf4vkAUggJABXAAFEAgARSb2FkAQKNWtRBwRvE0g" +
            "ABAAAAAAAAAAAAAQAAAAAAAAAAABibUK7qAFEBoAZNaXR6cGWABINYnhxRBgAAAAAAAAAAAAAAAgAAAAAAAAAAABa0SOkMUQeABkxlY2hlbctA" +
            "+doAUQQA"
    }
}
