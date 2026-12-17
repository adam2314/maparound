package app.maparound.map

import android.content.Context
import app.maparound.AppGraph
import app.maparound.map.gl.AndroidNativeMap
import app.maparound.map.gl.GlStyles
import app.maparound.map.gl.GlTiles
import app.maparound.map.maplibre.MapLibreSurface

/**
 * The shared map screen's [MapSurface] on Android: MapLibre ([AndroidNativeMap]) driven by the
 * shared [MapLibreSurface], like on the iPhone, with the app's tiles from [GlTiles] and its
 * styles from [GlStyles].
 */
class AndroidMapSurface private constructor(
    val native: AndroidNativeMap,
    private val surface: MapLibreSurface,
) : MapSurface by surface {

    /** [textScale]: text and symbols this much larger (the car screen); [texture]: see [AndroidNativeMap]. */
    constructor(context: Context, textScale: Float = 1f, texture: Boolean = false) :
        this(AndroidNativeMap(context, textScale, texture))

    private constructor(native: AndroidNativeMap) : this(native, MapLibreSurface(native, GlTiles.service, GlStyles::styleFor))

    override suspend fun setBaseMap(base: BaseMap) {
        if (base is BaseMap.Offline) {
            // The style's own symbols.
            // An import changes the list: a theme imported again under its id draws its new symbols.
            native.symbolsOf = "${base.theme}#${System.identityHashCode(AppGraph.themes.themes.value)}"
            native.symbols = { path -> AppGraph.themes.openSymbol(base.theme, path) }
        }
        surface.setBaseMap(base)
    }

    /** Buildings standing up ([MapLibreSurface.buildings3d]): the car's 3D. */
    var buildings3d by surface::buildings3d

    override fun onResume() = native.onResume()
    override fun onPause() = native.onPause()

    override fun destroy() {
        surface.destroy()
        native.onDestroy()
    }
}
