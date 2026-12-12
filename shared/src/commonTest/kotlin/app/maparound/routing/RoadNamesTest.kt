package app.maparound.routing

import app.maparound.i18n.I18n
import app.maparound.i18n.Language
import app.maparound.sensors.GeoFix
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.util.nowMillis
import app.maparound.shared.util.toRadians
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RoadNamesTest {
    private val metresPerDegree = 111_195.0

    /** [north] and [east] metres from a point in Haifa. */
    private fun at(north: Double, east: Double) =
        GeoPoint(32.8 + north / metresPerDegree, 35.0 + east / (metresPerDegree * cos(toRadians(32.8))))

    private fun line(vararg ne: Pair<Double, Double>) = DoubleArray(ne.size * 2).also { a ->
        ne.forEachIndexed { i, (n, e) -> at(n, e).let { a[i * 2] = it.lat; a[i * 2 + 1] = it.lon } }
    }

    private fun way(highway: String, ring: DoubleArray, name: String? = null, ref: String? = null) = MfWay(
        5,
        listOfNotNull(MfTag("highway", highway), name?.let { MfTag("name", it) }, ref?.let { MfTag("ref", it) }),
        listOf(ring), null, null,
    )

    /** 200 m north, then 200 m east: a point every 10 m, the corner at index 20. */
    private val route = (0..20).map { at(it * 10.0, 0.0) } + (1..20).map { at(200.0, it * 10.0) }
    private val corner = Maneuver(20, Turn.RIGHT)

    /** The streets along the route, and one crossing it at the corner. */
    private val northStreet = way("residential", line(-50.0 to 0.0, 200.0 to 0.0), "North Street")
    private val eastStreet = way("residential", line(200.0 to -50.0, 200.0 to 300.0), "East Street")
    private val crossing = way("residential", line(150.0 to 100.0, 250.0 to 100.0), "Cross Street")

    private fun probeOf(maneuvers: List<Maneuver>, points: List<GeoPoint> = route) = RoadNames.probes(points, maneuvers)

    @AfterTest fun tearDown() = I18n.apply("en")

    @Test fun theRoadTurnedOntoIsNamed() {
        val probes = probeOf(listOf(corner, Maneuver(route.lastIndex, Turn.ARRIVE)))
        assertEquals(listOf(20), probes.map { it.first }) // the arrival gets none
        val road = RoadNames.match(probes[0].second, listOf(northStreet, eastStreet, crossing))
        assertEquals("East Street", road?.name)
    }

    @Test fun thePavementBesideTheStreetIsNotTheStreet() {
        val pavement = way("footway", line(207.0 to -50.0, 207.0 to 300.0), "Pavement")
        val probe = probeOf(listOf(corner)).single().second
        assertEquals("East Street", RoadNames.match(probe, listOf(pavement, eastStreet))?.name)
        // On a road without a name beside a named one: no name, not the neighbour's.
        val service = way("service", line(200.0 to -50.0, 200.0 to 300.0))
        val beside = way("primary", line(210.0 to -50.0, 210.0 to 300.0), "Main Road")
        val found = RoadNames.match(probe, listOf(beside, service))
        assertEquals(RoadName(null, null, "service"), found)
        assertNull(RoadNames.label(found))
    }

    @Test fun roadsAcrossTheRouteOrFarAwayDoNotCount() {
        val probe = probeOf(listOf(corner)).single().second
        val across = way("residential", line(150.0 to 50.0, 250.0 to 50.0), "Across")
        val far = way("residential", line(260.0 to -50.0, 260.0 to 300.0), "Far Street")
        assertNull(RoadNames.match(probe, listOf(across, far)))
    }

    @Test fun theRouteMayGoAgainstTheWaysDrawing() {
        val drawnBackwards = way("residential", line(200.0 to 300.0, 200.0 to -50.0), "East Street")
        assertEquals("East Street", RoadNames.match(probeOf(listOf(corner)).single().second, listOf(drawnBackwards))?.name)
    }

    @Test fun aRoundaboutsRoadOutIsTheOneTurnedOnto() {
        // From the south into a roundabout (20 m round, its middle 200 m north), out to the east.
        val r = 20.0
        fun onRing(deg: Double) = (200.0 - r * cos(deg * PI / 180)) to (r * sin(deg * PI / 180))
        val ring = line(*(0..36).map { onRing(it * 10.0) }.toTypedArray())
        val roundabout = way("primary", ring, "Kikar")
        val out = way("secondary", line(200.0 to r, 200.0 to 400.0), "Exit Road")
        val into = way("secondary", line(0.0 to 0.0, 180.0 to 0.0), "Way In")
        // Counter-clockwise (right-hand traffic) from the south to the east: a quarter of the way round.
        val points = (0..18).map { at(it * 10.0, 0.0) } +
            (1..9).map { onRing(it * 10.0).let { (n, e) -> at(n, e) } } +
            (1..20).map { at(200.0, r + it * 10.0) }
        val enter = Maneuver(18, Turn.ROUNDABOUT, exit = 1)
        val probe = RoadNames.probes(points, listOf(enter)).single().second
        assertTrue(probe.roundabout)
        assertEquals("Exit Road", RoadNames.match(probe, listOf(roundabout, out, into))?.name)
    }

    @Test fun aTurnRightAfterAnotherHasNoProbeAndProbesStopAtTheNext() {
        val first = Maneuver(20, Turn.RIGHT)
        val soon = Maneuver(20, Turn.LEFT) // the same point: one probe
        assertEquals(1, probeOf(listOf(first, soon)).size)
        // Turns 10 m apart: nothing for the first; a probe ends before the next turn.
        val close = probeOf(listOf(Maneuver(20, Turn.RIGHT), Maneuver(21, Turn.LEFT)))
        assertEquals(listOf(21), close.map { it.first })
        val cut = probeOf(listOf(Maneuver(20, Turn.RIGHT), Maneuver(24, Turn.LEFT))).first { it.first == 20 }.second
        assertTrue(cut.points.all { it.lon < at(200.0, 39.0).lon }, cut.points.toString())
    }

    @Test fun probesGoToTheTileServiceAndBack() {
        val probes = probeOf(listOf(corner)).map { it.second } + RoadNames.Probe(listOf(at(0.0, 0.0), at(10.0, 0.0)), roundabout = true)
        val path = RoadNames.path(probes)
        assertTrue(path.startsWith("/roads/"))
        val parsed = RoadNames.parse(path.removePrefix("/roads/"))
        assertNotNull(parsed)
        assertEquals(probes.map { it.roundabout }, parsed.map { it.roundabout })
        assertEquals(probes.map { it.points.size }, parsed.map { it.points.size })
        assertTrue(probes.zip(parsed).all { (a, b) -> a.points.zip(b.points).all { (p, q) -> Geo.distance(p, q) < 1.0 } })
        assertNull(RoadNames.parse("1,2,3"))
        assertNull(RoadNames.parse("a,b,c,d"))
        assertNull(RoadNames.parse("95,0,96,0"))

        val roads = listOf(RoadName("רחוב הרצל\ren\bHerzl Street", "4", "primary"), null, RoadName(null, null, "service"))
        assertEquals(roads, RoadNames.decode(RoadNames.encode(roads)))
    }

    @Test fun labelsInTheLanguageWithNumbersForMotorways() {
        val herzl = RoadName("רחוב הרצל\ren\bHerzl Street", null, "residential")
        assertEquals("Herzl Street", RoadNames.label(herzl, "en"))
        assertEquals("רחוב הרצל", RoadNames.label(herzl, "he"))
        assertEquals("Route 6", RoadNames.label(RoadName("Yitzhak Rabin Highway", "6", "motorway"), "en"))
        assertEquals("A1", RoadNames.label(RoadName(null, "A1;E15", "trunk_link"), "en"))
        assertEquals("Hanassi", RoadNames.label(RoadName("Hanassi", "672", "secondary"), "en"))
        assertEquals("Route 90", RoadNames.label(RoadName(null, "90", "primary"), "en"))
        assertNull(RoadNames.label(null, "en"))
    }

    @Test fun onlyNamesTheVoiceCanReadAreSaid() {
        val hebrewOnly = RoadName("רחוב הרצל", null, "residential")
        assertNull(RoadNames.spoken(hebrewOnly, "en", Language.EN))
        assertEquals("רחוב הרצל", RoadNames.spoken(hebrewOnly, "he", Language.HE))
        assertEquals("Münchner Straße", RoadNames.spoken(RoadName("Münchner Straße", null, "primary"), "de", Language.EN))
        assertNull(RoadNames.spoken(RoadName("Münchner Straße", null, "primary"), "he", Language.HE))
        assertEquals("Route 6", RoadNames.spoken(RoadName(null, "6", "motorway"), "en", Language.EN))
    }

    @Test fun instructionsWithTheRoad() {
        val left = Maneuver(5, Turn.LEFT)
        assertEquals("Turn left onto Herzl", Guidance.instruction(left, "Herzl"))
        assertEquals("Turn left", Guidance.instruction(left))
        assertEquals("In 300 metres, turn left onto Herzl", Guidance.ahead(left, 300.0, "Herzl"))
        assertEquals("At the roundabout, take the 2nd exit onto Herzl", Guidance.now(Maneuver(5, Turn.ROUNDABOUT, exit = 2), "Herzl"))
        assertEquals("Turn left onto Herzl at stop 2", Guidance.instruction(left.copy(stop = 2), "Herzl"))
        assertEquals("Arrive at your destination", Guidance.instruction(Maneuver(5, Turn.ARRIVE), "Herzl"))
        I18n.apply("he")
        assertEquals("פנייה שמאלה אל הרצל", Guidance.instruction(left, "הרצל"))
        assertEquals("כביש 6", RoadNames.label(RoadName(null, "6", "motorway"), "he"))
    }

    @Test fun navigationSaysTheRoadOnceItIsRead() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val spoken = mutableListOf<String>()
            NavigationSession.speaker = object : NavigationSession.Speaker {
                override fun speak(text: String) { spoken += text }
                override fun stop() = Unit
            }
            val asked = mutableListOf<String>()
            NavigationSession.roadSource = { path ->
                asked += path
                val probes = RoadNames.parse(path.removePrefix("/roads/"))!!
                RoadNames.encode(probes.map { RoadNames.match(it, listOf(northStreet, eastStreet, crossing)) })
            }
            val result = RouteResult(route, TrackStats.of(route), 300, RouteResult.Source.OFFLINE, listOf(corner))
            NavigationSession.start(result, listOf(route.first(), route.last()), RouteProfile.HIKE)
            advanceUntilIdle()
            assertEquals(1, asked.size)
            val state = NavigationSession.state.value
            assertEquals("East Street", state.roads[20]?.name)
            assertEquals("Turn right onto East Street", state.instruction(state.maneuvers.first()))
            val start = nowMillis()
            for (i in 0..19) {
                val p = at(i * 10.0, 0.0)
                NavigationSession.onFix(
                    GeoFix(
                        lat = p.lat, lon = p.lon, altitudeM = null, accuracyM = 5f, speedMps = 1.4f, speedAccuracyMps = null,
                        bearingDeg = 0f, timeMs = start + i * 7_000L, elapsedMs = i * 7_000L, satellite = true,
                    ),
                )
            }
            assertTrue(spoken.any { "onto East Street" in it }, spoken.toString())
        } finally {
            NavigationSession.stop()
            NavigationSession.roadSource = null
            NavigationSession.speaker = null
            Dispatchers.resetMain()
        }
    }
}
