package app.maparound.routing

import app.maparound.i18n.I18n
import app.maparound.i18n.Language
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.util.toRadians
import kotlin.math.cos
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LanesTest {
    @AfterTest fun tearDown() = I18n.apply("en")

    private fun take(l: Lanes?) = l?.lanes?.map { it.take }

    @Test fun lanesAreParsedLeftToRight() {
        assertEquals(
            listOf(listOf("left"), listOf("through"), listOf("through", "right"), listOf("none")),
            LaneGuide.parse("left|through|through;right|"),
        )
    }

    @Test fun theLanesForATurnAreMarked() {
        assertEquals(listOf(true, false, false), take(LaneGuide.forTurn("left|through|through;right", Turn.LEFT)))
        assertEquals(listOf(false, false, true), take(LaneGuide.forTurn("left|through|through;right", Turn.RIGHT)))
        assertEquals(listOf(false, true, true), take(LaneGuide.forTurn("left|through|through;right", Turn.STRAIGHT)))
        // An unmarked lane goes straight on.
        assertEquals(listOf(false, true, true), take(LaneGuide.forTurn("left||", Turn.STRAIGHT)))
    }

    @Test fun aTurnTakesTheNearestArrowsWhenNoneIsItsOwn() {
        // A motorway exit: its lane is marked slight_right, the turn may be a keep or an exit.
        assertEquals(listOf(false, false, true), take(LaneGuide.forTurn("through|through|slight_right", Turn.KEEP_RIGHT)))
        assertEquals(listOf(false, false, true), take(LaneGuide.forTurn("through|through|slight_right", Turn.EXIT_RIGHT)))
        assertEquals(listOf(false, false, true), take(LaneGuide.forTurn("through|through|right", Turn.SLIGHT_RIGHT)))
        assertEquals(listOf(true, false), take(LaneGuide.forTurn("slight_left|through", Turn.LEFT)))
    }

    @Test fun nothingToShowWithoutLanesOrAFit() {
        assertNull(LaneGuide.forTurn(null, Turn.LEFT))
        assertNull(LaneGuide.forTurn("", Turn.LEFT))
        assertNull(LaneGuide.forTurn("left", Turn.LEFT)) // one lane
        assertNull(LaneGuide.forTurn("through|through", Turn.LEFT)) // no lane for it
        assertNull(LaneGuide.forTurn("left|through", Turn.ROUNDABOUT))
        // Every lane will do: shown, but not useful.
        assertFalse(LaneGuide.forTurn("through|through", Turn.STRAIGHT)!!.useful)
    }

    @Test fun theLanesAreSaidByTheSideTheyAreAt() {
        assertEquals("use the right two lanes", LaneGuide.said(LaneGuide.forTurn("through|slight_right|slight_right", Turn.EXIT_RIGHT)))
        assertEquals("use the left lane", LaneGuide.said(LaneGuide.forTurn("left|through|through", Turn.LEFT)))
        // In the middle: not said.
        assertNull(LaneGuide.said(LaneGuide.forTurn("left|through|right", Turn.STRAIGHT)))
        I18n.apply("he")
        assertEquals("להשתמש בשני הנתיבים הימניים", LaneGuide.said(LaneGuide.forTurn("through|right|right", Turn.RIGHT)))
    }

    @Test fun exitsAreSignposted() {
        val m = Maneuver(5, Turn.KEEP_RIGHT)
        val link = RoadName(null, null, "motorway_link", destination = "Netanya;Hadera", junctionRef = "21")
        assertEquals("Take exit 21 towards Netanya, Hadera", Guidance.instruction(m, RoadNames.label(link), RoadNames.sign(link)))
        assertEquals(
            "In 500 metres, take exit 21 towards Netanya, Hadera",
            Guidance.ahead(m, 500.0, RoadNames.label(link), RoadNames.sign(link)),
        )
        // The sign's numbers when it has no places; the exit's number only off a motorway's link.
        val numbers = RoadName(null, null, "primary", destinationRef = "4;", junctionRef = "3")
        assertEquals("Keep right towards Route 4", Guidance.instruction(m, null, RoadNames.sign(numbers)))
        // A road without a sign keeps its name.
        assertEquals("Keep right onto Herzl", Guidance.instruction(m, "Herzl", RoadNames.sign(RoadName("Herzl", null, "primary"))))
        // A Hebrew sign isn't said by an English voice: the exit's number is.
        val hebrew = link.copy(destination = "נתניה")
        assertEquals(Guidance.Sign("21", null), RoadNames.sign(hebrew, voice = Language.EN))
        I18n.apply("he")
        assertEquals("יציאה 21 לכיוון נתניה", Guidance.instruction(m, null, RoadNames.sign(hebrew)))
    }

    @Test fun theAnswerCarriesLanesAndSigns() {
        val roads = listOf(
            RoadName("Herzl", null, "primary", lanes = "left|through", destination = "Haifa", destinationRef = "4", junctionRef = "21"),
            null,
            RoadName(null, "6", "motorway"),
        )
        assertEquals(roads, RoadNames.decode(RoadNames.encode(roads)))
        // An older service's answer, with three fields.
        assertEquals(listOf(RoadName("Herzl", "4", "primary")), RoadNames.decode("Herzl\u001F4\u001Fprimary".encodeToByteArray()))
    }

    @Test fun probesKeepTheirKinds() {
        val p = listOf(
            RoadNames.Probe(listOf(GeoPoint(32.1, 35.1), GeoPoint(32.2, 35.2)), before = true),
            RoadNames.Probe(listOf(GeoPoint(32.1, 35.1), GeoPoint(32.2, 35.2)), roundabout = true),
            RoadNames.Probe(listOf(GeoPoint(32.1, 35.1), GeoPoint(32.2, 35.2)), exit = true),
        )
        val back = RoadNames.parse(RoadNames.path(p).removePrefix("/roads/"))!!
        assertEquals(listOf(true, false, false), back.map { it.before })
        assertEquals(listOf(false, true, false), back.map { it.roundabout })
        assertEquals(listOf(false, false, true), back.map { it.exit })
    }

    // ---- reading a map's ways -----------------------------------------------------------------------

    private val metresPerDegree = 111_195.0

    private fun at(north: Double, east: Double) =
        GeoPoint(32.8 + north / metresPerDegree, 35.0 + east / (metresPerDegree * cos(toRadians(32.8))))

    private fun line(vararg ne: Pair<Double, Double>) = DoubleArray(ne.size * 2).also { a ->
        ne.forEachIndexed { i, (n, e) -> at(n, e).let { a[i * 2] = it.lat; a[i * 2 + 1] = it.lon } }
    }

    private fun way(ring: DoubleArray, vararg tags: Pair<String, String>) =
        MfWay(5, tags.map { MfTag(it.first, it.second) }, listOf(ring), null, null)

    /** 200 m north, then 200 m east: a point every 10 m, the corner at index 20. */
    private val route = (0..20).map { at(it * 10.0, 0.0) } + (1..20).map { at(200.0, it * 10.0) }
    private val corner = Maneuver(20, Turn.RIGHT)

    @Test fun aDrivenRouteLooksAtTheLanesBeforeEachTurn() {
        val probes = RoadNames.probes(route, listOf(corner, Maneuver(route.lastIndex, Turn.ARRIVE)), drives = true)
        assertEquals(listOf(20, 20), probes.map { it.first })
        val (before, after) = probes.map { it.second }
        assertTrue(before.before && !after.before)
        assertTrue(after.exit)
        // The points lead up to the corner, ending just before it.
        assertTrue(before.points.first().lat < before.points.last().lat)
        assertTrue(before.points.last().lat < route[20].lat && before.points.last().lat > route[19].lat)
        // Walking: no lanes looked at.
        assertEquals(listOf(20), RoadNames.probes(route, listOf(corner)).map { it.first })
    }

    @Test fun theLanesAreThoseOfTheWayTheRouteGoes() {
        val probe = RoadNames.probes(route, listOf(corner), drives = true).first { it.second.before }.second
        val lanes = arrayOf(
            "turn:lanes:forward" to "left|through;right",
            "turn:lanes:backward" to "through|through",
            "destination:forward" to "Haifa",
        )
        // Drawn north, as the route goes; then drawn south, against it.
        val north = way(line(-50.0 to 0.0, 200.0 to 0.0), "highway" to "primary", *lanes)
        val south = way(line(200.0 to 0.0, -50.0 to 0.0), "highway" to "primary", *lanes)
        assertEquals("left|through;right", RoadNames.match(probe, listOf(north))?.lanes)
        assertEquals("Haifa", RoadNames.match(probe, listOf(north))?.destination)
        assertEquals("through|through", RoadNames.match(probe, listOf(south))?.lanes)
        assertNull(RoadNames.match(probe, listOf(south))?.destination)
        // A one-way road's turn:lanes is the way it goes; a two-way road's isn't any one way's.
        val oneway = way(line(-50.0 to 0.0, 200.0 to 0.0), "highway" to "primary", "oneway" to "yes", "turn:lanes" to "through|right;")
        assertEquals("through|right", RoadNames.match(probe, listOf(oneway))?.lanes)
        val twoway = way(line(-50.0 to 0.0, 200.0 to 0.0), "highway" to "primary", "turn:lanes" to "through|right")
        assertNull(RoadNames.match(probe, listOf(twoway))?.lanes)
    }

    @Test fun theLanesAreThoseOfTheWayRightBeforeTheTurn() {
        val probe = RoadNames.probes(route, listOf(corner), drives = true).first { it.second.before }.second
        // The street is cut in two 15 m before the corner, the lanes on the last piece.
        val far = way(line(-50.0 to 0.0, 185.0 to 0.0), "highway" to "primary", "oneway" to "yes")
        val near = way(line(185.0 to 0.0, 200.0 to 0.0), "highway" to "primary", "oneway" to "yes", "turn:lanes" to "left|right")
        assertEquals("left|right", RoadNames.match(probe, listOf(far, near))?.lanes)
        assertEquals("left|right", RoadNames.match(probe, listOf(near, far))?.lanes)
    }

    @Test fun navigationShowsTheLanesForTheTurn() {
        val state = NavigationSession.State(
            maneuvers = listOf(corner),
            approaches = mapOf(20 to RoadName(null, null, "primary", lanes = "left|through|right")),
        )
        assertEquals(listOf(false, false, true), take(state.lanes(corner)))
        assertNull(state.lanes(Maneuver(20, Turn.ROUNDABOUT, exit = 2)))
        assertNotNull(state.lanes(Maneuver(20, Turn.STRAIGHT)))
    }
}
