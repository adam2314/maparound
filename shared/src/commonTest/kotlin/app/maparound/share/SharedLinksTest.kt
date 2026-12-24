package app.maparound.share

import app.maparound.routing.GeoPoint
import app.maparound.routing.RouteProfile
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import kotlin.test.Test

class SharedLinksTest {
    private fun point(s: String) = SharedLinks.parse(s) as Shared.Point

    private fun assertAt(p: Shared.Point, lat: Double, lon: Double) {
        assertEquals(lat, p.lat, 1e-6)
        assertEquals(lon, p.lon, 1e-6)
    }

    @Test
    fun geoUris() {
        assertAt(point("geo:32.01512,34.94208"), 32.01512, 34.94208)
        val labelled = point("geo:0,0?q=31.7767,35.2345(Western%20Wall)")
        assertAt(labelled, 31.7767, 35.2345)
        assertEquals("Western Wall", labelled.label)
        assertEquals(15, point("geo:46.5,7.9?z=15").zoom)
        assertNull(SharedLinks.parse("geo:0,0?q=Main+Street+Tel+Aviv")) // addresses need a geocoder
    }

    @Test
    fun googleLinks() {
        assertAt(point("https://maps.google.com/?q=32.0853,34.7818"), 32.0853, 34.7818)
        assertAt(point("https://www.google.com/maps/search/?api=1&query=32.0853%2C34.7818"), 32.0853, 34.7818)
        val place = point("https://www.google.com/maps/place/Masada/@31.3156,35.3536,15z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d31.3155556!4d35.3536111")
        assertAt(place, 31.3155556, 35.3536111) // exact pin beats the viewport
        assertEquals("Masada", place.label)
        assertAt(point("https://www.google.com/maps/@29.5577,34.9519,12z"), 29.5577, 34.9519)
        // A location sent in WhatsApp.
        val whatsApp = point("https://maps.google.com/maps?q=31.186145782470703%2C34.57205581665039&z=17&hl=en")
        assertAt(whatsApp, 31.186145782470703, 34.57205581665039)
        assertEquals(17, whatsApp.zoom)
        // A dropped pin's short link, followed: Google's search for the coordinates.
        assertAt(point("https://www.google.com/maps/search/31.186146,+34.572056?entry=tts&g_st=ic"), 31.186146, 34.572056)
        // What Google Maps' "share" puts in the text: name, address, short link
        assertTrue(SharedLinks.shortLink("Ein Gedi\nIsrael\nhttps://maps.app.goo.gl/AbCdEf123?g_st=ic") != null)
    }

    @Test
    fun linksThatOnlyNameThePlace() {
        // Where some places shared from Google Maps lead: their name and address, no position.
        val search = "https://www.google.com/maps?q=2645+Haste+St,+Berkeley,+CA+94704&ftid=0x80857c2e3b98cb3d:0x8c19fea49dd3ba4d&entry=gps"
        assertNull(SharedLinks.parse(search))
        assertEquals("2645 Haste St, Berkeley, CA 94704", SharedLinks.placeName(search))
        assertEquals("קפה לנדוור, דיזנגוף 1", SharedLinks.placeName("https://maps.google.com/maps?q=%D7%A7%D7%A4%D7%94+%D7%9C%D7%A0%D7%93%D7%95%D7%95%D7%A8,+%D7%93%D7%99%D7%96%D7%A0%D7%92%D7%95%D7%A3+1&ftid=0x1"))
        assertEquals("Masada", SharedLinks.placeName("Look\nhttps://www.google.com/maps/place/Masada/data=!4m2!3m1!1s0x15029b4a6a9b9b0d:0x7b5e5d4b"))
        assertEquals("Herzl 5, Tel Aviv", SharedLinks.placeName("geo:0,0?q=Herzl+5,+Tel+Aviv"))
        // Links that say where, or aren't maps: nothing to look up.
        assertNull(SharedLinks.placeName("https://www.google.com/maps/search/?api=1&query=32.0853%2C34.7818"))
        assertNull(SharedLinks.placeName("https://www.google.com/search?q=pizza"))
        assertNull(SharedLinks.placeName("see you at 7"))
    }

    @Test
    fun otherMapsAndPlainText() {
        assertAt(point("https://www.openstreetmap.org/?mlat=47.1301&mlon=9.5806#map=16/47.1301/9.5806"), 47.1301, 9.5806)
        assertAt(point("https://www.openstreetmap.org/#map=14/31.7683/35.2137"), 31.7683, 35.2137)
        assertAt(point("https://maps.apple.com/?ll=46.5584,7.9853&q=Jungfraujoch"), 46.5584, 7.9853)
        assertEquals("Jungfraujoch", point("https://maps.apple.com/?ll=46.5584,7.9853&q=Jungfraujoch").label)
        assertAt(point("https://waze.com/ul?ll=32.0853%2C34.7818&navigate=yes"), 32.0853, 34.7818)
        assertAt(point("Meet here: 32.01512, 34.94208"), 32.01512, 34.94208)
        val dms = point("32°00′54.4″N 34°56′31.5″E")
        assertAt(dms, 32.015111, 34.942083)
        assertAt(point("""33°48'12.5"S 151°17'02.1"E"""), -33.803472, 151.283917)
        assertNull(SharedLinks.parse("see you at 7, bring 2 liters of water"))
        assertNull(SharedLinks.parse("geo:0,0"))
    }

    @Test
    fun routeLinksRoundTrip() {
        val wps = listOf(GeoPoint(31.7681, 35.1584), GeoPoint(31.77, 35.14), GeoPoint(31.7731, 35.1251))
        val brouter = SharedLinks.brouterWebLink(wps, RouteProfile.HIKE)!!
        assertTrue(brouter.contains("lonlats=35.1584,31.7681;35.14,31.77;35.1251,31.7731&profile=hiking-mountain"))
        val back = SharedLinks.parse("Our hike: $brouter") as Shared.Route
        assertEquals(3, back.points.size)
        assertEquals(31.77, back.points[1].lat, 1e-9)
        assertEquals(RouteProfile.HIKE, back.profile)

        val google = SharedLinks.googleDirectionsLink(wps, RouteProfile.CAR)!!
        val g = SharedLinks.parse(google) as Shared.Route
        assertEquals(3, g.points.size)
        assertEquals(RouteProfile.CAR, g.profile)

        val dir = SharedLinks.parse("https://www.google.com/maps/dir/31.7681,35.1584/31.7731,35.1251/@31.77,35.14,14z") as Shared.Route
        assertEquals(2, dir.points.size)
    }

    @Test
    fun pointTextContainsWorkingLinks() {
        val text = SharedLinks.pointText(32.01512, 34.94208, "Meeting point")
        assertTrue(text, text.startsWith("Meeting point\n" + app.maparound.ui.Fmt.point(32.01512, 34.94208)))
        // Our own share text parses back to the same place (MapAround to MapAround).
        val p = point(text)
        assertAt(p, 32.01512, 34.94208)
        assertEquals("Meeting point", p.label)
        assertEquals("geo:32.01512,34.94208?q=32.01512,34.94208(Mount%20Tabor)", SharedLinks.geoUri(32.01512, 34.94208, "Mount Tabor"))
    }

    @Test
    fun webAppLinkIsOpenStreetMapsPinpoint() {
        val link = SharedLinks.webAppLink(47.1301, 9.5806)
        assertEquals("https://maparound.app/app/?mlat=47.1301&mlon=9.5806#map=16/47.1301/9.5806", link)
        // The same form as openstreetmap.org's, read back as a pin with its zoom.
        assertEquals(SharedLinks.osmLink(47.1301, 9.5806).substringAfter("?"), link.substringAfter("?"))
        val p = point(link)
        assertAt(p, 47.1301, 9.5806)
        assertEquals(16, p.zoom)
        assertTrue(SharedLinks.pointText(47.1301, 9.5806, null).endsWith("MapAround: $link"))
    }
}
