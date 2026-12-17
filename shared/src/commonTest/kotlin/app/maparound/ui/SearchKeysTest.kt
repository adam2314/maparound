package app.maparound.ui

import app.maparound.search.SearchResult
import kotlin.test.Test
import kotlin.test.assertEquals

/** The search results' rows keep their keys as they're re-ranked, and no two rows share one. */
class SearchKeysTest {
    private fun r(name: String, lat: Double = 31.0) = SearchResult(name, "", lat, 35.0, SearchResult.Source.entries.first())

    @Test
    fun keysFollowTheResultsAndNeverRepeat() {
        val a = r("Ein Gedi")
        val b = r("Masada", 31.3)
        assertEquals(resultKeys(listOf(a, b)).reversed(), resultKeys(listOf(b, a)))
        // The same twice (from two sources alike): two keys all the same.
        val keys = resultKeys(listOf(a, b, a))
        assertEquals(3, keys.toSet().size)
        assertEquals(keys[0] + "#2", keys[2])
    }
}
