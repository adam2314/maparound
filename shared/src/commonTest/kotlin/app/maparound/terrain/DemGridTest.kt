package app.maparound.terrain

import app.maparound.shared.fileSystem
import app.maparound.shared.tempDir
import app.maparound.shared.util.ByteWriter
import app.maparound.testing.assertEquals
import app.maparound.testing.assertTrue
import okio.Path
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test

class DemGridTest {
    private val dir: Path = (tempDir.toPath() / "demgrid-test-${Random.nextLong().toULong()}").also { fileSystem.createDirectories(it) }

    @AfterTest
    fun cleanUp() {
        // Windows keeps memory-mapped files locked until they are garbage collected.
        runCatching { fileSystem.deleteRecursively(dir) }
    }

    /** A height that says where it is: from the sample's place counted from the equator and Greenwich (3″). */
    private fun heightAt(gi: Int, gj: Int) = (gj - 40_000) + 3 * (gi % 100)

    /** A 3″ tile of [heightAt], so neighbouring tiles agree on their shared edge. */
    private fun writeTile(lat: Int, lon: Int) {
        val w = ByteWriter(1201 * 1201 * 2)
        for (r in 0 until 1201) for (c in 0 until 1201) w.short(heightAt((lat + 1) * 1200 - r, lon * 1200 + c))
        fileSystem.write(dir / (DemIndex.nameFor(lat, lon) + ".hgt")) { write(w.toByteArray()) }
    }

    @Test
    fun readsSamplesAcrossTiles() {
        writeTile(31, 34)
        writeTile(31, 35)
        val dem = DemIndex(dir.toString())
        val bounds = GeoBounds(31.98, 34.99, 32.02, 35.01) // over 35° E, and past 32° N where there's no tile
        val g = DemGrid.read(dem, bounds, 1200)
        assertEquals(DemGrid.cellsIn(bounds, 1200), g.size.toLong())
        assertEquals(32.02, g.lat(0), 1e-9)
        assertEquals(34.99, g.lon(0), 1e-9)
        var withData = 0
        for (r in 0 until g.rows) for (c in 0 until g.cols) {
            val gi = g.top - r
            if (gi > 32 * 1200) {
                assertEquals("no tile north of 32°", DemGrid.NO_DATA.toInt(), g[r, c])
            } else {
                assertEquals("($r, $c)", heightAt(gi, g.left + c), g[r, c])
                withData++
            }
        }
        assertTrue(withData > 0)
    }

    /** A 1″ tile from a formula of the sample's place (in 1″ samples from the equator and Greenwich). */
    private class FormulaTile(val south: Int, val west: Int) : HeightTile {
        override val size = 3601
        override fun sample(row: Int, col: Int) = formula((south + 1) * 3600 - row, west * 3600 + col)
        override fun elevation(lat: Double, lon: Double) = Float.NaN
        companion object {
            fun formula(gi: Int, gj: Int) = gj % 3000 + 7 * (gi % 1000)
        }
    }

    @Test
    fun blocksOfATileGiveTheSameGridAsTheTile() {
        // Across four tiles' corner, at 30 m and at 90 m (every third sample).
        val bounds = GeoBounds(31.93, 34.94, 32.06, 35.07)
        for (pd in listOf(3600, 1200)) {
            val whole = DemGrid.read(bounds, pd) { lat, lon -> FormulaTile(lat, lon) }
            val blocks = DemGrid.spans(bounds, pd, 3601).associate { s ->
                val t = FormulaTile(s.lat, s.lon)
                // What the browser's loader does (dem.js, readBlock): the samples the span names.
                val w = ByteWriter(s.rows * s.cols * 2)
                for (i in 0 until s.rows) for (j in 0 until s.cols) w.short(t.sample(s.rowFrom + i * s.step, s.colFrom + j * s.step))
                (s.lat to s.lon) to SampleBlock(s, w.toByteArray())
            }
            assertEquals("four tiles", 4, blocks.size)
            val fromBlocks = DemGrid.read(bounds, pd) { lat, lon -> blocks[lat to lon] }
            assertTrue("same heights at $pd", whole.heights.contentEquals(fromBlocks.heights))
            val f = 3600 / pd
            for (r in 0 until whole.rows step 7) for (c in 0 until whole.cols step 5) {
                assertEquals(FormulaTile.formula((whole.top - r) * f, (whole.left + c) * f), whole[r, c])
            }
        }
        assertTrue("a 3″ tile is too coarse for a 30 m block", DemGrid.spans(bounds, 3600, 1201).isEmpty())
    }

    @Test
    fun aFinerGridInterpolatesBetweenSamples() {
        writeTile(31, 35)
        val dem = DemIndex(dir.toString())
        val g = DemGrid.read(dem, GeoBounds(31.5, 35.5, 31.501, 35.501), 3600)
        for (r in 0 until g.rows) for (c in 0 until g.cols) {
            val gi = g.top - r
            val gj = g.left + c
            if (gi % 3 == 0 && gj % 3 == 0) {
                assertEquals("on a 3″ sample", heightAt(gi / 3, gj / 3), g[r, c])
            } else {
                val lo = heightAt(gi / 3, gj / 3)
                assertTrue("between its neighbours ($r, $c)", g[r, c] in (lo - 3)..(lo + 4))
            }
        }
    }
}
