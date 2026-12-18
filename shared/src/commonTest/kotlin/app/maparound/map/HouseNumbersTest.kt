package app.maparound.map

import app.maparound.shared.mapsforge.MfData
import app.maparound.shared.mapsforge.MfPoi
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.testEnv
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HouseNumbersTest {
    private val lat = 32.08
    private val lon = 34.78

    /** A point [north] and [east] metres from (lat, lon); a building's when it has a [height]. */
    private fun at(north: Double, east: Double, number: String, height: Float = 0f) =
        HouseNumber(lat + north / 111_320.0, lon + east / (111_320.0 * cos(lat * PI / 180)), number, height)

    private fun metres(h: HouseNumber, fromLat: Double = lat, fromLon: Double = lon) =
        hypot((h.lat - fromLat) * 111_320.0, (h.lon - fromLon) * 111_320.0 * cos(fromLat * PI / 180))

    @Test
    fun theNearestWithinReachNearestFirst() {
        val all = listOf(at(40.0, 0.0, "12"), at(0.0, 10.0, "7"), at(-25.0, -5.0, "9"), at(0.0, 90.0, "30"))
        assertEquals(listOf("7", "9", "12"), HouseNumbers.pick(all, lat, lon, 60.0, 8).map { it.number })
        assertEquals(listOf("7", "9"), HouseNumbers.pick(all, lat, lon, 60.0, 2).map { it.number })
        assertTrue(HouseNumbers.pick(all, lat, lon, 5.0, 8).isEmpty())
    }

    @Test
    fun aheadOfUsNavigating() {
        // Going north: 7 is beside us (too close), 12 and 14 ahead, 9 behind, 30 off to the east.
        val all = listOf(at(40.0, 0.0, "12"), at(0.0, 10.0, "7"), at(-25.0, -5.0, "9"), at(10.0, 90.0, "30"), at(80.0, 20.0, "14"))
        assertEquals(listOf("12", "14"), HouseNumbers.pick(all, lat, lon, 120.0, 4, heading = 0.0, fromM = 15.0).map { it.number })
        // Going east, past north (359° and 1° are the same way).
        assertEquals(listOf("30"), HouseNumbers.pick(all, lat, lon, 120.0, 4, heading = 90.0, fromM = 15.0).map { it.number })
        assertEquals(listOf("12", "14"), HouseNumbers.pick(all, lat, lon, 120.0, 4, heading = 359.0, fromM = 15.0).map { it.number })
    }

    @Test
    fun clearOfOurMarkerOnTheMap() {
        // Navigation's map at 40 km/h in Tel Aviv: MapLibre's 15, about 2 m a dp, tilted 55°.
        val view = AheadView.of(15.0, lat, 55.0)
        assertEquals(2.03, view.metresPerDp, 0.01)
        // Straight ahead: 40 m shows 11 dp up (under our marker), 150 m 42 dp up (clear of it).
        assertEquals(11.3, view.dpFrom(40.0, 0.0), 0.1)
        val all = listOf(at(40.0, 0.0, "12"), at(150.0, 0.0, "40"), at(60.0, 70.0, "31"), at(320.0, 0.0, "80"))
        // 31 is 70 m to the side and 60 m on: 39 dp off, clear; 80 is past the reach (150 dp up is
        // 530 m, but at most 300).
        assertEquals(HouseNumbers.AHEAD_MAX_M, view.reachM)
        assertEquals(listOf("31", "40"), HouseNumbers.pick(all, lat, lon, view.reachM, 4, heading = 0.0, fromM = 15.0, view = view).map { it.number })
    }

    @Test
    fun aBuildingAndItsAddressPointAreOneNumber() {
        // The same number 6 m apart is one; on the next street (50 m on) it's another house.
        val all = listOf(at(10.0, 0.0, "4"), at(14.0, 4.0, "4"), at(10.0, 50.0, "4"))
        assertEquals(2, HouseNumbers.pick(all, lat, lon, 60.0, 8).size)
        // The building's, where the address point is nearer: the number stands on it, in the point's place.
        val building = at(16.0, 0.0, "4", height = 12f)
        val six = at(30.0, 0.0, "6")
        assertEquals(listOf(building, six), HouseNumbers.pick(listOf(all[0], building, all[2], six), lat, lon, 60.0, 2))
    }

    @Test
    fun numbersOfPointsAndOutlines() {
        val number = MfTag("addr:housenumber", "12א")
        val square = doubleArrayOf(1.0, 1.0, 1.0, 2.0, 2.0, 2.0, 2.0, 1.0, 1.0, 1.0) // closed: its first point again
        val data = MfData(
            pois = listOf(MfPoi(5.0, 6.0, 5, listOf(number)), MfPoi(7.0, 8.0, 5, listOf(MfTag("name", "A café")))),
            ways = listOf(
                MfWay(5, listOf(MfTag("building", "yes"), number), listOf(square), null, null),
                MfWay(5, listOf(MfTag("building", "apartments"), MfTag("addr:housenumber", "3")), listOf(square), 1.2, 1.3),
                MfWay(5, listOf(MfTag("building", "yes")), listOf(square), null, null),
                MfWay(5, listOf(MfTag("amenity", "parking"), MfTag("addr:housenumber", "5")), listOf(square), 1.4, 1.4),
            ),
            isWater = false,
        )
        assertEquals(
            listOf(HouseNumber(5.0, 6.0, "12א"), HouseNumber(1.5, 1.5, "12א", 7f), HouseNumber(1.2, 1.3, "3", 12f), HouseNumber(1.4, 1.4, "5")),
            HouseNumbers.from(data),
        )
    }

    /**
     * A real map (HOUSE_MAP=<a .map file>, HOUSE_AT=<lat,lon> where it has addresses, e.g.
     * MapAround's Monaco at 43.7384,7.4246): numbers round the place, nearest first, within reach.
     */
    @Test
    fun aRealMap() {
        val path = testEnv("HOUSE_MAP") ?: return
        val (pLat, pLon) = testEnv("HOUSE_AT")!!.split(',').map { it.trim().toDouble() }
        val numbers = HouseNumbers(listOf(path))
        try {
            val near = numbers.near(pLat, pLon)
            println("House numbers round $pLat,$pLon: " + near.joinToString { "${it.number} (${metres(it, pLat, pLon).toInt()} m)" })
            assertTrue(near.isNotEmpty())
            assertTrue(near.size <= HouseNumbers.MAX)
            val d = near.map { metres(it, pLat, pLon) }
            assertTrue(d.all { it <= HouseNumbers.RADIUS_M }, d.toString())
            assertEquals(d.sorted(), d)
            // A few metres on: read from what's read already, the same way.
            assertTrue(numbers.near(pLat + 0.00005, pLon).isNotEmpty())
            // Going north on navigation's map at 40 km/h: clear of our marker.
            val t = kotlin.time.TimeSource.Monotonic.markNow()
            val onMap = HouseNumbers(listOf(path)).let { try { it.ahead(pLat, pLon, 0.0, AheadView.of(15.0, pLat, 55.0)) } finally { it.close() } }
            println("Ahead on the map going north, read in ${t.elapsedNow()}: " + onMap.joinToString { "${it.number} (${metres(it, pLat, pLon).toInt()} m)" })
            // Going north: those ahead.
            val ahead = numbers.ahead(pLat, pLon, 0.0)
            println("Ahead going north: " + ahead.joinToString { "${it.number} (${metres(it, pLat, pLon).toInt()} m)" })
            assertTrue(ahead.all { it.lat > pLat && metres(it, pLat, pLon) in HouseNumbers.AHEAD_FROM_M..HouseNumbers.AHEAD_M })
        } finally {
            numbers.close()
        }
    }
}
