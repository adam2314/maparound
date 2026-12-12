package app.maparound.three

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BuildingTilesTest {
    // Distance: how far a zoom-16 tile is from (0, 0), in tiles of 500 m.
    private val dist: (TileId) -> Double = { t -> 500.0 * maxOf(kotlin.math.abs(t.x), kotlin.math.abs(t.y)) }

    @Test
    fun finestTilesGiveTheirZoom16Tile() {
        val leaves = listOf(TileId(17, 0, 0), TileId(17, 1, 1), TileId(18, 8, 0), TileId(16, 1, 0))
        assertEquals(setOf(TileId(16, 0, 0), TileId(16, 2, 0), TileId(16, 1, 0)), BuildingTiles.choose(leaves, dist, 2_500.0, 60).keys)
    }

    @Test
    fun zoom15TilesToo() {
        // Beyond the finest tiles of a tilted view: their buildings stand up as well (they lay flat).
        val got = BuildingTiles.choose(listOf(TileId(15, 1, 1)), dist, 2_500.0, 60).keys
        assertEquals(setOf(TileId(16, 2, 2), TileId(16, 3, 2), TileId(16, 2, 3), TileId(16, 3, 3)), got)
        // Coarser ones not: far away, or the whole map seen from high up.
        assertTrue(BuildingTiles.choose(listOf(TileId(14, 0, 0)), dist, 2_500.0, 60).isEmpty())
    }

    @Test
    fun nearestOnlyAndWithinReach() {
        val leaves = (0 until 10).flatMap { y -> (0 until 10).map { x -> TileId(16, x, y) } }
        val got = BuildingTiles.choose(leaves, dist, 2_500.0, 20)
        assertEquals(20, got.size)
        // Out of reach (5 tiles = 2,500 m) none; the nearest kept.
        assertTrue(got.keys.all { dist(it) < 2_500.0 })
        assertTrue(TileId(16, 0, 0) in got && TileId(16, 1, 1) in got)
        val all = BuildingTiles.choose(leaves, dist, 2_500.0, 100)
        assertEquals(25, all.size)
        assertTrue(got.values.max() <= (all - got.keys).values.min())
    }
}
