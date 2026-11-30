package app.maparound.terrain

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The heights of an area on the elevation data's own grid: one per point of the tiles' lattice,
 * not interpolated, for work that follows the grid (where water drains). Rows run north to south.
 * Positions are counted in samples from the equator and from Greenwich, so grids read at the same
 * detail line up with each other and with the tiles.
 */
class DemGrid(
    val rows: Int,
    val cols: Int,
    /** Samples per degree: 3600 (1″, about 30 m) or 1200 (3″, about 90 m). */
    val perDegree: Int,
    /** Row 0's latitude and column 0's longitude, in samples ([perDegree] to the degree). */
    val top: Int,
    val left: Int,
    /** Heights in whole metres, row by row from the north-west; [NO_DATA] where there are none. */
    val heights: ShortArray,
) {
    init {
        require(rows >= 1 && cols >= 1 && heights.size == rows * cols) { "Bad grid $rows × $cols" }
    }

    val size: Int get() = rows * cols

    fun lat(row: Double): Double = (top - row) / perDegree
    fun lon(col: Double): Double = (left + col) / perDegree
    fun lat(row: Int): Double = lat(row.toDouble())
    fun lon(col: Int): Double = lon(col.toDouble())

    /** The nearest row and column to a position; may be outside the grid. */
    fun rowOf(lat: Double): Int = (top - lat * perDegree).roundToInt()
    fun colOf(lon: Double): Int = (lon * perDegree - left).roundToInt()

    operator fun get(row: Int, col: Int): Int = heights[row * cols + col].toInt()

    /** A cell's size north–south in metres, the same in every row. */
    val cellHeightM: Double = R * PI / 180 / perDegree

    /** A cell's size east–west in [row], in metres. */
    fun cellWidthM(row: Int): Double = cellHeightM * cos(lat(row) * PI / 180)

    fun cellAreaM2(row: Int): Double = cellHeightM * cellWidthM(row)

    /** From the south-west sample to the north-east one. */
    val bounds: GeoBounds get() = GeoBounds(lat(rows - 1), lon(0), lat(0), lon(cols - 1))

    companion object {
        val NO_DATA: Short = HgtTile.VOID.toShort()
        private const val R = 6_371_008.8

        private fun top(b: GeoBounds, pd: Int) = ceil(b.maxLat * pd - 1e-6).toInt()
        private fun bottom(b: GeoBounds, pd: Int) = floor(b.minLat * pd + 1e-6).toInt()
        private fun left(b: GeoBounds, pd: Int) = floor(b.minLon * pd + 1e-6).toInt()
        private fun right(b: GeoBounds, pd: Int) = ceil(b.maxLon * pd - 1e-6).toInt()

        /** How many samples a grid of [bounds] at [perDegree] has. */
        fun cellsIn(bounds: GeoBounds, perDegree: Int): Long =
            (top(bounds, perDegree) - bottom(bounds, perDegree) + 1).toLong() *
                (right(bounds, perDegree) - left(bounds, perDegree) + 1)

        /**
         * The heights of [bounds] from [dem]'s tiles, on the lattice of [perDegree]. A tile at that
         * detail gives its samples as they are; a finer one every second or third; a coarser one
         * is interpolated between its samples. Neighbouring tiles share their edge row and column,
         * taken from the first that has it. No tile, or a void: [NO_DATA].
         */
        fun read(dem: DemIndex, bounds: GeoBounds, perDegree: Int): DemGrid {
            val pd = perDegree
            val top = top(bounds, pd)
            val bottom = bottom(bounds, pd)
            val left = left(bounds, pd)
            val right = right(bounds, pd)
            val rows = top - bottom + 1
            val cols = right - left + 1
            val h = ShortArray(rows * cols) { NO_DATA }
            for (tLat in bottom.floorDiv(pd)..top.floorDiv(pd)) {
                for (tLon in left.floorDiv(pd)..right.floorDiv(pd)) {
                    val tile = dem.tile(tLat, tLon) ?: continue
                    val n = (tile.size - 1).toLong() // the tile's samples per degree
                    val gi0 = minOf(top, (tLat + 1) * pd)
                    val gi1 = maxOf(bottom, tLat * pd)
                    val gj0 = maxOf(left, tLon * pd)
                    val gj1 = minOf(right, (tLon + 1) * pd)
                    for (gi in gi0 downTo gi1) {
                        val rowBase = (top - gi) * cols - left
                        val tr = ((tLat + 1) * pd - gi) * n // the tile's row, times pd
                        for (gj in gj0..gj1) {
                            val idx = rowBase + gj
                            if (h[idx] != NO_DATA) continue
                            val tc = (gj - tLon * pd) * n
                            val v = if (tr % pd == 0L && tc % pd == 0L) {
                                tile.sample((tr / pd).toInt(), (tc / pd).toInt())
                            } else {
                                val e = tile.elevation(gi.toDouble() / pd, gj.toDouble() / pd)
                                if (e.isNaN()) HgtTile.VOID else e.roundToInt()
                            }
                            if (v != HgtTile.VOID) h[idx] = v.toShort()
                        }
                    }
                }
            }
            return DemGrid(rows, cols, pd, top, left, h)
        }

        /** A grid of [bounds] from a function of latitude and longitude (NaN: no data), for made-up terrain. */
        fun from(bounds: GeoBounds, perDegree: Int, height: (lat: Double, lon: Double) -> Double): DemGrid {
            val pd = perDegree
            val top = top(bounds, pd)
            val left = left(bounds, pd)
            val rows = top - bottom(bounds, pd) + 1
            val cols = right(bounds, pd) - left + 1
            val h = ShortArray(rows * cols)
            for (r in 0 until rows) for (c in 0 until cols) {
                val v = height((top - r).toDouble() / pd, (left + c).toDouble() / pd)
                h[r * cols + c] = if (v.isNaN()) NO_DATA else v.roundToInt().toShort()
            }
            return DemGrid(rows, cols, pd, top, left, h)
        }
    }
}
