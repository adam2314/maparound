package app.maparound.data

import app.maparound.i18n.I18n
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogTest {
    private val html = """
        <tr><td valign="top"><img src="/icons/back.gif" alt="[PARENTDIR]"></td><td><a href="/maps/v5/">Parent Directory</a></td><td>&nbsp;</td><td align="right">  - </td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/unknown.gif" alt="[   ]"></td><td><a href="austria.map">austria.map</a>            </td><td align="right">2026-08-21 20:21  </td><td align="right">528M</td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/folder.gif" alt="[DIR]"></td><td><a href="germany/">germany/</a>               </td><td align="right">2026-08-21 21:02  </td><td align="right">  - </td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/unknown.gif" alt="[   ]"></td><td><a href="bosnia-herzegovina.map">bosnia-herzegovina.map</a></td><td align="right">2026-08-21 20:25  </td><td align="right"> 43M</td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/text.gif" alt="[TXT]"></td><td><a href="readme.txt">readme.txt</a></td><td align="right">2026-08-21 20:25  </td><td align="right">1.2K</td><td>&nbsp;</td></tr>
    """

    @Test
    fun parsesApacheListing() {
        val e = Catalog.parseListing(html, "europe/")
        assertEquals(listOf("europe/austria.map", "europe/germany/", "europe/bosnia-herzegovina.map"), e.map { it.path })
        val austria = e[0]
        assertEquals("Austria", austria.title)
        assertEquals(528L shl 20, austria.sizeBytes)
        assertEquals(1_787_343_660_000, austria.modified) // 2026-08-21 20:21 UTC
        assertTrue(e[1].isDirectory)
        assertNull(e[1].sizeBytes)
        assertEquals("Bosnia Herzegovina", e[2].title)
        assertEquals("europe__bosnia-herzegovina.map", e[2].localFileName)
        assertEquals(1228L, Catalog.parseSize("1.2K")) // 1.2 × 1024, rounded down
    }

    @Test
    fun localNames() {
        val us = MapNames.localFileName("north-america/us/georgia.map")
        assertEquals("north-america__us__georgia.map", us)
        assertEquals("Georgia", MapNames.title(us))
        assertEquals("North America › US", MapNames.region(us))
        assertEquals("Ireland and Northern Ireland", MapNames.titleOf("europe/ireland-and-northern-ireland.map"))
        assertEquals("Europe › Germany", MapNames.foldersOf("europe/germany/bayern/"))
        assertNull(MapNames.foldersOf("europe/"))
        // Shown by another name; its file keeps Geofabrik's, and it's found by that too.
        assertEquals("Israel", MapNames.title(MapNames.localFileName("asia/israel-and-palestine.map")))
        assertEquals("asia__israel-and-palestine.map", MapNames.localFileName("asia/israel-and-palestine.map"))
        assertEquals(listOf("Israel and Palestine"), MapNames.otherNames("asia/israel-and-palestine.map"))
        assertEquals(emptyList(), MapNames.otherNames("asia/jordan.map"))
        assertTrue(MapNames.isWorld(MapNames.localFileName("world/world.map")))
    }

    @Test
    fun hebrewNames() {
        I18n.apply("he")
        try {
            // Where it is tells which: the country or the state.
            assertEquals("גאורגיה", MapNames.title(MapNames.localFileName("europe/georgia.map")))
            assertEquals("ג'ורג'יה", MapNames.title(MapNames.localFileName("north-america/us/georgia.map")))
            assertEquals("צפון אמריקה › ארצות הברית", MapNames.region("north-america__us__georgia.map"))
            assertEquals("ישראל", MapNames.titleOf("asia/israel-and-palestine.map"))
            assertEquals("ניו זילנד 1", MapNames.titleOf("australia-oceania/new-zealand-1.map"))
            assertEquals("אירופה › גרמניה", MapNames.foldersOf("europe/germany/bayern.map"))
            // Found by its English name and its file's too.
            assertEquals(listOf("Israel", "Israel and Palestine"), MapNames.otherNames("asia/israel-and-palestine.map"))
            assertEquals(listOf("Bayern"), MapNames.otherNames("europe/germany/bayern.map"))
            // A file copied in by its name alone, when only one region has that name.
            assertEquals("בוואריה", MapNames.title("bayern.map"))
            assertEquals("Georgia", MapNames.title("georgia.map"))
            // A map no region has: its file's words.
            assertEquals("My Trails", MapNames.title("my-trails.map"))
            // Every region of Geofabrik's and the catalog's has one.
            for (p in listOf("africa", "asia/japan/kanto", "europe/united-kingdom/england/greater-london", "russia/far-eastern-fed-district-2", "world/world")) {
                assertTrue(RegionNamesHe[p]!!.isNotBlank(), p)
            }
        } finally {
            I18n.apply("en")
        }
    }
}
