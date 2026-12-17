package app.maparound.web

import app.maparound.sources.SourceKind
import app.maparound.sources.Sources
import app.maparound.i18n.Units
import app.maparound.party.MeshRadio
import app.maparound.party.PartyRadios
import app.maparound.party.link.LinkSession
import app.maparound.terrain.DemIndex
import app.maparound.data.MapAroundCatalog
import app.maparound.data.OfflineData
import app.maparound.data.Prefs
import app.maparound.data.KeyValueStore
import app.maparound.data.MemoryStore
import app.maparound.data.WebStorageStore
import app.maparound.i18n.T
import app.maparound.map.BorderLines
import app.maparound.map.WorldData
import app.maparound.map.WorldTile
import app.maparound.map.maplibre.MapLibreSurface
import app.maparound.map.maplibre.ThemeStyles
import app.maparound.map.maplibre.TileService
import app.maparound.places.PlaceRepository
import app.maparound.routing.Geo
import app.maparound.routing.GeoPoint
import app.maparound.routing.Guidance
import app.maparound.routing.OnlineProfiles
import app.maparound.routing.PlannerSession
import app.maparound.routing.RouteProfile
import app.maparound.routing.RouteResult
import app.maparound.routing.RoutingException
import app.maparound.routing.TrackStats
import app.maparound.shared.WebFiles
import app.maparound.shared.fileSystem
import app.maparound.shared.net.HttpException
import app.maparound.shared.net.httpGetAsync
import kotlin.coroutines.cancellation.CancellationException
import app.maparound.shared.net.userAgent
import app.maparound.shared.toByteArray
import app.maparound.shared.toUint8Array
import app.maparound.shared.util.urlEncode
import app.maparound.tools.SurfaceAlong
import app.maparound.tools.ToolsSession
import app.maparound.tracks.TrackRepository
import kotlinx.coroutines.MainScope
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath

/**
 * The web app's objects (Android's AppGraph, the iPhone's IosApp). Files live in [WebFiles]
 * (memory, saved to IndexedDB), settings in localStorage. [base] is the app's address, for its
 * own files (fonts, symbols). [embedded]: the map in another website, settings in memory only.
 */
class WebApp(
    topoXml: String?,
    world: ByteArray?,
    borders: ByteArray?,
    base: String,
    val embedded: Boolean = false,
    /** The Topo v2 style, the default (an embedded map has only it; [topoXml] is null there). */
    topo2Xml: String? = null,
) {
    /** Where settings are kept: the browser's localStorage, or (embedded) nowhere. */
    private fun store(name: String): KeyValueStore = if (embedded) MemoryStore() else WebStorageStore(name)

    val prefs = Prefs(store("prefs"), onUnits = Units::set, onSources = Sources::set)

    private val demDir = "${WebFiles.ROOT}/dem"

    /** The offline map's tiles: the built-in world (and later the downloaded maps), contours, hill shading. */
    val tiles = TileService(demDir).apply {
        baseUrl = TILE_BASE
        // As the tile worker: buildings get their ground's relief (and the terrain's version is in the tiles' addresses).
        buildingRelief = true
        val worldData by lazy { world?.let(WorldData::decode) }
        val borderLines by lazy { borders?.let(BorderLines::decode) }
        this.world = WorldTile({ worldData }, { borderLines })
        setMaps(emptyList())
    }

    private val glyphs = "${base}fonts/{fontstack}/{range}.pbf"
    private val symbols = "${base}mapsforge/"

    val themes = WebMapThemes(topoXml, topo2Xml, symbols)

    /** The map styles, one per style (Topo, Topo v2), made from their themes when first shown. */
    private val styles = ThemeStyles(glyphs, themes::themeXml)
    val maps = WebInstalledMaps()
    val places = PlaceRepository(WebFiles.ROOT)
    val tracks = TrackRepository(WebFiles.ROOT, store("tracks"))
    val sensors = WebSensors()

    /** The party (Link v1): online, and a LoRa radio where the browser has Bluetooth; our position from the browser's (WebParty.kt). */
    val party = LinkSession(
        store("party"), WebMqttSockets,
        radios = if (WebRadios.available) PartyRadios { address, name, listener -> MeshRadio(WebRadios, address, name, listener, MainScope()) } else null,
        battery = { WebBattery.level },
        locations = { sensors.locations() },
    )
    val searcher = WebSearcher(places, maps)

    /**
     * Elevation data, fetched as it's needed: 3″ for line of sight, the viewshed, contours and
     * hill shading; 1″ too, kept in the browser's file storage, for drainage basins.
     */
    val terrain = WebTerrain(demDir, prefs, keepFine = !embedded) { prefs.elevationSource.value }

    /** The data view's data: the countries' outlines are the app's own file, the figures downloaded and kept. */
    val stats = app.maparound.stats.StatsData(
        "${WebFiles.ROOT}/stats",
        outlines = { app.maparound.shared.net.httpGetAsync("${base}countries.json", 60_000).decodeToString() },
        zones = { app.maparound.shared.net.httpGetAsync("${base}timezones.bin", 60_000) },
        zoneOffset = { zone, ms -> app.maparound.shared.util.browserZoneOffsetSeconds(zone, ms) },
        flags = "${base}flags/",
        // How MapAround's maps stand: its list of maps (the user's address first, Settings → Sources) on the regions' outlines.
        mapList = { MapAroundCatalog(useMapsforge = false).fetchText() },
        regionOutlines = { app.maparound.shared.net.httpGetAsync("${base}regions.bin", 60_000) },
        // Drainage basins: worked out from the elevation data, 30 m where the browser keeps it.
        basinTerrain = terrain,
    )

    val offline = OfflineData(
        maps = maps,
        downloads = WebDownloads,
        // mapsforge.org's server doesn't let a web page read its lists: MapAround's catalog only.
        catalog = MapAroundCatalog(useMapsforge = false),
        terrain = terrain,
        routing = PendingRouting,
        builtInWorld = true,
        addOns = false,
        terrainAddOn = true,
        webTerrain = true,
        sideFiles = false,
    )

    init {
        fileSystem.createDirectories(demDir.toPath())
        userAgent = "MapAround (web; offline OSM map viewer)"
        // Israel's buses from the Ministry of Transport's timetable: kept in the browser (not when
        // embedded in another site), and handed to the tile worker, which makes the tiles.
        if (!embedded) app.maparound.stats.TransitFeeds.dir = "${WebFiles.ROOT}/transit"
        app.maparound.stats.TransitFeeds.onLoaded = { json -> if (maps.available) tilesTransit(json.toUint8Array()) }
        ToolsSession.terrainSource = { demDir to terrain.state.value.version }
        ToolsSession.terrainData = terrain
        // The line of sight's buildings and trees: read by the tile worker, which has the maps.
        ToolsSession.surfaceSource = { a, b ->
            if (!maps.available) {
                null
            } else {
                suspendCoroutine { c -> tilesAsk(SurfaceAlong.path(a, b)) { c.resume(it?.toByteArray()?.let(SurfaceAlong::decode)) } }
            }
        }
        // The names of the roads navigation turns onto: read by the tile worker too.
        app.maparound.routing.NavigationSession.roadSource = { path ->
            if (!maps.available) null else suspendCoroutine { c -> tilesAsk(path) { c.resume(it?.toByteArray()) } }
        }
        // A picked bus line further out than its tiles have it: read from its map by the worker too.
        app.maparound.stats.TransitShape.source = app.maparound.routing.NavigationSession.roadSource
        PlannerSession.library = tracks
        PlannerSession.router = { points, profile -> route(points, profile) }
        PlannerSession.alternativeRouter = { points, profile, n -> route(points, profile, n) }
    }

    private var map: MapLibreSurface? = null

    /**
     * Starts the tile worker (url: tiles-worker.js), which draws the offline maps, and gives it the
     * elevation files, now and whenever they change, for the contour lines and hill shading.
     */
    fun startTiles(url: String) {
        if (maps.start(url)) syncTerrain()
        terrain.onFilesChanged = ::syncTerrain
    }

    /** The elevation files the tile worker has: name → size. */
    private val terrainSent = HashMap<String, Long>()

    /** Hands the tile worker the elevation files it doesn't have yet, and tells it of those gone. */
    private fun syncTerrain() {
        if (!maps.available) return
        val dir = demDir.toPath()
        val now = fileSystem.list(dir).filter { DemIndex.parseName(it.name) != null }
            .associate { it.name to (fileSystem.metadataOrNull(it)?.size ?: 0L) }
        for ((name, size) in now) {
            if (terrainSent[name] == size) continue
            tilesTerrain(name, fileSystem.read(dir / name) { readByteArray() }.toUint8Array())
            terrainSent[name] = size
        }
        for (name in terrainSent.keys - now.keys) {
            tilesTerrain(name, null)
            terrainSent.remove(name)
        }
    }

    /** A new map for the map screen (one on the page). */
    fun newMap(): MapLibreSurface {
        // Tiles come from the tile worker; this answers only where there's none (the built-in world).
        val native = WebNativeMap(EMPTY_STYLE, symbols) { url ->
            runCatching { tiles.respond(url.removePrefix(TILE_BASE))?.bytes?.toUint8Array() }.getOrNull()
        }
        // The weather maps: weather.js draws them on the graphics card.
        return MapLibreSurface(native, tiles, styles::styleFor).also { it.drawsWeatherMaps = true; map = it }
    }

    /**
     * The page is hidden or closed: keep where the map was and save files now. (The map screen
     * saves its position when the app pauses; a browser tab may close without telling.)
     */
    fun onHide() {
        map?.let { prefs.saveLastPosition(it.position()) }
        WebFiles.flush()
    }

    companion object {
        /** The offline map's tile addresses (mapview.js answers the "maparound:" protocol from [tiles]). */
        const val TILE_BASE = "maparound://t"
        private const val EMPTY_STYLE = """{"version":8,"sources":{},"layers":[]}"""
    }
}

private fun tilesTerrain(name: String, bytes: JsAny?): Unit = js("{ MapAroundTiles.dem(name, bytes); }")

/** A public transport timetable's JSON (a Uint8Array, handed over) for the tile worker. */
private fun tilesTransit(bytes: JsAny): Unit = js("{ MapAroundTiles.transit(bytes); }")

/** Another answer of the tile worker's tile service, as a Uint8Array (null: none). */
private fun tilesAsk(path: String, done: (JsAny?) -> Unit): Unit = js("{ MapAroundTiles.ask(path, done); }")

/**
 * Routes from the public brouter.de server (as Android's online fallback); "Line" measures straight
 * lines. [alternative] 1 to 3: another way there (route B).
 */
private suspend fun route(points: List<GeoPoint>, profile: RouteProfile, alternative: Int = 0): RouteResult {
    if (points.size < 2) throw RoutingException(T.offline.addTwoPoints)
    if (profile == RouteProfile.LINE) {
        val stats = TrackStats.of(points)
        return RouteResult(points, stats, Geo.hikingTimeSeconds(stats.distanceM, stats.ascentM, stats.descentM), RouteResult.Source.STRAIGHT)
    }
    val server = Sources.address(SourceKind.ROUTING) ?: throw RoutingException(T.offline.onlineRoutingOff)
    return OnlineProfiles.routeWith(server, profile, upload = { uploadProfile(server, profile) }) { name ->
        routeOnline(server, points, profile, name, alternative)
    }
}

/** Uploads one of MapAround's own profiles (the Jeep's: [OnlineProfiles]) to [server]; the id it gets. */
private suspend fun uploadProfile(server: String, profile: RouteProfile): String {
    val text = try {
        httpGetAsync("brouter/profiles2/${profile.brouterProfile}.brf", 30_000).decodeToString()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw RoutingException(T.offline.cantReachRoutingServer(e.message))
    }
    val (status, answer) = suspendCoroutine { c -> jsPost(OnlineProfiles.uploadUrl(server), text) { s, t -> c.resume(s to t) } }
    if (status <= 0) throw RoutingException(T.offline.cantReachRoutingServer(answer))
    return answer?.let(OnlineProfiles::idIn) ?: throw RoutingException(T.offline.noRouteHere)
}

/** A POST of [body] as plain text; [done] gets the status (-1: no answer) and the answer's text. */
private fun jsPost(url: String, body: String, done: (Int, String?) -> Unit): Unit = js(
    """{
    fetch(url, { method: 'POST', body: body, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })
        .then(function (r) { return r.text().then(function (t) { done(r.status, t); }); })
        .catch(function (e) { done(-1, String(e)); });
}""",
)

/** A route from the routing server, with the profile [name] it knows (an uploaded one's id). */
private suspend fun routeOnline(server: String, points: List<GeoPoint>, profile: RouteProfile, name: String, alternative: Int): RouteResult {
    val lonlats = points.joinToString("|") { "${round6(it.lon)},${round6(it.lat)}" }
    val url = "$server?lonlats=${urlEncode(lonlats)}&profile=$name" +
        "&alternativeidx=$alternative&format=geojson&timode=2"
    // The browser's fetch: the page isn't held up meanwhile.
    val body = try {
        httpGetAsync(url, timeoutMs = 60_000).decodeToString()
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        throw RoutingException(T.offline.noRouteHere)
    } catch (e: Exception) {
        throw RoutingException(T.offline.cantReachRoutingServer(e.message))
    }
    val feature = Json.parseToJsonElement(body).jsonObject["features"]!!.jsonArray[0].jsonObject
    val pts = feature["geometry"]!!.jsonObject["coordinates"]!!.jsonArray.map { c ->
        val a = c.jsonArray
        GeoPoint(a[1].jsonPrimitive.double, a[0].jsonPrimitive.double, if (a.size > 2) a[2].jsonPrimitive.double else null)
    }
    val props = feature["properties"]?.jsonObject
    val stats = TrackStats.of(pts).let { s ->
        s.copy(distanceM = props?.get("track-length")?.jsonPrimitive?.content?.toDoubleOrNull() ?: s.distanceM)
    }
    val duration = if (profile == RouteProfile.HIKE) {
        Geo.hikingTimeSeconds(stats.distanceM, stats.ascentM, stats.descentM)
    } else {
        props?.get("total-time")?.jsonPrimitive?.content?.toLongOrNull()
    }
    return RouteResult(pts, stats, duration, RouteResult.Source.ONLINE, Guidance.brouterHints(body))
}

private fun round6(v: Double): String {
    val scaled = kotlin.math.round(v * 1e6) / 1e6
    return scaled.toString()
}
