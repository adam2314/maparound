package app.maparound.ui

import app.maparound.data.CatalogEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrailsUpdateTest {
    private fun map(path: String, url: String? = null, basic: Boolean = false, unavailable: CatalogEntry.Unavailable? = null) =
        CatalogEntry(path, isDirectory = false, sizeLabel = "93M", sizeBytes = 93L shl 20, modified = null, url = url, unavailable = unavailable, basic = basic)

    @Test
    fun mapAroundsMapIsOffered() {
        val ours = map("asia/israel-and-palestine.map", url = "https://github.com/x/israel-and-palestine.map")
        val entries = listOf(map("asia/iran.map", url = "https://download.mapsforge.org/asia/iran.map", basic = true), ours)
        assertEquals(ours, builtIn(entries, "asia/israel-and-palestine")!!.getOrNull())
    }

    @Test
    fun onlyMapsforgesMapIsNot() {
        // MapAround hasn't built it: mapsforge.org's merged in, a basic map like the one installed.
        val entries = listOf(
            map("asia/israel-and-palestine.map", url = "https://download.mapsforge.org/asia/israel-and-palestine.map", basic = true, unavailable = CatalogEntry.Unavailable.NEEDS_FUNDING),
            map("asia/jordan.map", url = "https://github.com/x/jordan.map"),
        )
        val r = builtIn(entries, "asia/israel-and-palestine")!!
        assertNull(r.getOrNull())
        // Nor a region the folder doesn't list.
        assertNull(builtIn(entries, "asia/lebanon")!!.getOrNull())
    }

    @Test
    fun mapsforgesListAloneIsNoAnswer() {
        // MapAround's list couldn't be read: mapsforge.org's folder, no addresses (asked again later).
        val entries = listOf(map("asia/israel-and-palestine.map"), map("asia/jordan.map"))
        assertNull(builtIn(entries, "asia/israel-and-palestine"))
        assertNull(builtIn(emptyList(), "asia/israel-and-palestine"))
    }
}
