package app.maparound.map.gl

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.Gravity
import app.maparound.map.maplibre.MapStyle
import app.maparound.map.maplibre.NativeCamera
import app.maparound.map.maplibre.NavCamera
import app.maparound.map.maplibre.NativeMap
import app.maparound.map.maplibre.NativeMapCallbacks
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.InputStream

/**
 * MapLibre's [MapView] behind the shared map code (the counterpart of the iPhone's
 * MapLibreMap.swift): the shared MapLibreSurface decides everything (style, overlays as GeoJSON,
 * camera); this class passes it on and reports taps and gestures back.
 */
class AndroidNativeMap(
    context: Context,
    /** Draws text, symbols and lines this much larger (the car screen, read at a glance). */
    textScale: Float = 1f,
    /**
     * Drawn in a TextureView, not a SurfaceView. When a SurfaceView map changes size (turning the
     * phone, split screen, unfolding, the keyboard), MapLibre holds the main thread until its render
     * thread has drawn a frame at the new size, with no time limit (13.7.1, 13.8.0 too): a slow frame
     * froze the app ("Input dispatching timed out", MapLibreSurfaceView.onWindowResize). A
     * TextureView's new size is only noted, and the next frame takes it. The app's own map; the car's
     * and the second screen's, in a Presentation that seldom changes size, stay SurfaceViews.
     */
    texture: Boolean = false,
) : NativeMap, NavCamera {
    private val density = context.resources.displayMetrics.density * textScale
    private val markers = MarkerBitmaps(density)

    val view: MapView = MapView(
        context,
        MapLibreMapOptions.createFromAttributes(context)
            .logoEnabled(false)
            .attributionEnabled(false)
            .compassEnabled(true)
            .pixelRatio(density)
            .textureMode(texture)
            // Chinese, Japanese and Korean labels come from the phone's own fonts.
            .localIdeographFontFamily("sans-serif"),
    )

    /** Opens a symbol of the current map style ("symbols/peak.svg"), [symbolsOf]'s. */
    var symbols: (String) -> InputStream? = { null }

    /** Whose symbols [symbols] opens (a map theme's id): their images are kept for each theme. */
    var symbolsOf: String? = null

    // The images drawn for the style, kept by name (a symbol's with its theme): a style loaded
    // again (a layer, the language or a theme's option changed) asks for every one of them again,
    // and each was an SVG read and drawn on the main thread (docs/PERFORMANCE_PLAN.md, 5). A name
    // says all an image shows (a party marker's: its colour, label, icon and fading).
    private val drawn = object : android.util.LruCache<String, android.graphics.Bitmap>(IMAGES_KEPT_BYTES) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
    }

    // When Android asks for memory (the app went out of sight), the images kept and MapLibre's
    // tiles that aren't on the screen go: they're made again when wanted.
    private val stopDropping = app.maparound.shared.util.Caches.add {
        drawn.evictAll()
        view.onLowMemory()
    }

    private var map: MapLibreMap? = null
    private var callbacks: NativeMapCallbacks? = null

    /** The latest GeoJSON of every overlay source, applied again whenever a style has loaded. */
    private val geoJson = LinkedHashMap<String, String>()
    private var styleLoaded = false
    private var pendingStyle: String? = null
    private var pendingCamera: NativeCamera? = null
    private var pendingBounds: DoubleArray? = null

    private var longPressing = false

    /** The press was taken to drag a point ([NativeMapCallbacks.onPress]): no tap or long press from it. */
    private var grabbed = false

    // The app's language decides the side (the phone's may be another): the buttons are mirrored with it.
    private val rtl = app.maparound.i18n.I18n.rtl
    private val side = if (rtl) Gravity.RIGHT else Gravity.LEFT

    init {
        view.onCreate(null)
        // Marker and symbol images are drawn from their names when the map first needs them.
        view.addOnStyleImageMissingListener { id ->
            val style = map?.style ?: return@addOnStyleImageMissingListener
            val key = if (id.startsWith(MarkerBitmaps.SYMBOL)) "$symbolsOf\u0000$id" else id
            val image = drawn.get(key) ?: markers.image(id) { path -> symbols(path) }?.also { drawn.put(key, it) }
            image?.let { style.addImage(id, it, false) }
        }
        view.getMapAsync { m ->
            map = m
            m.uiSettings.apply {
                isTiltGesturesEnabled = false
                isLogoEnabled = false
                isAttributionEnabled = false
                // In the top corner away from the buttons, under the scale (ScaleLine: 12 + 40 dp).
                compassGravity = Gravity.TOP or side
                if (rtl) setCompassMargins(0, (60 * density).toInt(), (12 * density).toInt(), 0)
                else setCompassMargins((12 * density).toInt(), (60 * density).toInt(), 0, 0)
            }
            // Fewer lower-zoom tiles fetched ahead: the app makes its tiles on the phone.
            m.prefetchZoomDelta = 2
            m.setMinZoomPreference(MIN_ZOOM)
            m.setMaxZoomPreference(MAX_ZOOM)
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) callbacks?.onUserGesture()
            }
            m.addOnMapClickListener { p ->
                if (grabbed) return@addOnMapClickListener true
                val screen = m.projection.toScreenLocation(p)
                callbacks?.onTap(p.latitude, p.longitude, tapped(m, screen))
                true
            }
            m.addOnMapLongClickListener { p ->
                if (grabbed) return@addOnMapLongClickListener true
                // Until the finger is lifted, moves go to the screen (dragging a route stop), not the map.
                longPressing = true
                m.uiSettings.isScrollGesturesEnabled = false
                callbacks?.onLongPress(p.latitude, p.longitude)
                true
            }
            pendingCamera?.let { c -> m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(c.lat, c.lon), c.zoom)) }
            pendingCamera = null
            pendingStyle?.let { applyStyle(m, it) }
            pendingStyle = null
            pendingBounds?.let { b -> fitBounds(b[0], b[1], b[2], b[3], animated = false) }
            pendingBounds = null
        }
        trackLongPress()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun trackLongPress() {
        view.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                // A press on something the screen drags (a tool's point): the map stays still.
                grabbed = false
                val p = map?.projection?.fromScreenLocation(PointF(ev.x, ev.y))
                if (p != null && callbacks?.onPress(p.latitude, p.longitude) == true) {
                    grabbed = true
                    longPressing = true
                    map?.uiSettings?.isScrollGesturesEnabled = false
                }
            }
            if (longPressing) {
                val p = map?.projection?.fromScreenLocation(PointF(ev.x, ev.y))
                when (ev.actionMasked) {
                    MotionEvent.ACTION_MOVE -> p?.let { callbacks?.onLongPressMove(it.latitude, it.longitude) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        longPressing = false
                        map?.uiSettings?.isScrollGesturesEnabled = true
                        p?.let { callbacks?.onLongPressEnd(it.latitude, it.longitude) }
                    }
                }
            }
            false
        }
    }

    /** The `tap` property of the topmost marker near the finger (layers named "tap-…", see MapStyle.kt). */
    private fun tapped(m: MapLibreMap, p: PointF): String? {
        val style = m.style ?: return null
        val ids = style.layers.map { it.id }.filter { it.startsWith(MapStyle.TAP_PREFIX) }
        if (ids.isEmpty()) return null
        val r = 22 * density
        for (f in m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), *ids.toTypedArray())) {
            if (f.hasNonNullValueForProperty("tap")) return f.getStringProperty("tap")
        }
        return null
    }

    // ---- NativeMap ------------------------------------------------------------------------------------

    override fun setStyle(json: String) {
        val m = map
        if (m == null) {
            pendingStyle = json
            return
        }
        applyStyle(m, json)
    }

    private fun applyStyle(m: MapLibreMap, json: String) {
        styleLoaded = false
        m.setStyle(Style.Builder().fromJson(json)) { style ->
            styleLoaded = true
            for ((id, data) in geoJson) apply(style, id, data)
        }
    }

    override fun setGeoJson(sourceId: String, json: String) {
        geoJson[sourceId] = json
        val style = map?.style ?: return
        if (styleLoaded) apply(style, sourceId, json)
    }

    private fun apply(style: Style, id: String, json: String) {
        style.getSourceAs<GeoJsonSource>(id)?.setGeoJson(json)
    }

    override fun camera(): NativeCamera {
        val m = map ?: return pendingCamera ?: NativeCamera(0.0, 0.0, 1.0, 0.0)
        val c = m.cameraPosition
        val t = c.target ?: return NativeCamera(0.0, 0.0, c.zoom, c.bearing)
        return NativeCamera(t.latitude, t.longitude, c.zoom, c.bearing)
    }

    override fun viewHeight(): Double = view.height / density.toDouble()

    override fun visibleBounds(): DoubleArray? {
        val b = map?.projection?.visibleRegion?.latLngBounds ?: return null
        return doubleArrayOf(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
    }

    override fun moveCamera(lat: Double, lon: Double, zoom: Double, animated: Boolean) {
        val m = map
        if (m == null) {
            pendingCamera = NativeCamera(lat, lon, zoom, 0.0)
            return
        }
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), zoom)
        if (animated) m.animateCamera(update, ANIMATION_MS) else m.moveCamera(update)
    }

    override fun fitBounds(south: Double, west: Double, north: Double, east: Double, animated: Boolean) {
        val m = map
        if (m == null) {
            pendingBounds = doubleArrayOf(south, west, north, east)
            return
        }
        val bounds = LatLngBounds.from(north, east, south, west)
        val d = density
        val update = CameraUpdateFactory.newLatLngBounds(bounds, (48 * d).toInt(), (100 * d).toInt(), (48 * d).toInt(), (160 * d).toInt())
        if (animated) m.animateCamera(update, ANIMATION_MS) else m.moveCamera(update)
    }

    override fun navCamera(lat: Double, lon: Double, zoom: Double, bearing: Double, pitch: Double, anchor: Double, durationMs: Int) {
        val m = map ?: return
        // The middle of what's below the top padding is the point: (2·anchor − 1) of the height.
        val top = ((2 * anchor - 1) * view.height).coerceAtLeast(0.0)
        val position = CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .zoom(zoom)
            .bearing(bearing)
            .tilt(pitch)
            .padding(0.0, top, 0.0, 0.0)
            .build()
        // The compass would sit under navigation's banner; the view turns by itself.
        if (m.uiSettings.isCompassEnabled) m.uiSettings.isCompassEnabled = false
        val update = CameraUpdateFactory.newCameraPosition(position)
        if (durationMs <= 0) m.moveCamera(update) else m.easeCamera(update, durationMs, false)
    }

    override fun endNavCamera() {
        val m = map ?: return
        m.uiSettings.isCompassEnabled = true
        val c = m.cameraPosition
        val position = CameraPosition.Builder(c).bearing(0.0).tilt(0.0).padding(0.0, 0.0, 0.0, 0.0).build()
        // At once: an animation could be cut short by the next move (a location fix following the
        // position), leaving the map half turned and tilted.
        m.cancelTransitions()
        m.moveCamera(CameraUpdateFactory.newCameraPosition(position))
    }

    override fun setCallbacks(callbacks: NativeMapCallbacks?) {
        this.callbacks = callbacks
    }

    override fun poisNear(lat: Double, lon: Double, radiusPx: Double): String {
        val m = map ?: return "[]"
        val style = m.style ?: return "[]"
        val ids = style.layers.filterIsInstance<SymbolLayer>().filter { it.sourceLayer == POI_LAYER }.map { it.id }
        if (ids.isEmpty()) return "[]"
        val p = m.projection.toScreenLocation(LatLng(lat, lon))
        val r = (radiusPx * density).toFloat()
        val out = JsonArray()
        for (f in m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), *ids.toTypedArray())) {
            val point = f.geometry() as? Point ?: continue
            val props = JsonObject()
            f.properties()?.entrySet()?.forEach { (k, v) -> if (v.isJsonPrimitive) props.addProperty(k, v.asString) }
            out.add(JsonObject().apply {
                addProperty("lat", point.latitude())
                addProperty("lon", point.longitude())
                add("p", props)
            })
        }
        return out.toString()
    }

    /**
     * Everything drawn within [radiusPx] of the point, topmost first (query mode). MapLibre doesn't
     * say which layer a feature came from, so each layer is asked in turn, from the top.
     */
    override fun featuresAt(lat: Double, lon: Double, radiusPx: Double): String {
        val m = map ?: return "[]"
        val style = m.style ?: return "[]"
        val p = m.projection.toScreenLocation(LatLng(lat, lon))
        val r = (radiusPx * density).toFloat()
        val box = RectF(p.x - r, p.y - r, p.x + r, p.y + r)
        val out = JsonArray()
        val seen = HashSet<String>()
        for (layer in style.layers.asReversed()) {
            val (type, source, sourceLayer) = when (layer) {
                is FillLayer -> Triple("fill", layer.sourceId, layer.sourceLayer)
                is LineLayer -> Triple("line", layer.sourceId, layer.sourceLayer)
                is SymbolLayer -> Triple("symbol", layer.sourceId, layer.sourceLayer)
                is CircleLayer -> Triple("circle", layer.sourceId, layer.sourceLayer)
                is FillExtrusionLayer -> Triple("fill-extrusion", layer.sourceId, layer.sourceLayer)
                else -> continue
            }
            for (f in m.queryRenderedFeatures(box, layer.id)) {
                val props = JsonObject()
                f.properties()?.entrySet()?.forEach { (k, v) -> if (v.isJsonPrimitive) props.addProperty(k, v.asString) }
                if (!seen.add("$source|$sourceLayer|$props")) continue
                out.add(JsonObject().apply {
                    addProperty("layer", layer.id)
                    addProperty("type", type)
                    addProperty("source", source)
                    addProperty("sourceLayer", sourceLayer)
                    addProperty("geom", f.geometry()?.type().orEmpty())
                    add("p", props)
                })
                if (out.size() >= MAX_QUERIED) return out.toString()
            }
        }
        return out.toString()
    }

    // ---- the car screen's controls ------------------------------------------------------------------------

    /** Moves the map's content by screen pixels (a drag on the car's screen), as MapLibre's own pan does. */
    fun panBy(dx: Float, dy: Float) {
        map?.scrollBy(dx, dy)
    }

    /** Zooms in (+1) or out (−1) a whole level. */
    fun zoomBy(levels: Double) {
        map?.animateCamera(CameraUpdateFactory.zoomBy(levels), 300)
    }

    /**
     * Eases over [durationMs] to ([lat], [lon]) at [zoom], [bearing] up, tilted [pitch], the target in
     * the middle of what's left inside these margins (pixels): the car's map, which has its own.
     */
    fun driveCamera(lat: Double, lon: Double, zoom: Double, bearing: Double, pitch: Double, left: Int, top: Int, right: Int, bottom: Int, durationMs: Int) {
        val m = map ?: return
        val position = CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .zoom(zoom)
            .bearing(bearing)
            .tilt(pitch)
            .padding(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble())
            .build()
        m.easeCamera(CameraUpdateFactory.newCameraPosition(position), durationMs, false)
    }

    /** Keeps the camera's target in the middle of what's left inside these margins (pixels). */
    fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        map?.moveCamera(CameraUpdateFactory.paddingTo(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble()))
    }

    // ---- lifecycle ------------------------------------------------------------------------------------

    fun onResume() {
        view.onStart()
        view.onResume()
    }

    fun onPause() {
        view.onPause()
        view.onStop()
    }

    fun onDestroy() {
        callbacks = null
        stopDropping()
        view.onDestroy()
    }

    private companion object {
        /** The images kept ([drawn]): a few hundred symbols and markers. */
        private const val IMAGES_KEPT_BYTES = 8 * 1024 * 1024

        /** The offline maps' points of interest in the vector tiles (MapsforgeToMvt). */
        private const val POI_LAYER = "poi"

        /** Query mode lists at most this many features. */
        private const val MAX_QUERIED = 60
        const val ANIMATION_MS = 600

        // mapsforge's limits (2…21), in MapLibre's zooms (one lower).
        const val MIN_ZOOM = 1.0
        const val MAX_ZOOM = 20.0
    }
}
