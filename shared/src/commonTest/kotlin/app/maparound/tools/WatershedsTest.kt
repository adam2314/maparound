package app.maparound.tools

import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertTrue
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test

class WatershedsTest {
    // Made-up ground east and north of 31° N, 35° E, in km; 90 m cells (1200 a degree).
    private val lat0 = 31.0
    private val lon0 = 35.0
    private val kmLat = 6_371.0088 * PI / 180
    private val kmLon = kmLat * cos(lat0 * PI / 180)
    private fun area(wKm: Double, hKm: Double) = GeoBounds(lat0, lon0, lat0 + hKm / kmLat, lon0 + wKm / kmLon)
    private fun ground(wKm: Double, hKm: Double, height: (x: Double, y: Double) -> Double) =
        DemGrid.from(area(wKm, hKm), 1200) { lat, lon -> height((lon - lon0) * kmLon, (lat - lat0) * kmLat) }
    private fun xOf(p: GeoPoint) = (p.lon - lon0) * kmLon
    private fun yOf(p: GeoPoint) = (p.lat - lat0) * kmLat

    /** How far (km) [x], [y] is from the segment [ax], [ay] – [bx], [by]. */
    private fun toSegment(x: Double, y: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val f = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        return hypot(x - ax - f * dx, y - ay - f * dy)
    }

    /**
     * A valley (x = 9 km) running south off the area, with a tributary from the north-east joining
     * it at y = 5 km; and a valley of its own at x = 2.5 km, beyond a ridge.
     */
    private fun junction(x: Double, y: Double): Double {
        val d = minOf(
            toSegment(x, y, 9.0, 0.0, 9.0, 12.0),
            toSegment(x, y, 9.0, 5.0, 13.5, 12.0),
            toSegment(x, y, 2.5, 0.0, 2.5, 12.0),
        )
        return 200 + 10 * y + 30 * d
    }

    @Test
    fun aJunctionMakesThreePartsAndTheValleyBesideItOne() = runTest {
        val grid = ground(16.0, 12.0, ::junction)
        val w = Watersheds.of(grid, 2e6)
        assertEquals(4, w.parts.size)
        // Every piece of land is in a part.
        val total = w.parts.sumOf { it.areaM2 }
        val gridArea = (0 until grid.rows).sumOf { grid.cellAreaM2(it) * grid.cols }
        assertEquals(gridArea / 1e6, total / 1e6, 0.01)
        // Two parts end just above the junction: the valley above it and the tributary.
        val atJunction = w.parts.filter { hypot(xOf(it.outlet) - 9.0, yOf(it.outlet) - 5.0) < 0.4 }
        assertEquals(2, atJunction.size)
        val other = w.parts.single { xOf(it.outlet) < 5 }
        // Their divide parts less water than the one between the two valleys.
        val between = w.divides.filter { setOf(it.a, it.b) == atJunction.map { p -> p.id }.toSet() }
        val beside = w.divides.filter { other.id == it.a || other.id == it.b }
        assertTrue(between.isNotEmpty() && beside.isNotEmpty())
        assertTrue(between.maxOf { it.meetM2!! } < beside.minOf { it.meetM2!! })
        assertTrue(between.maxOf { it.weight } <= beside.minOf { it.weight })
        // Both ways leave the area: nothing says they never meet.
        assertTrue(w.divides.none { it.weight == Watersheds.MAIN })
        // The ridge between the valleys is where that divide runs.
        for (d in beside) for (p in d.line) assertTrue("divide at x=${xOf(p)}", abs(xOf(p) - 5.75) < 0.6)
        // Neighbours have different colours.
        for (d in w.divides) assertTrue(w.parts[d.a].colour != w.parts[d.b].colour)
    }

    /** A ridge at x = 8 km between the sea (x ≤ 2, at 0 m) and a lake (x ≥ 14, at 100 m), valleys every 2 km. */
    private fun twoWaters(x: Double, y: Double): Double {
        val shore = min(x - 2, 14 - x)
        if (shore <= 0) return if (x <= 2) 0.0 else 100.0
        val base = if (x <= 8) 400 * (x - 2) / 6 else 100 + 300 * (14 - x) / 6
        return base + 1 + 30 * abs(sin(PI * y / 2)) * min(1.0, shore)
    }

    @Test
    fun theDivideBetweenTwoWatersIsTheMainOne() = runTest {
        val w = Watersheds.of(ground(16.0, 8.0, ::twoWaters), 1e6)
        val main = w.divides.filter { it.weight == Watersheds.MAIN }
        assertTrue(main.isNotEmpty())
        for (d in main) for (p in d.line) assertTrue("main divide at x=${xOf(p)}", abs(xOf(p) - 8.0) < 0.5)
        // Most of the ridge's 8 km.
        val km = main.sumOf { d -> d.line.zipWithNext { a, b -> hypot(xOf(b) - xOf(a), yOf(b) - yOf(a)) }.sum() }
        assertTrue("main divide $km km", km > 6.0)
        // Valleys on one side: their divides are ordinary ones.
        assertTrue(w.divides.any { it.weight != Watersheds.MAIN })
        // The water itself (32 km² of the 128) is in no part.
        val land = w.parts.sumOf { it.areaM2 } / 1e6
        assertTrue("land $land km²", land in 94.0..100.0)
    }

    /**
     * Land rising east from the sea (x ≤ 2 km), with a bowl 3 km across round (8, 4) km: its floor
     * at 18 m (x = 7.1 km), its lowest rim at 91 m (x = 5 km); 14 km² lie below the rim.
     */
    private fun bowl(x: Double, y: Double): Double {
        if (x <= 2) return 0.0
        val r = hypot(x - 8, y - 4)
        return 1 + 30 * (x - 2) - 150 * max(0.0, 1 - (r / 3) * (r / 3))
    }

    @Test
    fun aClosedBasinIsPartedFromTheSeaByTheMainDivide() = runTest {
        val w = Watersheds.of(ground(12.0, 8.0, ::bowl), 2e6)
        val main = w.divides.filter { it.weight == Watersheds.MAIN }
        assertTrue(main.isNotEmpty())
        // Over the bowl's west rim (x = 5 km), the lowest, and round to the east edge: the land
        // rises east, so everything east of the rim drains into the bowl.
        for (d in main) for (p in d.line) assertTrue("main divide at x=${xOf(p)}", xOf(p) > 4.5)
        assertTrue(main.any { d -> d.line.any { hypot(xOf(it) - 5, yOf(it) - 4) < 0.5 } })
        // The bowl's parts end at its floor; the rest at the sea. Two ends: the sea and the bowl.
        val inBowl = w.parts.filter { hypot(xOf(it.outlet) - 7.1, yOf(it.outlet) - 4) < 0.5 }
        assertTrue(inBowl.isNotEmpty())
        assertTrue(w.parts.all { it in inBowl || xOf(it.outlet) < 2.5 })
        assertEquals(2, w.ends.size)
        val floor = w.ends.single { !it.water }
        assertTrue("floor at ${floor.heightM} m", floor.heightM in 14..22)
        assertTrue(inBowl.all { w.ends[it.end] === floor })
    }

    /** The same bowl, a third the size: a deep pit, but too small to be an end of its own. */
    private fun smallBowl(x: Double, y: Double): Double {
        if (x <= 2) return 0.0
        val r = hypot(x - 8, y - 4)
        return 1 + 30 * (x - 2) - 100 * max(0.0, 1 - r * r)
    }

    @Test
    fun aSmallDeepPitIsFilledAndSpillsOn() = runTest {
        val w = Watersheds.of(ground(12.0, 8.0, ::smallBowl), 2e6)
        assertEquals(1, w.ends.size)
        assertTrue(w.divides.none { it.weight == Watersheds.MAIN })
    }

    /** Two flats a metre apart, side by side (a lake's surface in the data), and land draining to both. */
    private fun twoFlats(x: Double, y: Double): Double = when {
        x <= 3 && y <= 4 -> 0.0
        x <= 3 -> 1.0
        else -> 2 + 25 * (x - 3) + 10 * abs(sin(PI * y / 2))
    }

    @Test
    fun flatsAMetreApartAreOneWater() = runTest {
        val w = Watersheds.of(ground(10.0, 8.0, ::twoFlats), 1e6)
        assertEquals(1, w.ends.size)
        assertTrue(w.divides.none { it.weight == Watersheds.MAIN })
    }

    /** Hills and valleys of several sizes, sloping south. */
    private fun hills(x: Double, y: Double): Double =
        300 + 12 * y + 60 * sin(x * 0.9) * cos(y * 0.7) + 25 * sin(x * 2.1 + 1) * sin(y * 1.7) + 8 * sin(x * 5.3) * cos(y * 4.1 + 2)

    @Test
    fun smallerPartsNestInBiggerOnes() = runTest {
        val grid = ground(15.0, 15.0, ::hills)
        val big = Watersheds.of(grid, 5e6)
        val small = Watersheds.of(grid, 0.5e6)
        assertTrue("${big.parts.size} big, ${small.parts.size} small", small.parts.size > 2 * big.parts.size)
        // Each small part's cells, by the big part they're in: the most of them in one.
        val byPart = HashMap<Int, HashMap<Int, Int>>()
        for (i in small.labels.indices) {
            val s = small.labels[i]
            if (s < 0) continue
            val counts = byPart.getOrPut(s) { HashMap() }
            counts[big.labels[i]] = (counts[big.labels[i]] ?: 0) + 1
        }
        val land = byPart.values.sumOf { it.values.sum() }
        val inOne = byPart.values.sumOf { it.values.max() }
        assertTrue("nested ${inOne * 100.0 / land} %", inOne >= 0.97 * land)
    }

    @Test
    fun aGridAllOneHeightHasNoParts() = runTest {
        val w = Watersheds.of(ground(5.0, 5.0) { _, _ -> 0.0 }, 1e6)
        assertTrue(w.parts.isEmpty())
        assertTrue(w.divides.isEmpty())
    }

    @Test
    fun timing() = runTest {
        // About the size of a view with its margins: 1.3 million cells.
        val grid = DemGrid.from(GeoBounds(31.0, 35.0, 31.95, 35.95), 1200) { lat, lon ->
            hills((lon - lon0) * kmLon / 6, (lat - lat0) * kmLat / 6) * 1.5
        }
        val t0 = kotlin.time.TimeSource.Monotonic.markNow()
        val w = Watersheds.of(grid, 20e6)
        println("watersheds: ${grid.size} cells, ${w.parts.size} parts, ${w.divides.size} divides in ${t0.elapsedNow()}")
        assertTrue(w.parts.isNotEmpty())
        assertTrue(sqrt(grid.size.toDouble()) > 1000)
    }
}
