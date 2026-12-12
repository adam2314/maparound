package app.maparound.map.maplibre

// The MapLibre view as the shared code drives it. The platform (iOS: Swift around MLNMapView)
// implements only these few calls; the style, the overlays as GeoJSON and the camera maths are
// shared Kotlin ([MapLibreSurface], [MapStyle]) and tested on the JVM.

/** The camera in MapLibre's terms (512-point tiles: one zoom level below mapsforge's). */
data class NativeCamera(val lat: Double, val lon: Double, val zoom: Double, val bearing: Double)

/** A MapLibre map view. Called on the main thread. */
interface NativeMap {
    /** Replaces the style (a MapLibre style JSON document). */
    fun setStyle(json: String)

    /**
     * New data for one of the style's GeoJSON sources. The view keeps the latest data of every
     * source and applies it again after [setStyle], so overlays survive style changes.
     */
    fun setGeoJson(sourceId: String, json: String)

    fun camera(): NativeCamera

    /** Height of the view in points (0 before it is laid out). */
    fun viewHeight(): Double

    /** What's in view: south, west, north, east (all of it when turned or tilted); null when unknown. */
    fun visibleBounds(): DoubleArray? = null

    /** The weather map (the web app: weather.js): its spec as JSON ([app.maparound.stats.WeatherMap.spec]), or null for none. */
    fun setWeatherMap(spec: String?) {}

    fun moveCamera(lat: Double, lon: Double, zoom: Double, animated: Boolean)

    /** Shows the area, with some padding. */
    fun fitBounds(south: Double, west: Double, north: Double, east: Double, animated: Boolean)

    fun setCallbacks(callbacks: NativeMapCallbacks?)

    /**
     * The points of interest the map draws within [radiusPx] points of ([lat], [lon]): the
     * features of its symbol layers from the offline maps' `poi` layer, as JSON
     * `[{"lat":…,"lon":…,"p":{"name":…,"natural":"peak",…}}]` (see [app.maparound.map.MapPoi]).
     */
    fun poisNear(lat: Double, lon: Double, radiusPx: Double): String

    /**
     * Everything the map draws within [radiusPx] points of ([lat], [lon]), topmost first, as JSON
     * `[{"layer":…,"type":"fill","source":…,"sourceLayer":…,"geom":"Polygon","p":{…}}]` (see
     * [app.maparound.map.MapFeature]); "[]" where the platform can't say.
     */
    fun featuresAt(lat: Double, lon: Double, radiusPx: Double): String = "[]"
}

/** What happens on the native map. Called on the main thread. */
interface NativeMapCallbacks {
    /** The user started moving the map (pan, pinch, rotate). */
    fun onUserGesture()

    /**
     * A tap. [tapped] is the `tap` property of the topmost marker under the finger (on the
     * style's layers whose id starts with [MapStyle.TAP_PREFIX]), or null for the map itself.
     */
    fun onTap(lat: Double, lon: Double, tapped: String?)

    fun onLongPress(lat: Double, lon: Double)

    /** The finger moved after a long press (or a press [onPress] took), still down. */
    fun onLongPressMove(lat: Double, lon: Double)

    /** The finger was lifted after a long press (or a press [onPress] took), or the gesture was cancelled. */
    fun onLongPressEnd(lat: Double, lon: Double)

    /**
     * A finger just went down here (one finger, not yet a tap or a drag). True: the screen takes
     * the press to drag something there (a map tool's point), so the map doesn't move, and the
     * moves and the lift come as [onLongPressMove] and [onLongPressEnd], with no tap or long press.
     */
    fun onPress(lat: Double, lon: Double): Boolean = false
}

/**
 * A map view that can show navigation's view (Android, the web; not the iPhone's yet, whose map
 * then just follows): tilted, turned so the way ahead is up, our position low in the view.
 */
interface NavCamera {
    /**
     * Eases over [durationMs] to ([lat], [lon]) at MapLibre's [zoom], [bearing] up, tilted [pitch]
     * degrees, the point [anchor] of the way down the view (0 the top, 1 the bottom); 0 ms: there
     * at once (navigation's glide, a frame at a time).
     */
    fun navCamera(lat: Double, lon: Double, zoom: Double, bearing: Double, pitch: Double, anchor: Double, durationMs: Int)

    /** Back to the flat map, north up, where it is. */
    fun endNavCamera()
}
