package app.maparound

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Reports of MapAround closing when nobody asked it to, for the developer; only the user sends one.
 *
 * A crash's trace is kept on the phone as it happens ([install]). From Android 11, Android's own
 * record of how the app ended adds what Google Play's reports miss or leave unexplained: a freeze
 * ("isn't responding", with Android's trace of the app's main thread), a crash in native code (the
 * map engine), and Android stopping the app while it was working ([working]: sharing in a party,
 * recording, navigating), as battery savers do. At the next start [pending] has the newest, and the
 * app offers to [send] it by the user's own email app, which shows it before it goes. Nothing leaves
 * the phone otherwise.
 */
object CrashReports {
    /**
     * Where reports go: MapAround's Google Group (once the beta testers' group), whose
     * conversations only its owner, the developer, can read; anyone may write to it.
     */
    const val TO = "maparound@googlegroups.com"

    class Report(
        /** Android stopped the app; not an error in it. */
        val stopped: Boolean,
        /** What happened, in a word or two, for the email's subject: "crashed", "froze"… */
        val headline: String,
        /** The whole report, for the developer (in English). */
        val text: String,
    )

    /** Keeps the trace of a crash, for the next start; Android's own handling (its message, Google Play's report) follows. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val file = keptFile(app)
                file.parentFile?.mkdirs()
                file.writeText(listOf(System.currentTimeMillis().toString(), version, thread.name, clip(e.stackTraceToString())).joinToString("\n"))
            }
            previous?.uncaughtException(thread, e)
        }
        working(app, null, false)
    }

    private val doing = LinkedHashSet<String>()

    /**
     * What the app is busy with in the background ([what]: "party", "recording"…, [on] or off), for
     * Android's record of how it ended (from Android 11): a report then says what it was doing, and
     * which version it was.
     */
    @Synchronized
    fun working(context: Context, what: String?, on: Boolean) {
        if (what != null) if (on) doing += what else doing -= what
        if (Build.VERSION.SDK_INT < 30) return
        val summary = (version + if (doing.isEmpty()) "" else "; " + doing.joinToString(", ")).encodeToByteArray()
        runCatching {
            context.getSystemService(ActivityManager::class.java)
                .setProcessStateSummary(summary.copyOf(minOf(summary.size, MAX_SUMMARY_BYTES)))
        }
    }

    /** The report of the newest unexpected end since the last one shown, if any (reads files: not on the main thread). */
    fun pending(context: Context): Report? {
        val now = System.currentTimeMillis()
        val since = maxOf(prefs(context).getLong(SEEN, 0L), now - MAX_AGE_MS)
        val kept = readKept(context)?.takeIf { it.time > since }
        val exits = if (Build.VERSION.SDK_INT >= 30) exits(context, since) else emptyList()
        val exit = exits.firstOrNull()
        val device = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}"
        val matched = kept != null && exit?.reason == ApplicationExitInfo.REASON_CRASH && abs(exit.time - kept.time) < MATCH_MS
        return when {
            // Android's record of the crash, with its trace as kept.
            matched -> exit!!.report(device, exits.size - 1, kept)
            // A crash Android has no record of (before Android 11), or newer than its newest.
            kept != null && (exit == null || kept.time > exit.time) -> Report(
                stopped = false,
                headline = "crashed",
                text = compose(kept.version, device, kept.time, "crashed", null, null, exits.size, kept.thread, kept.trace),
            )
            exit != null -> exit.report(device, exits.size - 1 + if (kept != null) 1 else 0, null)
            else -> null
        }
    }

    /** The report was sent or not wanted: the next start shows only newer ones. */
    fun done(context: Context) {
        prefs(context).edit().putLong(SEEN, System.currentTimeMillis()).apply()
        keptFile(context).delete()
    }

    /** By the user's email app, to [TO], which shows it before it's sent; with none, by any app they choose. */
    fun send(context: Context, report: Report) {
        val subject = "MapAround report: ${report.headline} ($version)"
        val email = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(TO))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, report.text)
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        }
        val any = Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, "To: $TO\n\n${report.text}"),
            subject,
        ).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java))) // not into MapAround
        for (intent in listOf(email, any)) {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    /** The app's page in the phone's settings, where its battery use can be let run unrestricted. */
    fun openAppSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    // ---- Android's records ----

    private class Exit(
        val time: Long,
        val reason: Int,
        val status: Int,
        val importance: Int,
        val description: String?,
        /** What [working] said then: its version and what it was doing; null from versions before reports. */
        val summary: String?,
        /** For a freeze, Android's trace of the main thread. */
        val trace: String?,
    ) {
        fun report(device: String, more: Int, kept: Kept?): Report {
            val what = what(reason, status)
            return Report(
                stopped = what.stopped,
                headline = what.headline,
                text = compose(
                    app = summary ?: "an earlier version than $version",
                    device = device,
                    time = time,
                    what = what.text,
                    where = where(importance),
                    note = description,
                    more = more,
                    thread = kept?.thread ?: if (trace != null) "main" else null,
                    trace = kept?.trace ?: trace,
                ),
            )
        }
    }

    @RequiresApi(30)
    private fun exits(context: Context, since: Long): List<Exit> {
        val all = runCatching {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 0)
        }.getOrNull() ?: return emptyList()
        return all
            .filter { it.timestamp > since && it.processName == context.packageName && worthReporting(it.reason, it.importance) }
            .sortedByDescending { it.timestamp }
            .mapIndexed { i, e ->
                Exit(
                    time = e.timestamp,
                    reason = e.reason,
                    status = e.status,
                    importance = e.importance,
                    description = e.description,
                    summary = e.processStateSummary?.decodeToString(),
                    // Only the newest is shown with its trace.
                    trace = if (i == 0 && e.reason == ApplicationExitInfo.REASON_ANR) {
                        runCatching { e.traceInputStream?.bufferedReader()?.useLines(::mainThread) }.getOrNull()
                    } else {
                        null
                    },
                )
            }
    }

    // ---- the kept crash ----

    private class Kept(val time: Long, val version: String, val thread: String, val trace: String)

    private fun keptFile(context: Context) = File(context.filesDir, "crash/last.txt")

    private fun readKept(context: Context): Kept? = runCatching {
        val lines = keptFile(context).takeIf { it.isFile }?.readLines() ?: return null
        Kept(lines[0].toLong(), lines[1], lines[2], lines.drop(3).joinToString("\n"))
    }.getOrNull()

    private fun prefs(context: Context) = context.getSharedPreferences("crash_reports", Context.MODE_PRIVATE)

    private val version get() = "MapAround ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    private const val SEEN = "seen"

    /** Older ends aren't reported (the first start of a version with reports would otherwise offer old ones). */
    private const val MAX_AGE_MS = 7 * 24 * 3_600_000L

    /** A kept crash and Android's record of it are this close in time. */
    private const val MATCH_MS = 60_000L

    /** Android keeps at most this much of [working]'s summary. */
    private const val MAX_SUMMARY_BYTES = 128

    // ---- plain Kotlin, unit-tested ----

    /** Which ends are worth a report: errors always; Android stopping the app only while it was in use or working ([importance]). */
    @SuppressLint("InlinedApi")
    internal fun worthReporting(reason: Int, importance: Int): Boolean = when (reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        -> true
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_FREEZER,
        ApplicationExitInfo.REASON_OTHER,
        -> importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE
        // Closed by the user, updated, a permission taken away, or as it asked.
        else -> false
    }

    internal class What(val headline: String, val text: String, val stopped: Boolean)

    @SuppressLint("InlinedApi")
    internal fun what(reason: Int, status: Int): What = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> What("crashed", "crashed", false)
        ApplicationExitInfo.REASON_CRASH_NATIVE -> What("crashed", "crashed in native code (signal $status)", false)
        ApplicationExitInfo.REASON_ANR -> What("froze", "froze (Android's \"isn't responding\")", false)
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> What("failed to start", "failed to start", false)
        ApplicationExitInfo.REASON_LOW_MEMORY -> What("stopped by Android", "stopped by Android: the phone was low on memory", true)
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> What("stopped by Android", "stopped by Android for using too much CPU or battery", true)
        ApplicationExitInfo.REASON_FREEZER -> What("stopped by Android", "stopped by Android while frozen in the background", true)
        ApplicationExitInfo.REASON_SIGNALED -> What("stopped by Android", "killed (signal $status), as battery savers do", true)
        else -> What("stopped by Android", "stopped by Android (reason $reason)", true)
    }

    /** Where the app was when it ended, from Android's importance then. */
    internal fun where(importance: Int): String = when {
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "on screen"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE ->
            "in the background with its notification (sharing, recording, navigating or downloading)"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visible"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "in the background, noticeably"
        else -> "in the background (importance $importance)"
    }

    /**
     * From Android's trace of a frozen app (all its threads): the main thread's stack, where it was
     * stuck; without one, the trace's start.
     */
    internal fun mainThread(lines: Sequence<String>): String? {
        val head = ArrayList<String>()
        var main: ArrayList<String>? = null
        for (line in lines) {
            when {
                main != null -> if (line.isBlank() || main.size >= MAX_STACK_LINES) break else main += line
                line.startsWith("\"main\"") -> main = arrayListOf(line)
                head.size < HEAD_LINES -> head += line
            }
        }
        return (main ?: head).joinToString("\n").ifBlank { null }?.let(::clip)
    }

    /** A long trace's start and end (where its causes are). */
    internal fun clip(trace: String): String =
        if (trace.length <= MAX_TRACE) trace else trace.take(MAX_TRACE / 2) + "\n…\n" + trace.takeLast(MAX_TRACE / 2)

    internal fun compose(
        app: String,
        device: String,
        time: Long,
        what: String,
        where: String?,
        note: String?,
        more: Int,
        thread: String?,
        trace: String?,
    ): String = buildString {
        appendLine("App: $app")
        appendLine("Phone: $device")
        appendLine("When: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(time))}")
        appendLine("What: $what")
        if (where != null) appendLine("Where: $where")
        if (!note.isNullOrBlank()) appendLine("Android's note: $note")
        if (more > 0) appendLine("Also $more earlier time${if (more == 1) "" else "s"} since the last report.")
        if (trace != null) {
            appendLine()
            if (thread != null) appendLine("Thread: $thread")
            append(trace)
        }
    }.trimEnd()

    private const val MAX_TRACE = 16_000
    private const val MAX_STACK_LINES = 300
    private const val HEAD_LINES = 60
}
