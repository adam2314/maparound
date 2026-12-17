package app.maparound.routing

import app.maparound.sources.Sources
import app.maparound.sources.SourceKind
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.maparound.USER_AGENT
import app.maparound.i18n.T
import app.maparound.terrain.DemIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Plans routes: on the device with BRouter when its data covers the points, otherwise with the
 * public brouter.de server; "Line" mode measures straight lines with heights from terrain data.
 */
class RoutePlanner(
    private val context: Context,
    private val data: RoutingDataRepository,
    private val demDir: File,
) {
    /**
     * The route through [points]; [alternative] 1 to 3: another way there (route B, BRouter's
     * alternative). Cancelled, the router on the device stops at once.
     */
    suspend fun plan(points: List<GeoPoint>, profile: RouteProfile, alternative: Int = 0): RouteResult = withContext(Dispatchers.Default) {
        if (points.size < 2) throw RoutingException(T.nav.addTwoPoints)
        if (profile == RouteProfile.LINE) return@withContext straight(points)

        val missing = data.offlineRouter.missingSegments(points)
        if (missing.isEmpty()) {
            try {
                return@withContext offline(points, profile, alternative)
            } catch (e: RoutingException) {
                // The route may run off the downloaded area; the server knows the whole world.
                if (!isOnline()) throw e
            }
        } else if (!isOnline()) {
            throw RoutingException(T.nav.noInternetNoRoutingData(missing.joinToString()))
        }
        if (Sources.isOff(SourceKind.ROUTING)) throw RoutingException(T.offline.onlineRoutingOff)
        val server = Sources.address(SourceKind.ROUTING) ?: throw RoutingException(T.offline.onlineRoutingOff)
        withContext(Dispatchers.IO) {
            OnlineProfiles.routeWith(server, profile, upload = { upload(server, profile) }) { name -> online(server, points, profile, name, alternative) }
        }
    }

    /** Uploads one of MapAround's own profiles ([OnlineProfiles]) to [server]; the id it gets. */
    private fun upload(server: String, profile: RouteProfile): String {
        val text = context.assets.open("brouter/profiles2/${profile.brouterProfile}.brf").use { it.readBytes() }
        val conn = URL(OnlineProfiles.uploadUrl(server)).openConnection() as HttpURLConnection
        val answer = try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            conn.outputStream.use { it.write(text) }
            if (conn.responseCode != 200) throw RoutingException(T.nav.routingServerError(conn.responseCode))
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: RoutingException) {
            throw e
        } catch (e: Exception) {
            throw RoutingException(T.nav.couldNotReachServer(e.message))
        } finally {
            conn.disconnect()
        }
        return OnlineProfiles.idIn(answer) ?: throw RoutingException(T.nav.routingServerError(conn.responseCode))
    }

    /** On the device; stopped when the coroutine is cancelled (a new route wanted meanwhile). */
    private suspend fun offline(points: List<GeoPoint>, profile: RouteProfile, alternative: Int): RouteResult = coroutineScope {
        val stop = OfflineRouter.Stop()
        val watch = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                stop.stop()
            }
        }
        try {
            data.offlineRouter.route(points, profile, alternative = alternative, stop = stop)
        } catch (e: OfflineRouter.StoppedException) {
            throw CancellationException("route no longer wanted")
        } finally {
            watch.cancel()
        }
    }

    private fun straight(points: List<GeoPoint>): RouteResult {
        val dem = DemIndex(demDir.path).takeUnless { it.isEmpty }
        val line = if (dem == null) {
            points
        } else {
            Geo.densify(points, 25.0).map { p ->
                p.copy(ele = dem.elevation(p.lat, p.lon).takeUnless { it.isNaN() }?.toDouble())
            }
        }
        val stats = TrackStats.of(line)
        return RouteResult(line, stats, Geo.hikingTimeSeconds(stats.distanceM, stats.ascentM, stats.descentM), RouteResult.Source.STRAIGHT)
    }

    /** [name]: the profile's name on [server] (an uploaded one's id, [OnlineProfiles]). */
    private fun online(server: String, points: List<GeoPoint>, profile: RouteProfile, name: String, alternative: Int): RouteResult {
        val lonlats = points.joinToString("|") { String.format(Locale.ROOT, "%.6f,%.6f", it.lon, it.lat) }
        val url = "$server?lonlats=${URLEncoder.encode(lonlats, "UTF-8")}" +
            "&profile=$name&alternativeidx=$alternative&format=geojson&timode=${OfflineRouter.TURN_HINTS_LOCUS}"
        val conn = URL(url).openConnection() as HttpURLConnection
        val body = try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode != 200) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw RoutingException(
                    when {
                        "not mapped" in err || "position not" in err -> T.nav.pointNotNearRoad
                        "datafile" in err -> T.nav.noRoutingDataForPoint
                        err.isNotBlank() -> err.lineSequence().first().take(160)
                        else -> T.nav.routingServerError(conn.responseCode)
                    },
                )
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: RoutingException) {
            throw e
        } catch (e: Exception) {
            throw RoutingException(T.nav.couldNotReachServer(e.message))
        } finally {
            conn.disconnect()
        }
        val feature = JSONObject(body).getJSONArray("features").getJSONObject(0)
        val coords = feature.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = (0 until coords.length()).map { i ->
            val c = coords.getJSONArray(i)
            GeoPoint(c.getDouble(1), c.getDouble(0), if (c.length() > 2) c.getDouble(2) else null)
        }
        val props = feature.getJSONObject("properties")
        val stats = TrackStats.of(pts).let { s ->
            s.copy(distanceM = props.optString("track-length").toDoubleOrNull() ?: s.distanceM)
        }
        val duration = if (profile == RouteProfile.HIKE) {
            Geo.hikingTimeSeconds(stats.distanceM, stats.ascentM, stats.descentM)
        } else {
            props.optString("total-time").toLongOrNull()
        }
        return RouteResult(pts, stats, duration, RouteResult.Source.ONLINE, Guidance.brouterHints(body))
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
