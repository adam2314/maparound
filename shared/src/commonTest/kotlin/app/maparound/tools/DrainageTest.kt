package app.maparound.tools

import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNotNull
import app.maparound.testing.assertTrue
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.Test

class DrainageTest {
    /** A made-up grid at 3″ with its north-west corner at 31.5° N, 35° E; null: no data. */
    private fun grid(rows: Int, cols: Int, height: (r: Int, c: Int) -> Int?): DemGrid {
        val h = ShortArray(rows * cols) { i -> height(i / cols, i % cols)?.toShort() ?: DemGrid.NO_DATA }
        return DemGrid(rows, cols, 1200, top = (31.5 * 1200).toInt(), left = 35 * 1200, heights = h)
    }

    private fun DemGrid.at(r: Int, c: Int) = GeoPoint(lat(r), lon(c))

    /** Water ends off the grid at the end of [FlowGrid.pathFrom]: return that cell. */
    private fun FlowGrid.end(i: Int) = pathFrom(i).last()

    @Test
    fun aPlaneDrainsStraightDownhill() = runTest {
        val g = grid(10, 20) { _, c -> 1000 - 10 * c } // falls to the east
        val f = FlowGrid.compute(g)
        for (r in 0 until 10) for (c in 0 until 20) {
            val i = r * 20 + c
            assertEquals("($r, $c)", if (c == 19) -1 else i + 1, f.downstream(i))
        }
        assertEquals(11 * g.cellAreaM2(5), f.upstreamM2(5 * 20 + 10), 1.0)
        val b = f.basin(5 * 20 + 10)
        assertEquals(11, b.cells)
        assertEquals(11 * g.cellAreaM2(5), b.areaM2, 1.0)
        assertEquals("it reaches the west edge only", Basin.WEST, b.nearEdges)
        assertEquals(0, b.besideNoData)
    }

    /** A valley down column 10, its sides 10 m a cell, its floor falling 1 m a row to the south. */
    private val valley = grid(30, 21) { r, c -> 100 + 10 * abs(c - 10) + (30 - r) }

    @Test
    fun aValleyGathersItsSlopes() = runTest {
        val g = valley
        val f = FlowGrid.compute(g)
        for (r in 0 until 29) assertEquals("floor at row $r", (r + 1) * 21 + 10, f.downstream(r * 21 + 10))
        val b = f.basin(20 * 21 + 10)
        assertEquals("all of rows 0–20", 21 * 21, b.cells)
        assertEquals(Basin.NORTH or Basin.EAST or Basin.WEST, b.nearEdges)
        assertEquals(110, b.outletHeightM)
        assertEquals(230, b.highestM)
        assertEquals(120, b.reliefM)
        // From a top corner: along row 0 to the floor, then down it.
        assertEquals(10 * g.cellWidthM(0) + 20 * g.cellHeightM, b.longestFlowM, 1.0)
        assertEquals("its ends and the bend", 3, b.longestFlow.size)
        // One stream, down the floor from where it drains 0.5 km² (row 3) to the outlet.
        assertEquals(1, b.streams.size)
        val s = b.streams[0]
        assertEquals(2, s.points.size)
        assertEquals(g.lat(3), s.points.first().lat, 1e-9)
        assertEquals(g.lat(20), s.points.last().lat, 1e-9)
        // The outline: a rectangle round the cells, anticlockwise.
        assertEquals(1, b.outline.size)
        val ring = b.outline[0]
        assertEquals(4, ring.size)
        assertTrue("anticlockwise", signedArea(ring) > 0)
        assertEquals(g.lat(-0.5), ring.maxOf { it.lat }, 1e-9)
        assertEquals(g.lat(20.5), ring.minOf { it.lat }, 1e-9)
        assertEquals(g.lon(-0.5), ring.minOf { it.lon }, 1e-9)
        assertEquals(g.lon(20.5), ring.maxOf { it.lon }, 1e-9)
    }

    @Test
    fun aTapSnapsOntoTheStreamButNotDownIt() = runTest {
        val g = valley
        val f = FlowGrid.compute(g)
        val floor20 = 20 * 21 + 10
        assertEquals("on the floor: stays", floor20, f.snap(g.at(20, 10), 150.0))
        assertEquals("a cell beside it: onto it", floor20, f.snap(g.at(20, 11), 150.0))
        assertEquals("half a cell off: onto it", floor20, f.snap(GeoPoint(g.lat(20.3), g.lon(10.4)), 150.0))
        assertEquals("outside the grid", -1, f.snap(GeoPoint(10.0, 10.0), 150.0))
    }

    @Test
    fun aPitDrainsOverItsRim() = runTest {
        val g = grid(10, 20) { r, c -> if (r == 5 && c == 10) 500 else 1000 - 10 * c }
        val f = FlowGrid.compute(g)
        val pit = 5 * 20 + 10
        assertEquals("filled to its lowest rim", 890, f.filledLevel(pit))
        for (i in 0 until g.size) assertEquals("cell $i reaches the east edge", 19, f.end(i) % 20)
        assertTrue(f.pathFrom(pit).size == 10)
    }

    @Test
    fun aFlatDrainsToItsWayOut() = runTest {
        // A plateau ringed by higher ground, with one notch in the south.
        val g = grid(12, 12) { r, c ->
            when {
                r == 11 && c == 6 -> 50
                r == 0 || c == 0 || r == 11 || c == 11 -> 200
                else -> 100
            }
        }
        val f = FlowGrid.compute(g)
        val notch = 11 * 12 + 6
        for (i in 0 until g.size) assertEquals("cell $i", notch, f.end(i))
        assertEquals(144, f.basin(notch).cells)
    }

    @Test
    fun aRidgeDividesTwoValleys() = runTest {
        // Valleys down columns 4 and 15; the divide between columns 9 and 10.
        val g = grid(20, 21) { r, c -> 100 + 10 * abs(c - if (c < 10) 4 else 15) + (20 - r) }
        val f = FlowGrid.compute(g)
        val b = f.basin(15 * 21 + 4)
        assertEquals("rows 0–15, columns 0–9", 16 * 10, b.cells)
        assertTrue(b.outline[0].all { it.lon < g.lon(9.6) })
    }

    @Test
    fun waterRunsIntoNoData() = runTest {
        val g = grid(10, 20) { _, c -> if (c >= 16) null else 1000 - 10 * c } // the sea in the east
        val f = FlowGrid.compute(g)
        val shore = 5 * 20 + 15
        assertEquals(-1, f.downstream(shore))
        val b = f.basin(shore)
        assertEquals(16, b.cells)
        assertEquals(1, b.besideNoData)
        assertEquals(Basin.WEST, b.nearEdges)
        assertEquals(-1, f.cellAt(g.at(5, 17)))
    }

    @Test
    fun theWindowGrowsUntilTheBasinIsWhole() = runTest {
        // A valley 6 km wide running north from 31° N, 35° E, closed by a divide 15 km up.
        val lat0 = 31.0
        val lon0 = 35.0
        val mLat = 6_371_008.8 * PI / 180
        val mLon = mLat * cos(lat0 * PI / 180)
        val w = 3_000.0
        val l = 15_000.0
        fun height(lat: Double, lon: Double): Double {
            val x = abs((lon - lon0) * mLon)
            val y = (lat - lat0) * mLat
            return 500 + 0.05 * min(x, 2 * w - x) + 0.01 * min(y, 2 * l - y)
        }
        val y0 = 1_000.0
        val tap = GeoPoint(lat0 + y0 / mLat, lon0)
        val reads = ArrayList<GeoBounds>()
        val b = Drainage.delineate(tap, { reads += it; DemGrid.from(it, 1200, ::height) }, halfDeg = 0.02)!!
        assertTrue("whole: ${b.nearEdges}", b.whole)
        assertTrue("it grew (${reads.size} windows)", reads.size > 1)
        val expected = 2 * w * (l - y0)
        assertEquals(expected, b.areaM2, 0.05 * expected)
        assertEquals(l - y0 + w, b.longestFlowM, 0.05 * (l - y0 + w))
        // A tighter cap stops it short, saying so.
        val capped = Drainage.delineate(tap, { DemGrid.from(it, 1200, ::height) }, halfDeg = 0.02, maxCells = 20_000)
        assertNotNull(capped)
        assertTrue(!capped!!.whole)
        assertTrue(capped.areaM2 < expected)
    }

    // ---- where the water goes (FlowGrid.follow) ----

    @Test
    fun waterRunsDownToTheSea() = runTest {
        // Land falling east to a sea at 0 m (flat, 40 × 20 cells, about 6 km²).
        val g = grid(40, 60) { _, c -> if (c >= 40) 0 else 400 - 10 * c }
        val f = FlowGrid.compute(g)
        val way = f.follow(20 * 60 + 5, margin = 3)
        assertEquals(FlowEnd.SEA, way.end)
        assertEquals(0, way.endHeightM)
        assertTrue("east along its row: ${way.cells.toList()}", way.cells.dropLast(1).all { it / 60 == 20 })
        assertEquals(35 * g.cellWidthM(20), way.lengthM, 2 * g.cellWidthM(20))
        assertTrue("the sea is water", f.waterAt(20 * 60 + 50)?.sea == true)
    }

    @Test
    fun waterRunsIntoALakeAndALakeHasABasin() = runTest {
        // A lake at 100 m (22 × 22 cells, about 3.6 km²) in a bowl rising 5 m a cell all round.
        val g = grid(60, 60) { r, c ->
            val d = maxOf(maxOf(19 - r, r - 40), maxOf(19 - c, c - 40), 0)
            100 + 5 * d
        }
        val f = FlowGrid.compute(g)
        val way = f.follow(5 * 60 + 30, margin = 3)
        assertEquals(FlowEnd.LAKE, way.end)
        assertEquals(100, way.endHeightM)
        val lake = f.waterAt(30 * 60 + 30)!!
        assertEquals(22 * 22, lake.cells.size)
        assertTrue(!lake.sea)
        // Its basin: with the lake where water ends, all that drains into it.
        val b = FlowGrid.compute(g, sinks = lake.cells).basin(30 * 60 + 30, water = lake)
        assertTrue("most of the bowl drains into the lake: ${b.cells}", b.cells > 0.8 * g.size)
        // Streams end at the shore: none has a point inside the lake (its shore cells are rows and columns 19 and 40).
        fun inLake(p: GeoPoint) = p.lat < g.lat(19.5) && p.lat > g.lat(39.5) && p.lon > g.lon(19.5) && p.lon < g.lon(39.5)
        assertTrue("no streams across the lake", b.streams.none { s -> s.points.any(::inLake) })
    }

    @Test
    fun waterEndsInAClosedBasin() = runTest {
        // A cone-shaped hollow 60 m deep, 20 cells across each way, in ground rising gently from it.
        val g = grid(60, 60) { r, c ->
            val d = kotlin.math.sqrt(((r - 30) * (r - 30) + (c - 30) * (c - 30)).toDouble())
            (200 - 60 * maxOf(0.0, 1 - d / 20) + maxOf(0.0, d - 20)).roundToInt()
        }
        val f = FlowGrid.compute(g)
        val way = f.follow(30 * 60 + 45, margin = 3)
        assertEquals(FlowEnd.CLOSED, way.end)
        assertEquals("down to its floor", 140, way.endHeightM)
        assertEquals(30 * 60 + 30, way.cells.last())
        // A shallow dip is nothing: water goes on over it.
        val dip = grid(40, 60) { r, c -> if (r == 20 && c == 30) 100 else 400 - 10 * c }
        assertEquals(FlowEnd.EDGE, FlowGrid.compute(dip).follow(20 * 60 + 5, margin = 3).end)
    }

    @Test
    fun waterRunsOutOfDataOrOffTheWindow() = runTest {
        // Out of the data inland: the data ends; at the coast's height: the sea.
        val high = FlowGrid.compute(grid(20, 60) { _, c -> if (c >= 40) null else 400 - 10 * c })
        assertEquals(FlowEnd.NO_DATA, high.follow(10 * 60 + 5, margin = 3).end)
        val low = FlowGrid.compute(grid(20, 60) { _, c -> if (c >= 40) null else 39 - c })
        assertEquals(FlowEnd.SEA, low.follow(10 * 60 + 5, margin = 3).end)
        // Near the edge: on beyond.
        val plane = FlowGrid.compute(grid(20, 60) { _, c -> 1000 - 10 * c })
        val way = plane.follow(10 * 60 + 5, margin = 3)
        assertEquals(FlowEnd.EDGE, way.end)
        assertEquals(10 * 60 + 57, way.cells.last())
    }

    @Test
    fun outlinesFollowTheCellsEdges() {
        fun mask(rows: Int, cols: Int, vararg cells: Pair<Int, Int>) =
            BooleanArray(rows * cols).also { m -> cells.forEach { (r, c) -> m[r * cols + c] = true } }
        val square = GridLines.trace(5, 5, mask(5, 5, *Array(9) { (1 + it / 3) to (1 + it % 3) }))
        assertEquals(1, square.size)
        assertEquals(4, square[0].size / 2)
        assertEquals("clockwise, 9 cells", -9.0, GridLines.signedArea(square[0]), 1e-9)

        val ell = GridLines.trace(5, 5, mask(5, 5, 1 to 1, 2 to 1, 3 to 1, 3 to 2, 3 to 3))
        assertEquals(6, ell[0].size / 2)

        val ring = GridLines.trace(5, 5, mask(5, 5, *Array(9) { (1 + it / 3) to (1 + it % 3) }.filter { it != 2 to 2 }.toTypedArray()))
        assertEquals(2, ring.size)
        val areas = ring.map { GridLines.signedArea(it) }.sorted()
        assertEquals(-9.0, areas[0], 1e-9)
        assertEquals("the hole runs the other way", 1.0, areas[1], 1e-9)

        // Cells touching at a corner come out as one ring.
        val diagonal = GridLines.trace(4, 4, mask(4, 4, 1 to 1, 2 to 2))
        assertEquals(1, diagonal.size)
        assertEquals(6, diagonal[0].size / 2)
    }

    @Test
    fun linesAreSimplified() {
        // A staircase along a diagonal: half a cell either side at most.
        val n = 21
        val xs = DoubleArray(n) { ((it + 1) / 2).toDouble() }
        val ys = DoubleArray(n) { (it / 2).toDouble() }
        assertEquals(listOf(0, n - 1), GridLines.simplifyLine(xs, ys, 0.75))
        assertTrue("finer keeps the steps", GridLines.simplifyLine(xs, ys, 0.1).size > 10)
        val ring = GridLines.simplifyRing(doubleArrayOf(0.0, 1.0, 2.0, 2.0, 2.0, 0.0), doubleArrayOf(0.0, 0.0, 0.0, 1.0, 2.0, 2.0), 0.1)
        assertEquals(listOf(0, 2, 4, 5), ring)
    }

    @Test
    fun cellsShrinkTowardThePoles() {
        val equator = DemGrid(1, 1, 1200, top = 0, left = 0, heights = ShortArray(1))
        val sixty = DemGrid(1, 1, 1200, top = 60 * 1200, left = 0, heights = ShortArray(1))
        assertEquals(0.5, sixty.cellAreaM2(0) / equator.cellAreaM2(0), 1e-9)
        assertEquals(92.66, equator.cellHeightM, 0.01)
    }

    private fun signedArea(ring: List<GeoPoint>): Double {
        var s = 0.0
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[(i + 1) % ring.size]
            s += a.lon * b.lat - b.lon * a.lat
        }
        return s / 2
    }
}
