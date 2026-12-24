package app.maparound.routing

import app.maparound.i18n.I18n
import app.maparound.i18n.T
import app.maparound.sensors.GeoFix
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Turn-by-turn navigation along a planned route: one at a time, shared by the phone screen, the
 * car screen and the background service that keeps it going with the screen off. The platform
 * feeds it position fixes ([onFix]; the same fix from several listeners counts once) and gives
 * it a voice ([speaker]).
 */
object NavigationSession {
    data class State(
        val active: Boolean = false,
        val profile: RouteProfile = RouteProfile.CAR,
        val route: RouteResult? = null,
        /** Everything announced along [route], the arrival last. */
        val maneuvers: List<Maneuver> = emptyList(),
        /** Null until the first fix. */
        val progress: Navigator.Progress? = null,
        /** A new route from here is being calculated (we left the route). */
        val rerouting: Boolean = false,
        val error: String? = null,
        /** The roads the maneuvers lead onto, by [Maneuver.index], as they are read from the maps ([roadSource]). */
        val roads: Map<Int, RoadName> = emptyMap(),
        /** The roads the maneuvers are made from (driving: for their lanes), by [Maneuver.index]. */
        val approaches: Map<Int, RoadName> = emptyMap(),
    ) {
        /** What to do at [m] for the screens, with the road it leads onto when that is known. */
        fun instruction(m: Maneuver): String = roads[m.index].let { Guidance.instruction(m, RoadNames.label(it), RoadNames.sign(it)) }

        /** The lanes before [m], those for it marked, when the maps have them and they help. */
        fun lanes(m: Maneuver): Lanes? = LaneGuide.forTurn(approaches[m.index]?.lanes, m.turn)?.takeIf { it.useful }
    }

    /** Says instructions aloud (Android: TextToSpeech). */
    interface Speaker {
        fun speak(text: String)

        /** Stops talking and lets the voice go; the next [speak] starts it again. */
        fun stop()
    }

    var speaker: Speaker? = null

    /**
     * Every instruction navigation gives, as it gives it, whether the voice is on or not: the
     * platforms show them elsewhere too (Android: a short notification for a watch to buzz with).
     */
    private val _announcements = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val announcements: SharedFlow<String> = _announcements.asSharedFlow()

    /** The user's voice setting; set by the platform. */
    var voiceOn: () -> Boolean = { true }

    /**
     * Reads the roads' names from the offline maps: asks the platform's tile service for a
     * [RoadNames.path] and gets [RoadNames.encode]'s answer (null: it can't). Null where there are no maps.
     */
    var roadSource: (suspend (path: String) -> ByteArray?)? = null

    /** Calculates new routes when we leave the route; by default the route planner's router. */
    var router: suspend (List<GeoPoint>, RouteProfile) -> RouteResult = { points, profile -> PlannerSession.router(points, profile) }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * Test drive ([TestDrive]): navigation drives itself along its route, and the GPS's fixes are
     * left out. The car turns it on (Android Auto's auto drive) and off when its session ends.
     * Navigation going on when it ends was made up, so it stops.
     */
    var testDrive: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                navigator?.let { drive(it, _state.value.progress?.alongM ?: 0.0) }
            } else {
                stop()
                driveJob?.cancel()
                driveJob = null
                _driven.value = null
            }
        }

    private val _driven = MutableStateFlow<GeoFix?>(null)

    /**
     * Where the test drive is: the car's position for the screens while [testDrive] is on, once a
     * drive has started (it stays where the drive stopped). Null otherwise.
     */
    val driven: StateFlow<GeoFix?> = _driven.asStateFlow()
    private var driveJob: Job? = null

    /** A place the route still has to go to, with its stop number (null = the destination). */
    private class Target(val point: GeoPoint, val number: Int?)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var navigator: Navigator? = null
    private var targets: List<Target> = emptyList()
    private var routeStart: GeoPoint? = null

    /** A line followed as it is ([follow]): rejoined where it's nearest, not planned again; null for a planned route. */
    private var line: List<GeoPoint>? = null

    /** Where on [line] it was last joined: what's before is behind us. */
    private var lineFrom = 0
    private var lastFix: GeoFix? = null
    private var rerouteJob: Job? = null
    private var endJob: Job? = null
    private var roadsJob: Job? = null
    private var nextRerouteAtMs = 0L
    private var offAnnounced = false
    private var run = 0

    /** Starts guidance along [route], planned through [waypoints] (the first is its start). */
    fun start(route: RouteResult, waypoints: List<GeoPoint>, profile: RouteProfile) {
        if (waypoints.size < 2 || route.points.size < 2) return
        cancelJobs()
        // A route B still being looked for would keep the router from rerouting.
        PlannerSession.stopAlternative()
        run++
        lastFix = null
        nextRerouteAtMs = 0L
        offAnnounced = false
        routeStart = waypoints.first()
        line = null
        targets = waypoints.drop(1).mapIndexed { i, p -> Target(p, if (i == waypoints.size - 2) null else i + 1) }
        install(route, waypoints.first(), profile, fromHere = false)
    }

    /**
     * Guidance along a line as it is (a recorded or imported track, or a route that can't be planned
     * again): its sharper bends ([Guidance.shapeTurns]) and the arrival are announced; away from it,
     * the way back goes to its nearest point ahead (by the router, else straight), then on along it.
     */
    fun follow(points: List<GeoPoint>, profile: RouteProfile) {
        if (points.size < 2) return
        cancelJobs()
        run++
        lastFix = null
        nextRerouteAtMs = 0L
        offAnnounced = false
        routeStart = points.first()
        line = points
        lineFrom = 0
        targets = listOf(Target(points.last(), null))
        install(lineRoute(points, emptyList(), profile), points.first(), profile, fromHere = false)
    }

    /** A route along [approach] (to the line, with the router's [turns]) then [rest] of the line. */
    private fun lineRoute(rest: List<GeoPoint>, approach: List<GeoPoint>, profile: RouteProfile, routerTurns: List<Maneuver> = emptyList()): RouteResult {
        val joinAt = (approach.size - 1).coerceAtLeast(0)
        val points = if (approach.isEmpty()) rest else approach + rest.drop(1)
        val maneuvers = routerTurns.filter { it.index < joinAt } + Guidance.shapeTurns(rest).map { it.copy(index = it.index + joinAt) }
        val stats = TrackStats.of(points)
        val seconds = when (profile) {
            RouteProfile.BIKE -> (stats.distanceM / BIKE_MPS).toLong()
            RouteProfile.CAR, RouteProfile.JEEP -> (stats.distanceM / CAR_MPS).toLong()
            else -> Geo.hikingTimeSeconds(stats.distanceM, stats.ascentM, stats.descentM)
        }
        return RouteResult(points, stats, seconds, RouteResult.Source.STRAIGHT, maneuvers)
    }

    /** Back to the line we follow: to its nearest point ahead of what's behind us, then along it. */
    private fun rejoin(fix: GeoFix, p: Navigator.Progress, l: List<GeoPoint>) {
        if (rerouteJob?.isActive == true || fix.elapsedMs < nextRerouteAtMs) return
        if (!offAnnounced) {
            offAnnounced = true
            say(T.nav.backToTheRoute)
        }
        val here = GeoPoint(fix.lat, fix.lon)
        val passed = if (p.joined) nearestIndex(l, p.onRoute, lineFrom) else lineFrom
        val join = nearestIndex(l, here, passed)
        val profile = _state.value.profile
        nextRerouteAtMs = fix.elapsedMs + REROUTE_GAP_MS
        _state.value = _state.value.copy(rerouting = true)
        val id = run
        rerouteJob = scope.launch {
            val rest = l.drop(join).ifEmpty { listOf(l.last()) }
            // The way to it by the router where it can, else straight.
            val approach = try {
                router(listOf(here, rest.first()), profile).takeIf { it.points.size >= 2 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (run != id) return@launch
            // Far from it with no way there: the line stays as it is, and is picked up on the way.
            val far = Geo.distance(here, rest.first())
            if (approach == null && far > STRAIGHT_APPROACH_MAX_M) {
                nextRerouteAtMs = (lastFix?.elapsedMs ?: fix.elapsedMs) + RETRY_AFTER_FAILURE_MS
                _state.value = _state.value.copy(rerouting = false, error = T.nav.routeIsFar(app.maparound.ui.Fmt.distance(far.toFloat())))
                return@launch
            }
            lineFrom = join
            val route = lineRoute(rest, approach?.points ?: listOf(here, rest.first()), profile, approach?.maneuvers.orEmpty())
            install(route, here, profile, fromHere = true)
        }
    }

    /** The index of [l]'s point nearest [to], from [from] on. */
    private fun nearestIndex(l: List<GeoPoint>, to: GeoPoint, from: Int): Int {
        var best = from.coerceIn(0, l.lastIndex)
        var bestD = Double.MAX_VALUE
        for (i in best..l.lastIndex) {
            val d = Geo.distance(l[i], to)
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }

    fun stop() {
        if (!_state.value.active && navigator == null) return
        cancelJobs()
        run++
        navigator = null
        targets = emptyList()
        line = null
        lastFix = null
        _state.value = State(profile = _state.value.profile)
        // A test drive halts where it was.
        _driven.value = _driven.value?.copy(speedMps = 0f)
        speaker?.stop()
    }

    /** The voice setting changed: when it went off, stop talking at once. */
    fun voiceChanged(on: Boolean) {
        if (!on) speaker?.stop()
    }

    fun onFix(fix: GeoFix) {
        val nav = navigator ?: return
        if (testDrive) return // the test drive's position, not the GPS's
        val last = lastFix
        if (last != null && fix.timeMs <= last.timeMs) return // the same fix from another listener
        if (nowMillis() - fix.timeMs > STALE_MS) return // a cached "last known" position
        lastFix = fix
        apply(nav, fix)
    }

    private fun apply(nav: Navigator, fix: GeoFix) {
        val p = nav.update(fix)
        _state.value = _state.value.copy(progress = p, error = if (p.offRoute) _state.value.error else null)
        p.speech?.let(::say)
        if (!p.offRoute) offAnnounced = false
        if (p.offRoute && !p.arrived) reroute(fix, p)
        if (p.arrived && endJob == null) {
            val id = run
            endJob = scope.launch {
                delay(END_AFTER_ARRIVAL_MS)
                if (run == id) stop()
            }
        }
    }

    /** A new route from where we are to the stops still ahead (and first to the route's start if we never got there). */
    private fun reroute(fix: GeoFix, p: Navigator.Progress) {
        line?.let { l ->
            rejoin(fix, p, l)
            return
        }
        if (rerouteJob?.isActive == true || fix.elapsedMs < nextRerouteAtMs) return
        var remaining = targets.drop(p.stopsPassed)
        val start = routeStart
        if (!p.joined && start != null && remaining.firstOrNull()?.number != 0) remaining = listOf(Target(start, 0)) + remaining
        if (remaining.isEmpty()) return
        if (!offAnnounced) {
            offAnnounced = true
            say(T.nav.recalculatingRoute)
        }
        val here = GeoPoint(fix.lat, fix.lon)
        val profile = _state.value.profile
        nextRerouteAtMs = fix.elapsedMs + REROUTE_GAP_MS
        _state.value = _state.value.copy(rerouting = true)
        val id = run
        rerouteJob = scope.launch {
            try {
                val route = router(listOf(here) + remaining.map { it.point }, profile)
                if (run != id) return@launch
                targets = remaining
                install(route, here, profile, fromHere = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (run != id) return@launch
                nextRerouteAtMs = (lastFix?.elapsedMs ?: fix.elapsedMs) + RETRY_AFTER_FAILURE_MS
                _state.value = _state.value.copy(rerouting = false, error = T.nav.couldNotRecalculate(e.message))
            }
        }
    }

    private fun install(route: RouteResult, from: GeoPoint, profile: RouteProfile, fromHere: Boolean) {
        val nav = Navigator(
            route, profile,
            waypoints = listOf(from) + targets.map { it.point },
            stopNumbers = targets.dropLast(1).map { it.number ?: 0 },
            fromHere = fromHere,
        )
        navigator = nav
        nav.road = { m -> RoadNames.spoken(_state.value.roads[m.index]) }
        nav.sign = { m -> RoadNames.sign(_state.value.roads[m.index], voice = I18n.language) }
        // Lanes are said on motorways and the like, where they're kept to for a long way.
        nav.lanes = { m ->
            val s = _state.value
            s.approaches[m.index]?.takeIf { it.highway?.removeSuffix("_link") in SAID_LANES }?.let { LaneGuide.said(s.lanes(m)) }
        }
        _state.value = State(
            active = true, profile = profile, route = route, maneuvers = nav.maneuvers,
            progress = _state.value.progress.takeIf { fromHere },
        )
        readRoads(nav)
        if (testDrive) {
            drive(nav, 0.0)
        } else if (fromHere) {
            // Straight away from the last fix, so the new route is announced without waiting for GPS.
            lastFix?.let { apply(nav, it) }
        }
    }

    /** The test drive along [nav]'s route from [fromM] metres along it, a fix a second, to its end. */
    private fun drive(nav: Navigator, fromM: Double) {
        driveJob?.cancel()
        val drive = TestDrive(nav.route, nav.profile)
        driveJob = scope.launch {
            var along = fromM
            while (navigator === nav) {
                val fix = drive.fixAt(along, nowMillis())
                _driven.value = fix
                lastFix = fix
                apply(nav, fix)
                if (along >= drive.lengthM) break
                delay(DRIVE_TICK_MS)
                along += drive.speedMps * DRIVE_TICK_MS / 1000.0
            }
        }
    }

    /**
     * The names of the roads [nav]'s maneuvers lead onto, read from the maps: the first few at
     * once (they're said first), then the rest in larger batches.
     */
    private fun readRoads(nav: Navigator) {
        roadsJob?.cancel()
        roadsJob = null
        val source = roadSource ?: return
        val drives = nav.profile.drives
        val probes = RoadNames.probes(nav.route.points, nav.maneuvers, drives)
        if (probes.isEmpty()) return
        val first = if (drives) 2 * FIRST_ROADS else FIRST_ROADS
        val batches = listOf(probes.take(first)) + probes.drop(first).chunked(ROADS_BATCH)
        roadsJob = scope.launch {
            val found = HashMap<Int, RoadName>()
            val before = HashMap<Int, RoadName>()
            for (batch in batches) {
                if (batch.isEmpty()) continue
                val bytes = try {
                    source(RoadNames.path(batch.map { it.second }))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } ?: return@launch
                if (navigator !== nav) return@launch
                val roads = RoadNames.decode(bytes)
                batch.forEachIndexed { k, (index, probe) -> roads.getOrNull(k)?.let { (if (probe.before) before else found)[index] = it } }
                _state.value = _state.value.copy(roads = found.toMap(), approaches = before.toMap())
            }
        }
    }

    private fun say(text: String) {
        _announcements.tryEmit(text)
        if (voiceOn()) speaker?.speak(text)
    }

    private fun cancelJobs() {
        rerouteJob?.cancel()
        rerouteJob = null
        roadsJob?.cancel()
        roadsJob = null
        endJob?.cancel()
        endJob = null
        driveJob?.cancel()
        driveJob = null
    }

    /** Times along a line that wasn't planned: a bike's and a car's speed, m/s. */
    private const val BIKE_MPS = 15 / 3.6
    private const val CAR_MPS = 50 / 3.6

    /** Further than this from a followed line, with no route to it: no straight line there. */
    private const val STRAIGHT_APPROACH_MAX_M = 2_000.0

    /** The roads whose lanes are said ([Navigator.lanes]): elsewhere they're only shown. */
    private val SAID_LANES = setOf("motorway", "trunk")

    /** Roads read at once for a new route, then in batches of [ROADS_BATCH]. */
    private const val FIRST_ROADS = 4
    private const val ROADS_BATCH = 24

    /** How often the test drive moves, ms. */
    private const val DRIVE_TICK_MS = 1000L

    private const val STALE_MS = 60_000L
    private const val REROUTE_GAP_MS = 15_000L
    private const val RETRY_AFTER_FAILURE_MS = 30_000L
    private const val END_AFTER_ARRIVAL_MS = 120_000L
}
