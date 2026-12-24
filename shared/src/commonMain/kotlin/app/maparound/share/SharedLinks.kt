package app.maparound.share

import app.maparound.routing.GeoPoint
import app.maparound.routing.RouteProfile
import app.maparound.shared.util.fixed
import app.maparound.shared.util.urlDecode
import app.maparound.shared.util.urlEncode

// Plain Kotlin: reading locations/routes out of links and text other apps send us, and building
// links we send. Unit-tested.

/** Something that was shared with MapAround. */
sealed class Shared {
    data class Point(val lat: Double, val lon: Double, val label: String? = null, val zoom: Int? = null) : Shared()
    data class Route(val points: List<GeoPoint>, val profile: RouteProfile?) : Shared()

    /** A route or track itself, from a MapAround track link ([TrackLink]); [name] null when it had none. */
    data class Track(val name: String?, val points: List<GeoPoint>) : Shared()
}

/**
 * The map link that goes with what's shared (a point, a place, a route or track, a GPX file's text):
 * only the one chosen (Settings → Sharing), MapAround's unless another is, or all of them.
 */
enum class ShareLink { MAPAROUND, GOOGLE, OSM, ALL }

object SharedLinks {
    /** The link shared: the user's choice (Settings → Sharing), set by the settings at start. */
    var shareLink: ShareLink = ShareLink.MAPAROUND

    // ---- reading -------------------------------------------------------------------------------

    /** Short links that only contain coordinates after following their redirects. */
    fun shortLink(text: String): String? =
        Regex("""https?://(maps\.app\.goo\.gl|goo\.gl/maps|g\.co/kgs|maps\.google\.[a-z.]+/\?cid=)[^\s]*""", RegexOption.IGNORE_CASE)
            .find(text)?.value

    /**
     * The place a link only names, without where it is: Google Maps' search (`?q=Café X, Herzl 5,
     * Tel Aviv&ftid=0x…`, where some places shared from Google Maps lead) or place page without a
     * position, or a geo: address (`geo:0,0?q=Herzl 5, Tel Aviv`). MapAround looks the name up.
     * Null when the text has no such link (or its link says where: [parse]).
     */
    fun placeName(text: String): String? {
        val link = Regex("""https?://(?:www\.|maps\.)?google\.[a-z.]+/[^\s]*|geo:[^\s]*""", RegexOption.IGNORE_CASE).find(text)?.value ?: return null
        if (link.startsWith("http", ignoreCase = true) && !Regex("""//maps\.|/maps""", RegexOption.IGNORE_CASE).containsMatchIn(link)) return null
        val raw = Regex("""[?&](?:q|query)=([^&#]+)""").find(link)?.groupValues?.get(1)
            ?: Regex("""/maps/place/([^/@?#]+)""").find(link)?.groupValues?.get(1)
            ?: return null
        val name = runCatching { urlDecode(raw) }.getOrDefault(raw.replace('+', ' ')).trim()
        return name.takeIf { it.isNotEmpty() && app.maparound.tools.Coords.parse(it) == null }
    }

    /**
     * A GPX file's address in a text: a link to a `.gpx` file, or the web app's `?gpx=<link>`.
     * Null if there's none.
     */
    fun gpxLink(text: String): String? {
        Regex("""[?&]gpx=([^&#\s]+)""").find(text)?.let { m ->
            return runCatching { urlDecode(m.groupValues[1]) }.getOrNull()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        }
        return Regex("""https?://[^\s"'<>]+?\.gpx(?:[?#][^\s"'<>]*)?(?=$|[\s"'<>])""", RegexOption.IGNORE_CASE).find(text)?.value
    }

    /** A name for the track from its GPX link: the file's name ("Wadi Qelt" from …/Wadi%20Qelt.gpx). */
    fun gpxName(url: String): String =
        url.substringBefore('#').substringBefore('?').trimEnd('/').substringAfterLast('/')
            .let { runCatching { urlDecode(it) }.getOrDefault(it) }
            .replace(Regex("""\.gpx$""", RegexOption.IGNORE_CASE), "").replace('_', ' ').trim().ifEmpty { "GPX" }

    /** Finds a location or route in a link, a geo: URI or free text. Null if there is none. */
    fun parse(input: String): Shared? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        // A MapAround track link: the line itself, before anything decodes the address.
        TrackLink.parse(raw)?.let { return it }
        val label = labelFrom(raw)
        val text = decode(raw)

        route(text)?.let { return it }

        // geo:lat,lon?q=lat,lon(label)  /  geo:0,0?q=lat,lon(label)  /  geo:lat,lon?z=15
        Regex("""geo:(-?\d+(?:\.\d+)?),\s*(-?\d+(?:\.\d+)?)""").find(text)?.let { m ->
            val q = Regex("""[?&]q=(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*(?:\(([^)]*)\))?""").find(text)
            val z = Regex("""[?&]z=(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            if (q != null) point(q.groupValues[1], q.groupValues[2], q.groupValues[3].ifBlank { null } ?: label, z)?.let { return it }
            point(m.groupValues[1], m.groupValues[2], label, z)?.let { return it }
        }

        // Google "data" parameter (exact place position): !3d<lat>!4d<lon>
        Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""").find(text)?.let { m ->
            point(m.groupValues[1], m.groupValues[2], googlePlace(text) ?: label, zoomOf(text))?.let { return it }
        }
        // Query parameters used by Google, Apple, Waze, OSM routing…
        Regex("""[?&#](?:q|query|ll|sll|center|destination|daddr|to|loc)=(?:loc:)?(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)""")
            .find(text)?.let { m ->
                point(m.groupValues[1], m.groupValues[2], googlePlace(text) ?: appleLabel(text) ?: label, zoomOf(text))?.let { return it }
            }
        // Google's search for coordinates, where a dropped pin's short link leads: /maps/search/31.18,+34.57
        Regex("""/maps/search/(-?\d+(?:\.\d+)?),\s*\+?(-?\d+(?:\.\d+)?)""").find(text)?.let { m ->
            point(m.groupValues[1], m.groupValues[2], label, zoomOf(text))?.let { return it }
        }
        // OpenStreetMap marker
        Regex("""[?&]mlat=(-?\d+(?:\.\d+)?)&mlon=(-?\d+(?:\.\d+)?)""").find(text)?.let { m ->
            point(m.groupValues[1], m.groupValues[2], label, zoomOf(text))?.let { return it }
        }
        // Google viewport "@lat,lon,15z"
        Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)(?:,(\d+(?:\.\d+)?)z)?""").find(text)?.let { m ->
            point(m.groupValues[1], m.groupValues[2], googlePlace(text) ?: label, m.groupValues[3].toDoubleOrNull()?.toInt())?.let { return it }
        }
        // map=zoom/lat/lon (OSM, many web maps)
        Regex("""map=(\d+(?:\.\d+)?)/(-?\d+\.\d+)/(-?\d+\.\d+)""").find(text)?.let { m ->
            point(m.groupValues[2], m.groupValues[3], label, m.groupValues[1].toDoubleOrNull()?.toInt())?.let { return it }
        }
        // Degrees, minutes, seconds: 32°00'54.4"N 34°56'31.5"E
        val dms = Regex("""(\d{1,3})[°º]\s*(\d{1,2})['′]\s*(\d{1,2}(?:\.\d+)?)["″]?\s*([NSns])[,\s]+(\d{1,3})[°º]\s*(\d{1,2})['′]\s*(\d{1,2}(?:\.\d+)?)["″]?\s*([EWew])""")
        dms.find(text)?.let { m ->
            val g = m.groupValues
            val lat = (g[1].toDouble() + g[2].toDouble() / 60 + g[3].toDouble() / 3600) * if (g[4].equals("S", true)) -1 else 1
            val lon = (g[5].toDouble() + g[6].toDouble() / 60 + g[7].toDouble() / 3600) * if (g[8].equals("W", true)) -1 else 1
            point(lat.toString(), lon.toString(), label, null)?.let { return it }
        }
        // Plain decimal pair "32.01512, 34.94208" (needs a decimal point, to avoid matching other numbers)
        Regex("""(?<![\d.])(-?\d{1,2}\.\d{3,})\s*[,;\s]\s*(-?\d{1,3}\.\d{3,})(?![\d.])""").find(text)?.let { m ->
            point(m.groupValues[1], m.groupValues[2], label, null)?.let { return it }
        }
        return null
    }

    /** Routes: BRouter-Web (lonlats=lon,lat;…), Google directions (/dir/lat,lon/lat,lon), OSM directions. */
    private fun route(text: String): Shared.Route? {
        Regex("""lonlats=([-\d.,;|]+)""").find(text)?.let { m ->
            val pts = m.groupValues[1].split(';', '|').mapNotNull { pair ->
                val (lon, lat) = pair.split(',').takeIf { it.size >= 2 } ?: return@mapNotNull null
                valid(lat.toDoubleOrNull(), lon.toDoubleOrNull())
            }
            val profile = Regex("""profile=([\w-]+)""").find(text)?.groupValues?.get(1)?.let(::profileOf)
            if (pts.size >= 2) return Shared.Route(pts, profile)
        }
        Regex("""/maps/dir/((?:-?\d+\.\d+,-?\d+\.\d+/?){2,})""").find(text)?.let { m ->
            val pts = m.groupValues[1].split('/').filter { it.isNotBlank() }.mapNotNull { pair ->
                val (lat, lon) = pair.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
                valid(lat.toDoubleOrNull(), lon.toDoubleOrNull())
            }
            if (pts.size >= 2) return Shared.Route(pts, null)
        }
        // Google directions API form: origin=lat,lon&destination=lat,lon&waypoints=lat,lon|lat,lon
        val origin = Regex("""[?&]origin=(-?\d+\.\d+),(-?\d+\.\d+)""").find(text)
        val dest = Regex("""[?&]destination=(-?\d+\.\d+),(-?\d+\.\d+)""").find(text)
        if (origin != null && dest != null) {
            val via = Regex("""[?&]waypoints=([-\d.,|]+)""").find(text)?.groupValues?.get(1)?.split('|').orEmpty()
                .mapNotNull { p -> p.split(',').takeIf { it.size == 2 }?.let { valid(it[0].toDoubleOrNull(), it[1].toDoubleOrNull()) } }
            val pts = listOfNotNull(valid(origin.groupValues[1].toDouble(), origin.groupValues[2].toDouble())) + via +
                listOfNotNull(valid(dest.groupValues[1].toDouble(), dest.groupValues[2].toDouble()))
            val mode = Regex("""travelmode=(\w+)""").find(text)?.groupValues?.get(1)
            if (pts.size >= 2) return Shared.Route(pts, when (mode) { "walking" -> RouteProfile.HIKE; "bicycling" -> RouteProfile.BIKE; "driving" -> RouteProfile.CAR; else -> null })
        }
        // OSM directions: route=lat,lon;lat,lon
        Regex("""[?&]route=(-?\d+\.\d+)(?:%2C|,)(-?\d+\.\d+)(?:%3B|;)(-?\d+\.\d+)(?:%2C|,)(-?\d+\.\d+)""").find(text)?.let { m ->
            val a = valid(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
            val b = valid(m.groupValues[3].toDouble(), m.groupValues[4].toDouble())
            if (a != null && b != null) return Shared.Route(listOf(a, b), null)
        }
        return null
    }

    private fun profileOf(id: String): RouteProfile? = when {
        id.startsWith("hiking") || id == "shortest" -> RouteProfile.HIKE
        id.contains("bike") || id == "trekking" || id == "mtb" || id == "gravel" -> RouteProfile.BIKE
        id.startsWith("car") || id == "moped" -> RouteProfile.CAR
        id == "jeep" -> RouteProfile.JEEP
        else -> null
    }

    private fun point(lat: String, lon: String, label: String?, zoom: Int?): Shared.Point? {
        val p = valid(lat.toDoubleOrNull(), lon.toDoubleOrNull()) ?: return null
        return Shared.Point(p.lat, p.lon, label?.trim()?.takeIf { it.isNotEmpty() }, zoom?.coerceIn(2, 19))
    }

    private fun valid(lat: Double?, lon: Double?): GeoPoint? {
        if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        if (lat == 0.0 && lon == 0.0) return null
        return GeoPoint(lat, lon)
    }

    private fun zoomOf(text: String): Int? =
        Regex("""[?&](?:z|zoom)=(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""map=(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex(""",(\d+(?:\.\d+)?)z""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.toInt()

    /** Google place name: /maps/place/<name>/@… */
    private fun googlePlace(text: String): String? =
        Regex("""/maps/place/([^/@?]+)""").find(text)?.groupValues?.get(1)?.replace('+', ' ')?.takeIf { !it.first().isDigit() && !it.startsWith("-") }

    private fun appleLabel(text: String): String? =
        if ("maps.apple.com" in text) Regex("""[?&]q=([^&]+)""").find(text)?.groupValues?.get(1)?.replace('+', ' ')
            ?.takeUnless { Regex("""^-?\d+\.\d+,""").containsMatchIn(it) } else null

    /** A short first line that isn't a link, e.g. "Mount Tabor" in "Mount Tabor\nhttps://…". */
    private fun labelFrom(text: String): String? {
        val first = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        if (first.contains("://") || first.startsWith("geo:") || first.length > 60) return null
        if (Regex("""-?\d+\.\d+\s*,\s*-?\d+\.\d+""").containsMatchIn(first)) return null
        // Coordinates in any format (a shared point without a name starts with them: UTM, MGRS…).
        if (app.maparound.tools.Coords.parse(first) != null) return null
        return first.removeSuffix(":").trim().takeIf { it.isNotEmpty() }
    }

    private fun decode(s: String): String = runCatching { urlDecode(s.replace("+", "%2B")) }.getOrDefault(s)

    // ---- writing -------------------------------------------------------------------------------

    private fun f(v: Double) = fixed(v, 6).trimEnd('0').trimEnd('.')

    fun googleLink(lat: Double, lon: Double): String =
        "https://www.google.com/maps/search/?api=1&query=${f(lat)},${f(lon)}"

    fun osmLink(lat: Double, lon: Double, zoom: Int = 16): String =
        "https://www.openstreetmap.org/?mlat=${f(lat)}&mlon=${f(lon)}#map=$zoom/${f(lat)}/${f(lon)}"

    /** MapAround's web app. */
    const val WEB_APP = "https://maparound.app/app/"

    /** The point in MapAround's web app: the same pinpoint link as openstreetmap.org's, on MapAround's site. */
    fun webAppLink(lat: Double, lon: Double, zoom: Int = 16): String =
        "$WEB_APP?mlat=${f(lat)}&mlon=${f(lon)}#map=$zoom/${f(lat)}/${f(lon)}"

    /**
     * HTML that puts the web app's map at [src] (an `?embed` address) in another web page, as wide
     * as the page's column.
     */
    fun iframe(src: String, title: String): String =
        "<iframe src=\"${html(src)}\" title=\"${html(title)}\" width=\"100%\" height=\"450\" " +
            "style=\"border:0\" loading=\"lazy\"></iframe>"

    private fun html(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

    fun geoUri(lat: Double, lon: Double, label: String?): String =
        "geo:${f(lat)},${f(lon)}?q=${f(lat)},${f(lon)}" +
            (label?.takeIf { it.isNotBlank() }?.let { "(" + urlEncode(it).replace("+", "%20") + ")" } ?: "")

    /**
     * Opens the route on brouter.de's website, recalculated with the same profile; the Jeep's is
     * MapAround's own, which the website hasn't got: by car there.
     */
    fun brouterWebLink(waypoints: List<GeoPoint>, profile: RouteProfile?): String? {
        if (waypoints.size < 2) return null
        val c = waypoints.first()
        val lonlats = waypoints.joinToString(";") { "${f(it.lon)},${f(it.lat)}" }
        val p = if (profile == RouteProfile.JEEP) RouteProfile.CAR.brouterProfile else profile?.brouterProfile ?: "hiking-mountain"
        return "https://brouter.de/brouter-web/#map=13/${f(c.lat)}/${f(c.lon)}&lonlats=$lonlats&profile=$p"
    }

    /** Google Maps directions through up to 9 stops. */
    fun googleDirectionsLink(waypoints: List<GeoPoint>, profile: RouteProfile?): String? {
        if (waypoints.size < 2) return null
        val pts = if (waypoints.size > 11) listOf(waypoints.first()) + waypoints.subList(1, waypoints.lastIndex).let { mid ->
            val step = mid.size / 9.0
            (0 until 9).map { mid[(it * step).toInt()] }
        } + waypoints.last() else waypoints
        fun ll(p: GeoPoint) = "${f(p.lat)},${f(p.lon)}"
        val via = pts.subList(1, pts.lastIndex).joinToString("|") { ll(it) }
        val mode = when (profile) {
            RouteProfile.BIKE -> "bicycling"
            RouteProfile.CAR, RouteProfile.JEEP -> "driving"
            else -> "walking"
        }
        return "https://www.google.com/maps/dir/?api=1&origin=${ll(pts.first())}&destination=${ll(pts.last())}" +
            (if (via.isNotEmpty()) "&waypoints=" + via.replace("|", "%7C") else "") + "&travelmode=$mode"
    }

    /**
     * Text for sharing a point: name, coordinates (in the format chosen, Settings → Units & formats)
     * and the map link chosen ([link]: MapAround's unless another is), or all of them.
     */
    fun pointText(lat: Double, lon: Double, label: String?, link: ShareLink = shareLink): String = buildString {
        label?.takeIf { it.isNotBlank() }?.let { appendLine(it) }
        appendLine(app.maparound.ui.Fmt.point(lat, lon))
        if (link == ShareLink.GOOGLE || link == ShareLink.ALL) appendLine("Google Maps: ${googleLink(lat, lon)}")
        if (link == ShareLink.OSM || link == ShareLink.ALL) appendLine("OpenStreetMap: ${osmLink(lat, lon)}")
        if (link == ShareLink.MAPAROUND || link == ShareLink.ALL) appendLine("MapAround: ${webAppLink(lat, lon)}")
    }.trimEnd()
}
