package app.maparound.stats

import app.maparound.data.KeyValueStore
import app.maparound.data.Prefs
import app.maparound.data.TerrainStore
import app.maparound.i18n.T
import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemIndex
import app.maparound.terrain.GeoBounds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Drainage basins on the phones: their terrain from the app's own tiles ([TerrainStore]). No
 * downloads here: "Wi‑Fi only" on mobile data stops them, which is also what's checked.
 */
class StoreBasinTerrainTest {
    private class MemoryStore : KeyValueStore {
        val m = HashMap<String, Any>()
        override fun contains(key: String) = key in m
        override fun getString(key: String) = m[key] as String?
        override fun getBoolean(key: String, default: Boolean) = m[key] as Boolean? ?: default
        override fun getFloat(key: String, default: Float) = m[key] as Float? ?: default
        override fun getInt(key: String, default: Int) = m[key] as Int? ?: default
        override fun putString(key: String, value: String) { m[key] = value }
        override fun putBoolean(key: String, value: Boolean) { m[key] = value }
        override fun putFloat(key: String, value: Float) { m[key] = value }
        override fun putInt(key: String, value: Int) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String) = m[key] as Set<String>?
        override fun putStringSet(key: String, value: Set<String>) { m[key] = value }
    }

    private val dir = File(System.getProperty("java.io.tmpdir"), "store-basins-${System.nanoTime()}").apply { mkdirs() }
    private val prefs = Prefs(MemoryStore()).apply { setWifiOnly(true) }

    /** On mobile data with "Wi‑Fi only": nothing is downloaded. */
    private val store = TerrainStore(File(dir, "dem").path, prefs, coast = { null }, isMetered = { true }, freeBytes = { Long.MAX_VALUE })
    private val terrain = StoreBasinTerrain(store)

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    /** A [size]-sample tile rising 1 m a sample to the north, so water runs south. */
    private fun writeTile(lat: Int, lon: Int, size: Int) {
        val b = ByteBuffer.allocate(size * size * 2)
        for (r in 0 until size) for (c in 0 until size) b.putShort((100 + (size - 1 - r)).toShort())
        File(store.demDir, DemIndex.nameFor(lat, lon) + ".hgt").writeBytes(b.array())
        store.refresh()
    }

    private val area = GeoBounds(31.5, 34.5, 32.5, 35.5) // four cells: N31E034, N31E035, N32E034, N32E035

    @Test
    fun aCellKeptAt3SecondsIsMissingAt30m() {
        writeTile(31, 35, 1201)
        writeTile(32, 35, 3601)
        assertEquals(setOf(31 to 34, 32 to 34), store.missingCells(area).toSet())
        // The 3″ tile lacks its 1″ heights; the 1″ one has them.
        assertEquals(setOf(31 to 34, 32 to 34, 31 to 35), terrain.missingFine(area).toSet())
    }

    @Test
    fun thirtyMetresAtHighDetailOnly() {
        assertTrue(terrain.fine) // the phones' default
        prefs.terrainHighDetail = false
        assertFalse(terrain.fine)
    }

    @Test
    fun aDownloadAt30mFetches3SecondCellsAgain() {
        writeTile(31, 35, 1201)
        val cell = GeoBounds(31.4, 35.4, 31.6, 35.6)
        // The store alone has the cell already.
        assertEquals(T.offline.terrainAlreadyInstalled("x"), store.download("x", cell, highDetail = true, remember = false))
        // For a basin at 30 m it's fetched again (here: stopped by Wi‑Fi only).
        assertEquals(T.offline.wifiOnlyOnMobileData, terrain.data.download("x", cell, highDetail = true, remember = false))
        assertEquals(T.offline.terrainAlreadyInstalled("x"), terrain.data.download("x", cell, highDetail = false, remember = false))
    }

    @Test
    fun aDownloadIsUnderWayAsSoonAsItStarts() = runBlocking {
        // A store that downloads, from a closed port here: nothing comes.
        val online = Prefs(MemoryStore()).apply { setElevationSource("http://127.0.0.1:9/{name}.hgt") }
        val s = TerrainStore(File(dir, "dem2").path, online, coast = { null }, isMetered = { false }, freeBytes = { Long.MAX_VALUE })
        assertEquals(null, s.downloadFine("x", GeoBounds(31.4, 35.4, 31.6, 35.6)))
        // Whoever waits for it (a basin) sees it under way at once, not only once its job runs.
        assertEquals(1, s.state.value.progress?.total)
        s.cancel()
        kotlinx.coroutines.withTimeout(10_000) { s.state.first { it.progress == null } }
        Unit
    }

    @Test
    fun readsTheTilesAtEitherDetail() = runBlocking {
        writeTile(31, 35, 1201)
        val window = GeoBounds(31.49, 35.49, 31.51, 35.51)
        val coarse = terrain.read(window, Basins.COARSE)
        val fine = terrain.read(window, Basins.FINE)
        assertEquals(1200, coarse.perDegree)
        assertEquals(3600, fine.perDegree)
        // 31.5° N is 600 samples (of 1200) from the tile's south edge: 100 + 600 m.
        assertEquals(700, coarse[coarse.rowOf(31.5), coarse.colOf(35.5)])
        assertEquals(700, fine[fine.rowOf(31.5), fine.colOf(35.5)])
        // A tile that comes later is read too.
        writeTile(31, 34, 1201)
        val across = terrain.read(GeoBounds(31.49, 34.99, 31.51, 35.01), Basins.COARSE)
        assertEquals(700, across[across.rowOf(31.5), across.colOf(34.995)])
    }

    @Test
    fun saysWhyThereIsNoTerrain() = runBlocking {
        val state = Basins.work(GeoPoint(31.5, 35.5), terrain, "test")
        assertEquals(BasinState.NoData(T.offline.wifiOnlyOnMobileData), state)
    }

    @Test
    fun goesOnFromThe3SecondTileAndSaysWhy() = runBlocking {
        writeTile(31, 35, 1201)
        val state = Basins.work(GeoPoint(31.5, 35.5), terrain, "test")
        assertIs<BasinState.Done>(state)
        assertTrue(state.terrainShort)
        assertEquals(T.offline.wifiOnlyOnMobileData, state.why)
        // Worked out on the 30 m grid, from the 3″ heights.
        assertTrue(state.basin.cellM < 50, "${state.basin.cellM} m")
    }
}
