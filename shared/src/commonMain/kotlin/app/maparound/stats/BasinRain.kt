package app.maparound.stats

import app.maparound.routing.GeoPoint
import app.maparound.tools.Basin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sqrt

// The rain over a drainage basin (docs/DRAINAGE_BASIN_PLAN.md, step 5): Open-Meteo's hourly
// forecast for points spread over it, the past day and the next two. Plain Kotlin. Unit-tested.

/** Even–odd: whether [p] is inside a basin's outline (its outer ring, not in a hole). */
internal fun insideOutline(p: GeoPoint, rings: List<List<GeoPoint>>): Boolean {
    var inside = false
    for (ring in rings) {
        var j = ring.size - 1
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[j]
            if ((a.lat > p.lat) != (b.lat > p.lat) && p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon) inside = !inside
            j = i
        }
    }
    return inside
}

/**
 * Rain over a basin, hour by hour, from [points] points spread over it. [nowMillis]: when it was
 * asked; hours starting before that are past.
 */
class BasinRain(val hours: List<Hour>, val nowMillis: Long, val points: Int, private val perPoint: List<List<Double?>>) {
    /** An hour (when it starts): the basin's average over the points, and its wettest point's. */
    class Hour(val timeMillis: Long, val meanMm: Double, val maxMm: Double)

    private fun ahead(i: Int) = hours[i].timeMillis + HOUR_MS > nowMillis

    /** The past day's rain: the basin's average, and the wettest point's. */
    val pastMm: Double get() = hours.indices.filterNot(::ahead).sumOf { hours[it].meanMm }
    val pastWettestMm: Double get() = wettest { !ahead(it) }

    /** The next two days' rain: the basin's average, and the wettest point's. */
    val nextMm: Double get() = hours.indices.filter(::ahead).sumOf { hours[it].meanMm }
    val nextWettestMm: Double get() = wettest(::ahead)

    private fun wettest(take: (Int) -> Boolean): Double =
        perPoint.maxOfOrNull { series -> series.indices.filter(take).sumOf { series[it] ?: 0.0 } } ?: 0.0

    /**
     * The three hours ahead with the most rain over the basin: when they start, or null when none
     * brings any to speak of.
     */
    val peakStartMillis: Long?
        get() {
            val ahead = hours.indices.filter(::ahead)
            var best: Int? = null
            var bestMm = PEAK_MIN_MM
            for (k in ahead) {
                val mm = (k until minOf(k + PEAK_HOURS, hours.size)).sumOf { hours[it].meanMm }
                if (mm > bestMm) {
                    bestMm = mm
                    best = k
                }
            }
            return best?.let { hours[it].timeMillis }
        }

    /** Whether any rain worth a word is forecast over it. */
    val rainAhead: Boolean get() = nextMm >= SOME_MM || nextWettestMm >= SOME_MM * 5

    companion object {
        const val HOUR_MS = 3_600_000L
        const val PEAK_HOURS = 3
        private const val PEAK_MIN_MM = 0.2
        private const val SOME_MM = 0.2

        /** The past this many hours, and this many ahead. */
        const val PAST_HOURS = 24
        const val NEXT_HOURS = 48

        /** At most this many points over a basin (Open-Meteo's models are 2 to 11 km apart). */
        const val MAX_POINTS = 9

        /** Points closer than this add nothing (the models' finest grid). */
        private const val MIN_SPACING_M = 2_000.0

        /**
         * Up to [n] points spread evenly over [b], inside its outline: on a lattice as fine as its
         * area shares among [n], but no finer than [MIN_SPACING_M]. Its outlet when none falls inside.
         */
        fun points(b: Basin, n: Int = MAX_POINTS): List<GeoPoint> {
            val outer = b.outline.firstOrNull()?.takeIf { it.size >= 3 } ?: return listOf(b.outlet)
            val minLat = outer.minOf { it.lat }
            val maxLat = outer.maxOf { it.lat }
            val minLon = outer.minOf { it.lon }
            val maxLon = outer.maxOf { it.lon }
            val mLat = 111_195.0
            val mLon = mLat * cos((minLat + maxLat) / 2 * PI / 180)
            fun lattice(spacing: Double): List<GeoPoint> {
                val rows = ceil((maxLat - minLat) / (spacing / mLat)).toInt().coerceAtLeast(1)
                val cols = ceil((maxLon - minLon) / (spacing / mLon)).toInt().coerceAtLeast(1)
                return buildList {
                    for (r in 0 until rows) for (c in 0 until cols) {
                        // Each lattice cell's middle (so a small basin still gets its own).
                        val p = GeoPoint(minLat + (r + 0.5) * (maxLat - minLat) / rows, minLon + (c + 0.5) * (maxLon - minLon) / cols)
                        if (insideOutline(p, b.outline)) add(p)
                    }
                }
            }
            // Too many: coarser; too few in a big enough basin: finer (not below the floor). The
            // most that fit, a few tries at most.
            var spacing = max(sqrt(b.areaM2 / n), MIN_SPACING_M)
            var best = emptyList<GeoPoint>()
            repeat(20) {
                val got = lattice(spacing)
                if (got.size <= n && got.size > best.size) best = got
                spacing = when {
                    got.size > n -> spacing * 1.2
                    got.size < n / 2 && spacing > MIN_SPACING_M -> max(spacing / 1.2, MIN_SPACING_M)
                    else -> return best.ifEmpty { listOf(b.outlet) }
                }
            }
            return best.ifEmpty { listOf(b.outlet) }
        }

        /** The hourly rain at [points] (one request; Open-Meteo answers a list for several). */
        fun url(base: String, points: List<GeoPoint>): String =
            "$base?latitude=${points.joinToString(",") { fmt(it.lat) }}&longitude=${points.joinToString(",") { fmt(it.lon) }}" +
                "&hourly=precipitation&past_hours=$PAST_HOURS&forecast_hours=$NEXT_HOURS&timezone=GMT&timeformat=unixtime"

        /** The answer to [url], asked at [nowMillis]; null when it has no hours. */
        fun parse(json: String, nowMillis: Long): BasinRain? {
            val items: List<JsonObject> = when (val root = Json.parseToJsonElement(json)) {
                is JsonArray -> root.mapNotNull { it as? JsonObject }
                is JsonObject -> listOf(root)
                else -> emptyList()
            }
            val series = items.mapNotNull { it["hourly"] as? JsonObject }
            val times = series.firstOrNull()?.let { h -> (h["time"] as? JsonArray)?.map { (it as? JsonPrimitive)?.longOrNull ?: 0L } }
                ?.takeIf { it.isNotEmpty() } ?: return null
            val perPoint = series.map { h -> values(h["precipitation"]).let { v -> times.indices.map { v.getOrNull(it) } } }
            val hours = times.indices.map { i ->
                val got = perPoint.mapNotNull { it[i] }
                Hour(times[i] * 1000, if (got.isEmpty()) 0.0 else got.sum() / got.size, got.maxOrNull() ?: 0.0)
            }
            return BasinRain(hours, nowMillis, perPoint.size, perPoint)
        }

        private fun values(e: JsonElement?): List<Double?> =
            (e as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull }.orEmpty()

        private fun fmt(v: Double): String = ((v * 1e4).roundToLong() / 1e4).toString()
    }
}
