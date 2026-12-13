package app.maparound.stats

import app.maparound.map.MapRegions
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The map builds on the app's regions.bin (tools/regions/make_regions.py): which regions are drawn,
 * and that working it out stays quick (the web app does it when the layer is first on).
 */
class MapBuildsFileTest {
    private val regions by lazy { MapRegions.decode(File("../app/src/main/assets/regions.bin").readBytes())!! }

    @Test fun theFinestRegionsAreDrawn() {
        val start = System.nanoTime()
        val shown = MapBuilds.shown(regions.all).map { it.path }.toSet()
        val ms = (System.nanoTime() - start) / 1_000_000
        println("${shown.size} of ${regions.size} regions drawn, in $ms ms")
        assertTrue(ms < 5_000, "$ms ms")
        // Countries and groups whose parts are maps of their own: shown through them.
        for (whole in listOf("europe/france", "europe/germany", "europe/alps", "europe/great-britain", "europe/united-kingdom/england", "north-america/us-west", "north-america/us-pacific", "asia/japan")) {
            assertFalse(whole in shown, whole)
        }
        for (part in listOf("europe/france/alsace", "europe/germany/bayern", "europe/united-kingdom/england/cheshire", "north-america/us/california")) {
            assertTrue(part in shown, part)
        }
        // A country with a small one in it is still drawn; so are the small ones.
        for (p in listOf("europe/switzerland", "europe/liechtenstein", "europe/italy/nord-ovest", "asia/israel-and-palestine", "australia-oceania/new-zealand")) {
            assertTrue(p in shown, p)
        }
    }

    @Test fun regionsAcrossTheDateLineAreDrawnOnBothSides() {
        val shown = MapBuilds.shown(regions.all).associateBy { it.path }
        for (p in listOf("north-america/us/alaska", "russia/far-eastern-fed-district", "australia-oceania/fiji")) {
            val r = shown[p]
            assertTrue(r != null, p)
            // Rings as regions.bin has them: lat, lon pairs in millionths of a degree.
            val lons = r.rings.map { ring -> (1 until ring.size step 2).map { ring[it] / 1_000_000.0 } }
            assertTrue(lons.any { it.max() > 170 } && lons.any { it.min() < -170 }, p) // the Aleutians and the mainland…
            assertTrue(lons.all { it.max() - it.min() < 180 }, p) // …each a ring of its own, none round the world
            assertTrue(MapBuilds.polygons(r.rings.map { ring -> IntArray(ring.size) { ring[it] / 1000 } }).size >= 2, p)
        }
        for (p in listOf("south-america/south-georgia-and-the-south-sandwich-islands", "australia-oceania/kerguelen-islands",
                "australia-oceania/amsterdam-and-saint-paul-islands")) {
            assertTrue(p in shown, p)
        }
    }
}
