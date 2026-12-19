package app.maparound.map.maplibre

import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.zlibDeflate
import app.maparound.shared.mvt.MvtTile
import app.maparound.terrain.Contours
import app.maparound.terrain.DemIndex
import okio.Buffer
import okio.use
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor

/**
 * Tiles made from the elevation files ([dem]) for MapLibre: contour lines as vector tiles (layer
 * `contours`, tagged like the Android map's contours, so topo.xml styles them) and elevation as
 * Terrarium-encoded PNGs for MapLibre's own hill shading. Where [sea] says sea (given per
 * tile: the maps' sea, [app.maparound.terrain.SeaCells]), the ground is taken as 0 m, so lines and shading end at the coast (elevation data spills land
 * heights a few hundred metres past it). Safe to use from one thread at a time.
 */
class TerrainTiles(private val dem: DemIndex, private val sea: () -> ((lat: Double, lon: Double) -> Boolean)? = { null }) {
    /** The ground's height for drawing: 0 m at sea. [step]: the grid's spacing, in degrees of latitude. */
    private fun ground(isSea: ((Double, Double) -> Boolean)?, lat: Double, lon: Double, step: Double): Float {
        val h = dem.elevation(lat, lon, step)
        return if (isSea != null && !h.isNaN() && h != 0f && isSea(lat, lon)) 0f else h
    }

    /** The ground's height in metres (bilinear), NaN where there's no data. */
    fun elevation(lat: Double, lon: Double): Float = dem.elevation(lat, lon)

    /** Contour lines of MapLibre tile z/x/y (with mapsforge's intervals one zoom deeper). */
    fun contours(z: Int, x: Int, y: Int): ByteArray {
        val t = MvtTile(z, x, y)
        val north = MapsforgeFile.tileLat(y, z)
        val south = MapsforgeFile.tileLat(y + 1, z)
        val west = MapsforgeFile.tileLon(x, z)
        val east = MapsforgeFile.tileLon(x + 1, z)
        if (z < CONTOUR_MIN_ZOOM || !dem.hasDataIn(south, west, north, east)) return t.encode()

        // One grid cell per elevation sample, within limits; one cell of margin on every side so
        // lines run past the tile edge.
        val finest = dem.stepIn(south, west, north, east)
        val cols = ceil((east - west) / finest).toInt().coerceIn(MIN_CELLS, MAX_CELLS) + 1
        val rows = ceil((north - south) / finest).toInt().coerceIn(MIN_CELLS, MAX_CELLS) + 1
        val stepLat = (north - south) / (rows - 1)
        val stepLon = (east - west) / (cols - 1)
        val gCols = cols + 2
        val gRows = rows + 2
        val top = north + stepLat
        val left = west - stepLon
        val grid = FloatArray(gCols * gRows)
        var valid = 0
        val s = sea()
        for (r in 0 until gRows) {
            val lat = (top - r * stepLat).coerceIn(-85.0, 85.0)
            for (c in 0 until gCols) {
                val v = ground(s, lat, left + c * stepLon, stepLat)
                grid[r * gCols + c] = v
                if (!v.isNaN()) valid++
            }
        }
        if (valid == 0) return t.encode()
        val (minor, major) = Contours.intervalsFor(z + 1)
        val layer = t.layer(LAYER)
        for (line in Contours.trace(grid, gCols, gRows, minor)) {
            val coords = DoubleArray(line.pointCount * 2)
            for (k in 0 until line.pointCount) {
                coords[2 * k] = (top - line.xy[2 * k + 1] * stepLat).coerceIn(-85.0, 85.0)
                coords[2 * k + 1] = (left + line.xy[2 * k] * stepLon).coerceIn(-180.0, 180.0)
            }
            val kind = if (line.level % major == 0) "major" else "minor"
            layer.line(coords, mapOf("contour" to kind, "ele" to line.level.toLong()))
        }
        return t.encode()
    }

    /**
     * Elevation of a 256-pixel tile, Terrarium-encoded (height + 32768 m = R·256 + G + B/256);
     * null where there's no elevation data at all.
     */
    fun terrarium(z: Int, x: Int, y: Int): ByteArray? {
        val north = MapsforgeFile.tileLat(y, z)
        val south = MapsforgeFile.tileLat(y + 1, z)
        val west = MapsforgeFile.tileLon(x, z)
        val east = MapsforgeFile.tileLon(x + 1, z)
        if (!dem.hasDataIn(south, west, north, east)) return null
        val n = (1L shl z).toDouble()
        val lons = DoubleArray(DEM_SIZE) { (x + (it + 0.5) / DEM_SIZE) / n * 360.0 - 180.0 }
        val rgb = ByteArray(DEM_SIZE * DEM_SIZE * 3)
        val s = sea()
        val step = (north - south) / DEM_SIZE
        for (py in 0 until DEM_SIZE) {
            val m = PI * (1 - 2 * (y + (py + 0.5) / DEM_SIZE) / n)
            val lat = atan((exp(m) - exp(-m)) / 2) * 180 / PI
            for (px in 0 until DEM_SIZE) {
                val h = ground(s, lat, lons[px], step)
                val v = (if (h.isNaN()) 0.0 else h.toDouble()) + 32768.0
                val i = (py * DEM_SIZE + px) * 3
                val whole = floor(v)
                rgb[i] = (whole.toInt() shr 8).toByte()
                rgb[i + 1] = (whole.toInt() and 0xFF).toByte()
                rgb[i + 2] = ((v - whole) * 256).toInt().toByte()
            }
        }
        return Png.rgb(DEM_SIZE, DEM_SIZE, rgb)
    }

    companion object {
        const val LAYER = "contours"

        /** MapLibre zoom (mapsforge 11, like the Android contours). */
        const val CONTOUR_MIN_ZOOM = 10
        const val CONTOUR_MAX_ZOOM = 15
        const val DEM_SIZE = 256
        const val DEM_MAX_ZOOM = 12

        /** With a finer model (10 m): about 8 m a pixel in Israel. */
        const val IMPORTED_DEM_MAX_ZOOM = 14
        private const val MIN_CELLS = 48
        private const val MAX_CELLS = 384
    }
}

/** A minimal PNG writer (8-bit RGB or RGBA, zlib-compressed), and reader (8-bit, not interlaced). */
object Png {
    /** A picture read: [channels] bytes a pixel (1 grey, 2 grey and alpha, 3 RGB, 4 RGBA), row by row. */
    class Image(val width: Int, val height: Int, val channels: Int, val pixels: ByteArray)

    /**
     * The 8-bit, not interlaced PNG [bytes] (grey, RGB, with alpha or not), or null for anything
     * else (palettes, 16 bits, interlacing) or a broken file. Android and iOS ([zlibInflate]).
     */
    fun read(bytes: ByteArray): Image? = runCatching {
        if (bytes.size < 33 || !bytes.copyOfRange(0, 8).contentEquals(SIGNATURE)) return null
        val data = Buffer()
        var width = 0
        var height = 0
        var channels = 0
        var at = 8
        while (at + 8 <= bytes.size) {
            val length = int(bytes, at)
            val type = bytes.decodeToString(at + 4, at + 8)
            val body = at + 8
            if (length < 0 || body + length > bytes.size) return null
            when (type) {
                "IHDR" -> {
                    width = int(bytes, body)
                    height = int(bytes, body + 4)
                    val depth = bytes[body + 8].toInt()
                    val interlaced = bytes[body + 12].toInt() != 0
                    channels = when (bytes[body + 9].toInt()) {
                        0 -> 1
                        4 -> 2
                        2 -> 3
                        6 -> 4
                        else -> return null
                    }
                    if (depth != 8 || interlaced || width <= 0 || height <= 0) return null
                }
                "IDAT" -> data.write(bytes, body, length)
                "IEND" -> break
            }
            at = body + length + 4
        }
        if (channels == 0) return null
        val raw = app.maparound.shared.zlibInflate(data.readByteArray())
        val stride = width * channels
        if (raw.size < (stride + 1) * height) return null
        val out = ByteArray(stride * height)
        for (y in 0 until height) {
            val filter = raw[y * (stride + 1)].toInt()
            val from = y * (stride + 1) + 1
            val row = y * stride
            for (i in 0 until stride) {
                val x = raw[from + i].toInt() and 0xFF
                val a = if (i >= channels) out[row + i - channels].toInt() and 0xFF else 0
                val b = if (y > 0) out[row - stride + i].toInt() and 0xFF else 0
                val c = if (y > 0 && i >= channels) out[row - stride + i - channels].toInt() and 0xFF else 0
                out[row + i] = when (filter) {
                    0 -> x
                    1 -> x + a
                    2 -> x + b
                    3 -> x + (a + b) / 2
                    4 -> x + paeth(a, b, c)
                    else -> return null
                }.toByte()
            }
        }
        Image(width, height, channels, out)
    }.getOrNull()

    private fun int(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF shl 24) or (b[at + 1].toInt() and 0xFF shl 16) or (b[at + 2].toInt() and 0xFF shl 8) or (b[at + 3].toInt() and 0xFF)

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }

    fun rgb(width: Int, height: Int, rgb: ByteArray): ByteArray = encode(width, height, rgb, 3)

    /** With transparency: four bytes a pixel (red, green, blue, alpha). */
    fun rgba(width: Int, height: Int, rgba: ByteArray): ByteArray = encode(width, height, rgba, 4)

    private fun encode(width: Int, height: Int, pixels: ByteArray, channels: Int): ByteArray {
        require(pixels.size == width * height * channels)
        val raw = Buffer()
        for (row in 0 until height) {
            raw.writeByte(0) // no filter
            raw.write(pixels, row * width * channels, width * channels)
        }
        val compressed = zlibDeflate(raw.readByteArray())

        val out = Buffer()
        out.write(SIGNATURE)
        // Colour type 2: RGB; 6: RGBA.
        val colourType = if (channels == 4) 6 else 2
        chunk(out, "IHDR", Buffer().writeInt(width).writeInt(height).writeByte(8).writeByte(colourType).writeByte(0).writeByte(0).writeByte(0).readByteArray())
        chunk(out, "IDAT", compressed)
        chunk(out, "IEND", ByteArray(0))
        return out.readByteArray()
    }

    private fun chunk(out: Buffer, type: String, data: ByteArray) {
        val typeBytes = type.encodeToByteArray()
        out.writeInt(data.size)
        out.write(typeBytes)
        out.write(data)
        var crc = crc32(0xFFFFFFFFL.toInt(), typeBytes)
        crc = crc32(crc, data)
        out.writeInt(crc.inv())
    }

    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private val TABLE = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (0xEDB88320L.toInt() xor (c ushr 1)) else c ushr 1 }
        c
    }

    /** Running CRC-32 (start with all ones, invert at the end). */
    fun crc32(start: Int, data: ByteArray): Int {
        var c = start
        for (b in data) c = TABLE[(c xor b.toInt()) and 0xFF] xor (c ushr 8)
        return c
    }
}
