package app.maparound.map.maplibre

import app.maparound.tools.MapGrid
import app.maparound.data.MapPos
import app.maparound.i18n.I18n
import app.maparound.map.BaseMap
import app.maparound.map.MapFeature
import app.maparound.map.MapListener
import app.maparound.map.MapPoi
import app.maparound.map.MapSurface
import app.maparound.map.OnlineSource
import app.maparound.map.PartyMarker
import app.maparound.map.PartyTrail
import app.maparound.map.MarkOnMap
import app.maparound.map.PlaceMarker
import app.maparound.map.ToolLine
import app.maparound.routing.GeoPoint
import app.maparound.routing.NavView
import app.maparound.sensors.GeoFix
import app.maparound.three.Camera3D
import app.maparound.tools.Viewshed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * The shared map screen's [MapSurface] on a MapLibre view ([native]): the base map as a style
 * from [style], the overlays as GeoJSON, taps and gestures back to the [listener].
 *
 * Zoom levels in [MapPos] are mapsforge's (256-point tiles, as on Android); MapLibre's are one
 * lower for the same scale.
 */
class MapLibreSurface(
    val native: NativeMap,
    private val tiles: TileService,
    /** The style for a theme ([BaseMap.Offline.theme]; null: no offline map). */
    private val styleFor: (themeId: String?) -> MapStyle,
) : MapSurface {
    /** One style for every map (iOS: Topo). */
    constructor(native: NativeMap, tiles: TileService, style: MapStyle) : this(native, tiles, { style })

    override var listener: MapListener? = null

    private var lastStyle: String? = null
    private var base: BaseMap? = null
    private var trailOverlay = false
    private var dataRasters: List<OnlineSource> = emptyList()
    private var photoTiles: String? = null
    private var transit: app.maparound.stats.TransitShown? = null
    private var transitVersion: String? = null

    init {
        native.setCallbacks(object : NativeMapCallbacks {
            override fun onUserGesture() {
                listener?.onUserGesture()
            }

            override fun onTap(lat: Double, lon: Double, tapped: String?) {
                val l = listener ?: return
                if (queryMode) return l.onQueryTap(GeoPoint(lat, lon))
                when {
                    tapped == null -> tapMap(l, GeoPoint(lat, lon))
                    tapped == TAP_ME -> l.onMyLocationTap()
                    tapped.startsWith(TAP_WAYPOINT) -> tapped.removePrefix(TAP_WAYPOINT).toIntOrNull()?.let(l::onWaypointTap)
                    tapped == TAP_ALTERNATIVE -> l.onAlternativeTap()
                    tapped.startsWith(TAP_PARTY) -> l.onPartyMarkerTap(tapped.removePrefix(TAP_PARTY))
                    tapped.startsWith(TAP_PLACE) -> l.onPlaceTap(tapped.removePrefix(TAP_PLACE))
                    // A shown route or track: the planner or a tool takes the tap first (a point on it), else its card.
                    tapped.startsWith(TAP_TRACK) -> if (!l.onTap(GeoPoint(lat, lon))) l.onTrackTap(tapped.removePrefix(TAP_TRACK))
                    // Public transport: the place, whose lines and stops its card looks up.
                    tapped.startsWith(app.maparound.stats.Transit.TAP) -> l.onDataTap(app.maparound.stats.Transit.placeKey(lat, lon))
                    tapped.startsWith("data:") -> l.onDataTap(tapped)
                    else -> tapMap(l, GeoPoint(lat, lon))
                }
            }

            override fun onLongPress(lat: Double, lon: Double) {
                listener?.onLongPress(GeoPoint(lat, lon))
            }

            override fun onLongPressMove(lat: Double, lon: Double) {
                listener?.onLongPressMove(GeoPoint(lat, lon))
            }

            override fun onLongPressEnd(lat: Double, lon: Double) {
                listener?.onLongPressEnd(GeoPoint(lat, lon))
            }

            override fun onPress(lat: Double, lon: Double): Boolean = listener?.onPress(GeoPoint(lat, lon)) == true
        })
        applyStyle(styleFor(null).build(null, tiles))
    }

    // ---- camera ---------------------------------------------------------------------------------

    override fun position(): MapPos {
        val c = native.camera()
        return MapPos(c.lat, c.lon, (c.zoom + ZOOM_OFFSET).roundToInt())
    }

    override fun moveTo(pos: MapPos) {
        native.moveCamera(
            pos.lat.coerceIn(-85.0, 85.0), pos.lon.coerceIn(-180.0, 180.0),
            (pos.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) - ZOOM_OFFSET).toDouble(), animated = false,
        )
    }

    override fun zoomLevel(): Double = native.camera().zoom + ZOOM_OFFSET

    override fun setZoom(zoom: Double) {
        val c = native.camera()
        native.moveCamera(c.lat, c.lon, zoom.coerceIn(MIN_ZOOM.toDouble(), MAX_ZOOM.toDouble()) - ZOOM_OFFSET, animated = false)
    }

    override val zoomRange: ClosedFloatingPointRange<Double> get() = MIN_ZOOM.toDouble()..MAX_ZOOM.toDouble()

    override fun animateTo(lat: Double, lon: Double, minZoom: Int?) {
        val zoom = native.camera().zoom
        val target = if (minZoom != null && zoom + ZOOM_OFFSET < minZoom) (minZoom - ZOOM_OFFSET).toDouble() else zoom
        native.moveCamera(lat, lon, target, animated = true)
    }

    override fun showPoints(points: List<GeoPoint>) {
        when (points.size) {
            0 -> Unit
            1 -> animateTo(points[0].lat, points[0].lon, minZoom = 15)
            else -> native.fitBounds(
                points.minOf { it.lat }, points.minOf { it.lon }, points.maxOf { it.lat }, points.maxOf { it.lon }, animated = true,
            )
        }
    }

    override fun followNavigation(lat: Double, lon: Double, bearing: Double, zoom: Double, tilted: Boolean) {
        val nav = native as? NavCamera ?: return animateTo(lat, lon, zoom.toInt())
        val z = zoom.coerceIn(MIN_ZOOM.toDouble(), MAX_ZOOM.toDouble()) - ZOOM_OFFSET
        if (tilted) {
            nav.navCamera(lat, lon, z, bearing, NavView.PITCH, NavView.ANCHOR, NAV_EASE_MS)
        } else {
            // Flat, north up, the position in the middle (no top margin).
            nav.navCamera(lat, lon, z, 0.0, 0.0, 0.5, NAV_EASE_MS)
        }
    }

    override val glidesNavigation: Boolean get() = native is NavCamera

    override fun navigationFrame(lat: Double, lon: Double, zoom: Double, bearing: Double, pitch: Double, anchor: Double) {
        val nav = native as? NavCamera ?: return
        nav.navCamera(lat, lon, zoom.coerceIn(MIN_ZOOM.toDouble(), MAX_ZOOM.toDouble()) - ZOOM_OFFSET, bearing, pitch, anchor, 0)
    }

    override fun endNavigation() {
        (native as? NavCamera)?.endNavCamera()
    }

    override fun camera3D(): Camera3D? {
        val h = native.viewHeight()
        if (h <= 0) return null
        val c = native.camera()
        return Camera3D(c.lat, c.lon, (metresPerPoint(c) * h * DISTANCE_PER_GROUND).toFloat())
    }

    /** A tap on the map: the screen's (tools, route planner), else the point of interest under it. */
    private fun tapMap(l: MapListener, p: GeoPoint) {
        if (l.onTap(p)) return
        poisNear(p, TAP_RADIUS_DP).firstOrNull()?.let(l::onPoiTap)
    }

    override fun poisNear(point: GeoPoint, radiusDp: Double): List<MapPoi> =
        MapPoi.parseList(runCatching { native.poisNear(point.lat, point.lon, radiusDp) }.getOrDefault("[]"), point.lat, point.lon, I18n.contentLanguage)

    override fun featuresAt(point: GeoPoint, radiusDp: Double): List<MapFeature> =
        MapFeature.parseList(runCatching { native.featuresAt(point.lat, point.lon, radiusDp) }.getOrDefault("[]"))

    private var queryMode = false

    override fun setQueryMode(on: Boolean) {
        queryMode = on
    }

    override fun showFrom3D(camera: Camera3D) {
        val h = native.viewHeight()
        if (h <= 0) return
        val zoom = zoomFor(camera, h).takeIf { it.isFinite() } ?: return
        native.moveCamera(camera.lat, camera.lon, zoom.coerceIn((MIN_ZOOM - ZOOM_OFFSET).toDouble(), (MAX_ZOOM - ZOOM_OFFSET).toDouble()), animated = false)
    }

    override fun metresPerDp(): Double = metresPerPoint(native.camera())

    private fun metresPerPoint(c: NativeCamera) = EARTH_CIRCUMFERENCE_M * cos(c.lat * PI / 180) / (512 * 2.0.pow(c.zoom))

    // ---- base map ---------------------------------------------------------------------------------

    override suspend fun setBaseMap(base: BaseMap) {
        if (base is BaseMap.Offline) {
            val paths = base.maps.map { it.path }
            withContext(Dispatchers.Default) {
                tiles.setMaps(paths, base.streamed)
                if (base.contours || base.hillshade) tiles.refreshTerrain()
                // The theme made into layers here, off the main thread: the first time a theme or
                // a set of its options is used, converting its rules (Topo's: 1,800) froze the
                // map for a moment; rebuild then only puts the style together.
                styleFor(base.theme).prepare(base.categories)
            }
        }
        this.base = base
        rebuild()
    }

    override var night = false
        set(value) {
            if (value == field) return
            field = value
            rebuild()
        }

    /** The offline maps' buildings standing up, for a tilted map (the car's 3D). */
    var buildings3d = false
        set(value) {
            if (value == field) return
            field = value
            rebuild()
        }

    /** The style for what's shown now, applied when it changed. */
    fun rebuild() {
        val b = base
        applyStyle(
            styleFor((b as? BaseMap.Offline)?.theme).build(
                b, tiles, trailOverlay, dataRasters = dataRasters, photoTiles = photoTiles, night = night, buildings3d = buildings3d,
                transit = transit,
            ),
        )
    }

    private fun applyStyle(json: String) {
        if (json == lastStyle) return
        lastStyle = json
        native.setStyle(json)
    }

    /** Waymarked Trails' online overlay over the map (the screen decides when). */
    override fun setTrailOverlay(enabled: Boolean) {
        if (enabled == trailOverlay) return
        trailOverlay = enabled
        rebuild()
    }

    // ---- overlays ---------------------------------------------------------------------------------

    override fun setPlannedRoute(line: List<GeoPoint>, waypoints: List<GeoPoint>, alternative: List<GeoPoint>, label: String?, labelAt: GeoPoint?) {
        val features = ArrayList<JsonObject>()
        GeoJson.line(alternative, mapOf("role" to "alt", "tap" to TAP_ALTERNATIVE))?.let(features::add)
        if (label != null && labelAt != null && alternative.size >= 2) {
            features += GeoJson.point(labelAt.lat, labelAt.lon, mapOf("role" to "altlabel", "label" to label, "tap" to TAP_ALTERNATIVE))
        }
        GeoJson.line(line, mapOf("role" to "line"))?.let(features::add)
        waypoints.forEachIndexed { i, p ->
            val kind = when (i) {
                0 -> 0
                waypoints.lastIndex -> 2
                else -> 1
            }
            features += GeoJson.point(p.lat, p.lon, mapOf("role" to "wp", "icon" to MarkerIcons.waypoint(i + 1, kind), "tap" to "$TAP_WAYPOINT$i"))
        }
        native.setGeoJson(MapStyle.ROUTE, GeoJson.collection(features))
    }

    override fun setShownTracks(tracks: Map<String, List<GeoPoint>>) {
        native.setGeoJson(MapStyle.TRACKS, GeoJson.collection(tracks.mapNotNull { (id, pts) -> GeoJson.line(pts, mapOf("id" to id, "tap" to "$TAP_TRACK$id")) }))
    }

    /**
     * The recording's line in two sources: all but its last points, sent again only every
     * [RECORDING_CHUNK] points, and the last ones (from where the first part ends), sent at every
     * fix. Sending the whole line at every fix took the main thread tens of milliseconds a
     * second, and MapLibre re-cut it all, after a few hours of recording.
     */
    private var recordingSplit = -1
    private var recordingStart: GeoPoint? = null

    override fun setRecording(points: List<GeoPoint>) {
        val n = points.size
        val split = if (n == 0) 0 else (n - 1) / RECORDING_CHUNK * RECORDING_CHUNK
        val start = points.firstOrNull()
        if (split != recordingSplit || start != recordingStart) {
            recordingSplit = split
            recordingStart = start
            native.setGeoJson(MapStyle.RECORDING, GeoJson.collection(listOfNotNull(GeoJson.line(points.subList(0, minOf(split + 1, n)), emptyMap()))))
        }
        native.setGeoJson(MapStyle.RECORDING_TAIL, GeoJson.collection(listOfNotNull(GeoJson.line(points.subList(split, n), emptyMap()))))
    }

    /**
     * The tools' lines, ring and points as GeoJSON; the viewshed as an image the platform's tile
     * server draws (Android; iOS draws none yet), which takes a new style.
     */
    override fun setTools(a: GeoPoint?, b: GeoPoint?, lines: List<ToolLine>, ring: Pair<GeoPoint, Double>?, viewshed: Viewshed?, selected: GeoPoint?) {
        if (viewshed !== tiles.viewshed) {
            tiles.viewshed = viewshed
            rebuild()
        }
        val features = ArrayList<JsonObject>()
        ring?.let { (c, r) -> features += GeoJson.ring(GeoJson.circle(c.lat, c.lon, r), mapOf("role" to "ring"), polygon = false) }
        for (l in lines) {
            val vis = when (l.visible) {
                true -> "yes"
                false -> "no"
                null -> "plain"
            }
            GeoJson.line(l.points, mapOf("role" to "line", "vis" to vis))?.let(features::add)
        }
        selected?.let { features += GeoJson.point(it.lat, it.lon, mapOf("role" to "selected")) }
        a?.let { features += GeoJson.point(it.lat, it.lon, mapOf("role" to "letter", "icon" to MarkerIcons.letter("A", COLOR_A))) }
        b?.let { features += GeoJson.point(it.lat, it.lon, mapOf("role" to "letter", "icon" to MarkerIcons.letter("B", COLOR_B))) }
        native.setGeoJson(MapStyle.TOOLS, GeoJson.collection(features))
    }

    override fun visibleBounds(): MapGrid.View? =
        native.visibleBounds()?.takeIf { it.size == 4 }?.let { MapGrid.View(it[0], it[1], it[2], it[3]) }

    override fun setGrid(grid: MapGrid.Grid?) {
        val features = ArrayList<JsonObject>()
        grid?.lines?.forEach { l ->
            GeoJson.line(l.points, if (l.label == null) mapOf("role" to "line") else mapOf("role" to "line", "label" to l.label))?.let(features::add)
        }
        grid?.labels?.forEach { l -> features += GeoJson.point(l.at.lat, l.at.lon, mapOf("role" to "label", "label" to l.text)) }
        native.setGeoJson(MapStyle.GRID, GeoJson.collection(features))
    }

    override fun setPartyMarkers(markers: List<PartyMarker>) {
        native.setGeoJson(MapStyle.PARTY, GeoJson.collection(markers.map { m ->
            GeoJson.point(m.lat, m.lon, mapOf("icon" to MarkerIcons.party(m.kind, m.color, m.label, m.stale, m.icon, m.ring), "tap" to "$TAP_PARTY${m.key}"))
        }))
    }

    override fun setPartyMarks(marks: List<MarkOnMap>) {
        val features = ArrayList<JsonObject>()
        for (m in marks) {
            val props = mapOf(
                "color" to "#" + (m.color and 0xFFFFFF).toString(16).padStart(6, '0'),
                "width" to m.width,
                "line" to MARK_LINES[m.dash.coerceIn(0, 2)],
                "fill" to m.fill,
                "tap" to "$TAP_PARTY${m.key}",
            )
            val first = m.points.firstOrNull() ?: continue
            when {
                m.circleM != null -> features += GeoJson.ring(GeoJson.circle(first.lat, first.lon, m.circleM), props, polygon = true)
                m.area && m.points.size >= 3 -> features += GeoJson.ring(m.points, props, polygon = true)
                m.points.size >= 2 -> GeoJson.line(m.points, props)?.let(features::add)
                m.emoji != null -> features += GeoJson.point(first.lat, first.lon, props + mapOf("role" to "point", "icon" to MarkerIcons.place(m.color, m.emoji, m.label)))
                m.label.isNotBlank() -> features += GeoJson.point(first.lat, first.lon, props + mapOf("role" to "label", "label" to m.label))
            }
        }
        native.setGeoJson(MapStyle.PARTY_MARKS, GeoJson.collection(features))
    }

    override fun setPartyTrails(trails: List<PartyTrail>) {
        native.setGeoJson(MapStyle.PARTY_TRAILS, GeoJson.collection(trails.mapNotNull { t ->
            GeoJson.line(t.points, mapOf("color" to "#" + (t.color and 0xFFFFFF).toString(16).padStart(6, '0')))
        }))
    }

    override fun setPartyTrail(full: List<GeoPoint>, done: List<GeoPoint>, color: Int) {
        val css = "#" + (color and 0xFFFFFF).toString(16).padStart(6, '0')
        native.setGeoJson(MapStyle.PARTY_TRAIL, GeoJson.collection(listOfNotNull(
            GeoJson.line(full, mapOf("role" to "ahead", "color" to css)),
            GeoJson.line(done, mapOf("role" to "done", "color" to css)),
        )))
    }

    override fun setStats(countries: String?, localities: String?, zones: String?) {
        native.setGeoJson(MapStyle.DATA_COUNTRIES, countries ?: GeoJson.collection(emptyList()))
        native.setGeoJson(MapStyle.DATA_LOCALITIES, localities ?: GeoJson.collection(emptyList()))
        native.setGeoJson(MapStyle.DATA_ZONES, zones ?: GeoJson.collection(emptyList()))
    }

    override fun setDataTiles(rasters: List<OnlineSource>, photoTiles: String?) {
        if (rasters == dataRasters && photoTiles == this.photoTiles) return
        dataRasters = rasters
        this.photoTiles = photoTiles
        rebuild()
    }

    override suspend fun setTransit(shown: app.maparound.stats.TransitShown?, maps: List<String>, streamed: List<app.maparound.map.RemoteMap>) {
        // Over an online map the tile service has no maps but these (the offline one gives it its own).
        if (shown != null && base !is BaseMap.Offline) withContext(Dispatchers.Default) { tiles.setMaps(maps, streamed) }
        // Rebuilt for a change of what's shown, or of the maps (their tiles' addresses).
        val version = tiles.transitVersion
        if (shown == transit && version == transitVersion) return
        transit = shown
        transitVersion = version
        rebuild()
    }

    override fun setDataPoints(source: String, geoJson: String?) {
        native.setGeoJson(source, geoJson ?: GeoJson.empty)
    }

    private var weatherSpec: String? = null

    override fun setWeatherMap(spec: String?) {
        if (spec == weatherSpec) return
        weatherSpec = spec
        native.setWeatherMap(spec)
    }

    /** The web's map draws the weather maps itself (weather.js): the web app sets this. */
    override var drawsWeatherMaps: Boolean = false

    /** The field as tiles from the platform's tile server, which takes a new style. */
    override fun setWeatherField(field: app.maparound.stats.WeatherField?) {
        if (field?.key == tiles.weather?.key) return
        tiles.weather = field
        rebuild()
    }

    override fun viewFrame(): app.maparound.map.ViewFrame? {
        val b = native.visibleBounds()?.takeIf { it.size == 4 } ?: return null
        val c = native.camera()
        return app.maparound.map.ViewFrame(b[0], b[1], b[2], b[3], c.zoom, c.bearing)
    }

    override fun setPlaces(places: List<PlaceMarker>) {
        native.setGeoJson(MapStyle.PLACES, GeoJson.collection(places.map { p ->
            GeoJson.point(p.lat, p.lon, mapOf("icon" to MarkerIcons.place(p.color, p.emoji, p.label), "tap" to "$TAP_PLACE${p.id}"))
        }))
    }

    override fun updateLocation(fix: GeoFix?) {
        val features = ArrayList<JsonObject>()
        if (fix != null) {
            val accuracy = fix.accuracyM?.toDouble() ?: 0.0
            if (accuracy > 0) features += GeoJson.ring(GeoJson.circle(fix.lat, fix.lon, accuracy), mapOf("role" to "accuracy"), polygon = true)
            // Moving: which way, from the GPS's course.
            val moving = (fix.speedMps ?: 0f) * 3.6 >= NavView.MOVING_KMH
            features += me(fix.lat, fix.lon, fix.bearingDeg?.toDouble()?.takeIf { moving }, 0)
        }
        native.setGeoJson(MapStyle.ME, GeoJson.collection(features))
    }

    override fun showMe(lat: Double, lon: Double, heading: Double?, icon: Int) {
        native.setGeoJson(MapStyle.ME, GeoJson.collection(listOf(me(lat, lon, heading, icon))))
    }

    /** Our marker: [icon] on it (0: the plain dot), and a pointer round it facing [heading] when known. */
    private fun me(lat: Double, lon: Double, heading: Double?, icon: Int): JsonObject {
        val props = mutableMapOf<String, Any>("role" to "dot", "icon" to MarkerIcons.me(icon), "tap" to TAP_ME)
        if (heading != null) {
            props["heading"] = heading
            props["pointer"] = MarkerIcons.pointer(withIcon = icon != 0)
        }
        return GeoJson.point(lat, lon, props)
    }

    override fun setHouseNumbers(numbers: List<app.maparound.map.HouseNumber>) {
        // Nearest first ([HouseNumbers]' order): placed first where they'd overlap.
        native.setGeoJson(MapStyle.HOUSES, GeoJson.collection(numbers.mapIndexed { i, h -> GeoJson.point(h.lat, h.lon, mapOf("icon" to MarkerIcons.house(h.number), "rank" to i)) }))
    }

    override fun setPin(point: GeoPoint?) {
        native.setGeoJson(MapStyle.PIN, GeoJson.collection(listOfNotNull(point?.let { GeoJson.point(it.lat, it.lon, mapOf("icon" to MarkerIcons.PIN)) })))
    }

    override fun onResume() = Unit
    override fun onPause() = Unit

    override fun destroy() {
        native.setCallbacks(null)
        listener = null
    }

    companion object {
        /** mapsforge zoom = MapLibre zoom + this (256- vs 512-point tiles). */
        const val ZOOM_OFFSET = 1

        // The same limits as the Android map.
        const val MIN_ZOOM = 2
        const val MAX_ZOOM = 21

        const val TAP_ME = "me"
        const val TAP_WAYPOINT = "wp:"
        const val TAP_PARTY = "party:"
        const val TAP_PLACE = "place:"
        const val TAP_TRACK = "track:"
        const val TAP_ALTERNATIVE = "route-b"

        /** A mark's line style, as the style's mark layers filter on it. */
        private val MARK_LINES = listOf("solid", "dashed", "dotted")

        /** Points of the recording sent again together (see setRecording). */
        internal const val RECORDING_CHUNK = 500

        private const val COLOR_A = 0xFF1565C0.toInt()
        private const val COLOR_B = 0xFFEF6C00.toInt()
        private const val EARTH_CIRCUMFERENCE_M = 40_075_016.686

        /** Navigation's view eases from fix to fix over this long (a fix a second). */
        private const val NAV_EASE_MS = 900

        /** How near a tap must be to a point of interest's symbol (as the markers'). */
        const val TAP_RADIUS_DP = 22.0

        /**
         * The 3D camera's distance per metre of ground across the 2D view's height: the distance
         * that shows it at a 45° field of view, a little closer (×0.8).
         */
        private val DISTANCE_PER_GROUND = 0.8 / (2 * tan(22.5 * PI / 180))

        /**
         * Back from 3D: the 2D zoom (MapLibre's) whose [camera3D] is [camera] in a view [viewHeight]
         * points tall, so the 2D map shows what the 3D view was looking at.
         */
        fun zoomFor(camera: Camera3D, viewHeight: Double): Double {
            val metresPerPoint = camera.distance / (viewHeight * DISTANCE_PER_GROUND)
            return log2(EARTH_CIRCUMFERENCE_M * cos(camera.lat * PI / 180) / (512 * metresPerPoint))
        }
    }
}
