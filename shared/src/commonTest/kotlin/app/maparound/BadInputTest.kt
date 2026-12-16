package app.maparound

import app.maparound.data.Catalog
import app.maparound.map.MapPoi
import app.maparound.places.Places
import app.maparound.routing.GeoPoint
import app.maparound.share.SharedLinks
import app.maparound.share.TrackLink
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.tracks.Gpx
import kotlin.test.Test

/** Odd input from files, links and maps that once closed the app: read as nothing, not thrown. */
class BadInputTest {
    @Test
    fun aGpxHeightOfNaNIsNoHeight() {
        // What JavaScript writes for a missing height; its rounding for the profile threw.
        val gpx = """<gpx><trk><trkseg>
            <trkpt lat="31.1" lon="35.1"><ele>NaN</ele></trkpt>
            <trkpt lat="31.2" lon="35.2"><ele>812.5</ele></trkpt>
            </trkseg></trk><wpt lat="31.3" lon="35.3"><ele>NaN</ele><name>Spring</name></wpt></gpx>"""
        val points = Gpx.parse(gpx).trackPoints
        assertNull(points[0].ele)
        assertEquals(812.5, points[1].ele)
        assertNull(Places.readGpx(gpx).single().ele)
    }

    @Test
    fun aMapPeakWithAnElevationOfNaNHasNone() {
        assertNull(MapPoi(31.0, 35.0, mapOf("natural" to "peak", "ele" to "NaN")).elevationM)
        assertEquals(812, MapPoi(31.0, 35.0, mapOf("natural" to "peak", "ele" to "812,4")).elevationM)
    }

    @Test
    fun linksWithABrokenEscapeAreReadWithoutIt() {
        val points = List(10) { GeoPoint(31.0 + it * 1e-3, 35.0 + it * 1e-3) }
        val link = TrackLink.of("Wadi Qelt", points)!!
        // Cut off inside the name, as a message app may.
        val cut = TrackLink.parse(link.substringBefore("&n=") + "&n=Wadi%2")!!
        assertNull(cut.name)
        assertEquals(10, cut.points.size)
        assertNull(SharedLinks.gpxLink("https://example.org/map?gpx=https%3A%2F%2Fexample.org%2Fa%zz.gpx"))
        assertEquals("Wadi%zz", SharedLinks.gpxName("https://example.org/Wadi%zz.gpx"))
    }

    @Test
    fun aListingWithABrokenLinkSkipsIt() {
        val row = { href: String -> """<tr><td><a href="$href">x</a></td><td align="right">2024-01-01 10:00 </td><td align="right">43M</td></tr>""" }
        val entries = Catalog.parseListing(row("bad%2.map") + "\n" + row("israel.map"), "asia/")
        assertTrue(entries.toString(), entries.map { it.path } == listOf("asia/israel.map"))
    }
}
