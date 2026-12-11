package app.maparound.map.maplibre

import app.maparound.shared.zlibDeflate
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** PNG read back: what [Png] writes, every row filter, pictures in several IDAT chunks; what it can't read. */
class PngReadTest {
    private fun pixels(width: Int, height: Int, channels: Int) =
        ByteArray(width * height * channels) { i -> ((i * 37 + i / 7 * 11) % 256).toByte() }

    @Test
    fun readsWhatItWrites() {
        val px = pixels(5, 4, 4)
        val img = assertNotNull(Png.read(Png.rgba(5, 4, px)))
        assertEquals(5, img.width)
        assertEquals(4, img.height)
        assertEquals(4, img.channels)
        assertContentEquals(px, img.pixels)
        val rgb = pixels(3, 6, 3)
        assertContentEquals(rgb, assertNotNull(Png.read(Png.rgb(3, 6, rgb))).pixels)
    }

    @Test
    fun readsEveryFilterAcrossSeveralChunks() {
        for (channels in listOf(1, 3, 4)) {
            val px = pixels(7, 10, channels)
            // Rows filtered none, sub, up, average, Paeth, and round again.
            val img = assertNotNull(Png.read(png(7, 10, channels, px) { y -> y % 5 }), "channels $channels")
            assertEquals(channels, img.channels)
            assertContentEquals(px, img.pixels, "channels $channels")
        }
    }

    @Test
    fun leavesOutWhatItCantRead() {
        assertNull(Png.read(ByteArray(40)))
        val good = Png.rgb(4, 4, pixels(4, 4, 3))
        assertNull(Png.read(good.copyOf(good.size / 2)))
        // 16 bits a channel.
        val deep = good.copyOf().also { it[24] = 16 }
        assertNull(Png.read(deep))
    }

    /** A PNG with each row filtered as [filter] says, its data in two IDAT chunks. */
    private fun png(width: Int, height: Int, channels: Int, px: ByteArray, filter: (Int) -> Int): ByteArray {
        val stride = width * channels
        val raw = Buffer()
        for (y in 0 until height) {
            val f = filter(y)
            raw.writeByte(f)
            for (i in 0 until stride) {
                fun at(row: Int, col: Int) = if (row < 0 || col < 0) 0 else px[row * stride + col].toInt() and 0xFF
                val a = at(y, i - channels)
                val b = at(y - 1, i)
                val c = at(y - 1, i - channels)
                val predicted = when (f) {
                    0 -> 0
                    1 -> a
                    2 -> b
                    3 -> (a + b) / 2
                    else -> {
                        val p = a + b - c
                        val pa = kotlin.math.abs(p - a)
                        val pb = kotlin.math.abs(p - b)
                        val pc = kotlin.math.abs(p - c)
                        if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
                    }
                }
                raw.writeByte((at(y, i) - predicted) and 0xFF)
            }
        }
        val z = zlibDeflate(raw.readByteArray())
        val type = when (channels) {
            1 -> 0
            3 -> 2
            else -> 6
        }
        val out = Buffer()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        chunk(out, "IHDR", Buffer().writeInt(width).writeInt(height).writeByte(8).writeByte(type).writeByte(0).writeByte(0).writeByte(0).readByteArray())
        chunk(out, "IDAT", z.copyOfRange(0, z.size / 2))
        chunk(out, "IDAT", z.copyOfRange(z.size / 2, z.size))
        chunk(out, "IEND", ByteArray(0))
        return out.readByteArray()
    }

    private fun chunk(out: Buffer, type: String, data: ByteArray) {
        val t = type.encodeToByteArray()
        out.writeInt(data.size)
        out.write(t)
        out.write(data)
        out.writeInt(Png.crc32(Png.crc32(-1, t), data).inv())
    }
}
