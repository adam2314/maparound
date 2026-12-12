package app.maparound.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The bundled region outlines (assets/regions.bin, tools/regions/make_regions.py) at known places. */
class MapRegionsAssetTest {
    private val regions = MapRegions.decode(File("src/main/assets/regions.bin").readBytes())!!

    private fun at(lat: Double, lon: Double) = regions.at(lat, lon).map { it.path }

    @Test
    fun theRightMapForAPlace() {
        assertTrue(regions.size > 400)
        assertEquals("europe/liechtenstein", at(47.14, 9.52).first())
        // Munich: Bavaria, then Germany as a whole.
        assertEquals(listOf("europe/germany/bayern", "europe/germany"), at(48.14, 11.58).take(2))
        assertEquals("asia/israel-and-palestine", at(31.77, 35.21).first())
        assertEquals("north-america/us/california", at(37.77, -122.42).first())
        // Mid-Atlantic: none.
        assertTrue(at(30.0, -40.0).isEmpty())
    }

    @Test
    fun caribbeanIslandsBermudaAndTheFalklandsToo() {
        // Cut out of Geofabrik's Central America by the map pipeline (its polys/), which has no extract of them.
        assertEquals(listOf("central-america/cayman-islands"), at(19.32, -81.24)) // Grand Cayman
        assertEquals(listOf("central-america/cayman-islands"), at(19.72, -79.80)) // Cayman Brac
        assertEquals(listOf("central-america/saint-martin"), at(18.03, -63.07)) // the Dutch side too
        assertEquals(listOf("central-america/trinidad-and-tobago"), at(11.23, -60.70)) // Tobago
        assertEquals(listOf("central-america/grenada"), at(12.48, -61.45)) // Carriacou
        assertEquals(listOf("europe/united-kingdom/bermuda"), at(32.30, -64.78))
        assertEquals("europe/united-kingdom/falklands", at(-51.69, -57.86).first())
        // Their neighbours keep their own maps.
        assertEquals(listOf("europe/france/guadeloupe"), at(16.24, -61.53))
        assertEquals(listOf("central-america/jamaica"), at(17.99, -76.79))
    }
}
