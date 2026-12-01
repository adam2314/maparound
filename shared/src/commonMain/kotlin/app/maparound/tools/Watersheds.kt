package app.maparound.tools

import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Plain Kotlin: an area's land divided into basins between stream junctions, and the divides
// between them (docs/WATERSHEDS_PLAN.md). Built on FlowGrid's public functions only. Unit-tested.

/**
 * An area's watersheds: its land divided into [parts] (basins between stream junctions, where
 * streams drain at least [streamM2]), and the [divides] between neighbouring parts.
 */
class Watersheds internal constructor(
    val parts: List<Part>,
    val divides: List<Divide>,
    val streamM2: Double,
    /** Where water ends here: lakes and the sea, and closed basins' floors ([Part.end] indexes it). */
    val ends: List<End>,
    /** Per cell of the grid: the id of its part, or -1 (water, no data, or none). */
    internal val labels: IntArray,
) {
    /** Water ([water]: a level surface at [heightM]) or a closed basin's floor, at [at], of [areaM2]. */
    class End(val water: Boolean, val heightM: Int, val at: GeoPoint, val areaM2: Double)

    /**
     * A basin between junctions: the land whose water first reaches the streams at [outlet] (just
     * above a junction, or where the stream ends). Where no stream gathers the water (a strip of
     * coast between rivers), it's the land draining there, its outlet its biggest stream's mouth.
     * [upstreamM2]: all that drains through the outlet, its own land and the parts above it.
     * [cut]: it reaches the area's edge, so it goes on beyond. [colour]: 0 until [COLOURS],
     * different from its neighbours' where six colours allow.
     */
    class Part(
        val id: Int,
        val outlet: GeoPoint,
        val outletHeightM: Int,
        val areaM2: Double,
        val upstreamM2: Double,
        val outline: List<List<GeoPoint>>,
        val cut: Boolean,
        val colour: Int,
        /** Where its water ends: an index in [ends], or [OFF_EDGE] or [INTO_NO_DATA]. */
        val end: Int,
        /**
         * Where a tap on it means its basin: on its own stream, up from its outlet by
         * [TAP_UP_M] or more where the stream allows, so that snapping onto a stream there can't
         * take the bigger one below the junction. Null for a strip no stream gathers (not one
         * basin).
         */
        val tapAt: GeoPoint?,
    )

    /**
     * The divide between neighbouring parts [a] and [b] (ids). [meetM2]: how much drains on the
     * smaller side where their waters meet (null when they never do: they end in different seas,
     * lakes or closed basins). [weight]: 1 to 3 by [meetM2] against [streamM2]; 3 for a dry closed
     * basin's rim; [MAIN] between different seas or lakes.
     */
    class Divide(val a: Int, val b: Int, val line: List<GeoPoint>, val meetM2: Double?, val weight: Int)

    companion object {
        /** The weight of a divide between waters that end in different seas or lakes. */
        const val MAIN = 4

        /** [Part.end]: its water leaves the area, or runs out of the data. */
        const val OFF_EDGE = -1
        const val INTO_NO_DATA = -2

        /** Colours the parts take, neighbours different. */
        const val COLOURS = 6

        /** [Part.tapAt]: this far up its stream (m), and at least [TAP_UP_CELLS] cells: past a basin's snapping (150 m). */
        const val TAP_UP_M = 400.0
        const val TAP_UP_CELLS = 3

        /** A part under this share of [streamM2] is a sliver: it joins the part below it. */
        const val SLIVER_SHARE = 0.05

        /** Ends whose waters join after rising less than this (m) above the higher are one ([Work.joinEnds]). */
        const val SAME_WATER_M = 20

        /**
         * A dry closed basin is an end of its own from this size (m²; filled, below its spill
         * level). Smaller deep pits are mostly the data's: a narrow gorge it can't see through
         * (Wadi Mujib's at 90 m), a dam, a quarry. They're filled, and water spills on.
         */
        const val CLOSED_M2 = 10_000_000.0

        /** Land where no stream gathers the water becomes a part of its own from this share of [streamM2]. */
        const val STRIP_SHARE = 0.5

        /** [Divide.meetM2] against [streamM2] below which a divide weighs 1, then 2; above, 3. */
        const val THIN = 3.0
        const val MIDDLE = 15.0

        private const val SLICE = 65_536
        private const val OUTLINE_TOLERANCE = 0.7
        private const val LINE_TOLERANCE = 0.6
        private val DR = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)
        private val DC = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)

        /**
         * The watersheds of [grid] at the scale [streamM2]: streams are cells draining at least
         * that much. Lakes and the sea (level surfaces of [FlowGrid.WATER_M2] or more) and the
         * floors of closed basins are where water ends.
         */
        suspend fun of(grid: DemGrid, streamM2: Double, context: WaterEnds? = null): Watersheds = Work(grid, streamM2, context).run()

        /** Where water ends over [grid] (a wider, coarser area): a [context] for [of]. */
        suspend fun endsOf(grid: DemGrid): WaterEnds = Work(grid, Double.MAX_VALUE, null).let {
            it.ends()
            WaterEnds(grid, it.cellEnd, BooleanArray(it.endList.size + 1) { k -> k >= 1 && it.endList[k - 1].water })
        }
    }

    /**
     * Where water ends over a wider, coarser area than a view's. Water that leaves the view goes
     * somewhere; this says where (which sea, lake or closed basin), so that the divide between
     * waters that end apart is the main one zoomed in too, not only where both ends are in view.
     */
    class WaterEnds internal constructor(private val grid: DemGrid, private val cellEnd: IntArray, private val wet: BooleanArray) {
        /** Whether end [key] ([endAt]) is water (a sea or lake), not a closed basin's dry floor. */
        fun isWater(key: Int): Boolean = key in wet.indices && wet[key]

        /**
         * Where water at [p] ends here: a key of 1 or more (the same for one sea, lake or closed
         * basin), 0 into no data, -1 off this area too; null when [p] is outside it.
         */
        fun endAt(p: GeoPoint): Int? {
            val r = grid.rowOf(p.lat)
            val c = grid.colOf(p.lon)
            if (r !in 0 until grid.rows || c !in 0 until grid.cols) return null
            return cellEnd[r * grid.cols + c]
        }
    }

    /** One working out: the grid's cells and what's known of each so far. */
    private class Work(val grid: DemGrid, val t: Double, val context: WaterEnds?) {
        val rows = grid.rows
        val cols = grid.cols
        val n = grid.size
        val h = grid.heights

        /** Per cell: 0, or the water body it's in (1, 2…). */
        val water = IntArray(n)
        var bodies = 0

        /** Floors of closed basins (sinks), and each one's end: its own, or the water it's beside. */
        val floorEnd = HashMap<Int, Int>()
        val isFloor = BooleanArray(n)
        lateinit var flow: FlowGrid

        /** The ends so far: water bodies (keys 1, 2…), then closed basins of their own. */
        val endList = ArrayList<End>()
        fun pointOf(i: Int) = GeoPoint(grid.lat(i / cols), grid.lon(i % cols))

        /** Per cell: 0 not yet known, [NOT_LAND] water or no data, [UNASSIGNED] land of no part yet, else a part (1…). */
        val label = IntArray(n)
        var count = 0

        /** Per part (index = id): its outlet cell. */
        val outletOf = Ints()

        /** The parts that are strips no stream gathers ([stripsAndFill]). */
        val strips = HashSet<Int>()

        /** Per cell, once [ends] has run: where its water ends (as [WaterEnds.endAt] says). */
        var cellEnd = IntArray(0)

        /** Where water ends: the water, the lakes grown over hollows, closed basins, the flow, joined ends. */
        suspend fun ends() {
            findWater()
            flow = FlowGrid.compute(grid, sinks())
            val grown = growLakes()
            val closed = findClosedBasins()
            if (grown || closed) flow = FlowGrid.compute(grid, sinks())
            cellEnd = endsOfCells()
            joinEnds()
        }

        /** The water's cells and closed basins' floors, where water ends; null for none. */
        fun sinks(): IntArray? {
            val out = Ints()
            for (i in 0 until n) if (water[i] > 0 || isFloor[i]) out.add(i)
            return out.toArray().takeIf { it.isNotEmpty() }
        }

        suspend fun run(): Watersheds {
            ends()
            outletOf.add(-1) // ids start at 1
            markOutlets()
            labelCells()
            mergeSlivers()
            stripsAndFill()
            return build()
        }

        fun cellArea(i: Int) = grid.cellAreaM2(i / cols)

        fun neighbour(i: Int, d: Int): Int {
            val r = i / cols + DR[d]
            val c = i % cols + DC[d]
            return if (r < 0 || c < 0 || r >= rows || c >= cols) -1 else r * cols + c
        }

        /** Level surfaces of [FlowGrid.WATER_M2] or more, all of one height: lakes and the sea. */
        suspend fun findWater() {
            val seen = BooleanArray(n)
            val cells = Ints()
            for (i in 0 until n) {
                if (seen[i] || h[i] == DemGrid.NO_DATA) continue
                // Only from a cell with its own height all round: a flat stream bed costs nothing.
                var level = true
                for (d in 0 until 8) {
                    val j = neighbour(i, d)
                    if (j < 0 || h[j] != h[i]) {
                        level = false
                        break
                    }
                }
                if (!level) continue
                cells.clear()
                cells.add(i)
                seen[i] = true
                var area = 0.0
                var k = 0
                while (k < cells.size) {
                    val x = cells[k++]
                    area += cellArea(x)
                    for (d in 0 until 8) {
                        val j = neighbour(x, d)
                        if (j >= 0 && !seen[j] && h[j] == h[i]) {
                            seen[j] = true
                            cells.add(j)
                        }
                    }
                }
                if (area >= FlowGrid.WATER_M2) {
                    bodies++
                    for (p in 0 until cells.size) water[cells[p]] = bodies
                    endList += End(water = true, heightM = h[i].toInt(), at = pointOf(i), areaM2 = area)
                }
                if (i % SLICE == 0) yield()
            }
        }

        /**
         * Closed basins: filled pits deep and wide enough to be real ([FlowGrid.PIT_DEPTH_M],
         * [CLOSED_M2]). Their floors become sinks; one beside water (a lake's shore lower
         * than its surface, as the Dead Sea's is in the data) ends in that water. True if any.
         */
        suspend fun findClosedBasins(): Boolean {
            val seen = BooleanArray(n)
            val cells = Ints()
            for (i in 0 until n) {
                if (seen[i] || !flow.hasData(i) || water[i] > 0) continue
                val lv = flow.filledLevel(i)
                if (lv <= h[i]) continue
                cells.clear()
                cells.add(i)
                seen[i] = true
                var area = 0.0
                var floor = i
                var beside = 0
                var k = 0
                while (k < cells.size) {
                    val x = cells[k++]
                    area += cellArea(x)
                    if (h[x] < h[floor]) floor = x
                    for (d in 0 until 8) {
                        val j = neighbour(x, d)
                        if (j < 0) continue
                        if (water[j] > 0) beside = water[j]
                        if (!seen[j] && water[j] == 0 && flow.hasData(j) && flow.filledLevel(j) == lv && h[j] < lv) {
                            seen[j] = true
                            cells.add(j)
                        }
                    }
                }
                if (lv - h[floor] >= FlowGrid.PIT_DEPTH_M && area >= CLOSED_M2) {
                    if (beside > 0) {
                        floorEnd[floor] = beside
                    } else {
                        endList += End(water = false, heightM = h[floor].toInt(), at = pointOf(floor), areaM2 = area)
                        floorEnd[floor] = endList.size
                    }
                    isFloor[floor] = true
                }
                if (i % SLICE == 0) yield()
            }
            return floorEnd.isNotEmpty()
        }

        /**
         * Ends whose waters would join after rising less than [SAME_WATER_M] above the higher one
         * are one: a lake's surface in the data is several flats a metre or two apart (the Dead
         * Sea's is a dozen), and a hollow by its shore is part of it. The sea and a lake beyond a
         * ridge stay apart. Rewrites [water], [floorEnd] and [endList] to the joined ends.
         */
        /**
         * Hollows beside water that fill to within [SAME_WATER_M] of its surface are under it: the
         * data's lake where its surface isn't one level (half the Dead Sea's in the relief tiles
         * wobbles from 20 m below it to 10 above), a shore lower than the lake. The cells a little
         * above stay land, islands. Not a river leaving a lake: its valley drains away, unfilled.
         * True if any water grew.
         */
        suspend fun growLakes(): Boolean {
            if (bodies == 0) return false
            val queue = Ints()
            for (i in 0 until n) if (water[i] > 0) queue.add(i)
            val added = DoubleArray(bodies + 1)
            var k = 0
            while (k < queue.size) {
                val x = queue[k++]
                val body = water[x]
                val level = endList[body - 1].heightM
                for (d in 0 until 8) {
                    val j = neighbour(x, d)
                    if (j < 0 || water[j] != 0 || !flow.hasData(j)) continue
                    val filled = flow.filledLevel(j)
                    if (filled > h[j] && filled <= level + SAME_WATER_M) {
                        water[j] = body
                        added[body] += cellArea(j)
                        queue.add(j)
                    }
                }
                if (k % SLICE == 0) yield()
            }
            for (b in 1..bodies) if (added[b] > 0) endList[b - 1] = endList[b - 1].let { End(it.water, it.heightM, it.at, it.areaM2 + added[b]) }
            return added.any { it > 0 }
        }

        /** Where each cell's water ends: its end's key (water and floors their own), 0 into no data, -1 off the edge. */
        suspend fun endsOfCells(): IntArray {
            val cellEnd = IntArray(n) { UNKNOWN_END }
            val path = Ints()
            for (i in 0 until n) {
                if (cellEnd[i] != UNKNOWN_END || !flow.hasData(i)) continue
                path.clear()
                var x = i
                var v: Int
                while (true) {
                    if (cellEnd[x] != UNKNOWN_END) {
                        v = cellEnd[x]
                        break
                    }
                    path.add(x)
                    if (water[x] > 0) {
                        v = water[x]
                        break
                    }
                    if (isFloor[x]) {
                        v = floorEnd.getValue(x)
                        break
                    }
                    val y = flow.downstream(x)
                    if (y < 0) {
                        v = if (besideNoData(x)) 0 else -1
                        break
                    }
                    x = y
                }
                for (p in 0 until path.size) cellEnd[path[p]] = v
                if (i % SLICE == 0) yield()
            }
            // No data: into no data.
            for (i in 0 until n) if (cellEnd[i] == UNKNOWN_END) cellEnd[i] = 0
            return cellEnd
        }

        suspend fun joinEnds() {
            val ends = endList.size
            if (ends < 2) return
            // The lowest pass between each two ends whose lands touch.
            val pass = HashMap<Long, Int>()
            for (i in 0 until n) {
                val a = cellEnd[i]
                if (a < 1) continue
                for (d in 2..5) { // east, south-east, south, south-west: each pair of cells once
                    val j = neighbour(i, d)
                    if (j < 0) continue
                    val b = cellEnd[j]
                    if (b < 1 || b == a) continue
                    val key = min(a, b).toLong() * (ends + 1) + max(a, b)
                    val over = max(h[i].toInt(), h[j].toInt())
                    if (over < (pass[key] ?: Int.MAX_VALUE)) pass[key] = over
                }
                if (i % SLICE == 0) yield()
            }
            val root = IntArray(ends + 1) { it }
            fun find(k: Int): Int {
                var x = k
                while (root[x] != x) x = root[x]
                return x
            }
            fun join(a: Int, b: Int) {
                val ra = find(a)
                val rb = find(b)
                if (ra != rb) root[max(ra, rb)] = min(ra, rb)
            }
            // Waters that meet a little above the higher one: one lake's flats.
            val lowest = IntArray(ends + 1) { Int.MAX_VALUE }
            val lowestTo = IntArray(ends + 1)
            for ((key, over) in pass) {
                val a = (key / (ends + 1)).toInt()
                val b = (key % (ends + 1)).toInt()
                val ea = endList[a - 1]
                val eb = endList[b - 1]
                if (ea.water && eb.water && over - max(ea.heightM, eb.heightM) < SAME_WATER_M) join(a, b)
                if (over < lowest[a]) {
                    lowest[a] = over
                    lowestTo[a] = b
                }
                if (over < lowest[b]) {
                    lowest[b] = over
                    lowestTo[b] = a
                }
            }
            // A closed basin a little deeper than its rim overflows one way, over its lowest
            // rim, and joins that end alone: a shallow basin on a divide mustn't join both sides
            // (on a coarse grid of the Negev and Jordan, playas would chain the seas together).
            for (k in 1..ends) {
                val e = endList[k - 1]
                if (!e.water && lowest[k] != Int.MAX_VALUE && lowest[k] - e.heightM < SAME_WATER_M) join(k, lowestTo[k])
            }
            // One end for each set: the water in it (the biggest surface's height and place), or
            // the lowest floor; the area of all of it.
            val newKey = IntArray(ends + 1)
            val joined = ArrayList<End>()
            for (k in 1..ends) if (find(k) == k) {
                val members = (1..ends).filter { find(it) == k }.map { endList[it - 1] }
                val wet = members.filter { it.water }
                val lead = wet.maxByOrNull { it.areaM2 } ?: members.minBy { it.heightM }
                joined += End(wet.isNotEmpty(), lead.heightM, lead.at, members.sumOf { it.areaM2 })
                newKey[k] = joined.size
            }
            for (k in 1..ends) newKey[k] = newKey[find(k)]
            for (i in 0 until n) if (water[i] > 0) water[i] = newKey[water[i]]
            for (i in 0 until n) if (cellEnd[i] > 0) cellEnd[i] = newKey[cellEnd[i]]
            for (f in floorEnd.keys.toList()) floorEnd[f] = newKey[floorEnd.getValue(f)]
            endList.clear()
            endList.addAll(joined)
        }

        fun isSink(i: Int) = water[i] > 0 || isFloor[i]
        fun isStream(i: Int) = flow.hasData(i) && water[i] == 0 && flow.upstreamM2(i) >= t

        /**
         * Outlets: stream cells just above a junction of two streams or more, and where streams
         * end. A stream that runs beside a bigger one up its valley ([twin]) is no stream of its
         * own: at a junction it joins the bigger one's part, or makes no junction at all; ending
         * beside a bigger one, it joins that one's part.
         */
        suspend fun markOutlets() {
            val feeders = ByteArray(n)
            for (i in 0 until n) {
                if (!isStream(i)) continue
                val j = flow.downstream(i)
                if (j >= 0 && !isSink(j) && feeders[j] < 8) feeders[j]++
                if (i % SLICE == 0) yield()
            }
            val joins = HashMap<Int, Int>() // a twin's cell → the outlet whose part it's in
            val ends = Ints()
            for (i in 0 until n) {
                if (!isStream(i) || isFloor[i]) continue
                val j = flow.downstream(i)
                if (j < 0 || isSink(j)) {
                    ends.add(i)
                    continue
                }
                if (feeders[j] < 2) continue
                // A junction: decided once, from its biggest feeder.
                val fs = (0 until 8).map { neighbour(j, it) }
                    .filter { it >= 0 && flow.downstream(it) == j && isStream(it) }
                    .sortedByDescending { flow.upstreamM2(it) }
                if (fs.first() != i) continue
                val main = fs.first()
                val own = fs.drop(1).filter { !twin(it, main) }
                if (own.isEmpty()) continue
                for (f in listOf(main) + own) {
                    label[f] = ++count
                    outletOf.add(f)
                }
                for (f in fs.drop(1)) if (f !in own) joins[f] = main
                if (i % SLICE == 0) yield()
            }
            // Where streams end, biggest first; one beside a bigger one up its valley joins it.
            val sorted = (0 until ends.size).map { ends[it] }.sortedByDescending { flow.upstreamM2(it) }
            val accepted = HashSet<Int>()
            for (e in sorted) {
                val r = e / cols
                val c = e % cols
                var twinOf = -1
                loop@ for (dr in -TWIN_CELLS..TWIN_CELLS) for (dc in -TWIN_CELLS..TWIN_CELLS) {
                    val rr = r + dr
                    val cc = c + dc
                    if (rr < 0 || cc < 0 || rr >= rows || cc >= cols) continue
                    val o = rr * cols + cc
                    if (o != e && o in accepted && twin(e, o)) {
                        twinOf = o
                        break@loop
                    }
                }
                if (twinOf >= 0) {
                    joins[e] = twinOf
                } else {
                    accepted += e
                    label[e] = ++count
                    outletOf.add(e)
                }
            }
            for ((f, main) in joins) label[f] = label[main]
        }

        /**
         * The stream cell draining into [i] that drains the most, or -1 where the stream starts.
         * Streams only: a valley floor's biggest feeder is often the slope beside it.
         */
        fun feederOf(i: Int): Int {
            var best = -1
            for (d in 0 until 8) {
                val j = neighbour(i, d)
                if (j >= 0 && flow.downstream(j) == i && isStream(j) && (best < 0 || flow.upstreamM2(j) > flow.upstreamM2(best))) best = j
            }
            return best
        }

        /** [i] and the stream cells up from it along the biggest, [TWIN_STEPS] at most. */
        fun upPath(i: Int): Ints {
            val out = Ints()
            var x = i
            while (x >= 0 && out.size <= TWIN_STEPS) {
                out.add(x)
                x = feederOf(x)
            }
            return out
        }

        /**
         * Whether the stream up from [f] stays within [TWIN_CELLS] of the one up from [m] for
         * [TWIN_STEPS] cells: a second line of flow along the same valley floor (where the floor
         * runs between two columns of cells, the flow splits), not a valley of its own.
         */
        fun twin(f: Int, m: Int): Boolean {
            val pf = upPath(f)
            val pm = upPath(m)
            for (p in 0 until pf.size) {
                val rf = pf[p] / cols
                val cf = pf[p] % cols
                var near = false
                for (q in 0 until pm.size) {
                    if (abs(pm[q] / cols - rf) <= TWIN_CELLS && abs(pm[q] % cols - cf) <= TWIN_CELLS) {
                        near = true
                        break
                    }
                }
                if (!near) return false
            }
            return true
        }

        /** Every land cell takes the first outlet down its way; none ([UNASSIGNED]) if it reaches an end first. */
        suspend fun labelCells() {
            for (i in 0 until n) if (!flow.hasData(i) || water[i] > 0) label[i] = NOT_LAND
            for (f in floorEnd.keys) label[f] = UNASSIGNED
            val path = Ints()
            for (i in 0 until n) {
                if (label[i] != 0) continue
                path.clear()
                var x = i
                var v: Int
                while (true) {
                    val l = label[x]
                    if (l != 0) {
                        v = if (l == NOT_LAND) UNASSIGNED else l
                        break
                    }
                    path.add(x)
                    x = flow.downstream(x)
                    if (x < 0) {
                        v = UNASSIGNED
                        break
                    }
                }
                for (p in 0 until path.size) label[path[p]] = v
                if (i % SLICE == 0) yield()
            }
        }

        /** The part the water of part [k] goes on into (0: none, it ends). */
        fun below(k: Int): Int {
            var x = flow.downstream(outletOf[k])
            while (x >= 0) {
                // A closed basin's floor ends the water, though the land there is in a part.
                if (isSink(x)) return 0
                val l = label[x]
                if (l > 0 && l != k) return l
                if (l == NOT_LAND) return 0
                x = flow.downstream(x)
            }
            return 0
        }

        /** Parts too small to show join the part their water goes on into, or none. */
        suspend fun mergeSlivers() {
            val area = DoubleArray(count + 1)
            for (i in 0 until n) if (label[i] > 0) area[label[i]] += cellArea(i)
            val into = IntArray(count + 1) { it }
            for (k in 1..count) {
                if (area[k] >= SLIVER_SHARE * t) continue
                var target = below(k)
                var guard = 0
                while (target > 0 && area[target] < SLIVER_SHARE * t && guard++ < count) target = below(target)
                into[k] = if (target > 0) target else UNASSIGNED
            }
            // Resolve chains of merges (a sliver into a sliver), then renumber the parts left.
            val newId = IntArray(count + 1)
            var kept = 0
            val keptOutlets = Ints()
            keptOutlets.add(-1)
            for (k in 1..count) if (into[k] == k) {
                newId[k] = ++kept
                keptOutlets.add(outletOf[k])
            }
            for (i in 0 until n) {
                val l = label[i]
                if (l <= 0) continue
                val target = into[l]
                label[i] = if (target == UNASSIGNED) UNASSIGNED else newId[target]
                if (i % SLICE == 0) yield()
            }
            count = kept
            outletOf.clear()
            for (p in 0 until keptOutlets.size) outletOf.add(keptOutlets[p])
        }

        /**
         * Land of no part: each stretch of [STRIP_SHARE] of [streamM2] or more becomes a part of its
         * own (a coast between rivers), its outlet the mouth of its biggest stream; the rest joins
         * the parts beside it.
         */
        suspend fun stripsAndFill() {
            // A strip is land whose water ends in one place: not the sea's on one side of a
            // ridge and a lake's on the other.
            val end = resolvedEnds()
            val seen = BooleanArray(n)
            val cells = Ints()
            for (i in 0 until n) {
                if (label[i] != UNASSIGNED || seen[i] || isFloor[i]) continue
                cells.clear()
                cells.add(i)
                seen[i] = true
                var area = 0.0
                var mouth = -1
                var k = 0
                while (k < cells.size) {
                    val x = cells[k++]
                    area += cellArea(x)
                    val y = flow.downstream(x)
                    val leaves = y < 0 || label[y] != UNASSIGNED
                    if (leaves && (mouth < 0 || flow.upstreamM2(x) > flow.upstreamM2(mouth))) mouth = x
                    for (d in 0 until 8 step 2) {
                        val j = neighbour(x, d)
                        if (j >= 0 && !seen[j] && label[j] == UNASSIGNED && !isFloor[j] && end[j] == end[i]) {
                            seen[j] = true
                            cells.add(j)
                        }
                    }
                }
                if (area >= STRIP_SHARE * t && mouth >= 0) {
                    count++
                    outletOf.add(mouth)
                    strips += count
                    for (p in 0 until cells.size) label[cells[p]] = count
                }
                if (i % SLICE == 0) yield()
            }
            // The rest joins the parts beside it, a ring of cells at a time: first only parts
            // whose water ends where its own does (not across a rim), then any.
            val partEnd = IntArray(count + 1) { if (it == 0) UNKNOWN_END else end[outletOf[it]] }
            for (sameEnd in listOf(true, false)) {
                fun from(i: Int) = besideAPart(i) { k -> !sameEnd || partEnd[k] == end[i] }
                val queued = BooleanArray(n)
                var front = Ints()
                for (i in 0 until n) if (label[i] == UNASSIGNED && from(i) > 0) {
                    queued[i] = true
                    front.add(i)
                }
                while (front.size > 0) {
                    val next = Ints()
                    val give = IntArray(front.size) { from(front[it]) }
                    for (p in 0 until front.size) label[front[p]] = give[p]
                    for (p in 0 until front.size) {
                        val x = front[p]
                        for (d in 0 until 8 step 2) {
                            val j = neighbour(x, d)
                            if (j >= 0 && !queued[j] && label[j] == UNASSIGNED && (!sameEnd || end[j] == end[x])) {
                                queued[j] = true
                                next.add(j)
                            }
                        }
                    }
                    front = next
                    yield()
                }
            }
        }

        /** A part beside [i] (north, east, south, west) that [ok] takes, or 0. */
        inline fun besideAPart(i: Int, ok: (Int) -> Boolean): Int {
            for (d in 0 until 8 step 2) {
                val j = neighbour(i, d)
                if (j >= 0 && label[j] > 0 && ok(label[j])) return label[j]
            }
            return 0
        }

        /** Where the water of part [k] ends: water or a closed basin (its end, ≥ 1), no data (0), the edge (-1: unknown). */
        fun endOf(k: Int): Int {
            var x = outletOf[k]
            var guard = 0
            while (guard++ <= n) {
                if (water[x] > 0) return water[x]
                floorEnd[x]?.let { return it }
                val y = flow.downstream(x)
                if (y < 0) return if (besideNoData(x)) 0 else -1
                x = y
            }
            return -1
        }

        /**
         * [cellEnd], with water that leaves the area told apart by where [context] says it goes
         * (below [CONTEXT_END]): else all of it is one unknown end, the sea's side of a ridge and
         * the lake's alike.
         */
        suspend fun resolvedEnds(): IntArray {
            val ctx = context ?: return cellEnd
            val out = cellEnd.copyOf()
            val path = Ints()
            val resolved = BooleanArray(n)
            for (i in 0 until n) {
                if (out[i] != -1 || resolved[i]) continue
                path.clear()
                var x = i
                var v: Int
                while (true) {
                    if (resolved[x]) {
                        v = out[x]
                        break
                    }
                    path.add(x)
                    val y = flow.downstream(x)
                    if (y < 0) {
                        v = when (val c = ctx.endAt(pointOf(x))) {
                            null, -1 -> -1
                            0 -> 0
                            else -> CONTEXT_END - c
                        }
                        break
                    }
                    x = y
                }
                for (p in 0 until path.size) {
                    out[path[p]] = v
                    resolved[path[p]] = true
                }
                if (i % SLICE == 0) yield()
            }
            return out
        }

        /** Whether [endKey] [key] is water (a sea or lake), as the context or the area knows it. */
        fun wet(key: Int): Boolean = when {
            key >= 1 -> context?.isWater(key) == true
            key < OWN_END -> endList[OWN_END - key - 1].water
            else -> false
        }

        /** The last cell part [k]'s water reaches here: where it leaves the grid, or its end. */
        fun lastCellOf(k: Int): Int {
            var x = outletOf[k]
            var guard = 0
            while (guard++ <= n) {
                val y = flow.downstream(x)
                if (y < 0) return x
                x = y
            }
            return x
        }

        /**
         * Where part [k]'s water ends ([e]: [endOf]), as a key that's the same for parts whose
         * water ends in one place: a sea or lake as [context] knows it (it sees beyond the area),
         * else the area's own; a closed basin always the area's own (a coarser context may fill it
         * in); no data. Null when the water leaves the area and nothing knows where it goes.
         */
        fun endKey(k: Int, e: Int): Int? = when {
            e >= 1 && endList[e - 1].water -> context?.endAt(endList[e - 1].at)?.takeIf { it >= 1 } ?: (OWN_END - e)
            e >= 1 -> OWN_END - e
            e == 0 -> NO_DATA_END
            else -> when (val c = context?.endAt(pointOf(lastCellOf(k)))) {
                null -> null
                0 -> NO_DATA_END
                else -> c.takeIf { it >= 1 }
            }
        }

        fun besideNoData(i: Int): Boolean {
            for (d in 0 until 8) {
                val j = neighbour(i, d)
                if (j >= 0 && h[j] == DemGrid.NO_DATA) return true
            }
            return false
        }

        suspend fun build(): Watersheds {
            val parts = count
            // Each part's area, box and whether it reaches the area's edge.
            val area = DoubleArray(parts + 1)
            val minR = IntArray(parts + 1) { rows }
            val maxR = IntArray(parts + 1) { -1 }
            val minC = IntArray(parts + 1) { cols }
            val maxC = IntArray(parts + 1) { -1 }
            val cut = BooleanArray(parts + 1)
            for (i in 0 until n) {
                val k = label[i]
                if (k <= 0) continue
                val r = i / cols
                val c = i - r * cols
                area[k] += grid.cellAreaM2(r)
                if (r < minR[k]) minR[k] = r
                if (r > maxR[k]) maxR[k] = r
                if (c < minC[k]) minC[k] = c
                if (c > maxC[k]) maxC[k] = c
                if (r == 0 || c == 0 || r == rows - 1 || c == cols - 1) cut[k] = true
            }
            yield()

            // The shared edges between parts, by pair: grid corners (row × (cols + 1) + column).
            val edges = HashMap<Long, Ints>()
            fun addEdge(a: Int, b: Int, v1: Int, v2: Int) {
                val key = min(a, b).toLong() * (parts + 1) + max(a, b)
                val list = edges.getOrPut(key) { Ints() }
                list.add(v1)
                list.add(v2)
            }
            val vc = cols + 1
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val i = r * cols + c
                    val a = label[i]
                    if (a <= 0) continue
                    if (c + 1 < cols) {
                        val b = label[i + 1]
                        if (b > 0 && b != a) addEdge(a, b, r * vc + c + 1, (r + 1) * vc + c + 1)
                    }
                    if (r + 1 < rows) {
                        val b = label[i + cols]
                        if (b > 0 && b != a) addEdge(a, b, (r + 1) * vc + c, (r + 1) * vc + c + 1)
                    }
                }
                if (r % 256 == 255) yield()
            }

            // Where each part's water goes on, and where it ends.
            val down = IntArray(parts + 1) { if (it == 0) 0 else below(it) }
            val end = IntArray(parts + 1) { if (it == 0) -1 else endOf(it) }
            val sameEnd = arrayOfNulls<Int>(parts + 1)
            for (k in 1..parts) sameEnd[k] = endKey(k, end[k])
            fun chain(k: Int): Ints {
                val out = Ints()
                var x = k
                while (x > 0 && out.size <= parts) {
                    out.add(x)
                    x = down[x]
                }
                return out
            }
            fun upAt(k: Int) = flow.upstreamM2(outletOf[k])

            val aspect = grid.cellWidthM(rows / 2) / grid.cellHeightM
            val divides = ArrayList<Divide>()
            val neighbours = Array(parts + 1) { HashSet<Int>() }
            for ((key, list) in edges) {
                val a = (key / (parts + 1)).toInt()
                val b = (key % (parts + 1)).toInt()
                neighbours[a] += b
                neighbours[b] += a
                // Where their waters meet: the first part on both ways down.
                val ca = chain(a)
                val cb = chain(b)
                val onB = HashMap<Int, Int>()
                for (p in 0 until cb.size) onB[cb[p]] = p
                var meet: Double? = null
                var main = false
                var apart = false
                var ia = -1
                for (p in 0 until ca.size) if (ca[p] in onB) {
                    ia = p
                    break
                }
                if (ia >= 0) {
                    val ib = onB.getValue(ca[ia])
                    val fromA = if (ia > 0) upAt(ca[ia - 1]) else null
                    val fromB = if (ib > 0) upAt(cb[ib - 1]) else null
                    meet = listOfNotNull(fromA, fromB).minOrNull()
                } else {
                    val ea = sameEnd[ca[ca.size - 1]]
                    val eb = sameEnd[cb[cb.size - 1]]
                    if (ea != null && eb != null && ea != eb) {
                        // Never meeting: the main divide between seas or lakes; a dry closed
                        // basin's rim (a playa, Marj Sanur) the next weight down.
                        if (wet(ea) && wet(eb)) main = true else apart = true
                    } else {
                        meet = min(upAt(ca[ca.size - 1]), upAt(cb[cb.size - 1]))
                    }
                }
                val weight = when {
                    main -> MAIN
                    apart -> 3
                    meet == null || meet < THIN * t -> 1
                    meet < MIDDLE * t -> 2
                    else -> 3
                }
                for (line in chainEdges(list)) {
                    val xs = DoubleArray(line.size) { (line[it] % vc) * aspect }
                    val ys = DoubleArray(line.size) { (line[it] / vc).toDouble() }
                    val kept = GridLines.simplifyLine(xs, ys, LINE_TOLERANCE * aspect)
                    divides += Divide(a - 1, b - 1, kept.map { corner(line[it] / vc, line[it] % vc) }, meet, weight)
                }
            }
            yield()

            // Colours: biggest first, each the first its coloured neighbours don't have.
            val colour = IntArray(parts + 1) { -1 }
            for (k in (1..parts).sortedByDescending { area[it] }) {
                val used = BooleanArray(COLOURS)
                for (m in neighbours[k]) if (colour[m] >= 0) used[colour[m]] = true
                colour[k] = (0 until COLOURS).firstOrNull { !used[it] } ?: (k % COLOURS)
            }

            val out = ArrayList<Part>(parts)
            for (k in 1..parts) {
                if (maxR[k] < 0) continue
                out += Part(
                    id = k - 1,
                    outlet = GeoPoint(grid.lat(outletOf[k] / cols), grid.lon(outletOf[k] % cols)),
                    outletHeightM = h[outletOf[k]].toInt(),
                    areaM2 = area[k],
                    upstreamM2 = upAt(k),
                    outline = outline(k, minR[k], maxR[k], minC[k], maxC[k], aspect),
                    cut = cut[k],
                    colour = colour[k],
                    end = when {
                        end[k] >= 1 -> end[k] - 1
                        end[k] == 0 -> INTO_NO_DATA
                        else -> OFF_EDGE
                    },
                    tapAt = if (k in strips) null else pointOf(upItsStream(k)),
                )
                if (k % 16 == 0) yield()
            }
            val labels = IntArray(n) { if (label[it] > 0) label[it] - 1 else -1 }
            return Watersheds(out, divides, t, endList, labels)
        }

        /**
         * A cell on part [k]'s own stream, up from its outlet ([Part.tapAt]): [TAP_UP_M] and
         * [TAP_UP_CELLS] or more where the stream goes on that far in the part, else as far as it does.
         */
        fun upItsStream(k: Int): Int {
            var x = outletOf[k]
            var steps = 0
            var metres = 0.0
            while (steps < TAP_UP_CELLS || metres < TAP_UP_M) {
                val y = feederOf(x)
                if (y < 0 || label[y] != k) break
                val dr = (y / cols - x / cols).toDouble()
                val dc = (y % cols - x % cols).toDouble()
                metres += kotlin.math.hypot(dr * grid.cellHeightM, dc * grid.cellWidthM(y / cols))
                x = y
                steps++
            }
            return x
        }

        /** A grid corner (between cells) as a point. */
        fun corner(vr: Int, vc: Int) = GeoPoint(grid.lat(vr - 0.5), grid.lon(vc - 0.5))

        /** Part [k]'s outline, traced on its box with a cell of room all round, as the basin's is. */
        fun outline(k: Int, r0: Int, r1: Int, c0: Int, c1: Int, aspect: Double): List<List<GeoPoint>> {
            val boxRows = r1 - r0 + 3
            val boxCols = c1 - c0 + 3
            val box = BooleanArray(boxRows * boxCols)
            for (r in r0..r1) for (c in c0..c1) {
                if (label[r * cols + c] == k) box[(r - r0 + 1) * boxCols + (c - c0 + 1)] = true
            }
            return GridLines.trace(boxRows, boxCols, box)
                .sortedByDescending { abs(GridLines.signedArea(it)) }
                .map { ring ->
                    val m = ring.size / 2
                    val xs = DoubleArray(m) { ring[2 * it + 1] * aspect }
                    val ys = DoubleArray(m) { ring[2 * it].toDouble() }
                    GridLines.simplifyRing(xs, ys, OUTLINE_TOLERANCE * aspect)
                        .map { GeoPoint(grid.lat(ring[2 * it] + r0 - 1.5), grid.lon(ring[2 * it + 1] + c0 - 1.5)) }
                        .reversed() // traced clockwise; GeoJSON wants the outer ring anticlockwise
                }
        }

        /** Unit edges (pairs of corners) joined into lines: from each corner where lines end or branch, then loops. */
        fun chainEdges(list: Ints): List<IntArray> {
            val next = HashMap<Int, Ints>()
            for (p in 0 until list.size step 2) {
                next.getOrPut(list[p]) { Ints() }.add(p)
                next.getOrPut(list[p + 1]) { Ints() }.add(p)
            }
            val used = BooleanArray(list.size / 2)
            val lines = ArrayList<IntArray>()
            fun walk(start: Int, firstEdge: Int) {
                val line = Ints()
                line.add(start)
                var v = start
                var e = firstEdge
                while (true) {
                    used[e / 2] = true
                    v = if (list[e] == v) list[e + 1] else list[e]
                    line.add(v)
                    val around = next.getValue(v)
                    if (around.size != 2) break
                    val other = if (around[0] == e) around[1] else around[0]
                    if (used[other / 2]) break
                    e = other
                }
                lines += line.toArray()
            }
            for ((v, around) in next) {
                if (around.size == 2) continue
                for (p in 0 until around.size) if (!used[around[p] / 2]) walk(v, around[p])
            }
            for (p in 0 until list.size step 2) if (!used[p / 2]) walk(list[p], p)
            return lines
        }

        companion object {
            const val NOT_LAND = -2
            const val UNASSIGNED = -1
            const val UNKNOWN_END = Int.MIN_VALUE

            /** [endKey]s: the area's own ends (below this), into no data. */
            const val OWN_END = -1000
            const val NO_DATA_END = -2

            /** [resolvedEnds]: a context's end c, as this less c. */
            const val CONTEXT_END = -100

            /** See [twin]: how far up the streams are compared, and how close is beside. */
            const val TWIN_STEPS = 12
            const val TWIN_CELLS = 2
        }
    }

    /** A growing list of ints that can be emptied and filled again. */
    private class Ints(capacity: Int = 16) {
        private var a = IntArray(capacity)
        var size = 0
            private set

        fun add(v: Int) {
            if (size == a.size) a = a.copyOf(a.size * 2)
            a[size++] = v
        }

        operator fun get(i: Int): Int = a[i]
        fun clear() {
            size = 0
        }

        fun toArray(): IntArray = a.copyOf(size)
    }
}
