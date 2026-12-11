package app.maparound.tools

import app.maparound.routing.GeoPoint
import app.maparound.shared.mapsforge.MfPoi
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SurfaceTest {
    private val lat = 31.0
    private val lon = 35.0
    private val mPerLon = 111_320.0 * cos(lat * PI / 180)
    private val mPerLat = 110_574.0

    /** [east] and [north] metres from (lat, lon). */
    private fun at(east: Double, north: Double = 0.0) = GeoPoint(lat + north / mPerLat, lon + east / mPerLon)

    private fun ring(vararg corners: Pair<Double, Double>): DoubleArray {
        val pts = corners.toList() + corners.first()
        return DoubleArray(pts.size * 2) { i -> val p = at(pts[i / 2].first, pts[i / 2].second); if (i % 2 == 0) p.lat else p.lon }
    }

    /** A square [half] metres to each side of [east], [north]. */
    private fun square(east: Double, north: Double, half: Double) =
        ring(east - half to north - half, east + half to north - half, east + half to north + half, east - half to north + half)

    private fun way(vararg tags: Pair<String, String>, rings: List<DoubleArray>) =
        MfWay(0, tags.map { MfTag(it.first, it.second) }, rings, null, null)

    private val a = at(0.0)
    private val b = at(1000.0)

    private fun near(expected: Double, actual: Double, within: Double = 1.0) =
        assertTrue(abs(expected - actual) <= within, "expected $expected ± $within, was $actual")

    @Test
    fun aBuildingCrossedByTheLine() {
        val house = way("building" to "apartments", "building:levels" to "4", rings = listOf(square(500.0, 0.0, 10.0)))
        val item = SurfaceAlong.along(listOf(house), emptyList(), a, b).single()
        assertEquals(SurfaceAlong.Kind.BUILDING, item.kind)
        near(490.0, item.fromM)
        near(510.0, item.toM)
        assertEquals(13.0, item.heightM) // 4 floors × 3 m + 1
        assertTrue(item.tagged)
        // Off the line: nothing.
        val aside = way("building" to "yes", rings = listOf(square(500.0, 30.0, 10.0)))
        assertTrue(SurfaceAlong.along(listOf(aside), emptyList(), a, b).isEmpty())
    }

    @Test
    fun woodsWithAClearingAndAStartAtTheirEdge() {
        // Woods all around A, from 100 m behind it to 600 m on, with a clearing from 200 to 300 m.
        val wood = way(
            "natural" to "wood",
            rings = listOf(
                ring(-100.0 to -50.0, 600.0 to -50.0, 600.0 to 50.0, -100.0 to 50.0),
                ring(200.0 to -20.0, 300.0 to -20.0, 300.0 to 20.0, 200.0 to 20.0),
            ),
        )
        val items = SurfaceAlong.along(listOf(wood), emptyList(), a, b)
        assertEquals(2, items.size)
        // One stands at the woods' edge: the first metres don't hide everything.
        near(SurfaceAlong.CLEAR_M, items[0].fromM, 0.01)
        near(200.0, items[0].toM)
        near(300.0, items[1].fromM)
        near(600.0, items[1].toM)
        assertEquals(SurfaceAlong.FOREST_M, items[0].heightM)
        assertFalse(items[0].tagged)
    }

    @Test
    fun theBuildingBStandsOnIsLeftOut() {
        val tower = way("building" to "yes", "height" to "40", rings = listOf(square(1000.0, 0.0, 15.0)))
        assertTrue(SurfaceAlong.along(listOf(tower), emptyList(), a, b).isEmpty())
    }

    @Test
    fun singleTreesAndRowsOfThem() {
        val close = MfPoi(at(400.0, 1.0).lat, at(400.0, 1.0).lon, 0, listOf(MfTag("natural", "tree"), MfTag("height", "12")))
        val aside = MfPoi(at(450.0, 10.0).lat, at(450.0, 10.0).lon, 0, listOf(MfTag("natural", "tree")))
        val row = way("natural" to "tree_row", rings = listOf(ring(700.0 to -30.0, 700.0 to 30.0).copyOfRange(0, 4)))
        val items = SurfaceAlong.along(listOf(row), listOf(close, aside), a, b)
        assertEquals(2, items.size)
        val tree = items[0]
        assertEquals(SurfaceAlong.Kind.TREE, tree.kind)
        near(400.0, (tree.fromM + tree.toM) / 2)
        assertEquals(12.0, tree.heightM)
        assertTrue(tree.tagged)
        near(700.0, (items[1].fromM + items[1].toM) / 2)
        near(SurfaceAlong.CROWN_M, items[1].toM - items[1].fromM, 0.01)
        assertEquals(SurfaceAlong.TREE_M, items[1].heightM)
    }

    @Test
    fun overlappingMapsDontCountItTwice() {
        val house = way("building" to "house", rings = listOf(square(300.0, 0.0, 6.0)))
        assertEquals(1, SurfaceAlong.along(listOf(house, house), emptyList(), a, b).size)
    }

    @Test
    fun throughTheTileWorkerAndBack() {
        val items = SurfaceAlong.along(
            listOf(way("landuse" to "orchard", rings = listOf(square(600.0, 0.0, 50.0)))), emptyList(), a, b,
        )
        val back = SurfaceAlong.decode(SurfaceAlong(items, covered = true).encode())
        assertNotNull(back)
        assertTrue(back.covered)
        assertEquals(SurfaceAlong.Kind.ORCHARD, back.items.single().kind)
        near(550.0, back.items.single().fromM)
        assertEquals(SurfaceAlong.ORCHARD_M, back.items.single().heightM)
        assertFalse(SurfaceAlong.decode(SurfaceAlong(emptyList(), covered = false).encode())!!.covered)
        assertNull(SurfaceAlong.decode(byteArrayOf(0, 0, 0, 5, 1)))
        val (pa, pb) = SurfaceAlong.parse("31.5,35.25", "31.6,-120.5")!!
        assertEquals(GeoPoint(31.5, 35.25), pa)
        assertEquals(GeoPoint(31.6, -120.5), pb)
        assertNull(SurfaceAlong.parse("91,0", "0,0"))
        assertEquals("/surface/31.5,35.25/31.6,35.5", SurfaceAlong.path(pa, GeoPoint(31.6, 35.5)))
    }

    @Test
    fun theBlocksALineCrosses() {
        // At zoom 14 a block is ~2 km across here.
        assertEquals(1, SurfaceAlong.blocksAlong(at(10.0), at(30.0), 14).size)
        val long = SurfaceAlong.blocksAlong(at(0.0), at(10_000.0), 14)
        assertTrue(long.size in 5..7, "${long.size} blocks")
        assertTrue(long.all { it.second == long.first().second }) // eastward: one row
    }

    @Test
    fun aHouseInTheWayHidesBButNotTheBareGround() {
        val flat = Elevation { _, _ -> 100f }
        val house = SurfaceAlong(
            SurfaceAlong.along(listOf(way("building" to "house", rings = listOf(square(500.0, 0.0, 5.0)))), emptyList(), a, b),
        )
        val bare = LineOfSight.compute(flat, a, b, 1.7, 1.7)!!
        assertTrue(bare.targetVisible)
        val los = LineOfSight.compute(flat, a, b, 1.7, 1.7, surface = house)!!
        assertFalse(los.targetVisible)
        assertTrue(los.bareVisible)
        val o = los.obstacle!!
        assertEquals(SurfaceAlong.Kind.BUILDING, o.cover?.kind)
        near(500.0, o.distanceM, 6.0)
        near(107.0, o.topM, 0.01) // a house: 7 m on the ground
        // Narrower than the terrain's step, it's still looked at.
        assertTrue(los.samples.count { it.cover != null } >= 3)
        // From a 10 m mast, the line clears the house roof and B sees it.
        assertTrue(LineOfSight.compute(flat, a, b, 10.0, 10.0, surface = house)!!.targetVisible)
    }

    @Test
    fun treetopsCountForRadioToo() {
        val flat = Elevation { _, _ -> 0f }
        val woods = SurfaceAlong(
            SurfaceAlong.along(listOf(way("landuse" to "forest", rings = listOf(square(500.0, 0.0, 100.0)))), emptyList(), a, b),
        )
        val bare = LineOfSight.compute(flat, a, b, 20.0, 20.0, frequencyMHz = 868.0)!!
        val los = LineOfSight.compute(flat, a, b, 20.0, 20.0, frequencyMHz = 868.0, surface = woods)!!
        val f = los.fresnel!!
        assertTrue(f.clearance < bare.fresnel!!.clearance)
        assertEquals(SurfaceAlong.Kind.FOREST, f.tightest?.cover?.kind)
    }
}
