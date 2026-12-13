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

    @Test
    fun southGeorgiaAndTheSouthSandwichIslands() {
        // Cut out of Geofabrik's South America, which has no extract of them, like the Caribbean islands.
        val sgs = listOf("south-america/south-georgia-and-the-south-sandwich-islands")
        assertEquals(sgs, at(-54.28, -36.51)) // Grytviken
        assertEquals(sgs, at(-53.55, -42.03)) // Shag Rocks
        assertEquals(sgs, at(-56.30, -27.57)) // Zavodovski
        assertEquals(sgs, at(-59.45, -27.30)) // Southern Thule
        assertEquals(emptyList<String>(), at(-55.5, -32.0)) // the sea between them
    }

    @Test
    fun kerguelenIslands() {
        // Cut out of Geofabrik's Australia and Oceania, the only one of its extracts that has them.
        val k = listOf("australia-oceania/kerguelen-islands")
        assertEquals(k, at(-49.35, 70.22)) // Port-aux-Français
        assertEquals(k, at(-48.64, 68.65)) // the Nuageuses Islands
        assertEquals(k, at(-49.45, 69.10)) // Mont Ross's side of the main island
        assertEquals(listOf("australia-oceania/australia"), at(-53.10, 73.52).take(1)) // Heard Island stays Australia's
        // Amsterdam and Saint Paul, 1,400 km north: one map for both.
        val asp = listOf("australia-oceania/amsterdam-and-saint-paul-islands")
        assertEquals(asp, at(-37.83, 77.55)) // Martin-de-Viviès, Amsterdam
        assertEquals(asp, at(-38.72, 77.52)) // Saint Paul
    }
}
