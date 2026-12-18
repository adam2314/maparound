package app.maparound.stats

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Plain Kotlin: Israel's cell sites, the networks' antennas as the Ministry of Environmental
// Protection permits them (its register on data.gov.il, updated every month). Unit-tested.

object Antennas {
    /** A site's tap key: "data:a:<the register's id>". */
    const val TAP = "data:a:"

    /** The register of active sites on data.gov.il; its newest table is read. */
    const val DATASET = "antennaactive"

    /**
     * The networks (the legend's classes, in this order). Partner and HOT Mobile share one network
     * (PHI); the virtual operators ride on these.
     */
    enum class Network { CELLCOM, PELEPHONE, PHI }

    /** What a site is, as the register says: a mast on the ground, one on a roof, a small site indoors… */
    enum class Kind { GROUND_MAST, ROOFTOP_MAST, SMALL_INDOOR, SMALL_OUTDOOR, ROOFTOP_POLE, ON_A_WALL, WIRELESS_ACCESS, OTHER }

    /**
     * An active site: the register's id, its network, its number at the network, where it is (and
     * its address as the register writes it), what it is, the generations it serves (2 to 5), when
     * it was allowed to transmit, the most measured round it as a share of the health limit (%), and
     * its operating permit's PDF.
     */
    data class Site(
        val id: Long,
        val network: Network,
        val number: String,
        val lat: Double,
        val lon: Double,
        val city: String,
        val address: String,
        val kind: Kind,
        /** The register's own words for [kind] (Hebrew). */
        val kindHe: String,
        val generations: List<Int>,
        val permitted: LocalDate?,
        val radiationPercent: Double?,
        val permitUrl: String?,
    ) {
        /** The newest generation it serves ("5G"), or null. */
        val newest: String? get() = generations.maxOrNull()?.let { "${it}G" }
    }

    /** The legend's colours: Cellcom purple, Pelephone blue, Partner & HOT teal. */
    private val COLORS = listOf("#8E24AA", "#1E88E5", "#00897B")

    val classes: List<StatClass>
        get() = Network.entries.map { StatClass(app.maparound.i18n.T.live.networks[it.ordinal], COLORS[it.ordinal]) }

    /** The register's columns read (its Hebrew names), in the order asked for. */
    private val FIELDS = listOf(
        "ID", "חברה", "מס' אתר", "עיר", "כתובת האתר", "X_ITM", "Y_ITM", "סוג אתר",
        "תאריך היתר הפעלה", "תוצאה מירבית ב% ביחס לסף הבריאות", "קובץ הפעלה", "טכנולוגיית שידור",
    )

    /** All of [resourceId]'s rows, only the columns used, as lists (2 MB rather than 8). */
    fun tableUrl(resourceId: String): String =
        "${IsraelLocalities.API}datastore_search?resource_id=$resourceId&limit=50000&records_format=lists&fields=" +
            app.maparound.shared.util.urlEncode(FIELDS.joinToString(","))

    private val json = Json { ignoreUnknownKeys = true }

    /** The active sites in a table ([tableUrl]'s answer), by the columns' names it gives; none it can't read. */
    fun parse(tableJson: String): List<Site> = runCatching {
        val result = json.parseToJsonElement(tableJson).jsonObject["result"]!!.jsonObject
        val names = result["fields"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        val at = FIELDS.associateWith { names.indexOf(it) }
        result["records"]!!.jsonArray.mapNotNull { row -> (row as? JsonArray)?.let { site(it, at) } }
    }.getOrDefault(emptyList())

    private fun site(row: JsonArray, at: Map<String, Int>): Site? {
        fun text(name: String): String? = at[name]?.takeIf { it >= 0 }?.let { row.getOrNull(it) as? JsonPrimitive }
            ?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        fun number(name: String): Double? = at[name]?.takeIf { it >= 0 }?.let { row.getOrNull(it) as? JsonPrimitive }
            ?.let { it.doubleOrNull ?: it.contentOrNull?.trim()?.toDoubleOrNull() }
        val id = number("ID")?.toLong() ?: return null
        val network = network(text("חברה")) ?: return null
        val tech = text("טכנולוגיית שידור").orEmpty()
        // Listed, but not transmitting.
        if ("לא פעיל" in tech) return null
        val x = number("X_ITM") ?: return null
        val y = number("Y_ITM") ?: return null
        // Israel's grid: anything else is a typing slip.
        if (x !in 100_000.0..300_000.0 || y !in 350_000.0..850_000.0) return null
        val (lat, lon) = Itm.toLatLon(x, y)
        val kindHe = text("סוג אתר").orEmpty()
        return Site(
            id = id,
            network = network,
            number = text("מס' אתר").orEmpty(),
            lat = lat,
            lon = lon,
            city = words(text("עיר").orEmpty()),
            address = words(text("כתובת האתר").orEmpty()),
            kind = kind(kindHe),
            kindHe = kindHe,
            generations = generations(tech),
            permitted = text("תאריך היתר הפעלה")?.let(::date),
            radiationPercent = number("תוצאה מירבית ב% ביחס לסף הבריאות")?.takeIf { it >= 0 },
            permitUrl = text("קובץ הפעלה")?.takeIf { it.startsWith("http://") || it.startsWith("https://") },
        )
    }

    /**
     * The register's Hebrew as it's written: its backticks are a geresh (רח` → רח׳) and two of them
     * gershayim (בני עי``ש → בני עי״ש); doubled spaces and "תל אביב -יפו"'s stray one go.
     */
    fun words(s: String): String = s.replace("``", "\u05F4").replace('`', '\u05F3')
        .replace(Regex("\\s+"), " ").replace(Regex(" -(?=\\S)"), "-").trim()

    /** The register's company: Cellcom, Pelephone, or PHI (serving HOT and Partner). */
    fun network(company: String?): Network? {
        val c = company ?: return null
        return when {
            "סלקום" in c -> Network.CELLCOM
            "פלאפון" in c -> Network.PELEPHONE
            "PHI" in c || "פרטנר" in c || "הוט" in c -> Network.PHI
            else -> null
        }
    }

    /** The generations in the register's "דור 2 3 4 5" (sorted, 2 to 5). */
    fun generations(tech: String): List<Int> =
        Regex("[2-5]").findAll(tech).map { it.value.toInt() }.distinct().sorted().toList()

    fun kind(he: String): Kind = when {
        "תורן קרקעי" in he -> Kind.GROUND_MAST
        "תורן על הגג" in he -> Kind.ROOFTOP_MAST
        "זעיר פנימי" in he -> Kind.SMALL_INDOOR
        "זעיר חיצוני" in he -> Kind.SMALL_OUTDOOR
        "עוקץ" in he -> Kind.ROOFTOP_POLE
        "משתפלת" in he -> Kind.ON_A_WALL
        "גישה אלחוטי" in he -> Kind.WIRELESS_ACCESS
        else -> Kind.OTHER
    }

    /** "23/01/2023" (day/month/year), or null. */
    fun date(text: String): LocalDate? {
        val p = text.trim().split('/')
        if (p.size != 3) return null
        val (d, m, y) = p.map { it.trim().toIntOrNull() ?: return null }
        return runCatching { LocalDate(y, m, d) }.getOrNull()
    }

    /** The sites as GeoJSON, without the [hidden] networks; each labelled with its newest generation. */
    fun geoJson(sites: List<Site>, hidden: Set<Int>): String {
        val sb = StringBuilder("""{"type":"FeatureCollection","features":[""")
        var first = true
        for (s in sites) {
            if (s.network.ordinal in hidden) continue
            if (!first) sb.append(',')
            first = false
            sb.append("""{"type":"Feature","geometry":{"type":"Point","coordinates":[""")
                .append(round(s.lon)).append(',').append(round(s.lat))
                .append("""]},"properties":{"tap":"$TAP${s.id}","color":"${COLORS[s.network.ordinal]}","label":"""")
                .append(s.newest.orEmpty()).append("\"}}")
        }
        return sb.append("]}").toString()
    }

    /** How many of [sites] each network has (the legend's order). */
    fun counts(sites: List<Site>): List<Int> = Network.entries.map { n -> sites.count { it.network == n } }

    /** To about 10 cm. */
    private fun round(v: Double): Double = kotlin.math.round(v * 1e6) / 1e6
}
