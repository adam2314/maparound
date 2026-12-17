// In BRouter's package: the way tags along a track (MessageData) are package-private.
package btools.router

import app.maparound.routing.GeoPoint
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The Jeep profile (jeep.brf) prefers dirt: on real routing data, its routes run on more dirt than
 * the car's. Runs only with BRouter data: set BROUTER_SEGMENTS to a folder with E35_N30.rd5.
 */
class JeepProfileTest {
    private val segments = System.getenv("BROUTER_SEGMENTS")?.let(::File)
    private val profiles = File("src/main/assets/brouter/profiles2")

    /** Metres and the share of them on dirt (a track or highway=road, or an unpaved surface). */
    private fun route(from: GeoPoint, to: GeoPoint, profile: String): Triple<Double, Double, Int> {
        val rc = RoutingContext()
        rc.localFunction = File(profiles, "$profile.brf").absolutePath
        val nodes = listOf(from, to).mapIndexed { i, p ->
            OsmNodeNamed().apply {
                name = if (i == 0) "from" else "to"
                ilon = ((p.lon + 180.0) * 1_000_000.0 + 0.5).toInt()
                ilat = ((p.lat + 90.0) * 1_000_000.0 + 0.5).toInt()
            }
        }
        val engine = RoutingEngine(null, null, segments, nodes, rc)
        engine.quite = true
        engine.doRun(60_000)
        engine.errorMessage?.let { throw AssertionError("$profile: $it") }
        val track = engine.foundTrack!!
        var total = 0.0
        var dirt = 0.0
        for (i in 1 until track.nodes.size) {
            val a = track.nodes[i - 1]
            val b = track.nodes[i]
            val d = a.calcDistance(b).toDouble()
            total += d
            val tags = b.message?.wayKeyValues.orEmpty()
            val unpaved = Regex("surface=(unpaved|gravel|ground|dirt|grass|compacted|sand|pebblestone|fine_gravel|earth|mud|clay|rock|stone)").containsMatchIn(tags)
            val paved = Regex("surface=(asphalt|paved|concrete|paving_stones|sett)").containsMatchIn(tags)
            val track = Regex("highway=(track|road)\\b").containsMatchIn(tags)
            if (unpaved || (track && !paved)) dirt += d
        }
        return Triple(total, dirt / total, track.totalSeconds.toInt())
    }

    @Test
    fun jeepTakesMoreDirtThanTheCar() {
        assumeTrue(segments != null && File(segments, "E35_N30.rd5").isFile)
        val trips = listOf(
            "Arad → Ein Gedi" to (GeoPoint(31.2589, 35.2128) to GeoPoint(31.4615, 35.3880)),
            "Katzrin → Ein Gev" to (GeoPoint(32.9925, 35.6905) to GeoPoint(32.7840, 35.6420)),
            "Ma'ale Adumim → Jericho" to (GeoPoint(31.7770, 35.2980) to GeoPoint(31.8570, 35.4600)),
            "Beit She'an → Afula" to (GeoPoint(32.4973, 35.4986) to GeoPoint(32.6078, 35.2890)),
            "Dimona → Arad" to (GeoPoint(31.0700, 35.0330) to GeoPoint(31.2589, 35.2128)),
            "Jerusalem → Ariel" to (GeoPoint(31.7889, 35.2033) to GeoPoint(32.1056, 35.1700)),
        )
        var more = 0
        for ((name, ends) in trips) {
            val (car, jeep) = try {
                route(ends.first, ends.second, "car-vario") to route(ends.first, ends.second, "jeep")
            } catch (e: AssertionError) {
                println("$name: ${e.message}")
                continue
            }
            println(
                "$name: car ${(car.first / 1000).fmt()} km ${car.third / 60} min, dirt ${(car.second * 100).toInt()}%; " +
                    "jeep ${(jeep.first / 1000).fmt()} km ${jeep.third / 60} min, dirt ${(jeep.second * 100).toInt()}%",
            )
            if (jeep.second > car.second + 0.05) more++
        }
        assertTrue("the jeep took more dirt on $more of ${trips.size} trips", more >= 3)
    }

    private fun Double.fmt() = String.format("%.1f", this)
}
