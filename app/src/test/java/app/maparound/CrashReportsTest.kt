package app.maparound

import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportsTest {
    @Test
    fun errorsAreAlwaysReported() {
        for (reason in listOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)) {
            assertTrue(CrashReports.worthReporting(reason, IMPORTANCE_CACHED))
            assertFalse(CrashReports.what(reason, 0).stopped)
        }
    }

    @Test
    fun androidStoppingTheAppIsReportedOnlyWhileItWasInUseOrWorking() {
        // Sharing, recording, navigating: its notification shows (a foreground service).
        assertTrue(CrashReports.worthReporting(ApplicationExitInfo.REASON_LOW_MEMORY, IMPORTANCE_FOREGROUND_SERVICE))
        assertTrue(CrashReports.worthReporting(ApplicationExitInfo.REASON_SIGNALED, IMPORTANCE_FOREGROUND))
        assertTrue(CrashReports.what(ApplicationExitInfo.REASON_LOW_MEMORY, 0).stopped)
        // Idle in the background: Android frees its memory every day.
        assertFalse(CrashReports.worthReporting(ApplicationExitInfo.REASON_LOW_MEMORY, IMPORTANCE_CACHED))
        assertFalse(CrashReports.worthReporting(ApplicationExitInfo.REASON_OTHER, IMPORTANCE_CACHED))
    }

    @Test
    fun whatTheUserOrTheAppDidIsntReported() {
        for (reason in listOf(
            ApplicationExitInfo.REASON_USER_REQUESTED,
            ApplicationExitInfo.REASON_USER_STOPPED,
            ApplicationExitInfo.REASON_EXIT_SELF,
            ApplicationExitInfo.REASON_PERMISSION_CHANGE,
            ApplicationExitInfo.REASON_PACKAGE_UPDATED,
        )) assertFalse(CrashReports.worthReporting(reason, IMPORTANCE_FOREGROUND))
    }

    @Test
    fun aNativeCrashSaysItsSignal() {
        assertEquals("crashed in native code (signal 11)", CrashReports.what(ApplicationExitInfo.REASON_CRASH_NATIVE, 11).text)
    }

    @Test
    fun aFreezesTraceIsItsMainThread() {
        val trace = """
            ----- pid 4242 at 2026-12-12 21:58:03.120 -----
            Cmd line: app.maparound
            Build fingerprint: 'OnePlus/CPH2653/OP5D0DL1:17/...'

            DALVIK THREADS (40):
            "Signal Catcher" daemon prio=10 tid=7 Runnable
              | group="system" sCount=0 ucsCount=0 flags=0 obj=0x13340290 self=0xb400007
              native: #00 pc 000000000052ac4c  /apex/com.android.art/lib64/libart.so

            "main" prio=5 tid=1 Waiting
              | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72a1e3f8 self=0xb400007
              at java.lang.Object.wait(Native method)
              - waiting on <0x0a1b2c3d> (a org.maplibre.android.maps.renderer.surfaceview.MapLibreSurfaceView${'$'}RenderThread)
              at org.maplibre.android.maps.renderer.surfaceview.MapLibreSurfaceView${'$'}RenderThread.onWindowResize(MapLibreSurfaceView.java:432)
              at android.view.SurfaceView.updateSurface(SurfaceView.java:1300)

            "RenderThread" prio=7 tid=20 Native
              at nothing.we.need(Here.java:1)
        """.trimIndent()
        val main = CrashReports.mainThread(trace.lineSequence())!!
        assertTrue(main.startsWith("\"main\" prio=5 tid=1 Waiting"))
        assertTrue("onWindowResize" in main)
        assertFalse("Signal Catcher" in main)
        assertFalse("RenderThread\" prio" in main)
    }

    @Test
    fun withoutAMainThreadTheTracesStartIsKept() {
        assertEquals("----- pid 1 -----\nCmd line: app.maparound", CrashReports.mainThread(sequenceOf("----- pid 1 -----", "Cmd line: app.maparound")))
        assertNull(CrashReports.mainThread(emptySequence()))
    }

    @Test
    fun aLongTraceKeepsItsStartAndItsCause() {
        val trace = "java.lang.IllegalStateException: top\n" + "\tat a.b.C.d(C.kt:1)\n".repeat(5000) + "Caused by: java.io.IOException: the cause"
        val clipped = CrashReports.clip(trace)
        assertTrue(clipped.length < 17_000)
        assertTrue(clipped.startsWith("java.lang.IllegalStateException: top"))
        assertTrue(clipped.endsWith("Caused by: java.io.IOException: the cause"))
        assertEquals("short", CrashReports.clip("short"))
    }

    @Test
    fun theReportSaysWhatWhenAndWhere() {
        val text = CrashReports.compose(
            app = "MapAround 1.1.2 (19); party",
            device = "Android 17 (API 37) · OnePlus CPH2653",
            time = 0L,
            what = "crashed",
            where = "on screen",
            note = "crash",
            more = 2,
            thread = "main",
            trace = "java.lang.IllegalArgumentException: maxHeight(-3)\n\tat a.b.C.d(C.kt:1)",
        )
        val lines = text.lines()
        assertEquals("App: MapAround 1.1.2 (19); party", lines[0])
        assertEquals("Phone: Android 17 (API 37) · OnePlus CPH2653", lines[1])
        assertTrue(lines[2].startsWith("When: 19"))
        assertTrue("What: crashed" in lines)
        assertTrue("Where: on screen" in lines)
        assertTrue("Also 2 earlier times since the last report." in lines)
        assertTrue(text.endsWith("Thread: main\njava.lang.IllegalArgumentException: maxHeight(-3)\n\tat a.b.C.d(C.kt:1)"))
    }
}
