package app.maparound.search

import app.maparound.sources.Sources
import app.maparound.sources.SourceKind
import app.maparound.i18n.I18n
import app.maparound.i18n.T
import app.maparound.places.Place
import app.maparound.routing.GeoPoint
import app.maparound.share.Shared
import app.maparound.share.SharedLinks
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.openFile
import app.maparound.shared.util.fixed
import app.maparound.shared.util.toRadians
import app.maparound.shared.util.urlEncode
import app.maparound.tools.Coords
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.cos

// Plain Kotlin (Android and iOS). Fetching from the internet is the platform's part: online
// search takes a function that downloads a URL.

/** Finding places: your saved places, coordinates, the offline maps (around the map) and OpenStreetMap online. */
object SearchEngine {

    /** Saved places, coordinates in any format and map links: instant. */
    fun quick(query: String, near: GeoPoint?, places: List<Place>): List<SearchResult> {
        val out = ArrayList<SearchResult>()
        Coords.parse(query, near)?.let {
            out += SearchResult(Coords.format(it.point, it.format) ?: query, it.format.label, it.point.lat, it.point.lon, SearchResult.Source.COORDINATES)
        } ?: (SharedLinks.parse(query) as? Shared.Point)?.let {
            out += SearchResult(it.label ?: T.poi.sharedLocation, T.poi.fromTheLink, it.lat, it.lon, SearchResult.Source.COORDINATES)
        }
        val q = SearchText.normalize(query)
        for (p in places) {
            val s = SearchText.bestScore(listOf(p.name, p.note), q) ?: continue
            out += SearchResult(p.name, p.category.label, p.lat, p.lon, SearchResult.Source.PLACES, s, placeId = p.id)
        }
        return out
    }

    /**
     * Names in the offline maps ([mapPaths], mapsforge files): towns, peaks, springs, streets,
     * paths, shops… A map with its search index ([SearchIndexFiles]) is searched whole, house
     * numbers too ("Herzl 12 Haifa"), a word one letter off still found. Another (an older map, an
     * imported one) keeps names, not an index: its area within [radiusKm] of [center] is read.
     * Names are shown in [lang] where the map has it. Blocking.
     */
    fun offline(
        query: String,
        center: GeoPoint,
        mapPaths: List<String>,
        lang: String,
        radiusKm: Double = 25.0,
        isActive: () -> Boolean = { true },
    ): List<SearchResult> {
        val q = SearchText.normalize(query)
        if (q.length < 2) return emptyList()
        val dLat = radiusKm / 111.0
        val dLon = radiusKm / (111.0 * cos(toRadians(center.lat)).coerceAtLeast(0.1))
        val south = (center.lat - dLat).coerceAtLeast(-85.0)
        val west = (center.lon - dLon).coerceAtLeast(-180.0)
        val north = (center.lat + dLat).coerceAtMost(85.0)
        val east = (center.lon + dLon).coerceAtMost(180.0)
        val out = ArrayList<SearchResult>()
        for (path in mapPaths) {
            if (!isActive()) break
            val index = SearchIndexFiles.indexFor(path)
            if (index != null && runCatching { out += fromIndex(index, query, lang, isActive) }.isSuccess) continue
            val handle = runCatching { openFile(path) }.getOrNull() ?: continue
            try {
                val map = MapsforgeFile(handle)
                val h = map.header
                if (h.minLat > north || h.maxLat < south || h.minLon > east || h.maxLon < west) continue
                // Points such as hotels, shops and springs only appear at the top zoom levels: read
                // those, a block at a time, and only what matches: a way's outline is read only
                // when its name does. (Reading all the names 25 km round Tel Aviv, outlines and all,
                // ran a phone out of memory in 1.2.0.)
                val matches = { tags: List<MfTag> ->
                    tags.firstOrNull { it.key == "name" }?.let { SearchText.bestScore(variants(it.value), q) } != null
                }
                map.readAreaByBlock(
                    17, maxOf(south, h.minLat), maxOf(west, h.minLon), minOf(north, h.maxLat), minOf(east, h.maxLon),
                    MfSelector.NAMED, matches,
                ) { data ->
                    for (poi in data.pois) {
                        val raw = poi.tags.firstOrNull { it.key == "name" }?.value ?: continue
                        val s = SearchText.bestScore(variants(raw), q) ?: continue
                        out += SearchResult(display(raw, lang), describe(poi.tags), poi.lat, poi.lon, SearchResult.Source.MAP, s, kind = kindTag(poi.tags))
                    }
                    for (way in data.ways) {
                        val raw = way.tags.firstOrNull { it.key == "name" }?.value ?: continue
                        val s = SearchText.bestScore(variants(raw), q) ?: continue
                        val ring = way.rings.firstOrNull() ?: continue
                        val mid = (ring.size / 2 / 2) * 2
                        val lat = way.labelLat ?: ring.getOrNull(mid) ?: continue
                        val lon = way.labelLon ?: ring.getOrNull(mid + 1) ?: continue
                        out += SearchResult(display(raw, lang), describe(way.tags), lat, lon, SearchResult.Source.MAP, s, kind = kindTag(way.tags))
                    }
                    isActive()
                }
            } catch (e: Exception) {
                // A damaged or unreadable map: search the others.
            } finally {
                runCatching { handle.close() }
            }
        }
        return SearchText.rank(out, center, 40)
    }

    /**
     * What [query] finds in the search index at [path]: the most important hits, scored by how
     * well their names match it (the words their settlement or house number had left out; a word
     * one letter off scores as a loose match).
     */
    private fun fromIndex(path: String, query: String, lang: String, isActive: () -> Boolean): List<SearchResult> =
        SearchIndex.open(path).use { idx ->
            val q = SearchIndex.normalize(query)
            val places = HashMap<Int, String>()
            idx.search(query, isActive = isActive).map { hit ->
                val e = hit.entry
                val raw = idx.name(e)
                val names = variants(raw).map(SearchIndex::normalize)
                val score = if (hit.loose) SearchResult.LOOSE else {
                    SearchText.bestScore(names, q) ?: SearchText.bestScore(names, hit.own.joinToString(" ")) ?: SearchResult.LOOSE
                }
                val where = e.where?.let { w -> places.getOrPut(w) { display(idx.name(idx.entry(w)), lang) } }
                val tags = listOfNotNull(
                    MfTag(e.kind.substringBefore('='), e.kind.substringAfter('=')),
                    idx.ele(e)?.let { MfTag("ele", it.toString()) },
                )
                val name = display(raw, lang)
                val house = hit.house
                if (house != null) {
                    SearchResult("$name ${house.number}", where ?: describe(tags), house.lat, house.lon, SearchResult.Source.MAP, score, kind = "addr=house")
                } else {
                    SearchResult(name, listOfNotNull(describe(tags), where).joinToString(" · "), e.lat, e.lon, SearchResult.Source.MAP, score, kind = e.kind)
                }
            }
        }

    // ---- online ----------------------------------------------------------------------------------

    const val PHOTON = "https://photon.komoot.io/api/"
    const val NOMINATIM = "https://nominatim.openstreetmap.org/search"

    /**
     * OpenStreetMap search online, each server in turn ([Sources]: the user's first, then Photon,
     * then Nominatim): Photon's results near [near] first. [fetch] downloads a URL as text
     * (throwing on errors). Names in [lang] where the server has it. Blocking. Nothing when online
     * search is off.
     */
    fun online(query: String, near: GeoPoint?, lang: String = I18n.contentLanguage, fetch: (url: String) -> String): List<SearchResult> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        var failed: Exception? = null
        for (server in Sources.addresses(SourceKind.SEARCH)) {
            try {
                return if (isNominatim(server)) parseNominatim(fetch(nominatimUrl(q, near, server)), q)
                else parsePhoton(fetch(photonUrl(q, near, server, lang)), q)
            } catch (e: Exception) {
                failed = e
            }
        }
        if (failed != null) throw failed
        return emptyList()
    }

    /**
     * Online results while typing: from the first search server when it is a Photon one, which is
     * made for that (Nominatim asks not to be used so, and a server of the user's own that is
     * Nominatim isn't swapped for another). Null when there's none to ask, or it's off. Throws on
     * errors (the full [online] search is still there on pressing search).
     */
    suspend fun suggest(query: String, near: GeoPoint?, lang: String = I18n.contentLanguage, fetch: suspend (url: String) -> String): List<SearchResult>? {
        val q = query.trim()
        if (q.length < SUGGEST_FROM) return null
        val server = Sources.addresses(SourceKind.SEARCH).firstOrNull() ?: return null
        if (isNominatim(server)) return null
        return parsePhoton(fetch(photonUrl(q, near, server, lang)), q)
    }

    /** Online results while typing from this many letters. */
    const val SUGGEST_FROM = 3

    /** The languages komoot's Photon server has names in ("default": each place's own). */
    private val PHOTON_LANGUAGES = setOf("en", "de", "fr")

    /**
     * The `lang` for komoot's Photon, which has only [PHOTON_LANGUAGES] (others are refused): the
     * app's language when it has it; else each place's own names when [query] is written in
     * another script than Latin (חיפה: the user is looking for names written so), else English.
     */
    fun photonLanguage(query: String, lang: String): String {
        val l = lang.lowercase().substringBefore('-').substringBefore('_')
        if (l in PHOTON_LANGUAGES) return l
        return if (query.any { it.isLetter() && it.code >= 0x250 }) "default" else "en"
    }

    /** A Nominatim server's address (else Photon's). */
    fun isNominatim(server: String): Boolean =
        server.contains("nominatim", ignoreCase = true) || server.trimEnd('/').endsWith("/search")

    /**
     * [near] biases the results toward it, but less than Photon's own default does: with that, a
     * search for "Jerusalem" from Haifa found only Haifa's Jerusalem Street, not the city.
     * The language goes to komoot's server only ([photonLanguage]); another Photon server gets
     * the platform's Accept-Language header, which it falls back from quietly.
     */
    fun photonUrl(q: String, near: GeoPoint?, server: String = PHOTON, lang: String = "en"): String =
        server.trimEnd('/') + "/?limit=15&q=" + urlEncode(q) +
            (near?.let { "&lat=${fixed(it.lat, 5)}&lon=${fixed(it.lon, 5)}&zoom=12&location_bias_scale=0.5" } ?: "") +
            (if ("photon.komoot.io" in server) "&lang=" + photonLanguage(q, lang) else "")

    fun nominatimUrl(q: String, near: GeoPoint?, server: String = NOMINATIM): String =
        server.trimEnd('/').let { if (it.endsWith("/search")) it else "$it/search" } + "?format=jsonv2&limit=10&q=" + urlEncode(q) +
            (near?.let { "&viewbox=${fixed(it.lon - 1, 4)},${fixed(it.lat + 1, 4)},${fixed(it.lon + 1, 4)},${fixed(it.lat - 1, 4)}" } ?: "")

    /**
     * Photon's GeoJSON answer. With the [query], each result's score is how well its name matches
     * it ([SearchText.score]; [ONLINE_LOOSE] for the server's looser matches); without, its place
     * in the answer.
     */
    fun parsePhoton(json: String, query: String? = null): List<SearchResult> {
        val q = query?.let(SearchText::normalize)
        val features = (Json.parseToJsonElement(json).jsonObject["features"] as? JsonArray) ?: return emptyList()
        return features.mapIndexedNotNull { i, el ->
            val f = el as? JsonObject ?: return@mapIndexedNotNull null
            val c = ((f["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray) ?: return@mapIndexedNotNull null
            val p = f["properties"] as? JsonObject ?: JsonObject(emptyMap())
            val street = listOfNotNull(p.str("street"), p.str("housenumber")).joinToString(" ").ifEmpty { null }
            val name = p.str("name") ?: street ?: p.str("city") ?: return@mapIndexedNotNull null
            val where = listOfNotNull(p.str("city")?.takeIf { it != name }, p.str("state"), p.str("country")).distinct().joinToString(", ")
            SearchResult(
                name, listOfNotNull(p.str("osm_value")?.let { kindOf(p.str("osm_key"), it) }, where.ifEmpty { null }).joinToString(" · "),
                c[1].jsonPrimitive.double, c[0].jsonPrimitive.double, SearchResult.Source.ONLINE,
                q?.let { SearchText.score(name, it) ?: ONLINE_LOOSE } ?: i,
                kind = p.str("osm_value")?.let { v -> p.str("osm_key")?.let { "$it=$v" } },
            )
        }
    }

    /** Nominatim's jsonv2 answer; [query] as for [parsePhoton]. */
    fun parseNominatim(json: String, query: String? = null): List<SearchResult> {
        val q = query?.let(SearchText::normalize)
        return Json.parseToJsonElement(json).jsonArray.mapIndexed { i, el ->
            val o = el.jsonObject
            val display = o.str("display_name") ?: ""
            val name = o.str("name") ?: display.substringBefore(',')
            SearchResult(
                name,
                listOfNotNull(o.str("type")?.let { kindOf(o.str("category"), it) }, display.substringAfter(", ", "").ifEmpty { null }).joinToString(" · "),
                o.getValue("lat").jsonPrimitive.content.toDouble(), o.getValue("lon").jsonPrimitive.content.toDouble(),
                SearchResult.Source.ONLINE,
                q?.let { SearchText.score(name, it) ?: ONLINE_LOOSE } ?: i,
                kind = o.str("type")?.let { t -> o.str("category")?.let { "$it=$t" } },
            )
        }
    }

    /**
     * The score of an online result whose name doesn't hold the query as typed (a spelling
     * mistake, another language's name): the server found it, so it's kept, after the closer matches.
     */
    const val ONLINE_LOOSE = 4

    /** A non-blank string (or number) field, like org.json's optString. */
    private fun JsonObject.str(key: String): String? {
        val v: JsonElement = this[key] ?: return null
        if (v is JsonNull || v !is JsonPrimitive) return null
        return v.content.takeIf { it.isNotBlank() }
    }

    // ---- names and kinds -------------------------------------------------------------------------

    /** mapsforge stores names in several languages as "local\ren\bEnglish\r…". */
    fun variants(raw: String): List<String> = raw.split('\r').map { it.substringAfter('\b') }.filter { it.isNotBlank() }

    /**
     * The name in [lang] if the map has it (as mapsforge's MapDataStore.extract), else the local
     * one. A place with names only in other languages ("en\bPizzeria") has no local one: its first.
     */
    fun display(raw: String, lang: String): String {
        val names = raw.split('\r')
        val local = '\b' !in names[0]
        var picked: String? = names[0].substringAfter('\b')
        if (lang.isNotBlank()) {
            var fallback: String? = null
            for (entry in if (local) names.drop(1) else names) {
                val parts = entry.split('\b')
                if (parts.size != 2) continue
                if (parts[0].equals(lang, ignoreCase = true)) {
                    picked = parts[1]
                    fallback = null
                    break
                }
                if (fallback == null && !parts[0].contains('-') && (lang.contains('-') || lang.contains('_')) &&
                    lang.lowercase().startsWith(parts[0].lowercase())
                ) fallback = parts[1]
            }
            if (fallback != null) picked = fallback
        }
        return picked?.takeIf { it.isNotBlank() } ?: variants(raw).firstOrNull() ?: raw
    }

    /** The most telling tag of a map item, as "key=value" ("place=town", "natural=spring"); null without one. */
    fun kindTag(tags: List<MfTag>): String? {
        for (key in KIND_KEYS) tags.firstOrNull { it.key == key }?.let { return "${it.key}=${it.value}" }
        return null
    }

    private val KIND_KEYS = listOf(
        "place", "natural", "tourism", "historic", "amenity", "shop", "leisure", "waterway", "highway", "route", "landuse", "building",
    )

    /** "Peak · 812 m", "Spring", "Village", "Path"… from the most telling tag, in the app's language. */
    fun describe(tags: List<MfTag>): String {
        val t = tags.associate { it.key to it.value }
        val words = T.poi
        val kind = when {
            t["place"] != null -> kindOf("place", t.getValue("place"))
            t["natural"] != null -> kindOf("natural", t.getValue("natural"))
            t["tourism"] != null -> kindOf("tourism", t.getValue("tourism"))
            t["historic"] != null -> kindOf("historic", t.getValue("historic"))
            t["amenity"] != null -> kindOf("amenity", t.getValue("amenity"))
            t["shop"] != null -> words.shop(kindOf("shop", t.getValue("shop")))
            t["leisure"] != null -> kindOf("leisure", t.getValue("leisure"))
            t["waterway"] != null -> kindOf("waterway", t.getValue("waterway"))
            t["highway"] in setOf("path", "footway", "track", "bridleway", "steps") -> words.path
            t["highway"] != null -> words.street
            t["route"] != null -> words.trail
            t["landuse"] != null -> kindOf("landuse", t.getValue("landuse"))
            t["building"] != null -> words.building
            else -> words.place
        }
        return listOfNotNull(kind, t["ele"]?.toDoubleOrNull()?.let { app.maparound.ui.Fmt.height(it.toInt()) }).joinToString(" · ")
    }

    /** What an OSM tag ([key]=[value]) says a place is, in the app's language ("Peak"; else the value in words). */
    private fun kindOf(key: String?, value: String): String = T.poi.searchKind("$key=$value", humanize(value))

    fun humanize(v: String) = v.replace('_', ' ').replaceFirstChar { it.titlecase() }
}
