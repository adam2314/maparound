package app.maparound.search

import app.maparound.routing.Geo
import app.maparound.routing.GeoPoint

/**
 * Every source's results as one list (the search screen, the car's): typed coordinates first;
 * then by how well the name matches; among equal matches, what matters more first (your saved
 * places, towns, then villages, peaks and springs, then streets and shops); then the nearest.
 * The same place from two sources (a saved place, the offline map, online) once.
 */
object SearchMerge {
    /** The same name within this far (metres) is the same place. */
    private const val SAME_PLACE_M = 300.0

    /** The same name and kind within this far is one thing in several pieces (a street, a river). */
    private const val SAME_THING_M = 3_000.0

    fun merge(lists: List<List<SearchResult>>, near: GeoPoint?, limit: Int): List<SearchResult> {
        fun away(r: SearchResult) = near?.let { Geo.distance(it.lat, it.lon, r.lat, r.lon) } ?: 0.0
        val sorted = lists.flatten().sortedWith(
            compareBy<SearchResult>(
                { it.source != SearchResult.Source.COORDINATES },
                { match(it.score) },
                { tier(it) },
                { it.score },
                { away(it) },
                { it.source.ordinal },
            ),
        )
        val out = ArrayList<SearchResult>()
        for (r in sorted) {
            if (out.size >= limit) break
            val name = SearchText.normalize(r.name)
            val again = out.any {
                SearchText.normalize(it.name) == name && Geo.distance(it.lat, it.lon, r.lat, r.lon).let { d ->
                    d < SAME_PLACE_M || (r.kind != null && it.kind == r.kind && d < SAME_THING_M)
                }
            }
            if (!again) out += r
        }
        return out
    }

    /**
     * How well a name matches, in steps that count before what it is: the name itself or one
     * starting with the query ("Tel Aviv" for the city named "Tel Aviv-Yafo" as for a street
     * named just so); a word starting with it; the query inside it, or all its words; looser.
     */
    private fun match(score: Int): Int = when (score) {
        0, 1 -> 0
        2 -> 1
        3, 4 -> 2
        else -> 3
    }

    /**
     * What it is, by how much it's usually what's looked for: 0 your places, towns, regions and
     * countries; 1 villages and neighbourhoods, peaks, springs, rivers, parks and sights; 2 the
     * rest (streets, shops, stops…).
     */
    fun tier(r: SearchResult): Int {
        if (r.source == SearchResult.Source.PLACES) return 0
        val kind = r.kind ?: return 2
        val key = kind.substringBefore('=')
        val value = kind.substringAfter('=')
        return when {
            key == "place" && value in TOWNS -> 0
            key == "boundary" && value == "administrative" -> 0
            key == "place" -> 1
            key == "natural" && value in NATURE -> 1
            key == "waterway" && value == "river" -> 1
            key == "tourism" && value in SIGHTS -> 1
            key == "boundary" || (key == "leisure" && value in PARKS) -> 1
            key == "historic" || key == "aeroway" || (key == "railway" && value == "station") -> 1
            else -> 2
        }
    }

    private val TOWNS = setOf("city", "town", "country", "state", "region", "province", "county", "municipality", "district")
    private val NATURE = setOf(
        "peak", "volcano", "spring", "water", "bay", "beach", "cave_entrance", "ridge", "valley", "saddle", "cliff", "glacier",
        "wood", "hill", "cape", "strait", "wetland",
    )
    private val SIGHTS = setOf("attraction", "viewpoint", "museum", "camp_site", "alpine_hut", "wilderness_hut", "zoo", "theme_park")
    private val PARKS = setOf("nature_reserve", "park", "national_park")

    /**
     * The one the driver needn't choose: the only result, typed coordinates, or the one saved place
     * of exactly that name ("navigate home"); null when there's a choice to make.
     */
    fun clear(results: List<SearchResult>): SearchResult? = when {
        results.size == 1 -> results[0]
        results.firstOrNull()?.source == SearchResult.Source.COORDINATES -> results[0]
        else -> results.filter { it.source == SearchResult.Source.PLACES && it.score == 0 }.singleOrNull()
    }
}
