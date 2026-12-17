package app.maparound.stats

import app.maparound.map.maplibre.TileService
import app.maparound.shared.mapsforge.MfData
import app.maparound.shared.mapsforge.MfPoi
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.testEnv
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/** A picked line further out than the transit tiles have it: read from its map. */
class TransitShapeTest {
    private fun way(mode: String, ids: String, vararg c: Double) =
        MfWay(5, listOf(MfTag("pt", mode), MfTag("pt_ids", ids)), listOf(c), null, null)

    private fun stop(name: String, ids: String, lat: Double, lon: Double) =
        MfPoi(lat, lon, 5, listOf(MfTag("pt_stop", "bus"), MfTag("pt_name", name), MfTag("pt_ids", ids)))

    private fun features(json: String): List<JsonObject> =
        Json.parseToJsonElement(json).jsonObject.getValue("features").jsonArray.map { it.jsonObject }

    private fun ways(json: String) = features(json).first().getValue("geometry").jsonObject.getValue("coordinates").jsonArray
        .map { w -> w.jsonArray.map { p -> p.jsonArray.map { it.jsonPrimitive.double } } }

    private fun stops(json: String) = features(json).drop(1).map { it.getValue("properties").jsonObject["pt_name"]?.jsonPrimitive?.content }

    @Test
    fun itsRequest() {
        val path = TransitShape.path("asia__israel-and-palestine", "2s", listOf(32.0, 34.7, 32.1, 34.9))
        assertEquals("/transitline/asia__israel-and-palestine/2s/32.0,34.7,32.1,34.9", path)
        val parts = path.trim('/').split('/')
        val (map, id, box) = assertNotNull(TransitShape.parse(parts[1], parts[2], parts[3]))
        assertEquals("asia__israel-and-palestine" to "2s", map to id)
        assertEquals(listOf(32.0, 34.7, 32.1, 34.9), box.toList())
        assertNull(TransitShape.parse("m", "1", "32.1,34.7,32.0,34.9"))
        assertNull(TransitShape.parse("m", "1", "32,34.7"))
        assertNull(TransitShape.parse("..", "1", "32.0,34.7,32.1,34.9"))
        assertNull(TransitShape.parse("m", "", "32.0,34.7,32.1,34.9"))
    }

    @Test
    fun theLinesBusWaysAndStops() {
        val ways = MfData(
            emptyList(),
            listOf(
                way("bus", "a;b;c", 32.0, 34.7, 32.001, 34.701),
                // A line id the map writer would have taken for a number: with a ";" after it.
                way("bus", "b;", 32.001, 34.701, 32.0020004, 34.7020006),
                way("bus", "bb;c", 33.0, 35.0, 33.1, 35.1),
                // Trains are in the tiles from zoom 7: not read again.
                way("train", "b", 31.0, 34.0, 31.1, 34.1),
            ),
            false,
        )
        val at = MfData(
            listOf(
                stop("Central", "a;b", 32.0005, 34.7005),
                stop("Other", "c", 32.0006, 34.7006),
                MfPoi(32.0007, 34.7007, 5, listOf(MfTag("amenity", "cafe"), MfTag("name", "Kafe"), MfTag("pt_ids", "b"))),
            ),
            emptyList(),
            false,
        )
        val json = assertNotNull(TransitShape.of(ways, at, "b"))
        // Longitude first, to 1e-5 degrees.
        assertEquals(listOf(listOf(listOf(34.7, 32.0), listOf(34.701, 32.001)), listOf(listOf(34.701, 32.001), listOf(34.70200, 32.002))), ways(json))
        assertEquals(listOf("Central"), stops(json))
        // Without the stops (a line across a country), and a line it hasn't.
        assertEquals(emptyList(), stops(assertNotNull(TransitShape.of(ways, null, "b"))))
        assertNull(TransitShape.of(ways, at, "z"))
    }

    /**
     * A real map of MapAround's with public transport (TRANSIT_MAP=<israel-and-palestine.map>, its
     * side file beside it): a city line and the longest, Haifa–Eilat, with their stops, read by the
     * tile service.
     */
    @Test
    fun aRealMap() {
        val path = testEnv("TRANSIT_MAP") ?: return
        val name = path.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".map")
        val service = TileService().apply { setMaps(listOf(path)) }
        // Line 16 in Beit Shemesh, and 991 Haifa–Eilat (side file ids, their boxes).
        for ((id, box) in listOf("6p" to listOf(31.7018, 34.97593, 31.74838, 35.00187), "fl" to listOf(29.55673, 34.76347, 32.79611, 35.31025))) {
            val started = TimeSource.Monotonic.markNow()
            val r = assertNotNull(service.respond(TransitShape.path(name, id, box)), id)
            val json = r.bytes.decodeToString()
            println("Line $id: ${ways(json).size} ways, ${stops(json).size} stops, ${json.length / 1024} KB in ${started.elapsedNow()}")
            assertTrue(ways(json).isNotEmpty() && stops(json).isNotEmpty(), id)
        }
        assertNull(service.respond(TransitShape.path("no-such-map", "6p", listOf(31.7, 34.9, 31.8, 35.0))))
    }
}
