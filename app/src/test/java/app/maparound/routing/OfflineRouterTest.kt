package app.maparound.routing

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** BRouter runs on Android only (until phase 6), so this test stays with the app. */
class OfflineRouterTest {

    /** Runs only when BRouter data is available: set BROUTER_SEGMENTS to a folder with E35_N30.rd5. */
    @Test
    fun offlineRouteInTheJerusalemHills() {
        val segments = System.getenv("BROUTER_SEGMENTS")?.let(::File)
        assumeTrue(segments != null && File(segments, "E35_N30.rd5").isFile)
        val router = OfflineRouter(segments!!, File("src/main/assets/brouter/profiles2"))
        val start = GeoPoint(31.7681, 35.1584) // Ein Karem
        val end = GeoPoint(31.7731, 35.1251)   // Sataf
        for (profile in listOf(RouteProfile.HIKE, RouteProfile.BIKE, RouteProfile.CAR)) {
            val r = router.route(listOf(start, end), profile)
            println("$profile: ${r.points.size} pts, ${r.stats.distanceM.toInt()} m, +${r.stats.ascentM?.toInt()} m, ${r.durationS} s, ${r.maneuvers.size} turns")
            assertTrue("$profile route is longer than the straight line", r.stats.distanceM > Geo.distance(start, end))
            assertTrue("$profile route has elevation", r.points.any { it.ele != null })
            assertNotNull(r.durationS)
            // Winding hill roads and paths: navigation needs BRouter's turn hints, on the route.
            assertTrue("$profile route has turn hints", r.maneuvers.isNotEmpty())
            assertTrue(r.maneuvers.all { it.index in r.points.indices })
        }
    }

    /** Route B: BRouter's alternative goes another way; a route being found stops when asked. */
    @Test
    fun alternativeAndStop() {
        val segments = System.getenv("BROUTER_SEGMENTS")?.let(::File)
        assumeTrue(segments != null && File(segments, "E35_N30.rd5").isFile)
        val router = OfflineRouter(segments!!, File("src/main/assets/brouter/profiles2"))
        val start = GeoPoint(31.7889, 35.2033) // Jerusalem
        val end = GeoPoint(32.1056, 35.1700)   // Ariel
        for (profile in listOf(RouteProfile.CAR, RouteProfile.HIKE)) {
            var t = System.currentTimeMillis()
            val a = router.route(listOf(start, end), profile)
            val ta = System.currentTimeMillis() - t
            t = System.currentTimeMillis()
            val b = router.route(listOf(start, end), profile, alternative = 1)
            val tb = System.currentTimeMillis() - t
            val shared = Alternatives.shared(a.points, b.points)
            println(
                "$profile A: ${a.stats.distanceM.toInt()} m ${a.durationS} s in $ta ms; " +
                    "B: ${b.stats.distanceM.toInt()} m ${b.durationS} s in $tb ms; shared ${"%.2f".format(shared)}, worth ${Alternatives.worth(a, b)}",
            )
            assertTrue("$profile: B goes another way", shared < 0.95)
            assertTrue(b.maneuvers.isNotEmpty())
        }
        // Stopped from another thread: it ends soon, without a route.
        val stop = OfflineRouter.Stop()
        val far = GeoPoint(33.2075, 35.5697) // Kiryat Shmona
        val started = System.currentTimeMillis()
        Thread { Thread.sleep(150); stop.stop() }.start()
        val thrown = runCatching { router.route(listOf(start, far), RouteProfile.HIKE, alternative = 2, stop = stop) }.exceptionOrNull()
        val took = System.currentTimeMillis() - started
        println("stopped after $took ms: $thrown")
        assertTrue("$thrown", thrown is OfflineRouter.StoppedException)
        assertTrue("took $took ms", took < 3_000)
        // Stopped before it starts: at once.
        assertTrue(runCatching { router.route(listOf(start, end), RouteProfile.CAR, stop = stop) }.exceptionOrNull() is OfflineRouter.StoppedException)
    }
}
