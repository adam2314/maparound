package app.maparound.party

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.net.ConnectivityManager
import android.net.Network
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.maparound.MainActivity
import app.maparound.R
import app.maparound.i18n.T
import app.maparound.sensors.hasLocationPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps party sharing alive with the screen off: a location foreground service that feeds GPS
 * fixes to [PartySession] (as often as its mode needs) and keeps its connections running.
 */
class PartyService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listener: LocationListener? = null
    private var network: ConnectivityManager.NetworkCallback? = null
    /** The fix interval asked for now (null: none). */
    private var asked: Long? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started again before it stopped (a party left, another joined): connect the new one. Each
        // start asks for the foreground again (in it already: the same notification).
        if (listener != null) {
            goForeground(summary(PartySession.parties.value))
            PartySession.attach()
            return START_STICKY
        }
        // PartySession starts it only with location permission, precise or approximate (either lets a
        // location service run): stopping before startForeground would make Android stop the app.
        if (!hasLocationPermission() || !goForeground(T.party.connecting)) {
            stopSelf()
            return START_NOT_STICKY
        }
        PartySession.serviceRunning = true
        app.maparound.CrashReports.working(this, "party", true)
        PartySession.attach()
        startLocation()
        watchNetwork()
        // The session ticks itself, when something is due; GPS as often as its mode needs (none when hidden).
        scope.launch { PartySession.fixEveryMs.collect(::askForFixes) }
        scope.launch {
            // Every party that's on, in one notification.
            PartySession.parties
                .map { all -> title(all) to summary(all) }
                .distinctUntilChanged()
                .collect { (title, text) -> getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(title, text)) }
        }
        return START_STICKY
    }

    /** In the foreground, as a location service with its notification ([text]); false if Android won't have it. */
    private fun goForeground(text: String): Boolean = try {
        createChannel()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(title(PartySession.parties.value), text),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
        )
        true
    } catch (e: Exception) {
        false
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        val lm = getSystemService(LocationManager::class.java)
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) = PartySession.onLocation(location)
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        listener = l
        askForFixes(PartySession.fixEveryMs.value)
    }

    /**
     * Fixes every [everyMs] (no minimum distance: standing still, a fresh fix still says where I
     * am), or none.
     */
    @SuppressLint("MissingPermission")
    private fun askForFixes(everyMs: Long?) {
        val l = listener ?: return
        if (everyMs == asked) return
        asked = everyMs
        val lm = getSystemService(LocationManager::class.java)
        lm.removeUpdates(l)
        if (everyMs == null) return
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            // Network fixes count only while GPS is silent: no more often than every 10 s (each can
            // mean a Wi-Fi and cell scan), as LocationSource asks.
            val every = if (p == LocationManager.NETWORK_PROVIDER) maxOf(everyMs, 10_000L) else everyMs
            if (p in lm.allProviders) runCatching { lm.requestLocationUpdates(p, every, 0f, l, Looper.getMainLooper()) }
        }
    }

    /** The servers being waited for are tried as soon as the network is back. */
    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                main.post { PartySession.networkBack() }
            }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(cb) }.isSuccess) network = cb
    }

    override fun onDestroy() {
        app.maparound.CrashReports.working(this, "party", false)
        network?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        network = null
        listener?.let { getSystemService(LocationManager::class.java).removeUpdates(it) }
        listener = null
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        PartySession.serviceRunning = false
        PartySession.detach()
        super.onDestroy()
    }

    /** The parties that are on: one, "Party: Hike"; several, "Parties: Hike, Club run". */
    private fun title(all: List<PartyState>): String {
        val names = all.filter { it.active }.ifEmpty { all }.mapNotNull { it.party?.name }
        return if (names.size <= 1) T.party.notificationTitle(names.firstOrNull().orEmpty()) else T.party.notificationTitleMany(names.joinToString(", "))
    }

    /** Who's there (one party: how many others; several: each one's), how it's connected, hidden, an SOS of mine. */
    private fun summary(all: List<PartyState>): String {
        val on = all.filter { it.active }.ifEmpty { all }
        val first = on.firstOrNull() ?: return T.party.summaryConnecting
        val links = listOfNotNull(
            Via.ONLINE.label.takeIf { on.any { it.online.state == TransportStatus.State.CONNECTED } },
            Via.LORA.label.takeIf { first.radio.state == TransportStatus.State.CONNECTED },
        ).ifEmpty { listOf(T.party.summaryConnecting) }.joinToString(" + ")
        val who = if (on.size == 1) T.party.others(first.members.size) else on.joinToString(" · ") { "${it.party?.name}: ${it.members.size}" }
        val sharing = if (on.any { it.sharing }) "" else " · ${T.party.hidden}"
        return "$who · $links$sharing" + if (on.any { it.mySos }) " · ${T.party.sosActiveCaps}" else ""
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        // Each time, so an existing channel takes the name in the app's language now (only that changes).
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, T.party.channelSharing, NotificationManager.IMPORTANCE_LOW).apply {
                description = T.party.channelSharingDescription
            },
        )
    }

    private fun notification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_party)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "party"
        private const val NOTIFICATION_ID = 43
    }
}
