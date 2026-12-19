package app.maparound.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import app.maparound.i18n.T
import app.maparound.shared.util.Bits
import app.maparound.terrain.CoastMask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.reader.MapFile
import java.io.File

/**
 * Elevation data for contour lines and hill shading: the shared [TerrainStore] in the app's
 * files (`files/dem/`), cutting the elevation at the coastline of the installed maps.
 */
class TerrainRepository private constructor(private val context: Context, private val store: TerrainStore) : TerrainData by store {
    constructor(context: Context, prefs: Prefs, maps: MapFilesRepository) : this(
        context,
        TerrainStore(
            demDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "dem").path,
            prefs = prefs,
            coast = { AndroidCoastMasks.open(maps) },
            isMetered = { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false },
            freeBytes = { File(context.getExternalFilesDir(null) ?: context.filesDir, "dem").usableSpace },
        ),
    )

    val demDir: File = File(store.demDir)

    /** Drainage basins (the data view) from these tiles: 30 m at high detail. */
    val basins: app.maparound.stats.BasinTerrain = app.maparound.stats.StoreBasinTerrain(store)

    /** "Contours & hill shading ready" and other messages for snackbars. */
    val events: SharedFlow<String> get() = store.events

    fun refresh() = store.refresh()

    /** Picks a GeoTIFF of heights (omap.org.il's Israel model…) and copies it in ([TerrainStore.importElevation]). */
    @Composable
    override fun rememberElevationImporter(onStart: () -> Unit, onResult: (Result<ImportedElevation>) -> Unit): (() -> Unit) {
        val scope = rememberCoroutineScope()
        val start = rememberUpdatedState(onStart)
        val done = rememberUpdatedState(onResult)
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    start.value()
                    done.value(withContext(Dispatchers.IO) { import(uri) })
                }
            }
        }
        return { launcher.launch(arrayOf("image/tiff", "application/octet-stream", "*/*")) }
    }

    private fun import(uri: Uri): Result<ImportedElevation> {
        var name: String? = null
        var size: Long? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0)
                    size = if (c.isNull(1)) null else c.getLong(1)
                }
            }
        }
        return store.importElevation(name ?: "elevation.tif", size) { path ->
            val input = context.contentResolver.openInputStream(uri) ?: error(T.offline.cannotOpenFile)
            input.use { inp -> File(path.toString()).outputStream().use { out -> inp.copyTo(out, 1 shl 16) } }
        }
    }
}

/** The sea of the installed vector maps, read with mapsforge. */
private class AndroidCoastMasks(private val store: MultiMapDataStore) : CoastMasks {
    override fun build(lat: Int, lon: Int, size: Int): Bits? = CoastMask.build(store, lat, lon, size)
    override fun close() = store.close()

    companion object {
        fun open(maps: MapFilesRepository): CoastMasks? {
            val files = maps.files.value.filterNot { it.isWorld }
            if (files.isEmpty()) return null
            val store = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL)
            files.forEach { m -> runCatching { store.addMapDataStore(MapFile(m.file), false, false) } }
            return AndroidCoastMasks(store)
        }
    }
}
