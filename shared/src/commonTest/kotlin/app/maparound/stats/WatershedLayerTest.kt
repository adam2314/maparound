package app.maparound.stats

import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.three.TileId
import app.maparound.tools.Watersheds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sinh
import kotlin.test.Test

class WatershedLayerTest {
    @Test
    fun tilesAreKeptTheLatestLast() = runTest {
        val asked = ArrayList<TileId>()
        val layer = WatershedLayer(keep = 2) { t -> asked += t; ShortArray(256 * 256) }
        val a = TileId(10, 1, 1)
        val b = TileId(10, 2, 1)
        val c = TileId(10, 3, 1)
        layer.tile(a)
        layer.tile(b)
        layer.tile(a) // kept: not asked again, and now the latest
        layer.tile(c) // b goes
        layer.tile(a)
        layer.tile(b)
        assertEquals(listOf(a, b, c, b), asked)
        assertEquals(2, layer.kept)
    }

    @Test
    fun aTileThatDoesntComeIsAskedForAgain() = runTest {
        var n = 0
        val layer = WatershedLayer { n++; null }
        val t = TileId(10, 1, 1)
        assertNull(layer.tile(t))
        assertNull(layer.tile(t))
        assertEquals(2, n)
    }

    @Test
    fun noTerrainNoWatersheds() = runTest {
        val area = WatershedArea.forView(GeoBounds(31.5, 35.1, 31.6, 35.25), 10.0)!!
        val states = ArrayList<WatershedState>()
        assertNull(WatershedLayer { null }.work(area) { states += it })
        // All the tiles asked for, the context's and the area's.
        val total = area.context!!.tiles.size + area.tiles.size
        assertEquals(WatershedState.Working(total, total), states.last())
    }

    /** Heights of a valley running south down 35.2° E, as a decoded tile: a pixel's centre's. */
    private fun valley(t: TileId): ShortArray {
        val world = 256.0 * (1 shl t.z)
        return ShortArray(256 * 256) { i ->
            val lon = (t.x * 256 + i % 256 + 0.5) / world * 360 - 180
            val y = (t.y * 256 + i / 256 + 0.5) / world
            val lat = atan(sinh(PI * (1 - 2 * y))) * 180 / PI
            (200 + (lat - 31.4) * 1500 + abs(lon - 35.2) * 4000).toInt().toShort()
        }
    }

    @Test
    fun theMapGetsPartsAndDivides() = runTest {
        val area = WatershedArea.forView(GeoBounds(31.5, 35.05, 31.65, 35.35), 10.0)!!
        val w = WatershedLayer(fetch = { valley(it) }).work(area)!!
        assertTrue(w.parts.isNotEmpty())
        val json = Json.parseToJsonElement(WatershedLayer.geoJson(w)).jsonObject
        val features = json["features"]!!.jsonArray.map { it.jsonObject }
        val parts = features.filter { it["properties"]!!.jsonObject["role"]!!.jsonPrimitive.content == "part" }
        val divides = features.filter { it["properties"]!!.jsonObject["role"]!!.jsonPrimitive.content == "divide" }
        assertEquals(w.parts.size, parts.size)
        assertEquals(w.divides.size, divides.size)
        for (p in parts) {
            val props = p["properties"]!!.jsonObject
            assertTrue(props["c"]!!.jsonPrimitive.int in 0 until Watersheds.COLOURS)
            assertEquals("Polygon", p["geometry"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        }
        for (d in divides) assertTrue(d["properties"]!!.jsonObject["w"]!!.jsonPrimitive.int in 1..Watersheds.MAIN)
        // A tap in a basin opens its card, keyed at a point in it on its own stream.
        val part = w.parts.first { it.tapAt != null }
        val inside = part.tapAt!!
        assertEquals(part.id, WatershedLayer.partAt(w, inside)?.id)
        assertEquals(Basins.key(inside), WatershedLayer.tapKey(w, inside))
        // Off the basins (far away): nothing.
        assertNull(WatershedLayer.tapKey(w, app.maparound.routing.GeoPoint(10.0, 10.0)))
        // Positions to five decimals.
        val first = parts.first()["geometry"]!!.jsonObject["coordinates"]!!.jsonArray[0].jsonArray[0].jsonArray
        for (v in first) {
            val s = v.jsonPrimitive.content
            assertTrue(s, s.substringAfter('.', "").length <= 5)
        }
    }
}
