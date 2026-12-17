package app.maparound.routing

import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.openFile
import app.maparound.shared.testEnv
import app.maparound.shared.util.nowMillis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.buffer
import okio.use
import kotlin.test.Test
import kotlin.test.assertTrue

class RoadNamesRealMapTest {
    /**
     * Runs with MAP_FILE=<path to a .map> (CI: Liechtenstein): probes laid along the named streets
     * around a point (ROADS_AT="lat,lon", else the map's middle), as a route along them would make,
     * find those streets.
     */
    @Test
    fun probesAlongNamedStreetsFindThem() {
        val path = testEnv("MAP_FILE") ?: return
        val handle = openFile(path)
        try {
            val map = MapsforgeFile(handle)
            val h = map.header
            val at = testEnv("ROADS_AT")?.split(',')?.map { it.trim().toDouble() }
            val lat = at?.get(0) ?: ((h.minLat + h.maxLat) / 2)
            val lon = at?.get(1) ?: ((h.minLon + h.maxLon) / 2)
            val d = 0.01
            val streets = map.readArea(17, lat - d, lon - d, lat + d, lon + d, MfSelector.ROADS).ways
                .filter { w -> w.tags.any { it.key == "name" } && w.rings.size == 1 }
                .mapNotNull { w -> along(w.rings[0])?.let { w to it } }
                .distinctBy { (w, _) -> w.tags.first { it.key == "name" }.value }
                .take(150)
            if (streets.isEmpty()) return
            val started = nowMillis()
            val found = RoadNames.read(listOf(map), streets.map { RoadNames.Probe(it.second) })
            val ms = nowMillis() - started
            val right = streets.zip(found).count { (s, r) -> r?.name == s.first.tags.first { it.key == "name" }.value }
            println("RoadNamesRealMapTest: $right of ${streets.size} streets found in $ms ms")
            assertTrue(right >= streets.size * 0.85, "$right of ${streets.size}")
        } finally {
            handle.close()
        }
    }

    /**
     * With ROUTE_FILE=<a BRouter GeoJSON route asked for with timode=2> as well: prints each turn
     * of the route with the road found for it, to look over (no checks). With DRIVES=1, as a car's
     * route: with the exits' signs, and the lanes before each turn.
     */
    @Test
    fun turnsOfARouteFile() {
        val path = testEnv("MAP_FILE") ?: return
        val file = testEnv("ROUTE_FILE") ?: return
        val geojson = openFile(file).use { it.source().buffer().readUtf8() }
        val feature = (Json.parseToJsonElement(geojson).jsonObject["features"] as JsonArray)[0].jsonObject
        val points = (feature["geometry"] as JsonObject)["coordinates"]!!.jsonArray.map { c ->
            GeoPoint(c.jsonArray[1].jsonPrimitive.double, c.jsonArray[0].jsonPrimitive.double)
        }
        val turns = Guidance.maneuvers(points, Guidance.brouterHints(geojson), listOf(points.first(), points.last()))
        val drives = testEnv("DRIVES") == "1"
        val probes = RoadNames.probes(points, turns, drives)
        val handle = openFile(path)
        try {
            val started = nowMillis()
            val roads = RoadNames.read(listOf(MapsforgeFile(handle)), probes.map { it.second })
            println("RoadNamesRealMapTest: ${probes.size} probes read in ${nowMillis() - started} ms")
            val found = probes.zip(roads)
            val byIndex = found.filter { !it.first.second.before }.associate { it.first.first to it.second }
            val before = found.filter { it.first.second.before }.associate { it.first.first to it.second }
            val cum = Guidance.cumulative(points)
            for (m in turns) {
                val r = byIndex[m.index]
                val lanes = LaneGuide.forTurn(before[m.index]?.lanes, m.turn)?.takeIf { it.useful }
                val strip = lanes?.lanes?.joinToString(" | ") { l -> l.directions.joinToString(";") + if (l.take) "*" else "" }
                println("RoadNamesRealMapTest: ${(cum[m.index] / 100).toInt() / 10.0} km  " +
                    Guidance.instruction(m, RoadNames.label(r, "en"), RoadNames.sign(r)) +
                    (strip?.let { "   lanes: $it (${LaneGuide.said(lanes) ?: "-"}, on ${before[m.index]?.highway})" } ?: "") +
                    (before[m.index]?.let { "   before: ${it.highway} ${it.lanes}" } ?: "") +
                    "   [$r]")
            }
        } finally {
            handle.close()
        }
    }

    /** Points 3 to 60 m along a way's line, every 8 m, when it is that long. */
    private fun along(line: DoubleArray): List<GeoPoint>? {
        val pts = (line.indices step 2).map { GeoPoint(line[it], line[it + 1]) }
        val cum = Guidance.cumulative(pts)
        if (cum.last() < 70.0) return null
        return (0..7).map { i ->
            val a = 3.0 + i * 8.0
            val k = cum.indexOfFirst { it >= a }.coerceAtLeast(1)
            val t = (a - cum[k - 1]) / (cum[k] - cum[k - 1]).coerceAtLeast(1e-9)
            GeoPoint(pts[k - 1].lat + t * (pts[k].lat - pts[k - 1].lat), pts[k - 1].lon + t * (pts[k].lon - pts[k - 1].lon))
        }
    }
}
