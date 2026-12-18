package app.maparound

import android.content.Intent
import android.os.Bundle
import app.maparound.party.PartyKey
import app.maparound.party.PartySession
import app.maparound.share.IncomingShare
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import app.maparound.data.LocalOfflineData
import app.maparound.data.LocalPrefs
import app.maparound.data.OfflineData
import app.maparound.party.LocalParty
import app.maparound.party.LocalPartyPlatform
import app.maparound.raster.LocalRasters
import app.maparound.ui.AndroidPartyPlatform
import app.maparound.sensors.AndroidSensors
import app.maparound.sensors.LocalDeviceSensors
import app.maparound.places.LocalPlaces
import app.maparound.search.SearchService
import app.maparound.tracks.LocalTracks
import app.maparound.ui.AndroidPlatform
import app.maparound.ui.AndroidRecordingControl
import app.maparound.ui.LocalRecordingControl
import app.maparound.ui.LocalPlatform
import app.maparound.ui.LocalSearcher
import app.maparound.ui.AndroidRoot
import app.maparound.ui.SystemBars
import app.maparound.ui.theme.MapAroundTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBars.setUp(this)
        val sensors = AndroidSensors(this)
        val platform = AndroidPlatform(this)
        val recording = AndroidRecordingControl(this)
        val secondScreen = app.maparound.map.AndroidSecondScreen(this)
        setContent {
            val dark = isSystemInDarkTheme()
            LaunchedEffect(dark) { SystemBars.icons(window, dark) }
            // What the shared screens get from the platform.
            CompositionLocalProvider(
                LocalPrefs provides AppGraph.prefs,
                LocalDeviceSensors provides sensors,
                LocalPlaces provides AppGraph.places,
                LocalPlatform provides platform,
                LocalSearcher provides SearchService,
                LocalTracks provides AppGraph.tracks,
                LocalRecordingControl provides recording,
                app.maparound.ui.LocalSecondScreen provides secondScreen,
                LocalRasters provides AppGraph.rasters,
                app.maparound.map.LocalMapThemes provides AppGraph.themes,
                LocalParty provides PartySession,
                LocalPartyPlatform provides AndroidPartyPlatform,
                app.maparound.stats.LocalStats provides AppGraph.stats,
                LocalOfflineData provides OfflineData(
                    maps = AppGraph.mapFiles,
                    downloads = AppGraph.downloader,
                    catalog = AppGraph.catalog,
                    terrain = AppGraph.terrain,
                    routing = AppGraph.routing,
                    builtInWorld = true,
                    streamed = AppGraph.streaming.maps,
                    metered = {
                        getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false
                    },
                ),
            ) {
                MapAroundTheme {
                    AndroidRoot()
                }
            }
        }
        // Only for a fresh start: a recreated activity would otherwise import the same file again.
        if (savedInstanceState == null) handleIntent(intent)
    }

    /** A touch or key anywhere: for how long the screen stays on (Settings → Screen). */
    override fun onUserInteraction() {
        super.onUserInteraction()
        app.maparound.ui.UserActivity.touched()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /**
     * Party invites (maparound://party/… from the invite page, or the invite web link itself),
     * locations (geo:, map links, shared text) and files (GPX, mapsforge .map) from other apps.
     */
    private fun handleIntent(intent: Intent?) {
        val data = intent?.data
        // The invite page's link; the site's other links (the web app's: a point, a track) are links to show.
        val invite = data != null &&
            (data.scheme == "maparound" && data.host == "party" || PartyKey.isInvitePage(data.host, data.path))
        if (intent?.action == Intent.ACTION_VIEW && invite) {
            PartyKey.parse(data.toString())?.let { PartySession.pendingInvite.value = it }
            return
        }
        IncomingShare.handle(this, intent)
    }
}
