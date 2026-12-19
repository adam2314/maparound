package app.maparound

import app.maparound.stats.TransitFeeds
import app.maparound.sources.Sources
import app.maparound.i18n.Units
import app.maparound.shared.util.deviceClock24h
import app.maparound.map.MapRegions
import app.maparound.places.PlaceRepository
import app.maparound.raster.RasterMapRepository
import android.app.Application
import app.maparound.data.MapAroundCatalog
import app.maparound.data.MapStreaming
import app.maparound.shared.stream.MapStream
import app.maparound.shared.net.userAgent
import app.maparound.data.MapDownloader
import app.maparound.data.MapFilesRepository
import app.maparound.data.Prefs
import app.maparound.data.SharedPrefsStore
import app.maparound.data.TerrainRepository
import app.maparound.routing.RoutePlanner
import app.maparound.routing.RoutingDataRepository
import app.maparound.party.PartySession
import app.maparound.routing.AndroidSpeaker
import app.maparound.routing.NavigationService
import app.maparound.routing.NavigationSession
import app.maparound.routing.PlannerSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import app.maparound.data.DownloadService
import app.maparound.map.AndroidMapThemes
import app.maparound.map.BorderLines
import app.maparound.map.WorldData
import app.maparound.map.WorldTile
import app.maparound.map.gl.GlTiles
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.maparound.tools.ToolsSession
import app.maparound.stats.DataKind
import app.maparound.stats.StatsData
import app.maparound.stats.systemZoneOffset
import app.maparound.tracks.TrackRepository

class MapAroundApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // First: a crash from here on is kept for a report at the next start.
        CrashReports.install(this)
        AppGraph.init(this)
        // A paired watch follows navigation and recording.
        app.maparound.watch.PhoneWatchLink.start(this)
    }

    // Out of sight (also while it records, shares or navigates with its notification): what can be
    // made again goes, so that a phone short of memory has less reason to stop the app.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) app.maparound.shared.util.Caches.dropAll()
    }
}

/** Tiny service locator – the app is small enough not to need a DI framework. */
object AppGraph {
    lateinit var prefs: Prefs
        private set
    lateinit var mapFiles: MapFilesRepository
        private set
    lateinit var downloader: MapDownloader
        private set
    lateinit var terrain: TerrainRepository
        private set
    lateinit var routing: RoutingDataRepository
        private set
    lateinit var planner: RoutePlanner
        private set
    lateinit var tracks: TrackRepository
        private set
    lateinit var places: PlaceRepository
        private set
    lateinit var themes: AndroidMapThemes
        private set
    lateinit var rasters: RasterMapRepository
        private set
    val catalog = MapAroundCatalog()
    lateinit var streaming: MapStreaming
        private set

    /** The data view: drainage basins so far (its other layers are the web app's for now). */
    lateinit var stats: StatsData
        private set
    private lateinit var app: Application

    /** The world's country borders for the offline maps (assets/borders.bin), read on first use. */
    val borders: BorderLines? by lazy {
        runCatching { app.assets.open("borders.bin").use { BorderLines.decode(it.readBytes()) } }.getOrNull()
    }

    /** Land, sea, lakes, rivers and names for the offline maps (assets/world.bin), read on first use. */
    val world: WorldData? by lazy {
        runCatching { app.assets.open("world.bin").use { WorldData.decode(it.readBytes()) } }.getOrNull()
    }

    /** The built-in world per tile, for the map (vector tiles) and the 3D view (mapsforge). */
    val worldTile = WorldTile({ world }, { borders })

    fun init(app: Application) {
        this.app = app
        // Which map is made for where the map looks (assets/regions.bin), read on first use.
        MapRegions.source = { app.assets.open("regions.bin").use { it.readBytes() } }
        // Read the built-in world in the background, so the first map frame doesn't wait for it.
        MainScope().launch(Dispatchers.Default) {
            world
            borders
        }
        userAgent = USER_AGENT
        // Israel's buses from the Ministry of Transport's timetable, kept for when there's no signal.
        TransitFeeds.dir = java.io.File(app.filesDir, "transit").path
        // The phone's own 12/24-hour setting, for the time of day when the user hasn't chosen (Settings).
        deviceClock24h = { android.text.format.DateFormat.is24HourFormat(app) }
        prefs = Prefs(SharedPrefsStore(app, "maparound"), onUnits = Units::set, onSources = Sources::set)
        mapFiles = MapFilesRepository(app)
        downloader = MapDownloader(app, mapFiles)
        terrain = TerrainRepository(app, prefs, mapFiles)
        themes = AndroidMapThemes(app)
        ToolsSession.terrainSource = { terrain.demDir.path to terrain.state.value.version }
        ToolsSession.terrainData = terrain
        stats = StatsData(
            java.io.File(app.filesDir, "stats").path,
            kinds = DataKind.PHONES,
            zoneOffset = ::systemZoneOffset,
            // How MapAround's maps stand: its list of maps on the download regions' outlines (assets/regions.bin).
            mapList = { MapAroundCatalog().fetchText() },
            regionOutlines = { kotlinx.coroutines.withContext(Dispatchers.IO) { app.assets.open("regions.bin").use { it.readBytes() } } },
            basinTerrain = terrain.basins,
        )
        routing = RoutingDataRepository(app)
        planner = RoutePlanner(app, routing, terrain.demDir)
        // The marked trails downloaded from Overpass before MapAround's maps had them built in: gone.
        MainScope().launch(Dispatchers.IO) { java.io.File(app.getExternalFilesDir(null) ?: app.filesDir, "trails").deleteRecursively() }
        // A terrain download started: keep it going if the app goes to the background.
        MainScope().launch {
            terrain.state.map { it.progress != null }
                .distinctUntilChanged()
                .collect { running -> if (running) DownloadService.start(app) }
        }
        // The library is read in the background: the map shows without waiting for it.
        tracks = TrackRepository((app.getExternalFilesDir(null) ?: app.filesDir).path, SharedPrefsStore(app, "tracks"), load = false)
        MainScope().launch(Dispatchers.IO) { tracks.refresh() }
        places = PlaceRepository((app.getExternalFilesDir(null) ?: app.filesDir).path)
        PlannerSession.router = { points, profile -> planner.plan(points, profile) }
        PlannerSession.alternativeRouter = { points, profile, n -> planner.plan(points, profile, n) }
        PlannerSession.library = tracks
        NavigationSession.speaker = AndroidSpeaker(app)
        NavigationSession.voiceOn = { prefs.navVoice.value }
        // Navigation started on the phone or the car: keep it going with the screen off.
        MainScope().launch {
            NavigationSession.state.map { it.active }.distinctUntilChanged().collect { active ->
                if (active) NavigationService.start(app)
            }
        }
        rasters = RasterMapRepository(app)
        // Where no map is installed, the region's map is read over the internet, kept in the cache.
        MapStream.cacheDir = java.io.File(app.cacheDir, "stream").path
        val fetch = MapStream.fetch
        MapStream.fetch = { url, from, length ->
            try {
                fetch(url, from, length)
            } catch (e: Exception) {
                android.util.Log.w("MapStream", "Can't read $length bytes at $from of $url", e)
                throw e
            }
        }
        val lists = java.io.File(app.filesDir, "stream").apply { mkdirs() }.path
        streaming = MapStreaming(catalog, prefs.streamMaps, mapFiles.files, MainScope(), lists)
        // The map draws with MapLibre, from tiles the app makes (needs the terrain folder and the world).
        GlTiles.init(app)
        PartySession.init(app)
    }
}

const val USER_AGENT = "MapAround/${BuildConfig.VERSION_NAME} (Android; offline OSM map viewer)"
