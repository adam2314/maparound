package app.maparound.share

import android.content.Context
import androidx.car.app.CarContext
import app.maparound.share.Incoming.Item
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import app.maparound.AppGraph
import app.maparound.USER_AGENT
import app.maparound.i18n.T
import app.maparound.i18n.ltr
import app.maparound.party.PartyKey
import app.maparound.party.PartySession
import app.maparound.tracks.SavedTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Everything other apps send to MapAround: geo: links, map links (Google, OSM, Apple, BRouter…),
 * shared text with coordinates, GPX files and mapsforge .map files. The result waits in [pending]
 * until the UI shows it.
 */
object IncomingShare {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Returns true if the intent carried something for us. */
    fun handle(context: Context, intent: Intent?): Boolean {
        intent ?: return false
        val app = context.applicationContext
        when (intent.action) {
            // A navigation request on the phone (Android Auto's, sent to the activity): the place, as a link to it.
            Intent.ACTION_VIEW, CarContext.ACTION_NAVIGATE -> {
                val data = intent.data ?: return false
                return when (data.scheme?.lowercase()) {
                    "content", "file" -> { importFile(app, data, intent.type); true }
                    else -> { handleText(app, data.toString()); true }
                }
            }
            Intent.ACTION_SEND -> {
                // What came, without its contents: to tell, next time, how an app that isn't understood shares.
                android.util.Log.i(TAG, "Shared: type=${intent.type} extras=${runCatching { intent.extras?.keySet()?.joinToString() }.getOrNull()} clip=${intent.clipData?.itemCount}")
                val stream = stream(intent)
                val text = sharedText(intent)
                // A file shared as a file (GPX, .map) is the thing; beside shared text (a place's link
                // with its picture, as from Google Maps) the text is.
                if (stream != null && (intent.type?.startsWith("text/plain") != true || text.isBlank())) {
                    importFile(app, stream, intent.type)
                    return true
                }
                // Never nothing at all: MapAround opening and showing nothing looks like it ignored the pin.
                if (text.isBlank()) Incoming.pending.value = Item.Message(T.map.noLocationShared) else handleText(app, text)
                return true
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val streams = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                streams?.forEach { importFile(app, it, intent.type) }
                return !streams.isNullOrEmpty()
            }
        }
        return false
    }

    /** Text or a link: a party invite, a route, a place, or a short link to resolve first. */
    fun handleText(context: Context, text: String) {
        if (PartyKey.hasLink(text)) {
            PartyKey.parse(text)?.let { PartySession.pendingInvite.value = it; return }
        }
        // A link to a GPX file (or the web app's ?gpx=<link>): fetched and imported like the file.
        // A MapAround track link carries the line itself (Incoming.fromText below).
        if (TrackLink.parse(text) == null) SharedLinks.gpxLink(text)?.let { openGpxLink(it); return }
        // Map links, and grid references or codes (UTM, MGRS, ITM, Plus Code, deg-min-sec…) sent on their own.
        val near = AppGraph.prefs.lastPosition()?.let { app.maparound.routing.GeoPoint(it.lat, it.lon) }
        Incoming.fromText(text, near)?.let { Incoming.pending.value = it; return }
        val short = SharedLinks.shortLink(text)
        if (short == null && SharedLinks.placeName(text) == null) {
            Incoming.pending.value = Item.Message(T.map.noLocationShared)
            return
        }
        Incoming.pending.value = Item.Message(T.map.openingSharedLink)
        scope.launch {
            val resolved = short?.let { withContext(Dispatchers.IO) { runCatching { resolve(it) }.getOrNull() } }
            // Keep a label from the original text (e.g. the place name above the link).
            val label = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.contains("://") && !it.startsWith("geo:", ignoreCase = true) && it.length <= 60 }
            val shared = resolved?.let { SharedLinks.parse(it) }?.let { s ->
                if (s is Shared.Point && s.label == null && label != null) s.copy(label = label) else s
            }
                // A link that only names the place (some of Google Maps' places lead to their name and address).
                ?: (resolved ?: text.takeIf { short == null })?.let(SharedLinks::placeName)?.let { name ->
                    withContext(Dispatchers.IO) { lookUp(name, label, near) }
                }
            if (shared != null) Incoming.pending.value = Incoming.of(shared)
            else Incoming.pending.value = Item.Message(
                if (short != null && resolved == null) T.map.couldntOpenLink else T.map.linkWithoutCoordinates,
            )
        }
    }

    /**
     * A place a link only names ("Café X, Herzl 5, Tel Aviv"), found with MapAround's search: the
     * name whole, else its address alone (what follows the place's own name). With its address it
     * is looked up as written (near [near], the search put Herzl 1 in Zikhron Ya'akov before Herzl
     * 1, Haifa); a bare name near [near], where the map last was. Blocking.
     */
    private fun lookUp(name: String, label: String?, near: app.maparound.routing.GeoPoint?): Shared.Point? {
        val address = name.substringAfter(',', "").trim()
        for (query in listOf(name, address).filter { it.isNotEmpty() }.distinct()) {
            val around = near.takeIf { ',' !in query }
            val found = runCatching { app.maparound.search.SearchService.online(query, around) }.getOrNull()?.firstOrNull() ?: continue
            return Shared.Point(found.lat, found.lon, label ?: name.substringBefore(',').trim(), null)
        }
        return null
    }

    /**
     * GPX: tracks/routes go to the library and are shown, waypoints are added to the saved places
     * (a single waypoint is just shown as a pin); .map: offline map.
     */
    private fun importFile(context: Context, uri: Uri, mime: String?) {
        scope.launch {
            val name = withContext(Dispatchers.IO) { displayName(context, uri) }
            if (name?.endsWith(".map", ignoreCase = true) == true) {
                Incoming.pending.value = Item.Message(T.map.importingMap(ltr(name.orEmpty())))
                val r = AppGraph.mapFiles.import(uri)
                Incoming.pending.value = Item.Message(r.fold({ T.map.offlineMapAdded(it.title) }, { T.map.couldntAddMap(it.message) }))
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error(T.map.cantOpenFile)
                    Incoming.importGpx(bytes, name?.substringBeforeLast('.') ?: T.map.imported, AppGraph.tracks, AppGraph.places)
                }
            }
            Incoming.pending.value = result.getOrElse {
                Item.Message(if (mime?.contains("gpx") == true || name?.endsWith(".gpx", true) == true) T.map.couldntReadGpx(it.message) else T.map.notGpx)
            }
        }
    }

    /** A GPX file from the web: downloaded, then into the library like an opened file. */
    private fun openGpxLink(url: String) {
        Incoming.pending.value = Item.Message(T.map.gpxLinkOpening)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { Incoming.importGpx(download(url), SharedLinks.gpxName(url), AppGraph.tracks, AppGraph.places) }
            }
            Incoming.pending.value = result.getOrElse { Item.Message(T.map.gpxLinkFailed(it.message ?: it::class.simpleName.orEmpty())) }
        }
    }

    /** A file from the web, up to [MAX_DOWNLOAD] bytes. */
    private fun download(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_DOWNLOAD) error("> ${MAX_DOWNLOAD / 1_000_000} MB")
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    /** The biggest GPX file a link brings: a week's recording is a few MB. */
    private const val MAX_DOWNLOAD = 30_000_000
    private const val TAG = "IncomingShare"

    /** Follows redirects by hand (Google short links), unwrapping consent pages. */
    private fun resolve(start: String): String? {
        var url = start
        repeat(8) {
            if (SharedLinks.parse(url) != null) return url
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("User-Agent", USER_AGENT)
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code !in 300..399 || location == null) return url
                url = URL(URL(url), location).toString()
                if ("consent.google." in url) {
                    Regex("""[?&]continue=([^&]+)""").find(url)?.let { url = URLDecoder.decode(it.groupValues[1], "UTF-8") }
                }
            } finally {
                conn.disconnect()
            }
        }
        return url
    }

    /**
     * The text shared: its subject and text, read as any text (apps such as Google Maps may send
     * styled text, which reading it as a plain string misses: that ignored their pins), else
     * what's in its clip (text, or a link).
     */
    private fun sharedText(intent: Intent): String {
        val parts = listOfNotNull(
            intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT),
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT),
        ).map { it.toString() }.filter { it.isNotBlank() }
        if (parts.isNotEmpty()) return parts.joinToString("\n")
        val clip = intent.clipData ?: return ""
        return (0 until clip.itemCount).mapNotNull { i ->
            val item = clip.getItemAt(i)
            item.text?.toString()?.takeIf { it.isNotBlank() }
                ?: item.uri?.takeIf { it.scheme?.lowercase() in setOf("http", "https", "geo") }?.toString()
        }.joinToString("\n")
    }

    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        if (uri.scheme == "file") return uri.lastPathSegment
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
