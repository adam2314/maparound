package app.maparound.stats

import app.maparound.routing.GeoPoint
import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.tools.Basin
import kotlin.test.Test

class BasinRainTest {
    private val hour = 3_600L

    /** Two points, six hours from t0: three past, three ahead (asked at the fourth's start). */
    private val t0 = 1_800_000_000L
    private val answer = """[
        {"latitude":31.6,"longitude":35.2,"hourly":{"time":[${(0..5).joinToString(",") { "${t0 + it * hour}" }}],"precipitation":[0.0,1.0,0.0,0.2,3.0,0.4]}},
        {"latitude":31.7,"longitude":35.3,"hourly":{"time":[${(0..5).joinToString(",") { "${t0 + it * hour}" }}],"precipitation":[0.0,3.0,null,0.0,5.0,0.0]}}
    ]"""
    private val now = (t0 + 3 * hour) * 1000

    @Test
    fun hoursAreAveragedOverThePoints() {
        val r = BasinRain.parse(answer, now)!!
        assertEquals(2, r.points)
        assertEquals(6, r.hours.size)
        assertEquals(2.0, r.hours[1].meanMm, 1e-9)
        assertEquals(3.0, r.hours[1].maxMm, 1e-9)
        assertEquals("a missing value counts for nothing", 0.0, r.hours[2].meanMm, 1e-9)
        // The past three hours: on average 2 mm; the wettest point had 3.
        assertEquals(2.0, r.pastMm, 1e-9)
        assertEquals(3.0, r.pastWettestMm, 1e-9)
        // The next three: 0.1 + 4 + 0.2; the wettest point 5.
        assertEquals(4.3, r.nextMm, 1e-9)
        assertEquals(5.0, r.nextWettestMm, 1e-9)
        assertTrue(r.rainAhead)
        assertEquals("the wettest three hours start now", (t0 + 3 * hour) * 1000, r.peakStartMillis)
    }

    @Test
    fun aDryForecastSaysSo() {
        val dry = answer.replace("[0.0,1.0,0.0,0.2,3.0,0.4]", "[0,0,0,0,0,0]").replace("[0.0,3.0,null,0.0,5.0,0.0]", "[0,0,0,0,0,0]")
        val r = BasinRain.parse(dry, now)!!
        assertTrue(!r.rainAhead)
        assertNull(r.peakStartMillis)
        // One place only: Open-Meteo answers an object, not a list.
        val one = BasinRain.parse("""{"hourly":{"time":[$t0],"precipitation":[1.5]}}""", now)!!
        assertEquals(1, one.points)
        assertNull(BasinRain.parse("""{"error":true}""", now))
    }

    @Test
    fun theRequestAsksForTheDayBeforeAndTwoAhead() {
        val url = BasinRain.url("https://api.open-meteo.com/v1/forecast", listOf(GeoPoint(31.6, 35.2), GeoPoint(31.75, 35.333333)))
        assertTrue(url, "latitude=31.6,31.75&longitude=35.2,35.3333" in url)
        assertTrue(url, "hourly=precipitation&past_hours=24&forecast_hours=48" in url)
    }

    private fun square(sideKm: Double): Basin {
        val dLat = sideKm * 1000 / 111_195.0
        val dLon = dLat / kotlin.math.cos(31.5 * kotlin.math.PI / 180)
        val ring = listOf(GeoPoint(31.5, 35.0), GeoPoint(31.5, 35.0 + dLon), GeoPoint(31.5 + dLat, 35.0 + dLon), GeoPoint(31.5 + dLat, 35.0))
        return Basin(
            outlet = GeoPoint(31.5, 35.0), outletHeightM = 0, cells = 1, areaM2 = sideKm * sideKm * 1e6,
            highest = GeoPoint(31.5, 35.0), highestM = 0, longestFlowM = 0.0, longestFlow = emptyList(), meanSlopeDeg = 5.0,
            nearEdges = 0, besideNoData = 0, outline = listOf(ring), streams = emptyList(),
            window = GeoBounds(31.0, 34.5, 32.0, 35.5), cellM = 30.0,
        )
    }

    @Test
    fun pointsAreSpreadInsideTheBasin() {
        val big = square(30.0)
        val pts = BasinRain.points(big)
        assertTrue("some, at most nine: ${pts.size}", pts.size in 5..9)
        val ring = big.outline[0]
        assertTrue(pts.all { p -> p.lat > ring[0].lat && p.lat < ring[2].lat && p.lon > ring[0].lon && p.lon < ring[2].lon })
        // A small basin: one point, inside it.
        val small = BasinRain.points(square(1.0))
        assertEquals(1, small.size)
    }
}
