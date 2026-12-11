package app.maparound.stats

import app.maparound.data.DownloadProgress
import app.maparound.data.TerrainData
import app.maparound.data.TerrainState
import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import app.maparound.testing.assertTrue
import app.maparound.tools.FlowEnd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.test.Test

class BasinsTest {
    @Test
    fun keysSayWhereTheTapWas() {
        val k = Basins.key(GeoPoint(31.597512, 35.366391))
        assertEquals("data:b:31.5975,35.3664", k)
        val p = Basins.placeOf(k)!!
        assertEquals(31.5975, p.lat, 1e-9)
        assertEquals(35.3664, p.lon, 1e-9)
        assertNull(Basins.placeOf("data:w:31.5,35.3"))
        assertNull(Basins.placeOf("data:b:95,35"))
        assertNull(Basins.placeOf("data:b:x,35"))
    }

    // A valley 6 km wide running north from 31° N, 35° E, closed by a divide 15 km up (as in DrainageTest).
    private val lat0 = 31.0
    private val lon0 = 35.0
    private val mLat = 6_371_008.8 * PI / 180
    private val mLon = mLat * cos(lat0 * PI / 180)
    private fun height(lat: Double, lon: Double): Double {
        val x = abs((lon - lon0) * mLon)
        val y = (lat - lat0) * mLat
        return 500 + 0.05 * min(x, 6_000 - x) + 0.01 * min(y, 30_000 - y)
    }
    private val tap = GeoPoint(lat0 + 1_000 / mLat, lon0)

    /**
     * Terrain that "downloads" a cell at a time (a moment each), its heights from [height]: what
     * it was asked for, and at which detail grids were read.
     */
    private inner class FakeTerrain(
        override val fine: Boolean,
        val scope: CoroutineScope,
        val heightOf: (Double, Double) -> Double = ::height,
    ) : BasinTerrain, TerrainData {
        val have = HashSet<Pair<Int, Int>>()
        val haveFine = HashSet<Pair<Int, Int>>()
        val downloads = ArrayList<List<Pair<Int, Int>>>()
        val remembered = ArrayList<Boolean>()
        val reads = ArrayList<Int>()
        private val _state = MutableStateFlow(TerrainState())
        override val state: StateFlow<TerrainState> = _state
        override val data: TerrainData get() = this

        override fun cellsFor(bounds: GeoBounds): List<Pair<Int, Int>> {
            val out = ArrayList<Pair<Int, Int>>()
            for (la in floor(bounds.minLat).toInt()..floor(bounds.maxLat - 1e-9).toInt()) {
                for (lo in floor(bounds.minLon).toInt()..floor(bounds.maxLon - 1e-9).toInt()) out += la to lo
            }
            return out
        }
        override fun missingCells(bounds: GeoBounds) = cellsFor(bounds).filterNot { it in have }
        override fun missingFine(bounds: GeoBounds) = cellsFor(bounds).filterNot { it in haveFine }
        override fun estimateBytes(cells: Int, highDetail: Boolean) = 0L
        override fun download(label: String, bounds: GeoBounds, highDetail: Boolean, remember: Boolean): String? {
            val cells = if (highDetail) missingFine(bounds) else missingCells(bounds)
            downloads += cells
            remembered += remember
            _state.value = TerrainState(progress = DownloadProgress(label, 0, cells.size, 0))
            scope.launch {
                for ((i, c) in cells.withIndex()) {
                    delay(10)
                    have += c
                    if (highDetail) haveFine += c
                    _state.value = TerrainState(progress = DownloadProgress(label, i + 1, cells.size, 0))
                }
                _state.value = TerrainState(version = 1)
            }
            return null
        }
        override fun cancel() {}
        override fun deleteAll() {}

        override suspend fun read(bounds: GeoBounds, perDegree: Int): DemGrid {
            reads += perDegree
            // Only what's been downloaded has heights.
            return DemGrid.from(bounds, perDegree) { la, lo ->
                val cell = floor(la).toInt() to floor(lo).toInt()
                if (cell in (if (perDegree == Basins.FINE) haveFine else have)) heightOf(la, lo) else Double.NaN
            }
        }
    }

    @Test
    fun theTerrainComesFirstThenTheBasin() = runTest {
        val t = FakeTerrain(fine = true, scope = CoroutineScope(Dispatchers.Default))
        val seen = ArrayList<BasinState>()
        val r = Basins.work(tap, t, "test") { seen += it }
        assertTrue("done: $r", r is BasinState.Done)
        val b = (r as BasinState.Done).basin
        assertTrue(b.whole && !r.capped && !r.terrainShort)
        // The first window reaches into four cells; the bigger ones stay in them.
        assertEquals("fetched once", 1, t.downloads.size)
        assertEquals(setOf(30 to 34, 30 to 35, 31 to 34, 31 to 35), t.downloads.single().toSet())
        assertTrue("all at 30 m", t.reads.all { it == Basins.FINE })
        // (The progress is a state: in-between counts may be skipped.)
        assertTrue("it said how the download went: $seen", seen.any { it is BasinState.Working && it.total == 4 })
        val expected = 6_000.0 * 14_000
        assertEquals(expected, b.areaM2, 0.05 * expected)
    }

    @Test
    fun tooBigFor30mGoesOnAt90m() = runTest {
        // A cap of 300,000 cells: the valley (about 100,000 at 30 m, with room round it) outgrows it.
        val t = FakeTerrain(fine = true, scope = CoroutineScope(Dispatchers.Default))
        t.have += 31 to 35
        t.haveFine += 31 to 35
        val r = Basins.work(tap, t, "test", maxCells = 300_000) as BasinState.Done
        assertTrue("went on at 90 m: ${t.reads}", t.reads.first() == Basins.FINE && t.reads.last() == Basins.COARSE)
        assertTrue("from 90 m heights", r.basin.cellM > 50)
        assertTrue(r.basin.whole)
        val expected = 6_000.0 * 14_000
        assertEquals("the same stream's basin", expected, r.basin.areaM2, 0.05 * expected)
    }

    @Test
    fun withoutFileStorageItWorksAt90m() = runTest {
        val t = FakeTerrain(fine = false, scope = CoroutineScope(Dispatchers.Default))
        val r = Basins.work(tap, t, "test") as BasinState.Done
        assertTrue(t.reads.all { it == Basins.COARSE })
        assertTrue(r.basin.whole)
    }

    @Test
    fun noDataAtTheTap() = runTest {
        // Nothing comes: the sea.
        val t = object : BasinTerrain {
            override val data: TerrainData get() = FakeTerrain(false, CoroutineScope(Dispatchers.Default)).also { it.have += 0 to 0 }
            override val fine = false
            override fun missingFine(bounds: GeoBounds) = emptyList<Pair<Int, Int>>()
            override suspend fun read(bounds: GeoBounds, perDegree: Int) = DemGrid.from(bounds, perDegree) { _, _ -> Double.NaN }
        }
        assertEquals(BasinState.NoData(), Basins.work(GeoPoint(0.5, 0.5), t, "test"))
    }

    /**
     * A valley running east from 35° E at 31° N, falling 1 m in 100 to a sea (flat, 0 m) 50 km on,
     * its sides rising 5 m in 100.
     */
    private fun toTheSea(lat: Double, lon: Double): Double {
        val x = (lon - lon0) * mLon
        val y = abs(lat - lat0) * mLat
        return if (x >= 50_000) 0.0 else 0.05 * y + 1 + 0.01 * (50_000 - x)
    }

    @Test
    fun theWaterIsFollowedToTheSeaWindowByWindow() = runTest {
        val t = FakeTerrain(fine = true, scope = CoroutineScope(Dispatchers.Default), heightOf = ::toTheSea)
        val start = GeoPoint(lat0, lon0 + 0.01)
        val way = Basins.downstream(start, minM2 = 0.0, startHeightM = toTheSea(start.lat, start.lon).toInt(), terrain = t, label = "test")
        assertEquals(FlowEnd.SEA, way.end)
        assertTrue("more than one window: ${t.reads}", t.reads.size > 1)
        assertTrue("all at 90 m", t.reads.all { it == Basins.COARSE })
        assertTrue("the user's choice of detail left alone", t.remembered.isNotEmpty() && t.remembered.none { it })
        val expected = 50_000 - 0.01 * mLon
        assertEquals("about to the coast", expected, way.lengthM, 0.05 * expected)
        assertTrue("it ends at the coast", abs((way.path.last().lon - lon0) * mLon - 50_000) < 500)
    }

    @Test
    fun aTapOnTheSeaHasNoBasin() = runTest {
        val t = FakeTerrain(fine = false, scope = CoroutineScope(Dispatchers.Default), heightOf = ::toTheSea)
        assertEquals(BasinState.Sea, Basins.work(GeoPoint(lat0, lon0 + 0.6), t, "test"))
    }

    @Test
    fun theMapGetsItsRoles() = runTest {
        val t = FakeTerrain(fine = false, scope = CoroutineScope(Dispatchers.Default))
        t.have += 31 to 35
        val b = (Basins.work(tap, t, "test") as BasinState.Done).basin
        val json = Basins.geoJson(b)
        for (role in listOf("basin", "stream", "longest", "outlet", "top")) assertTrue(role, "\"role\":\"$role\"" in json)
        assertTrue("\"cut\":false" in json)
        assertTrue("\"cut\":true" in Basins.geoJson(b, whole = false))
    }
}
