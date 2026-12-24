package app.maparound.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.Log
import androidx.car.app.CarContext
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import app.maparound.i18n.T
import app.maparound.routing.Guidance
import app.maparound.routing.LaneGuide
import app.maparound.routing.Lanes
import app.maparound.ui.Fmt
import app.maparound.i18n.DistanceUnit
import app.maparound.i18n.HeightUnit
import app.maparound.i18n.Units
import app.maparound.routing.NavigationSession
import app.maparound.routing.RoadNames
import app.maparound.routing.Turn
import app.maparound.routing.TurnGlyph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.TimeZone
import kotlin.math.roundToInt
import app.maparound.routing.Maneuver as RouteManeuver

/**
 * Turn-by-turn on the car: the maneuver card and arrival estimate on the map template, and the
 * trip for the car's own displays (cluster, head-up). Tells Android Auto when navigation starts
 * and ends; stopping it from the car (or another navigation app taking over) stops ours.
 */
class CarNavigation(private val carContext: CarContext, lifecycle: Lifecycle) : DefaultLifecycleObserver {
    private val manager = carContext.getCarService(NavigationManager::class.java)
    private var scope: CoroutineScope? = null
    private var navigating = false
    private var tripSentAt = 0L
    private val icons = HashMap<Pair<Turn, Int>, CarIcon>()
    private val laneIcons = HashMap<Lanes, CarIcon>()

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        manager.setNavigationManagerCallback(object : NavigationManagerCallback {
            override fun onStopNavigation() = NavigationSession.stop()

            // Android Auto's test drive (quality guideline NF-7, how its reviewers try navigation):
            // from now on guidance drives along the route by itself, until this car session ends.
            override fun onAutoDriveEnabled() {
                Log.i(TAG, "Car: test drive on")
                NavigationSession.testDrive = true
            }
        })
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            NavigationSession.state.collect { state ->
                if (state.active && !navigating) {
                    navigating = tellCar("navigationStarted") { manager.navigationStarted() }
                } else if (!state.active) {
                    lastStartTry = 0L // a new start tells the car at once
                    if (navigating) {
                        navigating = false
                        tellCar("navigationEnded") { manager.navigationEnded() }
                    }
                }
                if (state.active && navigating) sendTrip(state)
            }
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        scope?.cancel()
        scope = null
        if (navigating) {
            navigating = false
            tellCar("navigationEnded") { manager.navigationEnded() }
        }
        runCatching { manager.clearNavigationManagerCallback() }
        // The test drive ends with the car session (navigation it drove stops).
        NavigationSession.testDrive = false
    }

    private var lastStartTry = 0L

    /**
     * A call to the car that may fail: Android Auto gone (the car unplugged, the session not yet
     * closed) or not ready. Navigation goes on on the phone either way: tapping Start crashed the
     * app here (HostException out of the state collector, inside the tap). Telling the car that
     * navigation started is tried again, every [RETRY_MS] at most, until it takes.
     */
    private fun tellCar(what: String, call: () -> Unit): Boolean {
        if (what == "navigationStarted") {
            val now = System.currentTimeMillis()
            if (now - lastStartTry < RETRY_MS) return false
            lastStartTry = now
        }
        return runCatching(call)
            .onFailure { Log.w(TAG, "Car: $what failed", it) }
            .isSuccess
    }

    /** What the map template shows above the map while navigating. */
    fun info(state: NavigationSession.State): NavigationTemplate.NavigationInfo {
        val p = state.progress
        val next = p?.next ?: state.maneuvers.firstOrNull()
        return when {
            state.rerouting || next == null -> RoutingInfo.Builder().setLoading(true).build()
            p?.arrived == true -> MessageInfo.Builder(T.nav.youHaveArrived).setImage(icon(Turn.ARRIVE, 0)).build()
            p?.offRoute == true -> MessageInfo.Builder(T.nav.offRoute)
                .setText(state.error ?: T.nav.offRouteBy(Fmt.distance(Guidance.rounded(p.offsetM).toFloat())))
                .build()
            else -> RoutingInfo.Builder()
                .setCurrentStep(step(next, state, lanes = (p?.distanceToNextM ?: 0.0) <= LANES_SHOWN_M), distance(p?.distanceToNextM ?: 0.0))
                .apply { p?.then?.let { setNextStep(step(it, state)) } }
                .build()
        }
    }

    /** Distance and time to the destination, or null when there is nothing to estimate. */
    fun estimate(state: NavigationSession.State): TravelEstimate? {
        val p = state.progress ?: return null
        if (p.arrived) return null
        val seconds = p.remainingS
        val arrival = System.currentTimeMillis() + (seconds ?: 0L) * 1000
        return TravelEstimate.Builder(distance(p.remainingM), DateTimeWithZone.create(arrival, TimeZone.getDefault()))
            .setRemainingTimeSeconds(seconds ?: TravelEstimate.REMAINING_TIME_UNKNOWN)
            .build()
    }

    /** The trip for the car's own displays, at most once a second (hosts throttle more often). */
    private fun sendTrip(state: NavigationSession.State) {
        val now = System.currentTimeMillis()
        if (now - tripSentAt < 1000) return
        tripSentAt = now
        val p = state.progress
        val next = p?.next
        val estimate = estimate(state)
        val trip = if (state.rerouting || p == null || next == null || estimate == null) {
            Trip.Builder().setLoading(true).build()
        } else {
            val stepEstimate = TravelEstimate.Builder(
                distance(p.distanceToNextM),
                DateTimeWithZone.create(now + timeTo(p.distanceToNextM, p.remainingM, p.remainingS) * 1000, TimeZone.getDefault()),
            ).build()
            Trip.Builder()
                .addStep(step(next, state), stepEstimate)
                .addDestination(Destination.Builder().setName(T.nav.destination).build(), estimate)
                .build()
        }
        runCatching { manager.updateTrip(trip) }
    }

    private fun timeTo(distanceM: Double, remainingM: Double, remainingS: Long?): Long =
        if (remainingS == null || remainingM <= 0) 0 else (remainingS * (distanceM / remainingM)).toLong()

    /**
     * A maneuver for the car, with the road it leads onto (also on its own, for the car's
     * displays) and, with [lanes], the lanes before it where the maps have them.
     */
    private fun step(m: RouteManeuver, state: NavigationSession.State, lanes: Boolean = false): Step =
        Step.Builder(state.instruction(m)).setManeuver(maneuver(m))
            .apply { RoadNames.label(state.roads[m.index])?.let { setRoad(it) } }
            .apply {
                val l = state.lanes(m)?.takeIf { lanes } ?: return@apply
                for (lane in l.lanes) {
                    val b = Lane.Builder()
                    for (d in lane.directions) b.addDirection(LaneDirection.create(laneShape(d), lane.take))
                    addLane(b.build())
                }
                setLanesImage(lanesIcon(l))
            }
            .build()

    private fun laneShape(direction: String): Int = when (LaneGuide.turnOf(direction)) {
        Turn.SLIGHT_LEFT -> LaneDirection.SHAPE_SLIGHT_LEFT
        Turn.LEFT -> LaneDirection.SHAPE_NORMAL_LEFT
        Turn.SHARP_LEFT -> LaneDirection.SHAPE_SHARP_LEFT
        Turn.SLIGHT_RIGHT -> LaneDirection.SHAPE_SLIGHT_RIGHT
        Turn.RIGHT -> LaneDirection.SHAPE_NORMAL_RIGHT
        Turn.SHARP_RIGHT -> LaneDirection.SHAPE_SHARP_RIGHT
        Turn.U_TURN_LEFT -> LaneDirection.SHAPE_U_TURN_LEFT
        else -> LaneDirection.SHAPE_STRAIGHT
    }

    /** The lanes drawn side by side, left to right, those for the turn white and the others faint. */
    private fun lanesIcon(l: Lanes): CarIcon = laneIcons[l] ?: run {
        val size = 96
        val bmp = Bitmap.createBitmap(size * l.lanes.size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        for ((i, lane) in l.lanes.withIndex()) {
            for (d in lane.directions) {
                drawGlyph(canvas, TurnGlyph.of(LaneGuide.turnOf(d), 0), i * size + size * 0.1f, size * 0.1f, size * 0.8f, if (lane.take) 255 else 90)
            }
        }
        if (laneIcons.size > 32) laneIcons.clear()
        CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build().also { laneIcons[l] = it }
    }

    private fun maneuver(m: RouteManeuver): Maneuver {
        val type = when (m.turn) {
            Turn.STRAIGHT -> Maneuver.TYPE_STRAIGHT
            Turn.SLIGHT_LEFT -> Maneuver.TYPE_TURN_SLIGHT_LEFT
            Turn.LEFT -> Maneuver.TYPE_TURN_NORMAL_LEFT
            Turn.SHARP_LEFT -> Maneuver.TYPE_TURN_SHARP_LEFT
            Turn.SLIGHT_RIGHT -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
            Turn.RIGHT -> Maneuver.TYPE_TURN_NORMAL_RIGHT
            Turn.SHARP_RIGHT -> Maneuver.TYPE_TURN_SHARP_RIGHT
            Turn.KEEP_LEFT -> Maneuver.TYPE_KEEP_LEFT
            Turn.KEEP_RIGHT -> Maneuver.TYPE_KEEP_RIGHT
            Turn.EXIT_LEFT -> Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT
            Turn.EXIT_RIGHT -> Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT
            Turn.U_TURN_LEFT -> Maneuver.TYPE_U_TURN_LEFT
            Turn.U_TURN_RIGHT -> Maneuver.TYPE_U_TURN_RIGHT
            Turn.ROUNDABOUT -> if (m.exit > 0) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW else Maneuver.TYPE_STRAIGHT
            Turn.ROUNDABOUT_CW -> if (m.exit > 0) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW else Maneuver.TYPE_STRAIGHT
            Turn.STOP -> Maneuver.TYPE_DESTINATION_STRAIGHT
            Turn.ARRIVE -> Maneuver.TYPE_DESTINATION
        }
        val b = Maneuver.Builder(type).setIcon(icon(m.turn, m.exit))
        if (type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW || type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW) {
            b.setRoundaboutExitNumber(m.exit)
        }
        return b.build()
    }

    /** The phone's arrow shapes, drawn white for the car's maneuver card. */
    fun icon(turn: Turn, exit: Int): CarIcon = icons.getOrPut(turn to exit) {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawGlyph(Canvas(bmp), TurnGlyph.of(turn, exit), 0f, 0f, size.toFloat(), 255)
        CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build()
    }

    /** [glyph] in white ([alpha] 0–255), in the square at [x], [y] of side [size]. */
    private fun drawGlyph(canvas: Canvas, glyph: TurnGlyph, x: Float, y: Float, size: Float, alpha: Int) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            this.alpha = alpha
            style = Paint.Style.STROKE
            strokeWidth = TurnGlyph.STROKE * size
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            this.alpha = alpha
            style = Paint.Style.FILL
        }
        fun path(points: List<TurnGlyph.Pt>, close: Boolean) = Path().apply {
            points.forEachIndexed { i, p -> if (i == 0) moveTo(x + p.x * size, y + p.y * size) else lineTo(x + p.x * size, y + p.y * size) }
            if (close) close()
        }
        glyph.lines.forEach { canvas.drawPath(path(it, false), stroke) }
        glyph.heads.forEach { canvas.drawPath(path(it, true), fill) }
        glyph.rings.forEach { canvas.drawCircle(x + it.center.x * size, y + it.center.y * size, it.radius * size, if (it.filled) fill else stroke) }
    }

    /** For the car screen, in the units chosen ([Units]). */
    private fun distance(m: Double): Distance {
        val r = Guidance.rounded(m)
        val u = Units.current
        return when (u.distance) {
            DistanceUnit.METRIC -> when {
                r < 1000 -> Distance.create(r, Distance.UNIT_METERS)
                r < 10_000 -> Distance.create(r / 1000, Distance.UNIT_KILOMETERS_P1)
                else -> Distance.create((r / 1000).roundToInt().toDouble(), Distance.UNIT_KILOMETERS)
            }
            // Android Auto has no nautical miles: miles then (a car rarely goes by sea).
            else -> when {
                r < Fmt.MILE_M / 10 && u.height == HeightUnit.FT -> Distance.create((r / Fmt.FOOT_M).roundToInt().toDouble(), Distance.UNIT_FEET)
                r < Fmt.MILE_M / 10 -> Distance.create(r, Distance.UNIT_METERS)
                r < 10 * Fmt.MILE_M -> Distance.create(r / Fmt.MILE_M, Distance.UNIT_MILES_P1)
                else -> Distance.create((r / Fmt.MILE_M).roundToInt().toDouble(), Distance.UNIT_MILES)
            }
        }
    }

    private companion object {
        const val TAG = "CarNavigation"
        const val RETRY_MS = 10_000L

        /** How near the next turn its lanes are shown, metres (as on the phone). */
        const val LANES_SHOWN_M = 2000.0
    }
}
