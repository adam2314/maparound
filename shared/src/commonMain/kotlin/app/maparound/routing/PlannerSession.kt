package app.maparound.routing

import app.maparound.i18n.T
import app.maparound.tracks.SavedTrack
import app.maparound.tracks.Track
import app.maparound.tracks.TrackKind
import app.maparound.tracks.TrackRepository
import app.maparound.shared.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The route being planned on the map. Lives outside the UI so it survives tab switches;
 * recalculates shortly after every change.
 */
object PlannerSession {
    data class State(
        val active: Boolean = false,
        val profile: RouteProfile = RouteProfile.HIKE,
        val waypoints: List<GeoPoint> = emptyList(),
        val route: RouteResult? = null,
        val busy: Boolean = false,
        val error: String? = null,
        /** While a stop is dragged: the line to draw instead of the route (straight to the stop). */
        val preview: List<GeoPoint>? = null,
        /** The saved route being edited ([editSaved]), which saving writes over; null for a new one. */
        val editing: Editing? = null,
        /** Route B: another way there, found after [route] when it's worth offering ([Alternatives.worth]). */
        val alternative: Alternative? = null,
    )

    /**
     * Route B: [route], the road it goes by where it leaves the route ([via]), and the road the
     * route goes by there ([otherVia], B's via once they're swapped). Both null while read, or
     * when the maps don't say.
     */
    data class Alternative(val route: RouteResult, val via: RoadName? = null, val otherVia: RoadName? = null)

    /** A saved route being edited: its file ([SavedTrack.id]), its name and when it was made. */
    data class Editing(val id: String, val name: String, val created: Long)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Calculates a route; set by the platform at start-up (Android: offline BRouter, else online). */
    var router: suspend (List<GeoPoint>, RouteProfile) -> RouteResult = { _, _ -> throw RoutingException(T.nav.noRouter) }

    /**
     * Calculates route B, the router's alternative [n] (1 to 3: BRouter's `alternativeidx`); set by
     * the platform at start-up. Null: no route B. It may be stopped (cancelled) part-way.
     */
    var alternativeRouter: (suspend (List<GeoPoint>, RouteProfile, n: Int) -> RouteResult)? = null

    /** Where saved routes go; set by the platform at start-up. */
    var library: TrackRepository? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var alternativeJob: Job? = null
    private val undo = ArrayList<List<GeoPoint>>()

    /** The stop being dragged, if any, and what it needs (see [grab]). */
    private class Drag(
        val grab: RouteEdit.Grab,
        val finger: GeoPoint,
        val stops: List<GeoPoint>,
        val line: List<GeoPoint>,
        val stopIndices: List<Int>,
        val metresPerDp: Double,
    )
    private var drag: Drag? = null

    fun open() {
        _state.value = _state.value.copy(active = true)
    }

    fun close() {
        job?.cancel()
        alternativeJob?.cancel()
        undo.clear()
        drag = null
        _state.value = State(profile = _state.value.profile)
    }

    /** Opens the planner with a route someone shared (BRouter-Web / Google directions link). */
    fun load(points: List<GeoPoint>, profile: RouteProfile?) {
        job?.cancel()
        alternativeJob?.cancel()
        undo.clear()
        drag = null
        _state.value = State(active = true, profile = profile ?: _state.value.profile, waypoints = points)
        recompute()
    }

    /**
     * Opens a saved route to change: its stops and way of travel, and its line as it was saved
     * until a stop or the way changes (then it's calculated again). Saving writes over it, or makes
     * a new one ([save]). Only routes saved with their stops ([Track.waypoints]) can be.
     */
    fun editSaved(saved: SavedTrack) {
        val t = saved.track
        if (t.waypoints.size < 2) return
        job?.cancel()
        alternativeJob?.cancel()
        undo.clear()
        drag = null
        val profile = t.profile ?: if (t.kind == TrackKind.DRAWN) RouteProfile.LINE else RouteProfile.HIKE
        val stats = t.stats
        val duration = if (profile == RouteProfile.HIKE || profile == RouteProfile.LINE) Geo.hikingTimeSeconds(stats.distanceM, stats.ascentM, stats.descentM) else null
        _state.value = State(
            active = true, profile = profile, waypoints = t.waypoints,
            route = RouteResult(t.points, stats, duration, RouteResult.Source.SAVED),
            editing = Editing(saved.id, t.name, t.created),
        )
    }

    /** The current route as a track (for saving or sharing), or null while there is none. */
    fun currentTrack(name: String): Track? {
        val s = _state.value
        val route = s.route ?: return null
        val kind = if (s.profile == RouteProfile.LINE) TrackKind.DRAWN else TrackKind.PLANNED
        return Track(name, kind, route.points, nowMillis(), s.profile, s.waypoints)
    }

    fun setProfile(profile: RouteProfile) {
        if (profile == _state.value.profile) return
        _state.value = _state.value.copy(profile = profile)
        recompute()
    }

    fun add(p: GeoPoint) = edit(_state.value.waypoints + p)

    fun removeAt(index: Int) = edit(_state.value.waypoints.filterIndexed { i, _ -> i != index })

    fun reverse() = edit(_state.value.waypoints.reversed())

    fun clear() = edit(emptyList())

    /**
     * A long press at [p]: picks up the stop there, or a new stop on the route line, to move with
     * [drag] and put down with [drop]. False when there is nothing there to pick up.
     * [metresPerDp] is the map's scale, for how near the finger has to be.
     */
    fun grab(p: GeoPoint, metresPerDp: Double): Boolean {
        val s = _state.value
        if (!s.active) return false
        // What's drawn: the route, or straight lines in Line mode before it's calculated.
        val drawn = s.route?.points ?: if (s.profile == RouteProfile.LINE) s.waypoints else emptyList()
        val grab = RouteEdit.grab(p, s.waypoints, drawn, metresPerDp) ?: return false
        // Without a route (one stop, or routing failed) the preview joins the stops directly.
        val line = if (drawn.size >= 2) drawn else s.waypoints
        val indices = if (drawn.size >= 2) Guidance.stopIndices(drawn, s.waypoints) else s.waypoints.indices.toList()
        drag = Drag(grab, p, s.waypoints, line, indices, metresPerDp)
        show(grab.at)
        return true
    }

    /** The finger holding a picked-up stop moved to [p]. */
    fun drag(p: GeoPoint) {
        val d = drag ?: return
        show(follow(d, p))
    }

    /** The finger was lifted at [p]: the stop stays there and the route is calculated again. */
    fun drop(p: GeoPoint) {
        val d = drag ?: return
        drag = null
        val at = follow(d, p)
        val moved = Geo.distance(at, d.grab.at) > MOVE_SLOP_DP * d.metresPerDp
        if (d.grab.inserted || moved) {
            edit(RouteEdit.place(d.stops, d.grab, at), before = d.stops)
        } else {
            _state.value = _state.value.copy(waypoints = d.stops, preview = null) // just a long press on a stop
        }
    }

    /** Where the stop is with the finger at [p]: it keeps the offset it had from the finger when picked up. */
    private fun follow(d: Drag, p: GeoPoint) =
        GeoPoint(d.grab.at.lat + (p.lat - d.finger.lat), d.grab.at.lon + (p.lon - d.finger.lon))

    private fun show(at: GeoPoint) {
        val d = drag ?: return
        _state.value = _state.value.copy(
            waypoints = RouteEdit.place(d.stops, d.grab, at),
            preview = RouteEdit.preview(d.line, d.stopIndices, d.grab, at),
        )
    }

    /** Route B becomes the route, and the route route B. */
    fun useAlternative() {
        val s = _state.value
        val b = s.alternative ?: return
        val a = s.route ?: return
        if (s.busy || s.preview != null) return
        _state.value = s.copy(route = b.route, alternative = Alternative(a, b.otherVia, b.via))
    }

    /** No more looking for route B (navigation started: the router is wanted for it). */
    fun stopAlternative() {
        alternativeJob?.cancel()
    }

    fun undo() {
        val previous = undo.removeLastOrNull() ?: return
        drag = null
        _state.value = _state.value.copy(waypoints = previous, preview = null)
        recompute()
    }

    val canUndo: Boolean get() = undo.isNotEmpty()

    /**
     * Saves the planned route to the library (and shows it on the map): a saved route being edited
     * over itself (its file, its place in the list), unless [asNew].
     */
    fun save(name: String, asNew: Boolean = false): SavedTrack? {
        val track = currentTrack(name) ?: return null
        val editing = _state.value.editing
        return if (editing != null && !asNew) library?.replace(editing.id, track.copy(created = editing.created))
        else library?.save(track)
    }

    private fun edit(waypoints: List<GeoPoint>, before: List<GeoPoint> = _state.value.waypoints) {
        drag = null
        undo += before
        if (undo.size > 50) undo.removeAt(0)
        _state.value = _state.value.copy(waypoints = waypoints, preview = null)
        recompute()
    }

    /** A stop dragged less than this (in dp) stays where it was. */
    private const val MOVE_SLOP_DP = 4.0

    private fun recompute() {
        job?.cancel()
        alternativeJob?.cancel()
        val s = _state.value
        if (s.waypoints.size < 2) {
            _state.value = s.copy(route = null, alternative = null, busy = false, error = null)
            return
        }
        _state.value = s.copy(busy = true, error = null, alternative = null)
        job = scope.launch {
            delay(200) // let quick successive taps settle
            try {
                val started = nowMillis()
                val route = router(s.waypoints, s.profile)
                _state.value = _state.value.copy(route = route, busy = false, error = null)
                val took = nowMillis() - started
                alternativeJob = scope.launch { findAlternative(s.waypoints, s.profile, route, took) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RoutingException) {
                _state.value = _state.value.copy(route = null, busy = false, error = e.message)
            } catch (e: Exception) {
                _state.value = _state.value.copy(route = null, busy = false, error = T.nav.routingFailed(e.message))
            }
        }
    }

    /** Route A took longer than this: alternative 2 (as long as three routes) isn't tried. */
    private const val SLOW_ROUTE_MS = 4_000L

    /**
     * Route B for [a], after it's shown: BRouter's first alternative, or its second when the
     * first is almost the same way or much slower; none when neither is worth offering. Then the
     * roads they go by where they part, read from the maps.
     */
    private suspend fun findAlternative(waypoints: List<GeoPoint>, profile: RouteProfile, a: RouteResult, tookMs: Long) {
        val find = alternativeRouter ?: return
        if (profile == RouteProfile.LINE || a.source == RouteResult.Source.STRAIGHT || a.source == RouteResult.Source.SAVED) return
        for (n in 1..2) {
            if (n == 2 && tookMs > SLOW_ROUTE_MS) return
            val b = try {
                find(waypoints, profile, n)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return
            }
            if (!Alternatives.worth(a, b)) continue
            _state.value = _state.value.copy(alternative = Alternative(b))
            val source = NavigationSession.roadSource
            val (viaB, viaA) = try {
                Alternatives.via(a.points, b.points, source) to Alternatives.via(b.points, a.points, source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return
            }
            // Swapped meanwhile, or not.
            val now = _state.value
            _state.value = when {
                now.route === a && now.alternative?.route === b -> now.copy(alternative = Alternative(b, viaB, viaA))
                now.route === b && now.alternative?.route === a -> now.copy(alternative = Alternative(a, viaA, viaB))
                else -> now
            }
            return
        }
    }
}
