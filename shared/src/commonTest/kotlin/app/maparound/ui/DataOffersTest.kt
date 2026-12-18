package app.maparound.ui

import app.maparound.data.TerrainData
import app.maparound.stats.BasinTerrain
import app.maparound.stats.DataKind
import app.maparound.stats.StatsData
import app.maparound.terrain.DemGrid
import app.maparound.terrain.GeoBounds
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a platform's data layers offer: the web app all of them, the phones the kinds they're given. */
class DataOffersTest {
    private val terrain = object : BasinTerrain {
        override val data: TerrainData get() = error("not used")
        override val fine = true
        override fun missingFine(bounds: GeoBounds) = emptyList<Pair<Int, Int>>()
        override suspend fun read(bounds: GeoBounds, perDegree: Int): DemGrid = error("not used")
    }

    @Test
    fun thePhonesOfferTheRainTheWeatherAndTheMaps() = runTest {
        val stats = StatsData(
            "/tmp/stats", kinds = DataKind.PHONES, basinTerrain = terrain,
            mapList = { null }, regionOutlines = { null },
        )
        val o = dataOffers(stats)
        assertEquals(
            DataOffers(
                basins = true, watersheds = true, radar = true, weather = true, weatherMaps = true,
                gpsTraces = true, transit = true, mapBuilds = true, antennas = true,
            ),
            o,
        )
        // The Layers sheet's Data tab: the rain radar, the temperature and the wind now (one or the
        // other), the weather maps' wind and their three fields (one at a time), public transport,
        // the GPS traces, Israel's cell sites and MapAround's maps. The basins (a map tool) and the watersheds (Layers →
        // Terrain) aren't in it.
        assertEquals(11 to 0, dataLayerCount(DataLayers(), o))
        assertEquals(1, dataLayerCount(DataLayers(antennas = true), o).second)
        assertEquals(1, dataLayerCount(DataLayers(transit = true), o).second)
        assertEquals(1, dataLayerCount(DataLayers(gpsTraces = true), o).second)
        assertEquals(1, dataLayerCount(DataLayers(mapBuilds = true), o).second)
        assertEquals(3, dataLayerCount(DataLayers(mapBuilds = true, rainRadar = true, weather = app.maparound.stats.WeatherLayer.WIND), o).second)
        assertEquals(2, dataLayerCount(DataLayers(weatherMap = app.maparound.stats.WeatherMapField.TEMPERATURE, windAnimation = true), o).second)
        // Nothing of the rest is fetched when it's on.
        stats.loadCountries()
        stats.loadLocalities()
        assertNull(stats.countries.value)
        assertNull(stats.localities.value)
        assertEquals("", stats.status.value)
    }

    @Test
    fun theWebAppOffersAll() {
        val stats = StatsData("/tmp/stats", outlines = { "{}" }, zones = { null }, basinTerrain = terrain)
        val o = dataOffers(stats)
        assertTrue(o.countries && o.localities && o.timeZones && o.basins && o.webcams)
        // Many layers in the Data tab (it gets a search box), two of them on here.
        assertTrue(dataLayerCount(DataLayers(), o).first > 8)
        assertEquals(2, dataLayerCount(DataLayers(rainRadar = true, timeZones = true), o).second)
        // Without its data, a kind isn't offered.
        assertFalse(dataOffers(StatsData("/tmp/stats")).countries)
        assertFalse(dataOffers(StatsData("/tmp/stats")).basins)
        assertFalse(dataOffers(StatsData("/tmp/stats")).watersheds)
        assertFalse(dataOffers(StatsData("/tmp/stats", kinds = DataKind.PHONES)).mapBuilds)
    }

    @Test
    fun theSettingsListTheDataSourcesThePlatformUses() {
        fun used(k: app.maparound.sources.SourceKind) = dataSourceKinds(k).any { it in DataKind.PHONES }
        // The phones: the weather's and the radar's (the layers, and a basin's card), not the rest.
        assertTrue(used(app.maparound.sources.SourceKind.WEATHER))
        assertTrue(used(app.maparound.sources.SourceKind.RAIN_RADAR))
        assertFalse(used(app.maparound.sources.SourceKind.BUSES))
        assertFalse(used(app.maparound.sources.SourceKind.STREET_PHOTOS))
        assertTrue(used(app.maparound.sources.SourceKind.WEATHER_MAPS))
        assertTrue(used(app.maparound.sources.SourceKind.GPS_TRACES))
        // Basins alone still have the rain over them.
        assertTrue(app.maparound.stats.DataKind.BASINS in dataSourceKinds(app.maparound.sources.SourceKind.WEATHER))
        // Every data source belongs to a layer the web app has.
        val data = app.maparound.sources.SourceKind.entries.filter { it.group == app.maparound.sources.SourceGroup.DATA }
        assertTrue(data.all { dataSourceKinds(it).isNotEmpty() })
    }

    @Test
    fun theDataLayersAreOnWhileOneIs() {
        val before = DataView.layers
        try {
            DataView.layers = DataLayers()
            assertFalse(DataView.on)
            DataView.layers = DataLayers(rainRadar = true)
            assertTrue(DataView.on)
            DataView.layers = DataLayers()
            assertFalse(DataView.on)
        } finally {
            DataView.layers = before
        }
    }
}
