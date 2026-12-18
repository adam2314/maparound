package app.maparound.stats

import androidx.compose.runtime.staticCompositionLocalOf
import app.maparound.shared.fileSystem
import app.maparound.shared.net.httpGetAsync
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.offsetAt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath

/**
 * A country's outline (GeoJSON geometry), names, where its name goes on the map, and what its card
 * says (Wikidata's, in tools/stats/make_countries.py): its area, capitals and official languages,
 * each named (English, Hebrew), the languages most spoken first.
 */
class Country(
    val iso: String,
    val nameEn: String,
    val nameHe: String,
    val geometry: String,
    /** Where its name goes (Natural Earth's point), or null for none. */
    val label: Pair<Double, Double>? = null,
    /** The (MapLibre) zoom its name shows from: the big ones first. */
    val labelZoom: Double = 4.0,
    val areaKm2: Double? = null,
    val capitals: List<Pair<String, String>> = emptyList(),
    val languages: List<Pair<String, String>> = emptyList(),
    /** Its Wikipedia articles' titles (English, Hebrew; "" where there's none), or null. */
    val wikipedia: Pair<String, String>? = null,
    /** Its flag's picture size in pixels (the app's flags/<ISO>.png), or null for none. */
    val flag: Pair<Int, Int>? = null,
) {
    /** Its name in Hebrew ([he]) where it has one, else in English. */
    fun name(he: Boolean): String = if (he && nameHe.isNotBlank()) nameHe else nameEn

    /** Its Wikipedia article: the Hebrew one when [he] and there is one, else the English. */
    fun wikipediaUrl(he: Boolean): String? {
        val (en, heTitle) = wikipedia ?: return null
        return when {
            he && heTitle.isNotBlank() -> app.maparound.search.Wikipedia.articleUrl("he", heTitle)
            en.isNotBlank() -> app.maparound.search.Wikipedia.articleUrl("en", en)
            heTitle.isNotBlank() -> app.maparound.search.Wikipedia.articleUrl("he", heTitle)
            else -> null
        }
    }

    companion object {
        /** One country from the file's entry ([o]: "en", "he", "g", "lp", "lz", "km2", "cap", "lang", "wp", "fl"). */
        fun of(iso: String, o: kotlinx.serialization.json.JsonObject): Country {
            fun names(k: String) = (o[k] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { e ->
                val a = e as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                val en = (a.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
                en to ((a.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: en)
            }
            fun num(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            fun nums(k: String) = (o[k] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() }
            val lp = nums("lp")
            val fl = nums("fl")?.takeIf { it.size == 2 && it.all { v -> v > 0 } }
            val wp = (o["wp"] as? kotlinx.serialization.json.JsonArray)?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() }
            return Country(
                iso = iso,
                nameEn = o["en"]?.jsonPrimitive?.content.orEmpty(),
                nameHe = o["he"]?.jsonPrimitive?.content.orEmpty(),
                geometry = o["g"].toString(),
                // Natural Earth's zooms are for 256-pixel tiles, MapLibre's for 512: one less.
                label = lp?.takeIf { it.size == 2 }?.let { it[0] to it[1] },
                labelZoom = ((num("lz") ?: 5.0) - 1).coerceAtLeast(0.0),
                areaKm2 = num("km2"),
                capitals = names("cap"),
                languages = names("lang"),
                wikipedia = wp?.takeIf { it.size == 2 && it.any(String::isNotBlank) }?.let { it[0] to it[1] },
                flag = fl?.let { it[0].toInt() to it[1].toInt() },
            )
        }
    }
}

/** The kinds of layers a data view can offer, as its explorer has them. */
enum class DataKind {
    COUNTRIES, LOCALITIES, TIME_ZONES, MAP_BUILDS, BASINS, WATERSHEDS,
    RAIN_RADAR, WEATHER, WEATHER_MAPS, PHOTOS, GPS_TRACES, BUSES, CAMERAS, TRANSIT, ANTENNAS;

    companion object {
        /**
         * What the phones (Android, iPhone) offer so far, one layer at a time: the rain radar, the
         * weather at points over the view (and a tapped point's forecast), the weather maps, drawn
         * by the shared code ([WeatherDrawing], the wind's particles), the GPS traces' heat map
         * (OpenStreetMap's tiles over the map, like the radar), public transport (from MapAround's
         * maps, by the tile service, as on the web), Israel's cell sites and how MapAround's maps
         * stand. Drainage basins (the map tools' basin) and the watersheds (Layers → Terrain) aren't
         * data layers, but are offered here too.
         */
        val PHONES: Set<DataKind> = setOf(BASINS, WATERSHEDS, RAIN_RADAR, WEATHER, WEATHER_MAPS, GPS_TRACES, TRANSIT, ANTENNAS, MAP_BUILDS)
    }
}

/**
 * The data view's data: the countries' outlines (the app's own file, from Natural Earth), their
 * figures (Our World in Data) and Israel's localities (data.gov.il). Each is downloaded when first
 * needed and kept in [dir] for a week, and read from there when offline.
 */
class StatsData(
    private val dir: String,
    /** The countries' outlines (countries.json, the app's own), or null where there are none. */
    private val outlines: (suspend () -> String)? = null,
    /**
     * The layers offered here (the web app: all; the phones: [DataKind.PHONES]), where their data
     * is there too.
     */
    val kinds: Set<DataKind> = DataKind.entries.toSet(),
    private val clock: () -> Long = ::nowMillis,
    /** The time zones' file (timezones.bin, the app's own), or null where there's none. */
    private val zones: (suspend () -> ByteArray?)? = null,
    /**
     * A zone's offset from UTC at a time, in seconds (the zone: an IANA name; null: the device's
     * own); null when it isn't known. The web app's comes from the browser.
     */
    private val zoneOffset: (zone: String?, epochMillis: Long) -> Int? = { _, _ -> null },
    /** Where the countries' flags are (the app's own files, "<ISO>.png"), or null where there are none. */
    private val flags: String? = null,
    /**
     * MapAround's map list (catalog.json, read now; null when it can't be) and the regions' outlines
     * (regions.bin, the app's own), for the map builds; null where there are none.
     */
    private val mapList: (suspend () -> String?)? = null,
    private val regionOutlines: (suspend () -> ByteArray?)? = null,
    /** The elevation data drainage basins are worked out from, or null where there's none. */
    val basinTerrain: BasinTerrain? = null,
) {
    /** A country's flag's address, or null when it has none. */
    fun flagUrl(c: Country): String? = if (c.flag == null) null else flags?.let { "$it${c.iso}.png" }

    private val _countries = MutableStateFlow<Map<String, Country>?>(null)
    val countries: StateFlow<Map<String, Country>?> = _countries.asStateFlow()

    private val _figures = MutableStateFlow<Map<CountryIndicator, Map<String, Figure>>>(emptyMap())
    val figures: StateFlow<Map<CountryIndicator, Map<String, Figure>>> = _figures.asStateFlow()

    private val _localities = MutableStateFlow<List<Locality>?>(null)
    val localities: StateFlow<List<Locality>?> = _localities.asStateFlow()

    private val _timeZones = MutableStateFlow<List<ZoneArea>?>(null)
    val timeZones: StateFlow<List<ZoneArea>?> = _timeZones.asStateFlow()

    /** Whether there are time zones to show. */
    val hasTimeZones: Boolean get() = zones != null && DataKind.TIME_ZONES in kinds

    /** Whether the countries can be shown. */
    val hasCountries: Boolean get() = outlines != null && DataKind.COUNTRIES in kinds

    /** Whether Israel's localities can be shown. */
    val hasLocalities: Boolean get() = DataKind.LOCALITIES in kinds

    private val _antennas = MutableStateFlow<List<Antennas.Site>?>(null)

    /** Israel's cell sites ([loadAntennas]); null until they're read. */
    val antennas: StateFlow<List<Antennas.Site>?> = _antennas.asStateFlow()

    /** Whether Israel's cell sites can be shown. */
    val hasAntennas: Boolean get() = DataKind.ANTENNAS in kinds

    private val _mapBuilds = MutableStateFlow<MapBuildsData?>(null)
    val mapBuilds: StateFlow<MapBuildsData?> = _mapBuilds.asStateFlow()

    /** Whether the map builds can be shown. */
    val hasMapBuilds: Boolean get() = mapList != null && regionOutlines != null && DataKind.MAP_BUILDS in kinds

    /** [zone]'s offset from UTC at [epochMillis] (seconds; null zone: the device's), or null. */
    fun zoneOffset(zone: String?, epochMillis: Long): Int? = zoneOffset.invoke(zone, epochMillis)

    /** What's being downloaded, or what failed; empty when nothing. */
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun loadCountries() = lock.withLock {
        if (_countries.value != null || !hasCountries) return@withLock
        val read = outlines ?: return@withLock
        runCatching {
            val root = json.parseToJsonElement(read()).jsonObject
            _countries.value = root.mapValues { (iso, v) -> Country.of(iso, v.jsonObject) }
        }
    }

    suspend fun loadTimeZones() = lock.withLock {
        if (_timeZones.value != null) return@withLock
        val bytes = runCatching { zones?.invoke() }.getOrNull() ?: return@withLock
        _timeZones.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { TimeZones.decode(bytes) }.takeIf { it.isNotEmpty() }
    }

    /**
     * How MapAround's maps stand, region by region: the map list read now (it changes every month,
     * and is read once a visit), with the regions' outlines.
     */
    suspend fun loadMapBuilds() = lock.withLock {
        if (_mapBuilds.value != null) return@withLock
        _status.value = app.maparound.i18n.T.stats.gettingMapList
        val list = runCatching { mapList?.invoke() }.getOrNull()
        val outlines = runCatching { regionOutlines?.invoke() }.getOrNull()?.let(app.maparound.map.MapRegions::decode)
        if (list == null || outlines == null) {
            _status.value = app.maparound.i18n.T.stats.couldntGetMapList
            return@withLock
        }
        _mapBuilds.value = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                MapBuilds.of(outlines.all, app.maparound.data.MapAroundCatalog.parse(list), clock())
            }
        }.getOrNull()
        _status.value = if (_mapBuilds.value == null) app.maparound.i18n.T.stats.couldntGetMapList else ""
    }

    suspend fun loadFigures(indicator: CountryIndicator, year: Int) = lock.withLock {
        if (indicator in _figures.value) return@withLock
        val csv = cached("owid-${indicator.slug}.csv", CountryStats.url(indicator), app.maparound.i18n.T.stats.gettingCountries)
            ?: return@withLock
        _figures.value = _figures.value + (indicator to CountryStats.parse(csv, year))
    }

    suspend fun loadLocalities() = lock.withLock {
        if (_localities.value != null || !hasLocalities) return@withLock
        val places = rows(IsraelLocalities.LOCALITIES)
        if (places.isEmpty()) return@withLock
        _localities.value = IsraelLocalities.parse(places, rows(IsraelLocalities.AGES), rows(IsraelLocalities.CLUSTERS))
    }

    /** Israel's cell sites, from the Ministry of Environmental Protection's register (data.gov.il): read once, kept a week. */
    suspend fun loadAntennas() = lock.withLock {
        if (_antennas.value != null || !hasAntennas) return@withLock
        val getting = app.maparound.i18n.T.live.gettingAntennas
        val id = cached("${Antennas.DATASET}.package.json", IsraelLocalities.packageUrl(Antennas.DATASET), getting)
            ?.let(IsraelLocalities::newestTable) ?: return@withLock
        val table = cached("${Antennas.DATASET}.json", Antennas.tableUrl(id), getting) ?: return@withLock
        _antennas.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Antennas.parse(table) }.takeIf { it.isNotEmpty() }
    }

    /** A dataset's newest table's rows. */
    private suspend fun rows(dataset: String): List<kotlinx.serialization.json.JsonObject> {
        val getting = app.maparound.i18n.T.stats.gettingLocalities
        val id = cached("$dataset.package.json", IsraelLocalities.packageUrl(dataset), getting)?.let(IsraelLocalities::newestTable)
            ?: return emptyList()
        return cached("$dataset.json", IsraelLocalities.tableUrl(id), getting)?.let(IsraelLocalities::records).orEmpty()
    }

    /** [url]'s text: from the cache while fresh, else downloaded (and kept), else the cache however old. */
    private suspend fun cached(name: String, url: String, getting: String): String? {
        val file = "$dir/$name".toPath()
        val stamp = "$dir/$name.t".toPath()
        val fs = fileSystem
        val saved = runCatching { if (fs.exists(file)) fs.read(file) { readUtf8() } else null }.getOrNull()
        val savedAt = runCatching { if (fs.exists(stamp)) fs.read(stamp) { readUtf8() }.toLong() else 0L }.getOrDefault(0L)
        if (saved != null && clock() - savedAt < FRESH_MS) return saved
        _status.value = getting
        val fetched = runCatching { httpGetAsync(url, 60_000).decodeToString() }.getOrNull()?.takeIf { it.isNotBlank() }
        if (fetched != null) {
            runCatching {
                fs.createDirectories(dir.toPath())
                fs.write(file) { writeUtf8(fetched) }
                fs.write(stamp) { writeUtf8(clock().toString()) }
            }
            _status.value = ""
            return fetched
        }
        _status.value = if (saved == null) app.maparound.i18n.T.stats.couldntGet else ""
        return saved
    }

    // ---- live layers: kept in memory only, they're about now ----

    /** The weather now by place asked, and when it was got. */
    private val weatherNow = HashMap<Pair<Double, Double>, Pair<Long, WeatherNow>>()
    private val weatherLock = Mutex()

    /**
     * The weather now at [points] (Open-Meteo, or the user's server): those got in the last quarter
     * of an hour from memory, the rest asked for. Null when it's off, or none could be had.
     */
    suspend fun weatherNow(points: List<Pair<Double, Double>>): List<WeatherNow>? = weatherLock.withLock {
        val base = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.WEATHER) ?: return@withLock null
        val now = clock()
        val missing = points.filter { p -> weatherNow[p]?.let { now - it.first < WEATHER_FRESH_MS } != true }
        for (chunk in missing.chunked(WEATHER_CHUNK)) {
            val got = fetch(Weather.nowUrl(base, chunk))?.let { runCatching { Weather.parseNow(it, chunk) }.getOrNull() } ?: break
            for (w in got) weatherNow[w.lat to w.lon] = now to w
        }
        if (weatherNow.size > WEATHER_KEPT) weatherNow.entries.removeAll { now - it.value.first >= WEATHER_FRESH_MS }
        points.mapNotNull { weatherNow[it]?.second }.takeIf { it.isNotEmpty() || missing.isEmpty() }
    }

    /** A place's forecast, or null when it's off or couldn't be had. */
    suspend fun forecast(lat: Double, lon: Double): Forecast? {
        val base = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.WEATHER) ?: return null
        return fetch(Weather.forecastUrl(base, lat, lon))?.let { runCatching { Weather.parseForecast(it, lat, lon) { zone, ms -> zoneOffset(zone, ms) } }.getOrNull() }
    }

    /**
     * The rain over [points] (spread over a basin, [BasinRain.points]), hour by hour, the past day
     * and the next two; null when the weather's source is off or it couldn't be had.
     */
    suspend fun basinRain(points: List<app.maparound.routing.GeoPoint>): BasinRain? {
        val base = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.WEATHER) ?: return null
        return fetch(BasinRain.url(base, points))?.let { runCatching { BasinRain.parse(it, clock()) }.getOrNull() }
    }

    /** Whether the rain over a basin can be had (the weather's source isn't off). */
    val hasRain: Boolean get() = !app.maparound.sources.Sources.isOff(app.maparound.sources.SourceKind.WEATHER)

    /** The rain radar's pictures (the past two hours, oldest first), or null when it's off or couldn't be had. */
    suspend fun radarFrames(): List<RainRadar.Frame>? {
        val url = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.RAIN_RADAR) ?: return null
        return fetch(url)?.let { runCatching { RainRadar.parse(it) }.getOrNull() }?.takeIf { it.isNotEmpty() }
    }

    /** The street photos' map tiles, or null when they're off. */
    val photoTiles: String?
        get() = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.STREET_PHOTOS)?.let(StreetPhotos::tiles)

    /** A street photo's details, or null. */
    suspend fun photo(id: String): StreetPhotos.Picture? {
        val base = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.STREET_PHOTOS) ?: return null
        return fetch(StreetPhotos.pictureUrl(base, id))?.let { runCatching { StreetPhotos.parse(it) }.getOrNull() }
    }

    /** Whether the buses can be shown (their source isn't off). */
    val hasBuses: Boolean get() = DataKind.BUSES in kinds && !app.maparound.sources.Sources.isOff(app.maparound.sources.SourceKind.BUSES)

    /**
     * The buses in [area] in the feed's newest snapshot, with it; null when it's off or couldn't be
     * had (an area outside Israel: none).
     */
    suspend fun buses(area: app.maparound.tools.MapGrid.View): Pair<Buses.Snapshot, List<Buses.Bus>>? {
        val base = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.BUSES) ?: return null
        val snapshot = fetch(Buses.snapshotsUrl(base))?.let { runCatching { Buses.latestLoaded(it) }.getOrNull() } ?: return null
        val clipped = Buses.clip(area) ?: return snapshot to emptyList()
        val buses = fetch(Buses.locationsUrl(base, snapshot, clipped), 60_000)?.let { runCatching { Buses.parseLocations(it, snapshot) }.getOrNull() }
            ?: return null
        return snapshot to buses
    }

    /** The lines known by their reference, for the day they were asked on ("2026-11-18": its lines). */
    private val routes = HashMap<Long, Buses.Route?>()
    private var routesDay = ""
    private val routesLock = Mutex()

    /** [lineRefs]' lines on the day in Israel at [atMillis] (those already known from memory). */
    suspend fun routes(lineRefs: Set<Long>, atMillis: Long): Map<Long, Buses.Route> = routesLock.withLock {
        val day = Buses.israelDate(atMillis, zoneOffset("Asia/Jerusalem", atMillis))
        if (day != routesDay) {
            routes.clear()
            routesDay = day
        }
        val base = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.BUSES)
        val missing = lineRefs.filter { it !in routes }
        if (base != null) {
            for (chunk in missing.chunked(ROUTES_CHUNK)) {
                val got = fetch(Buses.routesUrl(base, chunk, day))?.let { runCatching { Buses.parseRoutes(it) }.getOrNull() } ?: break
                val byRef = got.associateBy { it.lineRef }
                // Lines not in the day's timetable aren't asked for again.
                for (ref in chunk) routes[ref] = byRef[ref]
            }
        }
        lineRefs.mapNotNull { ref -> routes[ref]?.let { ref to it } }.toMap()
    }

    /** The areas whose cameras were asked for, and when; the cameras got, by their OpenStreetMap object. */
    private val cameraAreas = ArrayList<Pair<app.maparound.tools.MapGrid.View, Long>>()
    private val camerasById = HashMap<String, Cameras.Camera>()
    private val camerasLock = Mutex()

    /**
     * The cameras in [view] (OpenStreetMap's, through an Overpass server, the user's first): from
     * memory where its area was asked for in the last day, else asked for with a margin around it,
     * trying each server in turn. Null when they're off or none could be had.
     */
    suspend fun cameras(view: app.maparound.tools.MapGrid.View): List<Cameras.Camera>? = camerasLock.withLock {
        val now = clock()
        cameraAreas.removeAll { now - it.second > CAMERAS_FRESH_MS }
        if (cameraAreas.none { Cameras.covers(it.first, view) }) {
            val servers = app.maparound.sources.Sources.addresses(app.maparound.sources.SourceKind.CAMERAS)
            if (servers.isEmpty()) return@withLock null
            val area = Cameras.around(view)
            val got = servers.firstNotNullOfOrNull { base -> fetch(Cameras.url(base, area), 60_000)?.let { runCatching { Cameras.parse(it) }.getOrNull() } }
                ?: return@withLock null
            if (camerasById.size > CAMERAS_KEPT) {
                camerasById.clear()
                cameraAreas.clear()
            }
            cameraAreas += area to now
            for (c in got) camerasById[c.id] = c
        }
        camerasById.values.filter { Cameras.inside(it, view) }
    }

    /** The weather maps' latest run, and when it was asked for. */
    private var weatherRun: Pair<Long, WeatherRun>? = null

    /**
     * The weather maps' latest run (its manifest), asked for again after [WEATHER_RUN_FRESH_MS];
     * null when they're off or it couldn't be had (the last one got, then, if any).
     */
    suspend fun weatherRun(): WeatherRun? {
        val base = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.WEATHER_MAPS) ?: return null
        val now = clock()
        weatherRun?.takeIf { now - it.first < WEATHER_RUN_FRESH_MS }?.let { return it.second }
        val got = fetch(base.trimEnd('/') + "/" + WeatherMap.MANIFEST)?.let(WeatherMap::parse)
        if (got != null) weatherRun = now to got
        return got ?: weatherRun?.second
    }

    /** The weather maps' pictures read lately, by address: the hours either side of the one shown. */
    private val weatherPictures = LinkedHashMap<String, WeatherPicture>()

    /**
     * The weather maps' picture at [url] (the phones draw them: [WeatherDrawing]), read off the
     * main thread, or null when it couldn't be had. Called on the main thread.
     */
    suspend fun weatherPicture(url: String): WeatherPicture? {
        weatherPictures[url]?.let { return it }
        val bytes = try {
            httpGetAsync(url, 60_000)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val picture = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { WeatherPicture.read(bytes) } ?: return null
        weatherPictures[url] = picture
        while (weatherPictures.size > WEATHER_PICTURES_KEPT) weatherPictures.remove(weatherPictures.keys.first())
        return picture
    }

    /** Where the weather maps' pictures are (the source's address), or null when they're off. */
    val weatherMapsBase: String?
        get() = app.maparound.sources.Sources.address(app.maparound.sources.SourceKind.WEATHER_MAPS)

    /** [url]'s text, or null when it couldn't be had. */
    private suspend fun fetch(url: String, timeoutMs: Int = 30_000): String? = try {
        httpGetAsync(url, timeoutMs).decodeToString().takeIf { it.isNotBlank() }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val FRESH_MS = 7 * 24 * 3_600_000L

        /** Open-Meteo's forecasts now are for each quarter of an hour. */
        const val WEATHER_FRESH_MS = 15 * 60_000L
        const val WEATHER_CHUNK = 100
        const val WEATHER_KEPT = 3000
        const val ROUTES_CHUNK = 100

        /** OpenStreetMap's cameras change slowly: an area is asked for again after a day. */
        const val CAMERAS_FRESH_MS = 24 * 3_600_000L
        const val CAMERAS_KEPT = 20_000

        /** A new model run every 6 hours: the list is asked for again after half an hour. */
        const val WEATHER_RUN_FRESH_MS = 30 * 60_000L

        /** Each under a megabyte read (720 × 361 points, three fields). */
        const val WEATHER_PICTURES_KEPT = 6
    }
}

/** The data view's data where the app has it (the web app, the phones); null elsewhere. */
val LocalStats = staticCompositionLocalOf<StatsData?> { null }

/**
 * [zone]'s offset from UTC at [epochMillis] in seconds (an IANA name; null: the device's own), from
 * the system's time-zone rules (the phones'); null when it isn't known. The web app asks the browser.
 */
fun systemZoneOffset(zone: String?, epochMillis: Long): Int? = runCatching<Int> {
    val tz = if (zone == null) kotlinx.datetime.TimeZone.currentSystemDefault() else kotlinx.datetime.TimeZone.of(zone)
    tz.offsetAt(kotlinx.datetime.Instant.fromEpochMilliseconds(epochMillis)).totalSeconds
}.getOrNull()
