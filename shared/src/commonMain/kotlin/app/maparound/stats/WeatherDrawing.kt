package app.maparound.stats

import app.maparound.map.maplibre.Png
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.sqrt

// Plain Kotlin: the weather maps on the phones, which have no weather.js (the web's drawing on the
// graphics card): a field's colours as map tiles (the tile server's `weather/…`, under the labels)
// and the wind for its particles (DataWindUi.kt), from the same pictures and with the same colour
// scales. Unit-tested.

/** The pictures' grid: [width] × [height] points [step]° apart, from ([west], [north]). */
data class WeatherGrid(val width: Int, val height: Int, val west: Double, val north: Double, val step: Double)

/** One of the weather maps' pictures, read: each colour channel a field, 0-255 over its range. */
class WeatherPicture(val width: Int, val height: Int, private val channels: Int, private val pixels: ByteArray) {
    /**
     * Channel [channel] at ([lat], [lon]) on [grid], 0-255 with its fraction: between the four
     * points round it (as the graphics card's linear filtering), round the world east and west.
     */
    fun sample(channel: Int, lat: Double, lon: Double, grid: WeatherGrid): Double {
        val fx = (lon - grid.west) / grid.step
        val fy = ((grid.north - lat) / grid.step).coerceIn(0.0, (height - 1).toDouble())
        val x0 = floor(fx)
        val tx = fx - x0
        val i0 = ((x0.toInt() % width) + width) % width
        val i1 = (i0 + 1) % width
        val j0 = fy.toInt()
        val j1 = min(j0 + 1, height - 1)
        val ty = fy - j0
        val a = value(i0, j0, channel)
        val b = value(i1, j0, channel)
        val c = value(i0, j1, channel)
        val d = value(i1, j1, channel)
        val top = a + (b - a) * tx
        return top + (c + (d - c) * tx - top) * ty
    }

    private fun value(i: Int, j: Int, channel: Int): Double = (pixels[(j * width + i) * channels + channel].toInt() and 0xFF).toDouble()

    companion object {
        /** The PNG [bytes] (RGB or RGBA), or null when it isn't one. */
        fun read(bytes: ByteArray): WeatherPicture? =
            Png.read(bytes)?.takeIf { it.channels >= 3 }?.let { WeatherPicture(it.width, it.height, it.channels, it.pixels) }
    }
}

/**
 * A field of the weather map in its colours ([WeatherDrawing.ramp]), as map tiles: [key] names it
 * in their address, a new one for every other run, hour or field (so no tile is kept too long).
 */
class WeatherField(
    val key: String,
    private val picture: WeatherPicture,
    private val grid: WeatherGrid,
    private val channel: Int,
    private val ramp: ByteArray,
) {
    /** Tile [z]/[x]/[y] (MapLibre's), [SIZE] pixels square: red, green, blue and opacity (not premultiplied). */
    fun pixels(z: Int, x: Int, y: Int): ByteArray {
        val n = (1 shl z).toDouble()
        val out = ByteArray(SIZE * SIZE * 4)
        val lons = DoubleArray(SIZE) { i -> (x + (i + 0.5) / SIZE) / n * 360 - 180 }
        for (j in 0 until SIZE) {
            val lat = atan(sinh(PI * (1 - 2 * (y + (j + 0.5) / SIZE) / n))) * 180 / PI
            for (i in 0 until SIZE) {
                val v = picture.sample(channel, lat, lons[i], grid)
                // The scale between its two colours either side (the card's linear filtering again).
                val k0 = v.toInt().coerceIn(0, 255)
                val k1 = min(k0 + 1, 255)
                val t = v - k0
                val o = (j * SIZE + i) * 4
                for (c in 0 until 4) {
                    val c0 = ramp[k0 * 4 + c].toInt() and 0xFF
                    val c1 = ramp[k1 * 4 + c].toInt() and 0xFF
                    out[o + c] = (c0 + (c1 - c0) * t).roundToInt().toByte()
                }
            }
        }
        return out
    }

    /** [pixels] as a PNG. */
    fun tile(z: Int, x: Int, y: Int): ByteArray = Png.rgba(SIZE, SIZE, pixels(z, x, y))

    companion object {
        const val SIZE = 256

        /** Tiles up to this zoom (MapLibre's); closer, the map enlarges them (the grid is half a degree). */
        const val MAX_ZOOM = 6
    }
}

/** The wind of one of the weather maps' hours, for its particles. */
class WindField(
    private val picture: WeatherPicture,
    private val grid: WeatherGrid,
    private val u: Pair<Double, Double>,
    private val v: Pair<Double, Double>,
) {
    /** The wind at ([lat], [lon]) into [out]: east and north, m/s. */
    fun at(lat: Double, lon: Double, out: DoubleArray) {
        out[0] = u.first + (u.second - u.first) * picture.sample(0, lat, lon, grid) / 255
        out[1] = v.first + (v.second - v.first) * picture.sample(1, lat, lon, grid) / 255
    }
}

object WeatherDrawing {
    /** The run's grid, or null when its manifest has none. */
    fun grid(run: WeatherRun): WeatherGrid? = runCatching {
        val o = Json.parseToJsonElement(run.gridJson).jsonObject
        WeatherGrid(
            o.getValue("width").jsonPrimitive.int, o.getValue("height").jsonPrimitive.int,
            o.getValue("west").jsonPrimitive.double, o.getValue("north").jsonPrimitive.double, o.getValue("step").jsonPrimitive.double,
        ).takeIf { it.width > 0 && it.height > 0 && it.step > 0 }
    }.getOrNull()

    /**
     * [field]'s colour scale over its picture's 0-255 ([range] in its own unit, the square root's
     * for rain), as weather.js's ramp: red, green, blue and opacity for each of the 256.
     */
    fun ramp(field: WeatherMapField, range: Pair<Double, Double>): ByteArray {
        val px = ByteArray(256 * 4)
        val (lo, hi) = range
        val stops = field.stops
        for (i in 0 until 256) {
            val f = i / 255.0
            val v = if (field.sqrt) (f * sqrt(hi)).pow(2) else lo + f * (hi - lo)
            var k = 0
            while (k < stops.size - 2 && v > stops[k + 1].first) k++
            val (v0, c0, a0) = stops[k]
            val (v1, c1, a1) = stops[k + 1]
            val t = ((v - v0) / ((v1 - v0).takeIf { it != 0.0 } ?: 1.0)).coerceIn(0.0, 1.0)
            val rgb0 = rgb(c0)
            val rgb1 = rgb(c1)
            for (j in 0 until 3) px[i * 4 + j] = (rgb0[j] + (rgb1[j] - rgb0[j]) * t).roundToInt().toByte()
            px[i * 4 + 3] = ((a0 + (a1 - a0) * t) * 255).roundToInt().toByte()
        }
        return px
    }

    private fun rgb(c: String): IntArray = IntArray(3) { c.substring(1 + it * 2, 3 + it * 2).toInt(16) }

    /** [field] of [run] from its picture ([url], read as [picture]), or null when the grid doesn't fit it. */
    fun field(run: WeatherRun, url: String, field: WeatherMapField, picture: WeatherPicture): WeatherField? {
        val grid = grid(run)?.takeIf { it.width == picture.width && it.height == picture.height } ?: return null
        val key = field.name.lowercase() + "-" + (url.hashCode().toLong() and 0xFFFFFFFFL).toString(16) + "-" + run.runMillis.toString(36)
        return WeatherField(key, picture, grid, field.channel, ramp(field, run.ranges[field.rangeKey] ?: (0.0 to 1.0)))
    }

    /** The wind of [run] from its `wt` picture, or null when the grid doesn't fit it. */
    fun wind(run: WeatherRun, picture: WeatherPicture): WindField? {
        val grid = grid(run)?.takeIf { it.width == picture.width && it.height == picture.height } ?: return null
        return WindField(picture, grid, run.ranges["u"] ?: (-40.0 to 40.0), run.ranges["v"] ?: (-40.0 to 40.0))
    }
}
