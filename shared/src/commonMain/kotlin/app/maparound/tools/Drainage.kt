package app.maparound.tools

import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// Plain Kotlin: where water drains over the elevation data, and drainage basins
// (docs/DRAINAGE_BASIN_PLAN.md). Unit-tested.

/** A drainage basin: the ground whose water runs to [outlet]. */
class Basin(
    /** The stream cell it drains to (the tap, snapped onto the stream), and its height. */
    val outlet: GeoPoint,
    val outletHeightM: Int,
    val cells: Int,
    val areaM2: Double,
    val highest: GeoPoint,
    val highestM: Int,
    /** The longest way water takes to the outlet: its length, and the way itself. */
    val longestFlowM: Double,
    val longestFlow: List<GeoPoint>,
    val meanSlopeDeg: Double,
    /** The sides of [window] the basin comes close to ([NORTH] | [EAST] | …): it may go on past them. */
    val nearEdges: Int,
    /** Basin cells next to no data: the sea, a void, or a tile that isn't there. */
    val besideNoData: Int,
    /** The outer ring (anticlockwise), then any holes (clockwise); first points not repeated. */
    val outline: List<List<GeoPoint>>,
    /** The streams inside: cells draining more than a threshold, as lines between junctions. */
    val streams: List<Stream>,
    /** The area worked on, and the size of its cells north–south, in metres. */
    val window: GeoBounds,
    val cellM: Double,
) {
    /** A stream between two junctions (or from its source), and the area it drains at its foot. */
    class Stream(val points: List<GeoPoint>, val upstreamM2: Double)

    val reliefM: Int get() = highestM - outletHeightM

    /** Nothing suggests the window cut it off. */
    val whole: Boolean get() = nearEdges == 0

    companion object {
        const val NORTH = 1
        const val EAST = 2
        const val SOUTH = 4
        const val WEST = 8
    }
}

/** Where water followed downstream ends, on one grid ([FlowGrid.follow]). */
enum class FlowEnd {
    /** At the sea: its surface (0 m), or out of the data at the coast. */
    SEA,

    /** At a lake's surface. */
    LAKE,

    /** At the floor of a closed basin: it can't flow out. */
    CLOSED,

    /** Where the elevation data ends (inland: a tile that isn't there). */
    NO_DATA,

    /** At the grid's edge: it goes on beyond. */
    EDGE,
}

/** The cells water passes from where it starts, how far it goes, how it ends and at what height. */
class FlowPath(val cells: IntArray, val end: FlowEnd, val lengthM: Double, val endHeightM: Int)

/** Water on a grid: a lake's or the sea's surface, or a closed basin's floor; its cells and height. */
class Water(val cells: IntArray, val heightM: Int, val sea: Boolean)

/**
 * Where the water on [grid] goes: each cell drains to one of its eight neighbours (D8) or off the
 * grid. Worked out by Priority-Flood (Barnes, Lehman & Mulla, Computers & Geosciences, 2014): from
 * the grid's edge and the cells beside no data, the ground is flooded from the lowest up; each
 * cell drains to the one the flood reached it from. That fills pits to their spill points and
 * leads water across flats toward where it leaves them. Then, wherever the filled ground falls
 * away, the cell drains down its steepest slope instead.
 *
 * The cells taken lowest first are an order in which every cell comes after the one it drains to;
 * the upstream areas are added up in that order, backwards.
 */
class FlowGrid private constructor(
    val grid: DemGrid,
    /** Per cell: the neighbour it drains to (0 = north, then clockwise), [OUTLET] or [NONE]. */
    private val dir: ByteArray,
    /** Per cell: the ground's height, its pit filled to the spill point. */
    private val level: ShortArray,
    /** Per cell: the area draining through it, its own included, in m². */
    private val upstream: FloatArray,
) {
    private val rows = grid.rows
    private val cols = grid.cols

    /** The cell [i] drains to, or -1 (off the grid, into no data, or no data itself). */
    fun downstream(i: Int): Int {
        val d = dir[i].toInt()
        return if (d < 0) -1 else i + DR[d] * cols + DC[d]
    }

    fun hasData(i: Int): Boolean = dir[i] != NONE
    fun upstreamM2(i: Int): Double = upstream[i].toDouble()
    fun filledLevel(i: Int): Int = level[i].toInt()

    /** The cell nearest [p], or -1 outside the grid or without data. */
    fun cellAt(p: GeoPoint): Int {
        val r = grid.rowOf(p.lat)
        val c = grid.colOf(p.lon)
        if (r !in 0 until rows || c !in 0 until cols) return -1
        val i = r * cols + c
        return if (hasData(i)) i else -1
    }

    /**
     * The stream cell a tap at [p] means: the nearest cell within [radiusM] (at least two and a
     * half cells) that drains at least [CHANNEL_SHARE] of what the biggest stream there drains. A
     * tap a cell or two beside a stream lands on it; on the stream itself it stays put, rather
     * than sliding down to where more water has gathered (past a tributary's mouth). -1 when
     * there's no data around.
     */
    fun snap(p: GeoPoint, radiusM: Double): Int {
        val r0 = grid.rowOf(p.lat)
        val c0 = grid.colOf(p.lon)
        val ch = grid.cellHeightM
        val cw = grid.cellWidthM(r0.coerceIn(0, rows - 1))
        val radius = max(radiusM, 2.5 * max(ch, cw))
        val dr = ceil(radius / ch).toInt()
        val dc = ceil(radius / cw).toInt()
        val pd = grid.perDegree
        fun distM(r: Int, c: Int) = hypot((p.lat - grid.lat(r)) * pd * ch, (grid.lon(c) - p.lon) * pd * cw)
        var most = 0f
        for (r in max(0, r0 - dr)..min(rows - 1, r0 + dr)) for (c in max(0, c0 - dc)..min(cols - 1, c0 + dc)) {
            val i = r * cols + c
            if (hasData(i) && upstream[i] > most && distM(r, c) <= radius) most = upstream[i]
        }
        if (most == 0f) return -1
        var best = -1
        var bestD = Double.MAX_VALUE
        for (r in max(0, r0 - dr)..min(rows - 1, r0 + dr)) for (c in max(0, c0 - dc)..min(cols - 1, c0 + dc)) {
            val i = r * cols + c
            if (!hasData(i) || upstream[i] < CHANNEL_SHARE * most) continue
            val d = distM(r, c)
            if (d <= radius && (d < bestD || (d == bestD && upstream[i] > upstream[best]))) {
                best = i
                bestD = d
            }
        }
        return best
    }

    /**
     * The cell nearest [p], within [radiusM] (at least two and a half cells), that drains at least
     * [minM2]: where a basin worked out on finer data goes on, on coarser data, without jumping to
     * a tributary's stream or from it. Else [snap].
     */
    fun snapByArea(p: GeoPoint, radiusM: Double, minM2: Double): Int {
        val r0 = grid.rowOf(p.lat)
        val c0 = grid.colOf(p.lon)
        val ch = grid.cellHeightM
        val cw = grid.cellWidthM(r0.coerceIn(0, rows - 1))
        val radius = max(radiusM, 2.5 * max(ch, cw))
        val pd = grid.perDegree
        var best = -1
        var bestD = Double.MAX_VALUE
        for (r in max(0, r0 - ceil(radius / ch).toInt())..min(rows - 1, r0 + ceil(radius / ch).toInt())) {
            for (c in max(0, c0 - ceil(radius / cw).toInt())..min(cols - 1, c0 + ceil(radius / cw).toInt())) {
                val i = r * cols + c
                if (!hasData(i) || upstream[i] < minM2) continue
                val d = hypot((p.lat - grid.lat(r)) * pd * ch, (grid.lon(c) - p.lon) * pd * cw)
                if (d <= radius && d < bestD) {
                    best = i
                    bestD = d
                }
            }
        }
        return if (best >= 0) best else snap(p, radiusM)
    }

    /** The cells water from [i] passes on its way off the grid, [i] first. */
    fun pathFrom(i: Int): IntArray {
        val out = IntList()
        var x = i
        while (x >= 0 && out.size <= grid.size) {
            out.add(x)
            x = downstream(x)
        }
        return out.toArray()
    }

    /** Whether [i] is within [margin] cells of the grid's edge. */
    private fun nearEdge(i: Int, margin: Int): Boolean {
        val r = i / cols
        val c = i - r * cols
        return r < margin || c < margin || r >= rows - margin || c >= cols - margin
    }

    /**
     * The flat water [i] is in: a lake's surface, or the sea's at 0 m, as the elevation data shows
     * them (a level surface of [WATER_M2] or more, all of one height; land is never that flat).
     * Null when [i] isn't inside one. Cells all round [i] must be at its height, so a flat stretch
     * of stream bed costs nothing to rule out.
     */
    fun waterAt(i: Int): Water? = waterAt(i, null, inside = true)

    /**
     * [waterAt], adding to [notWater] the cells of a flat that turned out too small. [inside]: only
     * from a cell with its own height all round (else from one on the flat's shore too). Exactly
     * level only: a metre's slack makes gentle slopes (1 m a cell) look like water.
     */
    private fun waterAt(i: Int, notWater: MutableSet<Int>?, inside: Boolean): Water? {
        if (notWater != null && i in notWater) return null
        val h = grid.heights
        val h0 = h[i]
        if (h0 == DemGrid.NO_DATA) return null
        fun level(j: Int) = h[j] == h0
        val r0 = i / cols
        val c0 = i - r0 * cols
        if (inside) for (d in 0 until 8) {
            val nr = r0 + DR[d]
            val nc = c0 + DC[d]
            if (nr < 0 || nc < 0 || nr >= rows || nc >= cols || !level(nr * cols + nc)) return null
        }
        val seen = HashSet<Int>()
        val cells = IntList()
        cells.add(i)
        seen += i
        var area = 0.0
        var k = 0
        while (k < cells.size && cells.size < MAX_WATER_CELLS) {
            val x = cells[k++]
            val r = x / cols
            area += grid.cellAreaM2(r)
            for (d in 0 until 8) {
                val nr = r + DR[d]
                val nc = x - r * cols + DC[d]
                if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
                val j = nr * cols + nc
                if (level(j) && seen.add(j)) cells.add(j)
            }
        }
        if (area < WATER_M2) {
            notWater?.addAll(seen)
            return null
        }
        return Water(cells.toArray(), h0.toInt(), sea = h0.toInt() == 0)
    }

    /** A filled pit: its cells (below its spill level, [spill]), its lowest cell, its area. */
    private class Pit(val cells: Set<Int>, val floor: Int, val spill: Int, val areaM2: Double)

    /** The filled pit [i] is in, or null when it's in none. */
    private fun pitAt(i: Int): Pit? {
        val h = grid.heights
        val lv = level[i]
        if (lv <= h[i]) return null
        val seen = HashSet<Int>()
        val cells = IntList()
        cells.add(i)
        seen += i
        var area = 0.0
        var floor = i
        var k = 0
        while (k < cells.size) {
            val x = cells[k++]
            val r = x / cols
            area += grid.cellAreaM2(r)
            if (h[x] < h[floor]) floor = x
            for (d in 0 until 8) {
                val nr = r + DR[d]
                val nc = x - r * cols + DC[d]
                if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
                val j = nr * cols + nc
                // The pit is what's filled: below its spill level, not the ground level with it.
                if (dir[j] != NONE && level[j] == lv && h[j] < lv && seen.add(j)) cells.add(j)
            }
        }
        return Pit(seen, floor, lv.toInt(), area)
    }

    /**
     * Whether [pit] is deep ([PIT_DEPTH_M]) and wide ([PIT_M2]) enough to be real: water runs down
     * into it and stays (a lake, a playa, a sink) unless it fills it. Shallower or smaller pits
     * are noise, bridges and road fills: water goes on over them.
     */
    private fun deep(pit: Pit): Boolean = pit.spill - grid.heights[pit.floor] >= PIT_DEPTH_M && pit.areaM2 >= PIT_M2


    /**
     * Where the water from [from] goes on this grid: down its directions until it reaches the sea
     * or a lake ([waterAt]); into a deep pit (then down the ground to its floor: a lake there, or
     * a closed basin's floor); out of data (low enough, at the coast: the sea); or until it comes
     * within [margin] of the edge ([FlowEnd.EDGE]: a window further on takes over).
     */
    fun follow(from: Int, margin: Int): FlowPath {
        val h = grid.heights
        val path = IntList()
        var x = from
        var length = 0.0
        val pitsSeen = HashSet<Short>()
        val notWater = HashSet<Int>()
        while (true) {
            path.add(x)
            waterAt(x, notWater, inside = true)?.let { w ->
                return FlowPath(path.toArray(), if (w.sea) FlowEnd.SEA else FlowEnd.LAKE, length, w.heightM)
            }
            if (level[x] > h[x] && pitsSeen.add(level[x])) {
                val pit = pitAt(x)
                if (pit != null && deep(pit)) {
                    // Filled to sea level beside the sea: it's the sea.
                    if (pit.spill == 0) return FlowPath(path.toArray(), FlowEnd.SEA, length, 0)
                    fun step(y: Int) {
                        length += hypot((y / cols - x / cols) * grid.cellHeightM, (y % cols - x % cols) * grid.cellWidthM(x / cols))
                        x = y
                        path.add(x)
                    }
                    // Down into it, steepest first, as far as the ground goes down: onto a lake's
                    // surface, or into a hollow of its floor where it stays.
                    while (true) step(lowestNeighbour(x) ?: break)
                    waterAt(x, null, inside = false)?.let { w ->
                        return FlowPath(path.toArray(), if (w.sea) FlowEnd.SEA else FlowEnd.LAKE, length, w.heightM)
                    }
                    return FlowPath(path.toArray(), FlowEnd.CLOSED, length, h[x].toInt())
                }
            }
            if (nearEdge(x, margin)) return FlowPath(path.toArray(), FlowEnd.EDGE, length, h[x].toInt())
            val y = downstream(x)
            if (y < 0) {
                // Into no data: the open sea (no tile there) when it's at the coast's height, else
                // the end of what there is.
                val end = if (h[x] <= COAST_M) FlowEnd.SEA else FlowEnd.NO_DATA
                return FlowPath(path.toArray(), end, length, h[x].toInt())
            }
            length += stepM(x)
            x = y
            if (path.size > grid.size) return FlowPath(path.toArray(), FlowEnd.EDGE, length, h[x].toInt())
        }
    }

    /** The neighbour of [i] lower than it, the lowest; null at a low point. */
    private fun lowestNeighbour(i: Int): Int? {
        val h = grid.heights
        val r = i / cols
        val c = i - r * cols
        var best: Int? = null
        for (d in 0 until 8) {
            val nr = r + DR[d]
            val nc = c + DC[d]
            if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
            val j = nr * cols + nc
            if (h[j] != DemGrid.NO_DATA && h[j] < (best?.let { h[it] } ?: h[i])) best = j
        }
        return best
    }

    /** Length of the step from [i] to the cell it drains to, in metres. */
    private fun stepM(i: Int): Double {
        val d = dir[i].toInt()
        val row = i / cols
        return when {
            d < 0 -> 0.0
            d == 0 || d == 4 -> grid.cellHeightM
            d == 2 || d == 6 -> grid.cellWidthM(row)
            else -> hypot(grid.cellHeightM, grid.cellWidthM(row))
        }
    }

    /**
     * The basin of [outlet] (a cell): every cell whose water passes it, with its figures, outline
     * and streams. Streams are drawn where cells drain at least [streamM2] (by default 0.5 km², or
     * a 1500th of the basin when that's more).
     */
    suspend fun basin(outlet: Int, streamM2: Double? = null, water: Water? = null): Basin {
        val h = grid.heights
        val inBasin = BooleanArray(grid.size)
        // The basin's cells, from the outlet upstream (each after the one it drains to), and for
        // each the position in this list of the cell it drains to (-1: where it starts). A lake's
        // basin starts from all of the lake.
        val cells = IntList()
        val parent = IntList()
        cells.add(outlet)
        parent.add(-1)
        inBasin[outlet] = true
        water?.cells?.forEach { i ->
            if (!inBasin[i]) {
                inBasin[i] = true
                cells.add(i)
                parent.add(-1)
            }
        }
        var k = 0
        while (k < cells.size) {
            val x = cells[k]
            val r = x / cols
            val c = x - r * cols
            for (d in 0 until 8) {
                val nr = r + DR[d]
                val nc = c + DC[d]
                if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
                val j = nr * cols + nc
                if (!inBasin[j] && dir[j].toInt() == ((d + 4) and 7)) {
                    inBasin[j] = true
                    cells.add(j)
                    parent.add(k)
                }
            }
            if (++k % SLICE == 0) yield()
        }
        val count = cells.size

        val margin = max(4, min(rows, cols) / 100)
        val ch = grid.cellHeightM
        var area = 0.0
        var top = outlet
        var edges = 0
        var beside = 0
        var slopeSum = 0.0
        var slopeN = 0
        var minR = rows
        var maxR = -1
        var minC = cols
        var maxC = -1
        val dist = DoubleArray(count)
        var far = 0
        for (p in 0 until count) {
            val i = cells[p]
            val r = i / cols
            val c = i - r * cols
            area += grid.cellAreaM2(r)
            if (h[i] > h[top]) top = i
            if (r < margin) edges = edges or Basin.NORTH
            if (r >= rows - margin) edges = edges or Basin.SOUTH
            if (c < margin) edges = edges or Basin.WEST
            if (c >= cols - margin) edges = edges or Basin.EAST
            minR = min(minR, r); maxR = max(maxR, r); minC = min(minC, c); maxC = max(maxC, c)
            for (d in 0 until 8) {
                val nr = r + DR[d]
                val nc = c + DC[d]
                if (nr in 0 until rows && nc in 0 until cols && h[nr * cols + nc] == DemGrid.NO_DATA) {
                    beside++
                    break
                }
            }
            if (r in 1 until rows - 1 && c in 1 until cols - 1) {
                val e = h[i + 1]
                val w = h[i - 1]
                val n = h[i - cols]
                val s = h[i + cols]
                if (e != DemGrid.NO_DATA && w != DemGrid.NO_DATA && n != DemGrid.NO_DATA && s != DemGrid.NO_DATA) {
                    val dx = (e - w) / (2 * grid.cellWidthM(r))
                    val dy = (n - s) / (2 * ch)
                    slopeSum += atan(hypot(dx, dy))
                    slopeN++
                }
            }
            if (parent[p] >= 0) {
                dist[p] = dist[parent[p]] + stepM(i)
                if (dist[p] > dist[far]) far = p
            }
        }
        yield()

        // Lines are simplified on the grid, east–west scaled to metres like north–south.
        val aspect = grid.cellWidthM((minR + maxR) / 2) / ch
        fun pointOf(i: Int) = GeoPoint(grid.lat(i / cols), grid.lon(i % cols))
        fun line(cellsOnIt: IntArray): List<GeoPoint> {
            val xs = DoubleArray(cellsOnIt.size) { (cellsOnIt[it] % cols) * aspect }
            val ys = DoubleArray(cellsOnIt.size) { (cellsOnIt[it] / cols).toDouble() }
            return GridLines.simplifyLine(xs, ys, LINE_TOLERANCE * aspect).map { pointOf(cellsOnIt[it]) }
        }

        val longest = IntList()
        var q = far
        while (q >= 0) {
            longest.add(cells[q])
            q = parent[q]
        }

        // The outline, on the basin's box with a cell of room all round.
        val boxRows = maxR - minR + 3
        val boxCols = maxC - minC + 3
        val box = BooleanArray(boxRows * boxCols)
        for (p in 0 until count) {
            val i = cells[p]
            box[(i / cols - minR + 1) * boxCols + (i % cols - minC + 1)] = true
        }
        val outline = GridLines.trace(boxRows, boxCols, box)
            .sortedByDescending { abs(GridLines.signedArea(it)) }
            .map { ring ->
                val n = ring.size / 2
                val xs = DoubleArray(n) { ring[2 * it + 1] * aspect }
                val ys = DoubleArray(n) { ring[2 * it].toDouble() }
                GridLines.simplifyRing(xs, ys, OUTLINE_TOLERANCE * aspect)
                    .map { GeoPoint(grid.lat(ring[2 * it] + minR - 1.5), grid.lon(ring[2 * it + 1] + minC - 1.5)) }
                    .reversed() // traced clockwise round the basin; GeoJSON wants it anticlockwise
            }
        yield()

        val lake = water?.cells?.toHashSet() ?: emptySet()
        val streams = streams(cells, count, outlet, streamM2 ?: max(STREAM_M2, area / 1500), lake, ::line)

        return Basin(
            outlet = pointOf(outlet),
            outletHeightM = h[outlet].toInt(),
            cells = count,
            areaM2 = area,
            highest = pointOf(top),
            highestM = h[top].toInt(),
            longestFlowM = dist[far],
            longestFlow = line(longest.toArray()),
            meanSlopeDeg = if (slopeN == 0) 0.0 else slopeSum / slopeN * 180 / PI,
            nearEdges = edges,
            besideNoData = beside,
            outline = outline,
            streams = streams,
            window = grid.bounds,
            cellM = ch,
        )
    }

    /**
     * The basin's cells that drain at least [threshold] m², as lines between junctions; none on
     * [lake] (a lake's basin): its streams end at its shore.
     */
    private fun streams(
        cells: IntList, count: Int, outlet: Int, threshold: Double, lake: Set<Int>, line: (IntArray) -> List<GeoPoint>,
    ): List<Basin.Stream> {
        val t = threshold.toFloat()
        // How many stream cells drain into each stream cell: 0 at a source, 2 or more at a junction.
        val feeders = HashMap<Int, Int>()
        for (p in 0 until count) {
            val i = cells[p]
            if (upstream[i] < t || i in lake) continue
            feeders.getOrPut(i) { 0 }
            val j = downstream(i)
            if (i != outlet && j !in lake) feeders[j] = (feeders[j] ?: 0) + 1
        }
        val out = ArrayList<Basin.Stream>()
        for ((start, n) in feeders) {
            if (n == 1) continue
            val run = IntList()
            run.add(start)
            var x = start
            while (x != outlet) {
                val y = downstream(x)
                if (y < 0) break
                run.add(y)
                if (y in lake || feeders[y] != 1) break
                x = y
            }
            if (run.size < 2) continue
            // Its own water at its foot: the junction it ends at gathers the others' too.
            val foot = if (feeders[run[run.size - 1]] != 1) run[run.size - 2] else run[run.size - 1]
            out += Basin.Stream(line(run.toArray()), upstream[foot].toDouble())
        }
        return out
    }

    companion object {
        /** Drains off the grid, or into no data. */
        const val OUTLET: Byte = -1

        /** No data. */
        const val NONE: Byte = -2
        private const val UNSEEN: Byte = -3

        /** The eight neighbours, from north clockwise. */
        private val DR = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)
        private val DC = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)

        /** Cells between pauses, so the browser's one thread keeps the page going. */
        private const val SLICE = 65_536

        /** See [snap]. */
        const val CHANNEL_SHARE = 0.2

        /** The least a stream drains, in m², by default. */
        const val STREAM_M2 = 500_000.0

        /** A level surface this big (m²), all of one height, is water ([waterAt]). */
        const val WATER_M2 = 3_000_000.0
        private const val MAX_WATER_CELLS = 3_000_000

        /** A filled pit this deep (m) and this big (m²) is a closed basin ([closedPitAt]). */
        const val PIT_DEPTH_M = 10
        const val PIT_M2 = 1_000_000.0

        /** Water running out of data no higher than this (m) is at the coast. */
        const val COAST_M = 2

        /** How far a simplified outline or line may stray from the cells', in cells. */
        private const val OUTLINE_TOLERANCE = 0.4
        private const val LINE_TOLERANCE = 0.5

        /**
         * The flow over [grid]. [sinks]: cells where water ends, as at the edge (a lake, for the
         * basin of all that drains into it); else lakes are flats water crosses, as most do.
         */
        suspend fun compute(grid: DemGrid, sinks: IntArray? = null): FlowGrid {
            val rows = grid.rows
            val cols = grid.cols
            val n = grid.size
            val h = grid.heights
            val dir = ByteArray(n) { if (h[it] == DemGrid.NO_DATA) NONE else UNSEEN }
            val level = ShortArray(n)
            val upstream = FloatArray(n)
            var lo = Int.MAX_VALUE
            var hi = Int.MIN_VALUE
            for (i in 0 until n) if (dir[i] != NONE) {
                val v = h[i].toInt()
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            if (lo > hi) return FlowGrid(grid, dir, level, upstream)

            // The queue: a first-in-first-out list per metre, linked through `next`. The cells
            // are taken lowest list first, each list in order, so after the flood the lists,
            // joined, are the order the cells were taken in.
            val head = IntArray(hi - lo + 1) { -1 }
            val tail = IntArray(hi - lo + 1) { -1 }
            val next = IntArray(n) { -1 }
            fun push(i: Int, lv: Int) {
                val b = lv - lo
                if (tail[b] < 0) head[b] = i else next[tail[b]] = i
                tail[b] = i
            }

            // Where water leaves: the sinks, the grid's edge, and cells beside no data.
            val sink = BooleanArray(if (sinks == null) 0 else n)
            sinks?.forEach { i ->
                if (dir[i] == UNSEEN) {
                    sink[i] = true
                    dir[i] = OUTLET
                    level[i] = h[i]
                    push(i, h[i].toInt())
                }
            }
            for (r in 0 until rows) for (c in 0 until cols) {
                val i = r * cols + c
                if (dir[i] != UNSEEN) continue
                var out = r == 0 || c == 0 || r == rows - 1 || c == cols - 1
                if (!out) for (d in 0 until 8) {
                    if (dir[i + DR[d] * cols + DC[d]] == NONE) {
                        out = true
                        break
                    }
                }
                if (out) {
                    dir[i] = OUTLET
                    level[i] = h[i]
                    push(i, h[i].toInt())
                }
            }

            // The flood.
            var taken = 0
            for (b in head.indices) {
                val lv = b + lo
                var i = head[b]
                while (i >= 0) {
                    val r = i / cols
                    val c = i - r * cols
                    for (d in 0 until 8) {
                        val nr = r + DR[d]
                        val nc = c + DC[d]
                        if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
                        val j = nr * cols + nc
                        if (dir[j] != UNSEEN) continue
                        dir[j] = ((d + 4) and 7).toByte()
                        val l = max(h[j].toInt(), lv)
                        level[j] = l.toShort()
                        push(j, l)
                    }
                    i = next[i]
                    if (++taken % SLICE == 0) yield()
                }
            }

            // Down the steepest slope wherever the filled ground falls away. The lower cell was
            // taken earlier, so the order stays good.
            for (r in 0 until rows) {
                val ch = grid.cellHeightM
                val cw = grid.cellWidthM(r)
                val diag = sqrt(ch * ch + cw * cw)
                for (c in 0 until cols) {
                    val i = r * cols + c
                    if (dir[i] == NONE || (sinks != null && sink[i])) continue
                    val li = level[i]
                    var best = -1
                    var steepest = 0.0
                    for (d in 0 until 8) {
                        val nr = r + DR[d]
                        val nc = c + DC[d]
                        if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
                        val j = nr * cols + nc
                        if (dir[j] == NONE) continue
                        val drop = li - level[j]
                        if (drop <= 0) continue
                        val s = drop / (if ((d and 1) == 1) diag else if (d == 0 || d == 4) ch else cw)
                        if (s > steepest) {
                            steepest = s
                            best = d
                        }
                    }
                    if (best >= 0) dir[i] = best.toByte()
                }
                if (r % 64 == 63) yield()
            }

            // The upstream areas: the order turned round (upstream first), each cell's area
            // passed on to the cell it drains to.
            var first = -1
            var last = -1
            for (b in head.indices) {
                if (head[b] < 0) continue
                if (last < 0) first = head[b] else next[last] = head[b]
                last = tail[b]
            }
            var prev = -1
            var cur = first
            while (cur >= 0) {
                val nx = next[cur]
                next[cur] = prev
                prev = cur
                cur = nx
            }
            val rowArea = FloatArray(rows) { grid.cellAreaM2(it).toFloat() }
            var i = prev
            taken = 0
            while (i >= 0) {
                upstream[i] += rowArea[i / cols]
                val d = dir[i].toInt()
                if (d >= 0) upstream[i + DR[d] * cols + DC[d]] += upstream[i]
                i = next[i]
                if (++taken % SLICE == 0) yield()
            }
            return FlowGrid(grid, dir, level, upstream)
        }
    }
}

/** Finds drainage basins over elevation data read as it's needed. */
object Drainage {
    /** The first window reaches this far north and south of the tap, in degrees (about 11 km). */
    const val START_HALF_DEG = 0.1

    /** The most cells a window may have: about 50 MB of work. */
    const val MAX_CELLS = 4_000_000

    /** How far a tap is moved onto a stream. */
    const val SNAP_M = 150.0

    /** The window to start with: [halfDeg] north and south of [tap], as far east and west in km. */
    fun firstWindow(tap: GeoPoint, halfDeg: Double = START_HALF_DEG): GeoBounds {
        val halfLon = halfDeg / cos(tap.lat * PI / 180).coerceAtLeast(0.05)
        return GeoBounds(tap.lat - halfDeg, tap.lon - halfLon, tap.lat + halfDeg, tap.lon + halfLon)
    }

    /**
     * A bigger window, out toward the sides the basin came close to (twice as wide that way, or
     * as much as [maxCells] allows); null when the basin is whole, or the window can't grow.
     */
    fun grow(window: GeoBounds, basin: Basin, perDegree: Int, maxCells: Int = MAX_CELLS): GeoBounds? {
        val e = basin.nearEdges
        if (e == 0) return null
        val dLat = window.maxLat - window.minLat
        val dLon = window.maxLon - window.minLon
        var f = 1.0
        while (f > 0.05) {
            fun out(side: Int, span: Double) = if ((e and side) != 0) span * f else 0.0
            val b = GeoBounds(
                (window.minLat - out(Basin.SOUTH, dLat)).coerceAtLeast(-85.0),
                window.minLon - out(Basin.WEST, dLon),
                (window.maxLat + out(Basin.NORTH, dLat)).coerceAtMost(85.0),
                window.maxLon + out(Basin.EAST, dLon),
            )
            if (b != window && DemGrid.cellsIn(b, perDegree) <= maxCells) return b
            f *= 0.7
        }
        return null
    }

    /**
     * The basin of the stream at [tap]: [read] gives the heights of a window around it (null:
     * none), which grows while the basin reaches its edge, up to [maxCells]. Null without data
     * at the tap.
     */
    suspend fun delineate(
        tap: GeoPoint,
        read: suspend (GeoBounds) -> DemGrid?,
        halfDeg: Double = START_HALF_DEG,
        maxCells: Int = MAX_CELLS,
        snapM: Double = SNAP_M,
    ): Basin? {
        var window = firstWindow(tap, halfDeg)
        while (true) {
            val grid = read(window) ?: return null
            val flow = FlowGrid.compute(grid)
            val outlet = flow.snap(tap, snapM)
            if (outlet < 0) return null
            val basin = flow.basin(outlet)
            window = grow(window, basin, grid.perDegree, maxCells) ?: return basin
        }
    }
}

/** Outlines of cells on a grid, and simplified lines: plain geometry in grid units. */
internal object GridLines {
    /**
     * The outline of the cells [inside] marks on a [rows] × [cols] grid, along the cells' edges:
     * rings of corners as (row, column) pairs, corner (r, c) being cell (r, c)'s north-west
     * corner, with corners only where the ring turns. Outer rings run clockwise with north up,
     * holes anticlockwise. Cells that touch only at a corner are joined first (a cell is added
     * beside them), so every ring is simple.
     */
    fun trace(rows: Int, cols: Int, inside: BooleanArray): List<IntArray> {
        val m = inside.copyOf()
        fun at(r: Int, c: Int) = r in 0 until rows && c in 0 until cols && m[r * cols + c]
        var changed = true
        while (changed) {
            changed = false
            for (r in 0 until rows - 1) for (c in 0 until cols - 1) {
                val a = m[r * cols + c]
                val b = m[r * cols + c + 1]
                val d = m[(r + 1) * cols + c]
                val e = m[(r + 1) * cols + c + 1]
                if (a && e && !b && !d) {
                    m[r * cols + c + 1] = true
                    changed = true
                } else if (b && d && !a && !e) {
                    m[r * cols + c] = true
                    changed = true
                }
            }
        }
        // Each edge between a cell inside and one outside, the inside on its right: from each
        // corner at most one leaves, now that no two cells meet only at a corner.
        val w = cols + 1
        val next = IntArray((rows + 1) * w) { -1 }
        for (r in 0 until rows) for (c in 0 until cols) {
            if (!m[r * cols + c]) continue
            if (!at(r - 1, c)) next[r * w + c] = r * w + c + 1
            if (!at(r, c + 1)) next[r * w + c + 1] = (r + 1) * w + c + 1
            if (!at(r + 1, c)) next[(r + 1) * w + c + 1] = (r + 1) * w + c
            if (!at(r, c - 1)) next[(r + 1) * w + c] = r * w + c
        }
        val rings = ArrayList<IntArray>()
        val used = BooleanArray(next.size)
        for (k in next.indices) {
            if (next[k] < 0 || used[k]) continue
            val corners = IntList()
            var x = k
            do {
                used[x] = true
                corners.add(x)
                x = next[x]
            } while (x != k && x >= 0)
            // Keep the corners where it turns.
            val n = corners.size
            val ring = IntList()
            for (i in 0 until n) {
                val p = corners[(i + n - 1) % n]
                val q = corners[i]
                val s = corners[(i + 1) % n]
                if ((q / w - p / w) != (s / w - q / w) || (q % w - p % w) != (s % w - q % w)) {
                    ring.add(q / w)
                    ring.add(q % w)
                }
            }
            rings += ring.toArray()
        }
        return rings
    }

    /** A ring's area in cells (row, column pairs), positive when it runs anticlockwise with north up. */
    fun signedArea(ring: IntArray): Double {
        val n = ring.size / 2
        var s = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            // x = column, y = -row (north up)
            s += ring[2 * i + 1].toDouble() * -ring[2 * j] - ring[2 * j + 1].toDouble() * -ring[2 * i]
        }
        return s / 2
    }

    /** Douglas–Peucker on a closed ring: the indices of the points kept, in order (at least 3). */
    fun simplifyRing(xs: DoubleArray, ys: DoubleArray, tolerance: Double): List<Int> {
        val n = xs.size
        if (n <= 3) return (0 until n).toList()
        var far = 0
        var farD = -1.0
        for (i in 1 until n) {
            val d = hypot(xs[i] - xs[0], ys[i] - ys[0])
            if (d > farD) { farD = d; far = i }
        }
        val keep = BooleanArray(n + 1)
        keep[0] = true
        keep[far] = true
        val x2 = xs + xs[0]
        val y2 = ys + ys[0]
        peucker(x2, y2, 0, far, tolerance, keep)
        peucker(x2, y2, far, n, tolerance, keep)
        val kept = (0 until n).filter { keep[it] }
        return if (kept.size >= 3) kept else (0 until n).toList()
    }

    /** Douglas–Peucker on an open line: the indices of the points kept, in order. */
    fun simplifyLine(xs: DoubleArray, ys: DoubleArray, tolerance: Double): List<Int> {
        val n = xs.size
        if (n <= 2) return (0 until n).toList()
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        peucker(xs, ys, 0, n - 1, tolerance, keep)
        return (0 until n).filter { keep[it] }
    }

    private fun peucker(xs: DoubleArray, ys: DoubleArray, from: Int, to: Int, tolerance: Double, keep: BooleanArray) {
        val stack = IntList()
        stack.add(from)
        stack.add(to)
        while (stack.size > 0) {
            val b = stack.pop()
            val a = stack.pop()
            if (b - a < 2) continue
            val dx = xs[b] - xs[a]
            val dy = ys[b] - ys[a]
            val len2 = dx * dx + dy * dy
            var worst = -1
            var worstD = tolerance
            for (i in a + 1 until b) {
                val px = xs[i] - xs[a]
                val py = ys[i] - ys[a]
                val d = if (len2 == 0.0) {
                    hypot(px, py)
                } else {
                    val t = ((px * dx + py * dy) / len2).coerceIn(0.0, 1.0)
                    hypot(px - t * dx, py - t * dy)
                }
                if (d > worstD) { worstD = d; worst = i }
            }
            if (worst >= 0) {
                keep[worst] = true
                stack.add(a); stack.add(worst)
                stack.add(worst); stack.add(b)
            }
        }
    }
}

/** A growing list of ints, without boxing. */
internal class IntList(capacity: Int = 16) {
    private var a = IntArray(capacity)
    var size = 0
        private set

    fun add(v: Int) {
        if (size == a.size) a = a.copyOf(maxOf(16, size * 2))
        a[size++] = v
    }

    fun pop(): Int = a[--size]
    operator fun get(i: Int): Int = a[i]
    fun toArray(): IntArray = a.copyOf(size)
}
