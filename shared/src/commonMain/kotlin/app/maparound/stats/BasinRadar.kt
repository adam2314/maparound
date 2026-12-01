package app.maparound.stats

import app.maparound.routing.GeoPoint
import app.maparound.tools.Basin
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

// What the rain radar shows over a drainage basin now (docs/DRAINAGE_BASIN_PLAN.md, step 5):
// RainViewer's newest picture, its colours read back as dBZ. Plain Kotlin. Unit-tested.

/** RainViewer's colours ([RadarColorTable]) back to what they show: dBZ, and whether it's snow. */
object RadarColors {
    /** Pixels fainter than this (alpha, 0–255) show nothing. */
    const val MIN_ALPHA = 0x20

    private class Entry(val dbz: Int, val r: Int, val g: Int, val b: Int, val snow: Boolean)

    private val entries: List<Entry> by lazy { parse(RadarColorTable.RAIN, false) + parse(RadarColorTable.SNOW, true) }

    private fun parse(table: String, snow: Boolean) = table.split(' ').filter { it.isNotBlank() }.map { e ->
        val (dbz, hex) = e.split(':')
        val c = hex.toInt(16)
        Entry(dbz.toInt(), c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF, snow)
    }

    /**
     * The echo an ARGB pixel shows: the nearest colour's dBZ, and whether it's snow; null for
     * nothing. The pictures are smoothed, so colours fall between the table's: the nearest wins.
     */
    fun echo(argb: Int): Pair<Int, Boolean>? {
        if ((argb ushr 24) < MIN_ALPHA) return null
        val r = argb shr 16 and 0xFF
        val g = argb shr 8 and 0xFF
        val b = argb and 0xFF
        val best = entries.minBy { e -> (e.r - r) * (e.r - r) + (e.g - g) * (e.g - g) + (e.b - b) * (e.b - b) }
        return best.dbz to best.snow
    }

    /** The rain rate a reflectivity stands for, mm an hour (Marshall–Palmer: Z = 200 R^1.6). */
    fun mmPerHour(dbz: Int): Double = (10.0.pow(dbz / 10.0) / 200).pow(1 / 1.6)
}

/**
 * What the radar showed over a basin at [timeMillis]: the share of it under rain or snow (0–1),
 * the strongest echo there (dBZ, null when none), and whether that's snow. [pixels]: how many of
 * the radar's pixels (about a kilometre across) it was read from.
 */
class RadarReading(val timeMillis: Long, val wetShare: Double, val maxDbz: Int?, val snow: Boolean, val pixels: Int) {
    /** The heaviest rain rate there, mm an hour, or null. */
    val maxMmPerHour: Double? get() = maxDbz?.let(RadarColors::mmPerHour)
}

object BasinRadar {
    /** The radar's tiles go to zoom 7 ([RainRadar.MAX_ZOOM]): pixels about a kilometre across. */
    const val ZOOM = RainRadar.MAX_ZOOM
    const val TILE = 256

    /** Echoes weaker than this (about 0.3 mm an hour) are drizzle, mist or clutter: not counted. */
    const val WET_DBZ = 15

    private val worldPx = TILE * 2.0.pow(ZOOM)

    private fun x(lon: Double) = (lon + 180) / 360 * worldPx
    private fun y(lat: Double): Double {
        val r = lat * PI / 180
        return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * worldPx
    }
    private fun lon(x: Double) = x / worldPx * 360 - 180
    private fun lat(y: Double) = atan(sinh(PI * (1 - 2 * y / worldPx))) * 180 / PI

    /** The basin's box in world pixels: west, north, east, south (whole pixels). */
    private fun box(b: Basin): IntArray {
        val outer = b.outline.firstOrNull()?.takeIf { it.isNotEmpty() } ?: listOf(b.outlet)
        return intArrayOf(
            floor(x(outer.minOf { it.lon })).toInt(), floor(y(outer.maxOf { it.lat })).toInt(),
            floor(x(outer.maxOf { it.lon })).toInt(), floor(y(outer.minOf { it.lat })).toInt(),
        )
    }

    /** The tiles (x, y at [ZOOM]) the basin lies on: usually one, up to four. */
    fun tiles(b: Basin): List<Pair<Int, Int>> {
        val (w, n, e, s) = box(b).toList()
        return buildList { for (ty in n / TILE..s / TILE) for (tx in w / TILE..e / TILE) add(tx to ty) }
    }

    /**
     * The reading over [b] from a radar picture of [timeMillis]: [tile] gives a tile's pixels
     * (ARGB, row by row; null: none). Pixels whose middle is inside the basin count; a basin too
     * small for any takes the pixel at its outlet. Null when no tile came.
     */
    fun read(b: Basin, timeMillis: Long, tile: (x: Int, y: Int) -> IntArray?): RadarReading? {
        val (w, n, e, s) = box(b).toList()
        var total = 0
        var wet = 0
        var maxDbz: Int? = null
        var snow = false
        var any = false
        fun look(px: Int, py: Int) {
            val pixels = tile(px / TILE, py / TILE) ?: return
            any = true
            total++
            val (dbz, isSnow) = RadarColors.echo(pixels[(py % TILE) * TILE + px % TILE]) ?: return
            if (dbz < WET_DBZ) return
            wet++
            if (maxDbz == null || dbz > maxDbz!!) {
                maxDbz = dbz
                snow = isSnow
            }
        }
        for (py in n..s) for (px in w..e) {
            if (insideOutline(GeoPoint(lat(py + 0.5), lon(px + 0.5)), b.outline)) look(px, py)
        }
        if (total == 0) look(floor(x(b.outlet.lon)).toInt(), floor(y(b.outlet.lat)).toInt())
        if (!any) return null
        return RadarReading(timeMillis, if (total == 0) 0.0 else wet.toDouble() / total, maxDbz, snow, total)
    }
}
