package app.maparound.terrain

import app.maparound.raster.Pixels
import app.maparound.raster.TiffCodecs
import app.maparound.raster.TiffException
import app.maparound.raster.TiffFile
import app.maparound.tools.Itm
import java.io.File
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Elevation GeoTIFFs written here in each of their variants, read back as heights and as a model. */
class ImportedDemTest {
    private val codecs = object : TiffCodecs {
        override fun inflate(data: ByteArray, size: Int): ByteArray = app.maparound.shared.zlibInflate(data)
        override fun decode(data: ByteArray): Pixels? = null
    }

    /** A plane (exact under bilinear interpolation) with sea west of column 8. */
    private val plane = Grid(64, 48) { x, y -> if (x < 8) Double.NaN else 100.0 + 0.5 * x + 0.25 * y }

    private val files = ArrayList<File>()

    @AfterTest
    fun cleanUp() {
        files.forEach { ImportedDem.close(it.path); it.delete() }
    }

    private fun file(bytes: ByteArray): File =
        File.createTempFile("imported", ".tif").also { it.writeBytes(bytes); files += it }

    /** Every block of the model read back equals [grid] (NaN where it has none). */
    private fun assertHeights(bytes: ByteArray, grid: Grid) {
        val img = TiffFile({ pos, len -> bytes.copyOfRange(pos.toInt(), minOf(bytes.size, pos.toInt() + len)) }, bytes.size.toLong(), heights = true).images[0]
        assertEquals(grid.width, img.width)
        for (by in 0 until img.blocksDown) for (bx in 0 until img.blocksAcross) {
            val h = img.heights(bx, by, codecs)!!
            val rows = h.size / img.blockWidth
            for (r in 0 until rows) for (c in 0 until img.blockWidth) {
                val x = bx * img.blockWidth + c
                val y = by * img.blockHeight + r
                if (x >= grid.width || y >= grid.height) continue
                val want = grid.at(x, y)
                val got = h[r * img.blockWidth + c]
                if (want.isNaN()) assertTrue(got.isNaN(), "($x, $y): $got, no data wanted")
                else assertEquals(want, got.toDouble(), 0.001, "($x, $y)")
            }
        }
    }

    @Test
    fun floatTilesDeflateFloatingPointPredictorAsOmapWritesThem() {
        assertHeights(ElevationTiff().write(plane), plane)
        assertHeights(ElevationTiff(little = false).write(plane), plane)
    }

    @Test
    fun doublesWithoutPredictor() {
        assertHeights(ElevationTiff(bits = 64, predictor = 1).write(plane), plane)
        assertHeights(ElevationTiff(bits = 64, predictor = 3, little = false).write(plane), plane)
    }

    @Test
    fun wholeNumbersInStripsWithHorizontalPredictorAndNoData() {
        val metres = Grid(37, 23) { x, y -> if (x + y < 6) Double.NaN else (-420 + 37.0 * x - 11.0 * y) }
        // Signed 16 bits, big-endian, uncompressed; no data -32768.
        assertHeights(ElevationTiff(tile = null, format = 2, bits = 16, predictor = 2, compression = 1, noData = "-32768", little = false).write(metres), metres)
        // Signed 32 bits in tiles, Deflate, little-endian.
        assertHeights(ElevationTiff(format = 2, bits = 32, predictor = 2, noData = "-9999").write(metres), metres)
        // Unsigned 16 bits: heights from 0 up (no data 0 would be a height: a value of their own).
        val up = Grid(20, 9) { x, y -> if (x == 3 && y == 4) Double.NaN else 10.0 * x + y }
        assertHeights(ElevationTiff(tile = null, rowsPerStrip = 4, format = 1, bits = 16, predictor = 1, noData = "65535").write(up), up)
    }

    @Test
    fun valuesNoGroundHasAreNoData() {
        // A float model with -3.4e38 for its holes but no no-data tag.
        val holes = Grid(16, 16) { x, _ -> if (x == 5) -3.4e38 else 50.0 + x }
        val img = ElevationTiff(noData = null).write(holes)
        assertHeights(img, Grid(16, 16) { x, _ -> if (x == 5) Double.NaN else 50.0 + x })
    }

    @Test
    fun aPictureIsNoElevationModel() {
        // 3 bands: refused as heights.
        val bytes = ElevationTiff().write(plane).also { b ->
            // Samples per pixel (277) from 1 to 3: find the tag in the first directory.
            val ifd = (b[4].toInt() and 0xFF) or ((b[5].toInt() and 0xFF) shl 8) or ((b[6].toInt() and 0xFF) shl 16) or ((b[7].toInt() and 0xFF) shl 24)
            val n = (b[ifd].toInt() and 0xFF) or ((b[ifd + 1].toInt() and 0xFF) shl 8)
            for (i in 0 until n) {
                val e = ifd + 2 + i * 12
                if (((b[e].toInt() and 0xFF) or ((b[e + 1].toInt() and 0xFF) shl 8)) == 277) b[e + 8] = 3
            }
        }
        assertFailsWith<TiffException> { TiffFile({ pos, len -> bytes.copyOfRange(pos.toInt(), minOf(bytes.size, pos.toInt() + len)) }, bytes.size.toLong(), heights = true) }
        // And a model isn't a picture.
        val model = ElevationTiff().write(plane)
        assertFailsWith<TiffException> { TiffFile({ pos, len -> model.copyOfRange(pos.toInt(), minOf(model.size, pos.toInt() + len)) }, model.size.toLong()) }
    }

    /** The WGS 84 place of the centre of cell [x], [y] of a model at the writer's ITM origin. */
    private fun centre(x: Double, y: Double) = Itm.toPoint(200_000.0 + 10.0 * (x + 0.5), 630_000.0 - 10.0 * (y + 0.5))

    @Test
    fun aModelInItmGivesHeightsBetweenItsCells() {
        val dem = ImportedDem.open(file(ElevationTiff().write(plane)).path)
        assertEquals(10.0, dem.cellMetres, 0.1)
        assertEquals(10.0 / ImportedDem.METRES_PER_DEGREE, dem.step, 1e-6)
        for ((x, y) in listOf(8.0 to 0.0, 20.0 to 10.0, 33.5 to 20.25, 62.9 to 46.1, 40.0 to 47.0)) {
            val p = centre(x, y)
            assertEquals(100.0 + 0.5 * x + 0.25 * y, dem.elevation(p.lat, p.lon).toDouble(), 0.01, "cell $x, $y")
        }
        // On the shore's last half cell, the land's height.
        val shore = centre(7.6, 10.0)
        assertEquals(100.0 + 0.5 * 8 + 0.25 * 10, dem.elevation(shore.lat, shore.lon).toDouble(), 0.01)
        // The sea, the half cell nearer to it, and outside the model: none.
        for ((x, y) in listOf(3.0 to 10.0, 7.4 to 10.0, 70.0 to 10.0, 20.0 to -5.0)) {
            val p = centre(x, y)
            assertTrue(dem.elevation(p.lat, p.lon).isNaN(), "cell $x, $y")
        }
        // Its place: the model's corners are inside its bounds.
        for ((x, y) in listOf(-0.5 to -0.5, 63.5 to 47.5)) {
            val p = centre(x, y)
            assertTrue(dem.contains(p.lat, p.lon))
        }
        assertTrue(!dem.contains(30.0, 30.0))
    }

    @Test
    fun aFarViewReadsAnOverview() {
        // The overview at 1/4 is marked (1000 m higher) to see which copy answered.
        val ovr = Grid(16, 12) { x, y -> if (x < 2) Double.NaN else 1000.0 + 100.0 + 0.5 * (4 * x + 1.5) + 0.25 * (4 * y + 1.5) }
        val dem = ImportedDem.open(file(ElevationTiff().write(plane, listOf(ovr))).path)
        assertEquals(2, dem.levels.size)
        assertEquals(40.0, dem.levels[1].cellMetres, 0.5)
        val p = centre(30.0, 20.0)
        val full = 100.0 + 0.5 * 30 + 0.25 * 20
        assertEquals(full, dem.elevation(p.lat, p.lon).toDouble(), 0.01)
        assertEquals(full, dem.elevation(p.lat, p.lon, 30.0 / ImportedDem.METRES_PER_DEGREE).toDouble(), 0.01)
        assertEquals(full + 1000, dem.elevation(p.lat, p.lon, 50.0 / ImportedDem.METRES_PER_DEGREE).toDouble(), 0.01)
    }

    @Test
    fun aModelInLatitudeAndLongitude() {
        // 0.0001° cells (about 11 m by 9.5 m at 31.5°N).
        val grid = Grid(30, 20) { x, y -> 200.0 + x - y }
        val dem = ImportedDem.open(file(ElevationTiff(epsg = 4326, x0 = 35.0, y0 = 31.5, cell = 0.0001).write(grid)).path)
        assertEquals(200.0 + 10.0 - 5.0, dem.elevation(31.5 - 0.0001 * 5.5, 35.0 + 0.0001 * 10.5).toDouble(), 0.01)
        assertTrue(dem.cellMetres in 9.0..11.5, "${dem.cellMetres}")
    }

    @Test
    fun openedOnceUntilClosed() {
        // (A new file at the same path also opens anew; Windows can't replace a mapped file.)
        val f = file(ElevationTiff().write(plane))
        val a = ImportedDem.open(f.path)
        assertSame(a, ImportedDem.open(f.path))
        ImportedDem.close(f.path)
        val b = ImportedDem.open(f.path)
        assertNotSame(a, b)
        val p = centre(10.0, 10.0)
        assertEquals(100.0 + 5 + 2.5, b.elevation(p.lat, p.lon).toDouble(), 0.01)
    }

    @Test
    fun theIndexAnswersFromTheImportedModelFirst() {
        val dir = File.createTempFile("dem", "").also { it.delete(); it.mkdirs() }
        val alone = File.createTempFile("dem", "").also { it.delete(); it.mkdirs() }
        try {
            // A 3″ tile of 50 m everywhere under the model (ITM 180 km east: 34.79°E, 31.76°N).
            File(dir, "N31E034.hgt").writeBytes(ByteArray(1201 * 1201 * 2) { if (it % 2 == 1) 50 else 0 })
            val coarse = DemIndex(dir.path)
            assertTrue(coarse.imported.isEmpty())
            File(dir, DemIndex.IMPORTED).mkdirs()
            File(dir, DemIndex.IMPORTED + "/omap.tif").writeBytes(ElevationTiff(x0 = 180_000.0).write(plane))
            val dem = DemIndex(dir.path)
            assertEquals(1, dem.imported.size)
            assertTrue(dem.fingerprint != coarse.fingerprint)
            fun at(x: Double, y: Double) = Itm.toPoint(180_000.0 + 10.0 * (x + 0.5), 630_000.0 - 10.0 * (y + 0.5))
            val land = at(20.0, 10.0)
            assertEquals(100.0 + 10 + 2.5, dem.elevation(land.lat, land.lon).toDouble(), 0.01)
            assertTrue(dem.importedAt(land.lat, land.lon))
            // Its sea and beyond it: the 1° tile's.
            for (p in listOf(at(2.0, 10.0), at(200.0, 10.0))) assertEquals(50f, dem.elevation(p.lat, p.lon))
            // Contour tiles over the model take its cells' size; elsewhere the tile's.
            assertEquals(dem.imported[0].step, dem.stepIn(land.lat - 0.001, land.lon - 0.001, land.lat + 0.001, land.lon + 0.001), 1e-12)
            assertEquals(1.0 / 1200, dem.stepIn(31.1, 34.1, 31.2, 34.2), 1e-12)
            // Only a model: not empty. (Another folder: Windows can't delete the mapped tile.)
            File(alone, DemIndex.IMPORTED).mkdirs()
            File(dir, DemIndex.IMPORTED + "/omap.tif").copyTo(File(alone, DemIndex.IMPORTED + "/omap.tif"))
            val only = DemIndex(alone.path)
            assertTrue(!only.isEmpty)
            assertTrue(only.hasDataIn(land.lat, land.lon, land.lat + 0.01, land.lon + 0.01))
            assertTrue(!only.hasDataIn(31.1, 34.1, 31.2, 34.2))
        } finally {
            for (d in listOf(dir, alone)) {
                ImportedDem.close(File(d, DemIndex.IMPORTED + "/omap.tif").path)
                d.deleteRecursively()
            }
        }
    }

    @Test
    fun theBlockCacheStaysWithinItsLimit() {
        // 16 × 16 cells a block; the limit lets 5 blocks stay.
        val big = Grid(200, 200) { x, y -> x + y.toDouble() }
        val dem = ImportedDem.open(file(ElevationTiff(tile = 16).write(big)).path)
        val before = ImportedDem.Blocks.maxCells
        ImportedDem.Blocks.maxCells = 16 * 16 * 5
        try {
            for (y in 0 until 200 step 7) for (x in 0 until 200 step 7) {
                val p = centre(x.toDouble(), y.toDouble())
                val h = dem.elevation(p.lat, p.lon)
                assertTrue(abs(h - (x + y)) < 0.01, "$x, $y: $h")
                assertTrue(ImportedDem.Blocks.size <= 5, "${ImportedDem.Blocks.size} blocks")
            }
        } finally {
            ImportedDem.Blocks.maxCells = before
        }
    }

    @Test
    fun theBlocksGoWhenAndroidAsksForMemory() {
        val dem = ImportedDem.open(file(ElevationTiff(tile = 16).write(Grid(40, 40) { x, y -> x + y.toDouble() })).path)
        val p = centre(5.0, 5.0)
        assertEquals(10f, dem.elevation(p.lat, p.lon), 0.01f)
        assertTrue(ImportedDem.Blocks.size > 0)
        app.maparound.shared.util.Caches.dropAll()
        assertEquals(0, ImportedDem.Blocks.size)
        // Read again when wanted.
        assertEquals(10f, dem.elevation(p.lat, p.lon), 0.01f)
    }
}
