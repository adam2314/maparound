package app.maparound.three

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewGroup
import android.widget.FrameLayout
import app.maparound.i18n.T
import app.maparound.ui.Scene3DControl
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan
import kotlin.math.sqrt

/** What one frame showed, for the names drawn over it. */
class FrameState(
    /** The eye, ECEF metres. */
    val eye: Vec3,
    /** View × projection with the eye at the origin. */
    val viewProj: FloatArray,
    val exaggeration: Float,
    val width: Int,
    val height: Int,
    /** Height of the eye above the ellipsoid, and its distance to the target. */
    val altitude: Double,
    val targetDistance: Double,
    /** Tiles whose names to show. */
    val labelTiles: List<TileId>,
)

/**
 * The 3D map on the whole globe (OpenGL ES 3): terrain tiles with the map draped on them, loaded
 * around the camera as you move, detailed nearby and coarse in the distance, buildings close up,
 * a sky with haze, and names standing up over it all ([LabelOverlay]). Zoom out far enough and it's
 * the planet in space. One finger pans (and flings), pinch zooms, two fingers twist to turn and
 * slide up/down to tilt; double-tap zooms in.
 */
/** What the 3D view's first frames show: the tiles of the view straight down and of the one it turns to. */
class IntroPlan(val down: TileSelection, val ahead: TileSelection)

/**
 * Starts loading what the 3D view will show first, before there's a view: the tiles, buildings and
 * names of [start] and of the view straight down over it (where the intro starts), for a view of
 * [aspect] (width / height). [introReady] says when it can be shown.
 */
fun TerrainEngine.prepareIntro(start: Camera3D, aspect: Float, exaggeration: Float, buildingsOn: Boolean): IntroPlan {
    val down = Renderer3D.introWishes(this, start.copy(yaw = 0f, pitch = Scene3DView.STRAIGHT_DOWN), exaggeration, aspect, buildingsOn)
    val ahead = Renderer3D.introWishes(this, start, exaggeration, aspect, buildingsOn)
    // What decides how the first frames look loads first (not coarse first, as frames ask): the
    // tiles straight down, then the turned view's tiles one level coarser than its finest, then
    // its finest, then the rest (each group nearest first).
    val order = HashMap<TileId, Double>()
    fun put(t: TileId, group: Int, wishes: Map<TileId, Double>) {
        val near = (wishes[t] ?: return) - t.z * 1e9 // the distance part of a frame's priority
        order[t] = minOf(order[t] ?: Double.MAX_VALUE, group * 1e12 + near)
    }
    for ((t, _) in down.tiles + ahead.tiles) put(t, 3, if (t in down.tiles) down.tiles else ahead.tiles)
    for (t in down.sel.leaves) put(t, 0, down.tiles)
    for (t in ahead.sel.leaves) t.parent?.takeIf { it in ahead.sel.nodes }?.let { put(it, 1, ahead.tiles) }
    for (t in ahead.sel.leaves) put(t, 2, ahead.tiles)
    want(order, order, down.buildings + ahead.buildings, down.labels + ahead.labels)
    return IntroPlan(down.sel, ahead.sel)
}

/**
 * Whether the first frames can be shown well: straight down (what replaces the 2D map) all in,
 * and the view it turns to without holes, nowhere coarser than one zoom level less than its own
 * (twice as soft at most, sharpening in place as the finer tile comes, without fading in).
 */
fun TerrainEngine.introCovered(plan: IntroPlan): Boolean = covered(plan.down, 0, 0.0) && covered(plan.ahead, 1, 0.0)

/** [introCovered], and nearly all of the turned view's finest tiles in. */
fun TerrainEngine.introReady(plan: IntroPlan): Boolean = introCovered(plan) && covered(plan.ahead, 1, INTRO_LEAVES_SHARE)

/**
 * Every spot of [sel] has its tile, or one of the view's at most [coarser] zoom levels coarser; and
 * at least [share] of its finest tiles are in.
 */
private fun TerrainEngine.covered(sel: TileSelection, coarser: Int, share: Double): Boolean {
    var loaded = 0
    for (leaf in sel.leaves) {
        if (tileLoaded(leaf)) {
            loaded++
        } else if (generateSequence(leaf.parent) { it.parent }.take(coarser).none { it in sel.nodes && tileLoaded(it) }) {
            return false
        }
    }
    return loaded >= sel.leaves.size * share
}

/** The share of a view's finest tiles that have to be in before the 3D view shows. */
private const val INTRO_LEAVES_SHARE = 0.8

@SuppressLint("ViewConstructor")
class Scene3DView(
    context: Context,
    start: Camera3D,
    private val engine: TerrainEngine,
    /** Ease in from straight down (as the 2D map looked) to [start]. */
    intro: Boolean = false,
) : FrameLayout(context), Scene3DControl {
    private val gl = GLSurfaceView(context)
    private val labels = LabelOverlay(context, engine)
    private val renderer = Renderer3D(engine, start)

    init {
        gl.setEGLContextClientVersion(3)
        gl.setEGLConfigChooser(MultisampleConfigChooser())
        gl.preserveEGLContextOnPause = true
        renderer.requestMore = { gl.requestRender() }
        renderer.onFrame = { frame ->
            labels.publish(frame)
            if (!drawnOnce) {
                drawnOnce = true
                post { onFirstFrame?.invoke() }
            }
        }
        gl.setRenderer(renderer)
        gl.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        addView(gl, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(labels, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (intro) {
            // Straight down (as the 2D map looked) until what's loaded is on the screen, then one
            // eased turn into the view.
            renderer.yaw = 0f
            renderer.pitch = STRAIGHT_DOWN
            renderer.introTo = start
        }
    }

    /** Called (on the main thread) once the first frame is drawn. */
    var onFirstFrame: (() -> Unit)? = null

    @Volatile private var drawnOnce = false

    /** A line of the view's own (fetching elevation…), shown instead of the loading progress. */
    @Volatile var note: String = ""

    /** Closing: the view eases back to the 2D map's look; touches wait. */
    private var leaving = false

    override val camera: Camera3D get() = renderer.camera()
    override val status: String get() = note.ifEmpty { renderer.status }

    override fun leave(done: () -> Unit) {
        if (leaving) return
        leaving = true
        renderer.introTo = null
        renderer.stopMotion()
        renderer.turnTo(0f, STRAIGHT_DOWN, LEAVE_SECONDS, locked = true) { post { done() } }
        gl.requestRender()
    }

    fun requestRender() = gl.requestRender()
    fun onPause() = gl.onPause()
    fun onResume() = gl.onResume()

    fun setExaggeration(e: Float) {
        if (renderer.exaggeration == e) return
        renderer.exaggeration = e
        gl.requestRender()
    }

    fun setBuildingsVisible(on: Boolean) {
        if (renderer.buildingsOn == on) return
        renderer.buildingsOn = on
        gl.requestRender()
    }

    override fun faceNorth() {
        renderer.turnTo(0f, 45f, NORTH_SECONDS)
        gl.requestRender()
    }

    override fun lookAt(lat: Double, lon: Double) {
        renderer.stopMotion()
        renderer.lat = lat
        renderer.lon = lon
        renderer.snapGround()
        gl.requestRender()
    }

    override val canLookAt: Boolean get() = true

    /** Placed with the names over the next frame (drawn now, so they show without moving). */
    override fun setMarkers(markers: List<Marker3D>) {
        labels.setMarkers(markers)
        gl.requestRender()
    }

    // + and −: zoom 0 is the whole planet in view, each step half as far away.
    override val zoomRange: ClosedFloatingPointRange<Double>
        get() = 0.0..(ln(Renderer3D.MAX_DISTANCE.toDouble() / Renderer3D.MIN_DISTANCE) / ln(2.0))

    override fun zoomLevel(): Double = ln(Renderer3D.MAX_DISTANCE.toDouble() / renderer.distance) / ln(2.0)

    override fun setZoom(zoom: Double) {
        renderer.stopMotion()
        renderer.zoomTo((Renderer3D.MAX_DISTANCE / 2.0.pow(zoom)).toFloat())
        gl.requestRender()
    }

    /** At the middle of the view: the camera's distance times the view's height in the field of view, per dp. */
    override fun metresPerDp(): Double {
        val heightDp = height / resources.displayMetrics.density
        if (heightDp <= 0f) return Double.NaN
        return 2 * renderer.distance * tan(Math.toRadians(Renderer3D.FOV / 2.0)) / heightDp
    }

    fun release() {
        labels.release()
        engine.close()
    }

    // ---- gestures --------------------------------------------------------------------------------------

    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var lastAngle = 0f
    private var lastMidY = 0f
    private var lastY1 = 0f
    private var lastY2 = 0f
    private var velocity: VelocityTracker? = null
    private var twoFingers = false

    /** The twist since two fingers came down, and whether it turns the view yet (not a pinch's wobble). */
    private var twist = 0f
    private var turning = false

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            renderer.zoomTo(renderer.distance / 2.5f)
            gl.requestRender()
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (leaving) return true
        taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                renderer.stopMotion()
                lastX = e.x
                lastY = e.y
                twoFingers = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(e) }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                twoFingers = true
                // Restart the reference so nothing jumps when a finger is added or lifted.
                val up = e.actionMasked == MotionEvent.ACTION_POINTER_UP
                val idx = (0 until e.pointerCount).filter { !up || it != e.actionIndex }
                if (idx.size >= 2) twoFingerStart(e, idx[0], idx[1])
                if (idx.size == 1) {
                    lastX = e.getX(idx[0])
                    lastY = e.getY(idx[0])
                }
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                // Collected for the next frame, which applies them at once (see Renderer3D.queuePan).
                if (e.pointerCount == 1) {
                    renderer.queuePan(e.x - lastX, e.y - lastY, height.toFloat())
                    lastX = e.x
                    lastY = e.y
                } else {
                    val x1 = e.getX(0); val y1 = e.getY(0); val x2 = e.getX(1); val y2 = e.getY(1)
                    val span = hypot(x2 - x1, y2 - y1)
                    val angle = Math.toDegrees(atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())).toFloat()
                    val midY = (y1 + y2) / 2
                    val zoom = if (lastSpan > 0 && span > 0) lastSpan / span else 1f
                    var dAngle = angle - lastAngle
                    if (dAngle > 180) dAngle -= 360
                    if (dAngle < -180) dAngle += 360
                    // A twist turns the view once it's clearly meant, not with every wobble of a pinch.
                    twist += dAngle
                    val turn = when {
                        turning -> dAngle
                        abs(twist) > TWIST_START_DEG -> { turning = true; twist }
                        else -> 0f
                    }
                    // Both fingers sliding up or down together, more than they spread: tilt.
                    val dy1 = y1 - lastY1
                    val dy2 = y2 - lastY2
                    val dMid = midY - lastMidY
                    val tilt = if (dy1 * dy2 > 0 && abs(span - lastSpan) < abs(dMid)) dMid * 0.2f else 0f
                    renderer.queueTwoFinger(zoom, turn, tilt)
                    lastSpan = span
                    lastAngle = angle
                    lastMidY = midY
                    lastY1 = y1
                    lastY2 = y2
                }
                gl.requestRender()
            }
            MotionEvent.ACTION_UP -> {
                velocity?.let { v ->
                    v.addMovement(e)
                    v.computeCurrentVelocity(1000)
                    // A one-finger flick keeps the map gliding.
                    if (!twoFingers && hypot(v.xVelocity, v.yVelocity) > FLING_MIN_PX_S * resources.displayMetrics.density) {
                        renderer.fling(v.xVelocity, v.yVelocity, height.toFloat())
                        gl.requestRender()
                    }
                    v.recycle()
                }
                velocity = null
            }
            MotionEvent.ACTION_CANCEL -> {
                velocity?.recycle()
                velocity = null
            }
        }
        return true
    }

    private fun twoFingerStart(e: MotionEvent, a: Int, b: Int) {
        val x1 = e.getX(a); val y1 = e.getY(a); val x2 = e.getX(b); val y2 = e.getY(b)
        lastSpan = hypot(x2 - x1, y2 - y1)
        lastAngle = Math.toDegrees(atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())).toFloat()
        lastMidY = (y1 + y2) / 2
        lastY1 = y1
        lastY2 = y2
        twist = 0f
        turning = false
    }

    /** 4× multisampling when the GPU offers it (smoother edges), else a plain config. */
    private class MultisampleConfigChooser : GLSurfaceView.EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            fun pick(samples: Int): EGLConfig? {
                val attrs = intArrayOf(
                    EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT_KHR
                    EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL10.EGL_SAMPLES, samples,
                    EGL10.EGL_NONE,
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val n = IntArray(1)
                return if (egl.eglChooseConfig(display, attrs, configs, 1, n) && n[0] > 0) configs[0] else null
            }
            return pick(4) ?: pick(0) ?: throw IllegalStateException("No OpenGL ES 3 configuration")
        }
    }

    internal companion object {
        /** A two-finger twist turns the view once it passes this (degrees). */
        const val TWIST_START_DEG = 8f

        /** Slower lifts of the finger don't fling (dp per second). */
        const val FLING_MIN_PX_S = 400f

        /** Looking (almost) straight down, as the 2D map does: the steepest tilt the gestures allow. */
        const val STRAIGHT_DOWN = 89f
        const val INTRO_SECONDS = 1.1f
        const val LEAVE_SECONDS = 0.6f
        const val NORTH_SECONDS = 0.6f
    }
}

private class Renderer3D(private val engine: TerrainEngine, start: Camera3D) : GLSurfaceView.Renderer {
    // Camera: a point on the ground, how far away, which way, how steep.
    @Volatile var lat = start.lat
    @Volatile var lon = start.lon
    @Volatile var distance = start.distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE)
    @Volatile var yaw = start.yaw
    @Volatile var pitch = start.pitch
    @Volatile var exaggeration = 1.5f
    @Volatile var buildingsOn = true
    @Volatile var status = ""

    /** Called with what each frame showed (on the GL thread). */
    var onFrame: ((FrameState) -> Unit)? = null

    /** Asks the view for another frame (set by the view). */
    var requestMore: (() -> Unit)? = null

    // Motion after the finger left: a fling (screen pixels per second) and an eased zoom.
    @Volatile private var flingVx = 0f
    @Volatile private var flingVy = 0f
    @Volatile private var flingViewPx = 1f
    @Volatile private var zoomFrom = 0f
    @Volatile private var zoomTarget = 0f
    @Volatile private var zoomStart = 0L
    private var lastFrameNanos = 0L

    /**
     * The view the intro turns into, while it waits: frames stay straight down, every loaded tile
     * goes to the GPU at once and shows without fading, then the turn starts (or after [INTRO_HOLD_NS]).
     */
    @Volatile var introTo: Camera3D? = null
    private var introSince = 0L

    // An eased turn and tilt (into and out of the view, facing north); it starts with the next frame.
    @Volatile private var turnStart = 0L
    @Volatile private var turnSeconds = 1f
    @Volatile private var turnLocked = false
    private var yawFrom = 0f
    private var yawTo = 0f
    private var pitchFrom = 0f
    private var pitchTo = 0f
    @Volatile private var turnDone: (() -> Unit)? = null

    /** Eases to heading [yaw] and tilt [pitch] in [seconds]; [locked]: touches don't stop it. [done] on the GL thread. */
    fun turnTo(yaw: Float, pitch: Float, seconds: Float, locked: Boolean = false, done: (() -> Unit)? = null) {
        yawFrom = this.yaw
        var d = (yaw - yawFrom) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        yawTo = yawFrom + d // the short way round
        pitchFrom = this.pitch
        pitchTo = pitch
        turnSeconds = seconds
        turnLocked = locked
        turnDone = done
        turnStart = -1L
    }

    /**
     * A tile's shape on the GPU. From when it's first drawn it [grows] from its parent's heights (it
     * replaces a coarser tile there) or [fadesIn] from the haze (nothing was drawn there).
     */
    private class GpuMesh(val vbo: Int, val n: Int, val center: Vec3, var used: Long, val grows: Boolean, val fadesIn: Boolean) {
        var shownSince = 0L
    }

    /** A tile's map picture on the GPU (0: none, drawn blank). */
    private class GpuPicture(val tex: Int, var used: Long)
    private class GpuBuildings(val vbo: Int, val vertexCount: Int, val center: Vec3, val basis: FloatArray, var used: Long)

    private val meshes = HashMap<TileId, GpuMesh>()
    private val pictures = HashMap<TileId, GpuPicture>()

    /** What each tile drawn last frame wore (see [TileLook.wear]). */
    private var wearing = HashMap<TileId, Wearing>()
    private val buildings = HashMap<TileId, GpuBuildings>()
    private val indexBuffers = HashMap<Int, Pair<Int, Int>>() // grid size -> (buffer, index count)
    private var terrainProgram = 0
    private var buildingProgram = 0
    private var skyProgram = 0
    private var skyVao = 0
    private var blankTexture = 0
    private var anisotropy = 0f
    private var aspect = 1f
    private var viewWidth = 1
    private var viewHeight = 1
    private var frameNo = 0L
    private val invViewProj = FloatArray(16)

    fun camera() = Camera3D(lat, lon, distance, yaw, pitch)

    private fun globeCamera(e: Float): GlobeCamera {
        val ground = targetGround.takeUnless { it.isNaN() } ?: engine.groundAt(lat, lon)
        return GlobeCamera(lat, lon, ground.toDouble() * e, distance.toDouble(), yaw.toDouble(), pitch.toDouble())
    }

    /**
     * The ground the camera turns around, under the target: averaged over an area that grows with
     * the distance and eased in time, so the view glides over ridges and gullies instead of bobbing
     * with every rise of the elevation grid. NaN until the first frame (then it's taken as it is).
     */
    @Volatile private var targetGround = Float.NaN

    /** The target moved somewhere else entirely (a search): its ground is taken as it is. */
    fun snapGround() {
        targetGround = Float.NaN
    }

    /** Eases [targetGround] towards the ground around the target by [dt] seconds; true while it still moves. */
    private fun settleGround(dt: Float): Boolean {
        val g = groundAround(lat, lon, (distance * 0.2f).coerceIn(15f, 4_000f).toDouble())
        val now = targetGround
        if (now.isNaN() || dt <= 0f) {
            targetGround = g
            return false
        }
        targetGround = now + (g - now) * (1 - exp(-dt / GROUND_EASE_S))
        return abs(g - targetGround) > 0.3f
    }

    /** The ground at ([lat], [lon]) and on a ring [r] metres around it, the middle counting double. */
    private fun groundAround(lat: Double, lon: Double, r: Double): Float {
        val dLat = r / 111_195.0
        val dLon = dLat / max(kotlin.math.cos(Math.toRadians(lat)), 0.05)
        var sum = engine.groundAt(lat, lon) * 2
        for (i in 0 until 8) {
            val a = i * Math.PI / 4
            sum += engine.groundAt(lat + kotlin.math.sin(a) * dLat, lon + kotlin.math.cos(a) * dLon)
        }
        return sum / 10
    }

    // ---- gestures: the UI thread collects them, the GL thread applies them as a frame starts ----
    // (several touch events between frames make one step, and no frame shows half a gesture)
    private val gestureLock = Any()
    private var queuedPanX = 0f
    private var queuedPanY = 0f
    private var queuedViewPx = 1f
    private var queuedZoom = 1f
    private var queuedYaw = 0f
    private var queuedPitch = 0f

    fun queuePan(dx: Float, dy: Float, viewPx: Float) = synchronized(gestureLock) {
        queuedPanX += dx
        queuedPanY += dy
        queuedViewPx = viewPx
    }

    /** Two fingers: [zoom] multiplies the distance, [yaw] and [pitch] turn and tilt (degrees). */
    fun queueTwoFinger(zoom: Float, yaw: Float, pitch: Float) = synchronized(gestureLock) {
        queuedZoom *= zoom
        queuedYaw += yaw
        queuedPitch += pitch
    }

    private fun applyGestures() {
        val px: Float
        val py: Float
        val viewPx: Float
        val z: Float
        val dYaw: Float
        val dPitch: Float
        synchronized(gestureLock) {
            px = queuedPanX; py = queuedPanY; viewPx = queuedViewPx
            z = queuedZoom; dYaw = queuedYaw; dPitch = queuedPitch
            queuedPanX = 0f; queuedPanY = 0f; queuedZoom = 1f; queuedYaw = 0f; queuedPitch = 0f
        }
        if (px != 0f || py != 0f) pan(px, py, viewPx)
        if (z != 1f) distance = (distance * z).coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        if (dYaw != 0f) yaw = (yaw + dYaw + 360f) % 360f
        if (dPitch != 0f) pitch = (pitch + dPitch).coerceIn(12f, 89f)
    }

    /** The time between frames, smoothed: the display's rhythm, not when this thread happened to wake. */
    private var frameDt = 0f

    /** Shader settings' locations by program and name, looked up once (not per frame and tile). */
    private val uniforms = HashMap<Int, HashMap<String, Int>>()

    private fun u(program: Int, name: String): Int =
        uniforms.getOrPut(program) { HashMap() }.getOrPut(name) { GLES30.glGetUniformLocation(program, name) }

    /** Last frame's tiles: one split then stays split a little further out (no flipping while moving). */
    private var lastSelection: TileSelection? = null

    /** Tiles around the view (what a turn or a pan shows next), loaded after the view's own; worked out every few frames. */
    private var margin: Map<TileId, Double> = emptyMap()

    /** Moves the target so the ground follows the finger. */
    fun pan(dx: Float, dy: Float, viewPx: Float) {
        val (la, lo) = globeCamera(exaggeration).panned(dx.toDouble(), dy.toDouble(), FOV.toDouble(), viewPx.toDouble())
        lat = la
        lon = lo
    }

    fun fling(vx: Float, vy: Float, viewPx: Float) {
        flingViewPx = viewPx
        flingVx = vx
        flingVy = vy
    }

    fun zoomTo(d: Float) {
        zoomFrom = distance
        zoomTarget = d.coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        zoomStart = System.nanoTime()
    }

    fun stopMotion() {
        flingVx = 0f
        flingVy = 0f
        zoomStart = 0L
        // A touch takes over from an easing turn (not from closing).
        if (!turnLocked) {
            turnStart = 0L
            turnDone = null
        }
    }

    /** Moves the fling, the eased zoom and the eased turn on by [dt] seconds; true while any goes on. */
    private fun animate(now: Long, dt: Float): Boolean {
        var moving = false
        if (turnStart != 0L) {
            if (turnStart == -1L) turnStart = now
            val t = ((now - turnStart) / 1e9f / turnSeconds).coerceIn(0f, 1f)
            val ease = t * t * (3 - 2 * t)
            yaw = yawFrom + (yawTo - yawFrom) * ease
            pitch = pitchFrom + (pitchTo - pitchFrom) * ease
            if (t >= 1f) {
                turnStart = 0L
                turnLocked = false
                turnDone?.let { turnDone = null; it() }
            } else {
                moving = true
            }
        }
        if (flingVx != 0f || flingVy != 0f) {
            pan(flingVx * dt, flingVy * dt, flingViewPx)
            val decay = exp(-FLING_DECAY * dt)
            flingVx *= decay
            flingVy *= decay
            if (hypot(flingVx, flingVy) < 20f) stopMotion() else moving = true
        }
        if (zoomStart != 0L) {
            val t = ((now - zoomStart) / 1e9f / ZOOM_SECONDS).coerceIn(0f, 1f)
            val ease = 1 - (1 - t) * (1 - t) * (1 - t)
            // Distance changes by ratio: interpolate its logarithm.
            distance = exp(ln(zoomFrom) + (ln(zoomTarget) - ln(zoomFrom)) * ease)
            if (t >= 1f) zoomStart = 0L else moving = true
        }
        return moving
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A new GL context: everything uploaded before is gone, the programs too.
        uniforms.clear()
        meshes.keys.forEach(engine::forgetMesh)
        pictures.keys.forEach(engine::forgetPicture)
        buildings.keys.forEach(engine::forgetBuildings)
        meshes.clear()
        pictures.clear()
        wearing = HashMap()
        buildings.clear()
        indexBuffers.clear()
        terrainProgram = program(TERRAIN_VS, TERRAIN_FS)
        buildingProgram = program(BUILDING_VS, BUILDING_FS)
        skyProgram = program(SKY_VS, SKY_FS)
        val vao = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        skyVao = vao[0]
        val t = IntArray(1)
        GLES30.glGenTextures(1, t, 0)
        blankTexture = t[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blankTexture)
        val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).put(byteArrayOf(0xE6.toByte(), 0xE1.toByte(), 0xD6.toByte(), -1)).position(0)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
        if (GLES30.glGetString(GLES30.GL_EXTENSIONS)?.contains("GL_EXT_texture_filter_anisotropic") == true) {
            val max = FloatArray(1)
            GLES30.glGetFloatv(0x84FF, max, 0) // GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
            anisotropy = min(8f, max[0])
        }
        GLES30.glClearColor(HORIZON[0], HORIZON[1], HORIZON[2], 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        aspect = width.toFloat() / height.coerceAtLeast(1)
        viewWidth = width
        viewHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        frameNo++
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0f else ((now - lastFrameNanos) / 1e9f).coerceIn(1 / 240f, 0.1f)
        lastFrameNanos = now
        // A pause (nothing moved for a while) starts the rhythm afresh.
        frameDt = if (dt == 0f || dt >= 0.1f || frameDt == 0f) dt else frameDt * 0.75f + dt * 0.25f
        applyGestures()
        var again = animate(now, frameDt)
        again = settleGround(frameDt) || again
        val intro = introTo
        if (intro != null) {
            // Held for the intro: all that's loaded goes up now; the turn starts when nothing's left.
            if (introSince == 0L) introSince = now
            upload(now, all = true)
            if ((engine.readyMeshes.isEmpty() && engine.readyPictures.isEmpty()) || now - introSince > INTRO_HOLD_NS) {
                introTo = null
                turnTo(intro.yaw, intro.pitch, Scene3DView.INTRO_SECONDS)
            }
            again = true
        } else {
            upload(now)
        }
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val e = exaggeration
        val cam = globeCamera(e)
        val eye = cam.eye
        val alt = Wgs84.geodetic(eye)[2]
        val d = distance.toDouble()
        val viewProj = projection(engine, cam, e, aspect)
        Matrix.invertM(invViewProj, 0, viewProj, 0)

        // Which tiles, and what to load next (coarse first so there are no holes, then nearest).
        val w = wishes(engine, eye, viewProj, cam.target, d, e, buildingsOn, lastSelection)
        val sel = w.sel
        lastSelection = sel
        val wantBuildings = w.buildings
        val labelTiles = w.labels
        // Waiting to turn into the view: what it will show keeps loading too.
        val ahead = intro?.let { introWishes(engine, it, e, aspect, buildingsOn) }
        if (frameNo % MARGIN_EVERY == 1L) margin = if (intro != null) emptyMap() else marginWishes(engine, cam, e, aspect, sel)
        // The view's own first (its priorities win over the margin's).
        val wanted = margin + w.tiles + ahead?.tiles.orEmpty()
        engine.want(
            wanted.filterKeys { it !in meshes },
            wanted.filterKeys { it !in pictures },
            (wantBuildings + ahead?.buildings.orEmpty()).filterKeys { it !in buildings },
            labelTiles + ahead?.labels.orEmpty(),
        )

        // The sky (and the Earth beyond the loaded tiles), then the ground over it.
        val space = GlobeCamera.smoothstep(20_000.0, 400_000.0, alt).toFloat()
        drawSky(eye, cam.horizonSine().toFloat(), space)

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glUseProgram(terrainProgram)
        val light = lightDirection(cam)
        uniforms(terrainProgram, viewProj, e, light, alt)
        GLES30.glUniform1i(u(terrainProgram, "uTexA"), 0)
        GLES30.glUniform1i(u(terrainProgram, "uTexB"), 1)
        GLES30.glUniform1i(u(terrainProgram, "uTexP"), 2)
        GLES30.glUniform1i(u(terrainProgram, "uTexL"), 3)
        GLES30.glUniform1f(u(terrainProgram, "uLodK"), (GlobeTileSelector.DETAIL * TileId.sizeM(0, 0.0)).toFloat())
        // Each spot in the finest shape that's in (pictures don't hold the shape back).
        val drawable = HashMap<TileId, Boolean>()
        fun canDraw(t: TileId): Boolean = drawable.getOrPut(t) {
            if (t in sel.leaves) t in meshes
            else t.children.filter { it in sel.nodes }.let { kids -> kids.isNotEmpty() && kids.all(::canDraw) } || t in meshes
        }
        // The tiles drawn first, then drawn: each blends into the coarser ones across its edges.
        val drawn = LinkedHashMap<TileId, GpuMesh>()
        fun collect(t: TileId) {
            if (t in sel.leaves) {
                meshes[t]?.let { drawn[t] = it }
                return
            }
            val kids = t.children.filter { it in sel.nodes }
            when {
                kids.isNotEmpty() && kids.all(::canDraw) -> kids.forEach(::collect)
                t in meshes -> drawn[t] = meshes[t]!!
                else -> kids.forEach(::collect)
            }
        }
        sel.roots.filter { it in sel.nodes }.forEach(::collect)
        val worn = HashMap<TileId, Wearing>()
        var animating = false
        for ((t, m) in drawn) animating = drawTile(t, m, eye, now, worn, PictureBlend.edgeZooms(t, drawn.keys)) || animating
        wearing = worn
        (0..5).forEach { GLES30.glDisableVertexAttribArray(it) }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        if (buildingsOn) {
            GLES30.glUseProgram(buildingProgram)
            uniforms(buildingProgram, viewProj, e, light, alt)
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(-1f, -2f)
            for (key in wantBuildings.keys) {
                val b = buildings[key] ?: continue
                b.used = frameNo
                if (b.vertexCount == 0) continue
                val off = b.center - eye
                GLES30.glUniform3f(u(buildingProgram, "uOffset"), off.x.toFloat(), off.y.toFloat(), off.z.toFloat())
                GLES30.glUniformMatrix3fv(u(buildingProgram, "uBasis"), 1, false, b.basis, 0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b.vbo)
                val stride = Buildings.STRIDE * 4
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 4, GLES30.GL_FLOAT, false, stride, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 16)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, b.vertexCount)
            }
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            (0..1).forEach { GLES30.glDisableVertexAttribArray(it) }
        }

        // Not while the intro waits: what it turns to isn't in this frame's tiles yet.
        if (introTo == null) evict(sel.nodes + margin.keys, wantBuildings.keys + ahead?.buildings?.keys.orEmpty())
        val loading = engine.pending
        status = if (loading > 0) T.map.loadingTiles(loading) else ""
        onFrame?.invoke(FrameState(eye, viewProj, e, viewWidth, viewHeight, alt, d, labelTiles.keys.toList()))
        // More to show: motion, tiles growing or fading in, or more finished ones than one frame uploads.
        again = again || animating || !engine.readyMeshes.isEmpty() || !engine.readyPictures.isEmpty() || !engine.readyBuildings.isEmpty()
        if (again) requestMore?.invoke()
    }

    /** Light from the north-west, 45° up, as on shaded relief maps (in ECEF, at the target). */
    private fun lightDirection(cam: GlobeCamera): FloatArray {
        val up = Wgs84.up(cam.lat, cam.lon)
        val east = Wgs84.east(cam.lon)
        val north = Wgs84.north(cam.lat, cam.lon)
        val l = (east * -0.5 + north * 0.5 + up * 0.707).normalized()
        return floatArrayOf(l.x.toFloat(), l.y.toFloat(), l.z.toFloat())
    }

    private fun drawSky(eye: Vec3, horizon: Float, space: Float) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProgram)
        val up = eye.normalized()
        GLES30.glUniformMatrix4fv(u(skyProgram, "uInvViewProj"), 1, false, invViewProj, 0)
        GLES30.glUniform3f(u(skyProgram, "uUp"), up.x.toFloat(), up.y.toFloat(), up.z.toFloat())
        GLES30.glUniform1f(u(skyProgram, "uHorizon"), horizon)
        GLES30.glUniform1f(u(skyProgram, "uSpace"), space)
        GLES30.glUniform3f(u(skyProgram, "uHorizonColor"), HORIZON[0], HORIZON[1], HORIZON[2])
        GLES30.glUniform3f(u(skyProgram, "uZenithColor"), ZENITH[0], ZENITH[1], ZENITH[2])
        GLES30.glUniform3f(u(skyProgram, "uSpaceColor"), SPACE[0], SPACE[1], SPACE[2])
        GLES30.glUniform3f(u(skyProgram, "uEarthColor"), EARTH[0], EARTH[1], EARTH[2])
        GLES30.glBindVertexArray(skyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
    }

    /**
     * Draws tile [id] in its own shape [m], wearing its picture or, until that comes, the matching
     * part of its nearest ancestor's; a change of picture crossfades. Farther out it blends into
     * its parent's picture and a coarser one ([PictureBlend]), held back near the coarser tiles
     * drawn across its edges ([edges]: their zooms). What it wore goes in [worn]. True while it
     * still grows, fades in or crossfades.
     */
    private fun drawTile(id: TileId, m: GpuMesh, eye: Vec3, now: Long, worn: HashMap<TileId, Wearing>, edges: IntArray): Boolean {
        m.used = frameNo
        if (m.shownSince == 0L) m.shownSince = now
        val grow = if (m.grows) TileLook.progress(m.shownSince, now, MORPH_NS) else 1f
        val fade = if (m.fadesIn) TileLook.progress(m.shownSince, now, FADE_NS) else 1f
        // Last frame's look: its own, or its parent's when it has just replaced it.
        val pic = TileLook.picture(id) { it in pictures }
        val look = TileLook.wear(pic, wearing[id] ?: id.parent?.let { wearing[it] }, now, FADE_NS)
        worn[id] = look
        val b = pic?.let { pictures[it] }
        val from = look.from?.takeIf { it.contains(id) }
        val a = from?.let { pictures[it] }
        // A crossfade from a picture that's gone since (or from one that isn't this tile's): none.
        val mix = if (look.since == 0L || (look.from != null && a == null)) 1f else TileLook.progress(look.since, now, FADE_NS)
        b?.used = frameNo
        a?.used = frameNo
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, b?.tex?.takeIf { it != 0 } ?: blankTexture)
        val uvB = pic?.let { TileLook.uvIn(id, it) } ?: WHOLE
        GLES30.glUniform4f(u(terrainProgram, "uUvB"), uvB[0], uvB[1], uvB[2], uvB[3])
        GLES30.glUniform1f(u(terrainProgram, "uMix"), mix)
        if (mix < 1f) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, a?.tex?.takeIf { it != 0 } ?: blankTexture)
            val uvA = from?.let { TileLook.uvIn(id, it) } ?: WHOLE
            GLES30.glUniform4f(u(terrainProgram, "uUvA"), uvA[0], uvA[1], uvA[2], uvA[3])
        }
        // Its parent's and its coarsest picture (its grandparent's, or a coarser neighbour's zoom):
        // as they are now (their nearest ancestors' while they load; its own without any).
        val lowest = PictureBlend.lowest(id.z, edges.min().toDouble())
        val parentPic = id.parent?.let { p -> TileLook.picture(p) { it in pictures } } ?: pic
        bindPicture(GLES30.GL_TEXTURE2, "uUvP", id, parentPic)
        bindPicture(GLES30.GL_TEXTURE3, "uUvL", id, TileLook.picture(id.ancestorAt(lowest.toInt())) { it in pictures } ?: parentPic)
        GLES30.glUniform1f(u(terrainProgram, "uZoom"), id.z.toFloat())
        GLES30.glUniform1f(u(terrainProgram, "uLowest"), lowest.toFloat())
        GLES30.glUniform4f(u(terrainProgram, "uEdge"), edges[0].toFloat(), edges[1].toFloat(), edges[2].toFloat(), edges[3].toFloat())
        val (ibo, count) = indexBuffer(m.n)
        val off = m.center - eye
        GLES30.glUniform3f(u(terrainProgram, "uOffset"), off.x.toFloat(), off.y.toFloat(), off.z.toFloat())
        GLES30.glUniform1f(u(terrainProgram, "uFade"), fade)
        GLES30.glUniform1f(u(terrainProgram, "uMorph"), grow)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, m.vbo)
        val stride = GlobeMesh.STRIDE * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, 24)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 28)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, stride, 36)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 1, GLES30.GL_FLOAT, false, stride, 44)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_SHORT, 0)
        return grow < 1f || fade < 1f || mix < 1f
    }

    /** Binds [pic] (the part of it [id] lies in) to texture [unit], its part to [uv]; blank for none. */
    private fun bindPicture(unit: Int, uv: String, id: TileId, pic: TileId?) {
        val p = pic?.let { pictures[it] }
        p?.used = frameNo
        GLES30.glActiveTexture(unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, p?.tex?.takeIf { it != 0 } ?: blankTexture)
        val r = pic?.let { TileLook.uvIn(id, it) } ?: WHOLE
        GLES30.glUniform4f(u(terrainProgram, uv), r[0], r[1], r[2], r[3])
    }

    private fun indexBuffer(n: Int): Pair<Int, Int> = indexBuffers.getOrPut(n) {
        val idx = GlobeMesh.indices(n)
        val buf = ByteBuffer.allocateDirect(idx.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().put(idx).position(0)
        val id = IntArray(1)
        GLES30.glGenBuffers(1, id, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, id[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idx.size * 2, buf, GLES30.GL_STATIC_DRAW)
        id[0] to idx.size
    }

    /**
     * Moves finished shapes and pictures to the GPU, a few milliseconds' worth a frame (pictures are
     * the slow part): one long frame shows as a stutter, more frames each a little longer don't.
     */
    private fun upload(now: Long, all: Boolean = false) {
        val until = System.nanoTime() + UPLOAD_BUDGET_NS
        // [all]: everything finished now, shown at once (before the intro's turn: a single longer frame).
        var shapes = 0
        while (all || (shapes < 24 && (shapes == 0 || System.nanoTime() < until))) {
            val m = engine.readyMeshes.poll() ?: break
            shapes++
            meshes.remove(m.id)?.let { GLES30.glDeleteBuffers(1, intArrayOf(it.vbo), 0) }
            // Where a coarser shape was it grows from that; where none was it fades in from the haze.
            val coveredBefore = generateSequence(m.id.parent) { it.parent }.any { it in meshes }
            meshes[m.id] = GpuMesh(buffer(m.mesh.vertices), m.mesh.n, m.mesh.center, frameNo, grows = coveredBefore && !all, fadesIn = !coveredBefore && !all)
        }
        var uploaded = 0
        while (all || (uploaded < 6 && (uploaded == 0 || System.nanoTime() < until))) {
            val t = engine.readyPictures.poll() ?: break
            uploaded++
            pictures.remove(t.id)?.let { if (it.tex != 0) GLES30.glDeleteTextures(1, intArrayOf(it.tex), 0) }
            var tex = 0
            t.bitmap?.let { bmp ->
                val ids = IntArray(1)
                GLES30.glGenTextures(1, ids, 0)
                tex = ids[0]
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                if (anisotropy > 1f) GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, 0x84FE, anisotropy) // GL_TEXTURE_MAX_ANISOTROPY_EXT
                bmp.recycle()
            }
            // The tiles wearing an ancestor's picture here crossfade to it as they're drawn (TileLook.wear).
            pictures[t.id] = GpuPicture(tex, frameNo)
        }
        repeat(4) {
            val b = engine.readyBuildings.poll() ?: return@repeat
            buildings.remove(b.id)?.let { GLES30.glDeleteBuffers(1, intArrayOf(it.vbo), 0) }
            val vbo = if (b.vertices.isEmpty()) 0 else buffer(b.vertices)
            val e = Wgs84.east(b.lon)
            val n = Wgs84.north(b.lat, b.lon)
            val u = Wgs84.up(b.lat, b.lon)
            // Columns: east, north, up.
            val basis = floatArrayOf(
                e.x.toFloat(), e.y.toFloat(), e.z.toFloat(),
                n.x.toFloat(), n.y.toFloat(), n.z.toFloat(),
                u.x.toFloat(), u.y.toFloat(), u.z.toFloat(),
            )
            buildings[b.id] = GpuBuildings(vbo, b.vertices.size / Buildings.STRIDE, b.center, basis, frameNo)
        }
    }

    /**
     * Keeps GPU memory bounded: drops the least recently drawn shapes and pictures that aren't
     * [needed] now, and buildings that aren't [neededBuildings] (dropping those, the view asked for
     * them again at once: loaded, dropped and loaded again while it wanted more than were kept).
     */
    private fun evict(needed: Set<TileId>, neededBuildings: Set<TileId>) {
        if (meshes.size > MAX_MESHES) {
            val drop = meshes.entries.filter { it.key !in needed }.sortedBy { it.value.used }.take(meshes.size - MAX_MESHES)
            for ((id, m) in drop) {
                GLES30.glDeleteBuffers(1, intArrayOf(m.vbo), 0)
                meshes.remove(id)
                engine.forgetMesh(id)
            }
        }
        if (pictures.size > MAX_PICTURES) {
            val drop = pictures.entries.filter { it.key !in needed }.sortedBy { it.value.used }.take(pictures.size - MAX_PICTURES)
            for ((id, p) in drop) {
                if (p.tex != 0) GLES30.glDeleteTextures(1, intArrayOf(p.tex), 0)
                pictures.remove(id)
                engine.forgetPicture(id)
            }
        }
        if (buildings.size > MAX_BUILDING_TILES) {
            val drop = buildings.entries.filter { it.key !in neededBuildings }.sortedBy { it.value.used }.take(buildings.size - MAX_BUILDING_TILES)
            for ((id, b) in drop) {
                if (b.vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(b.vbo), 0)
                buildings.remove(id)
                engine.forgetBuildings(id)
            }
        }
    }


    private fun uniforms(prog: Int, viewProj: FloatArray, e: Float, light: FloatArray, alt: Double) {
        GLES30.glUniformMatrix4fv(u(prog, "uViewProj"), 1, false, viewProj, 0)
        GLES30.glUniform1f(u(prog, "uExag"), e)
        GLES30.glUniform3f(u(prog, "uLight"), light[0], light[1], light[2])
        // Haze: thick near the ground, thin from high up; the atmosphere's rim seen from space.
        val a = max(alt, 0.0)
        GLES30.glUniform1f(u(prog, "uHazeDist"), (60_000.0 + a * 3).toFloat())
        GLES30.glUniform1f(u(prog, "uHazeMax"), (0.8 - 0.65 * GlobeCamera.smoothstep(50_000.0, 3_000_000.0, a)).toFloat())
        GLES30.glUniform1f(u(prog, "uRim"), (0.75 * GlobeCamera.smoothstep(150_000.0, 2_500_000.0, a)).toFloat())
        GLES30.glUniform3f(u(prog, "uHaze"), HORIZON[0], HORIZON[1], HORIZON[2])
        GLES30.glUniform3f(u(prog, "uRimColor"), RIM[0], RIM[1], RIM[2])
    }

    private fun buffer(data: FloatArray): Int {
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(data).position(0)
        val id = IntArray(1)
        GLES30.glGenBuffers(1, id, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        return id[0]
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Log.e(TAG, "Shader: " + GLES30.glGetShaderInfoLog(s))
            return s
        }
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, shader(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, shader(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.e(TAG, "Program: " + GLES30.glGetProgramInfoLog(p))
        return p
    }

    companion object {
        private const val TAG = "Scene3D"
        const val FOV = 45f

        /** The longest the intro waits for loaded tiles to reach the GPU before it turns anyway. */
        private const val INTRO_HOLD_NS = 1_500_000_000L

        /** The view-projection matrix of [cam] in a view of [aspect] ([fov] high), clip planes as frames set them. */
        fun projection(engine: TerrainEngine, cam: GlobeCamera, e: Float, aspect: Float, fov: Float = FOV): FloatArray {
            val eye = cam.eye
            val eyeGeo = Wgs84.geodetic(eye)
            val alt = eyeGeo[2]
            val d = cam.distance
            // Clip planes: near close to the ground ahead, far beyond the horizon.
            val aboveGround = max(alt - engine.groundAt(eyeGeo[0], eyeGeo[1]) * e, 1.0)
            val near = min(aboveGround * 0.3, d * 0.1).coerceIn(0.5, 500_000.0)
            val horizon = sqrt(max(alt, 0.0) * (2 * Wgs84.R + max(alt, 0.0))) + sqrt(2 * Wgs84.R * MAX_TERRAIN_M * e)
            val far = max((horizon + d) * 1.2, near * 100)
            val proj = Mat4.perspective(fov.toDouble(), aspect.toDouble(), near, far)
            return Mat4.multiply(proj, cam.viewMatrix())
        }

        /** What a view needs, each with its priority (lower first): its tiles, buildings and names. */
        class Wishes(val sel: TileSelection, val tiles: Map<TileId, Double>, val buildings: Map<TileId, Double>, val labels: Map<TileId, Double>)

        /** What the view at [eye] (around [target], [d] metres away) needs: coarse tiles first, then nearest. */
        fun wishes(engine: TerrainEngine, eye: Vec3, viewProj: FloatArray, target: Vec3, d: Double, e: Float, buildingsOn: Boolean, previous: TileSelection?): Wishes {
            val sel = GlobeTileSelector.select(eye, viewProj, engine.textures.maxZoom, maxHeight = (MAX_TERRAIN_M * e).toDouble(), previous = previous)
            val tiles = HashMap<TileId, Double>()
            for (t in sel.nodes) tiles[t] = t.z * 1e9 + distTo(t, eye)
            val buildings = if (buildingsOn && engine.hasBuildings && d < 4_000) {
                BuildingTiles.choose(sel.leaves, { distTo(it, target) }, withinM = 2_500.0, max = MAX_BUILDING_TILES)
            } else {
                emptyMap()
            }
            val labels = LinkedHashMap<TileId, Double>()
            for (l in sel.leaves) {
                val t = if (l.z >= Label3D.MAP_LABELS_FROM_ZOOM) l.ancestorAt(min(l.z, LABEL_ZOOM)) else l
                labels[t] = min(labels[t] ?: Double.MAX_VALUE, distTo(t, eye))
            }
            return Wishes(sel, tiles, buildings, labels)
        }

        /**
         * The tiles around the view [cam] shows ([sel]): a wider view's, a little coarser, nearest
         * first, as many as there's room for on the GPU beside the view's own; each after all of
         * the view's (its priority).
         */
        fun marginWishes(engine: TerrainEngine, cam: GlobeCamera, e: Float, aspect: Float, sel: TileSelection): Map<TileId, Double> {
            val room = minOf(MARGIN_MAX, MAX_PICTURES - sel.nodes.size - 10)
            if (room <= 0) return emptyMap()
            val wide = projection(engine, cam, e, aspect * MARGIN_WIDER, FOV * MARGIN_WIDER)
            val around = GlobeTileSelector.select(cam.eye, wide, engine.textures.maxZoom, detail = 1.0, maxLeaves = 90, maxHeight = (MAX_TERRAIN_M * e).toDouble())
            return around.nodes.filter { it !in sel.nodes }
                .map { it to distTo(it, cam.eye) }
                .sortedBy { it.second }
                .take(room)
                .associate { (t, d) -> t to MARGIN_PRIORITY + t.z * 1e9 + d }
        }

        /** What the view [c] needs (where the intro turns to), for a view of [aspect]. */
        fun introWishes(engine: TerrainEngine, c: Camera3D, e: Float, aspect: Float, buildingsOn: Boolean): Wishes {
            val d = c.distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE).toDouble()
            val cam = GlobeCamera(c.lat, c.lon, engine.groundAt(c.lat, c.lon).toDouble() * e, d, c.yaw.toDouble(), c.pitch.toDouble())
            return wishes(engine, cam.eye, projection(engine, cam, e, aspect), cam.target, d, e, buildingsOn, null)
        }

        private fun distTo(t: TileId, p: Vec3): Double {
            val c = Wgs84.ecef((t.north + t.south) / 2, (t.west + t.east) / 2, 0.0)
            return (c - p).length
        }
        const val MIN_DISTANCE = 150f

        /** Far enough to see the whole planet. */
        const val MAX_DISTANCE = 22_000_000f
        /** Shapes kept on the GPU (about 60 kB each) and pictures (about 0.7 MB each). */
        private const val MAX_MESHES = 460
        private const val MAX_PICTURES = 260

        /** The margin: at most this many tiles, from a view this much wider each way, worked out every this many frames. */
        private const val MARGIN_MAX = 60
        private const val MARGIN_WIDER = 1.5f
        private const val MARGIN_EVERY = 12L

        /** Above any of the view's own priorities (zoom × 1e9 + metres; the intro's groups × 1e12). */
        private const val MARGIN_PRIORITY = 1e15
        /** Building tiles kept (about 1 MB each in a city): the view's nearest, at most. */
        private const val MAX_BUILDING_TILES = 60
        private const val MAX_TERRAIN_M = 9_000f
        private const val LABEL_ZOOM = 14
        /** A picture's crossfade, and a tile's fade in from the haze where nothing was. */
        private const val FADE_NS = 350_000_000L

        /** A finer shape growing from its parent's. */
        private const val MORPH_NS = 450_000_000L

        /** A tile's own picture: all of it. */
        private val WHOLE = floatArrayOf(0f, 0f, 1f, 1f)
        private const val ZOOM_SECONDS = 0.35f

        /** How fast the ground the camera turns around follows the ground under it (seconds). */
        private const val GROUND_EASE_S = 0.3f

        /** Tile uploads a frame may take (more wait for the next frame). */
        private const val UPLOAD_BUDGET_NS = 3_000_000L
        private const val FLING_DECAY = 3.2f

        private val HORIZON = floatArrayOf(0.80f, 0.87f, 0.94f)
        private val ZENITH = floatArrayOf(0.30f, 0.52f, 0.85f)
        private val SPACE = floatArrayOf(0.015f, 0.02f, 0.05f)
        private val EARTH = floatArrayOf(0.20f, 0.36f, 0.56f)
        private val RIM = floatArrayOf(0.55f, 0.75f, 1.0f)

        private const val TERRAIN_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aUp;
layout(location = 2) in float aH;
layout(location = 3) in vec2 aSlope;
layout(location = 4) in vec2 aUv;
layout(location = 5) in float aParentH;
uniform mat4 uViewProj;
uniform vec3 uOffset;
uniform float uExag;
uniform float uMorph;
out vec2 vUv;
out vec3 vNormal;
out vec3 vUp;
out vec3 vPos;
out vec3 vGround;
void main() {
    // Growing from the parent tile's heights to its own.
    float h = mix(aParentH, aH, uMorph);
    vec3 p = uOffset + aPos + aUp * (h * uExag);
    vec3 east = normalize(vec3(-aUp.y, aUp.x, 0.0) + vec3(1e-7, 0.0, 0.0));
    vec3 north = cross(aUp, east);
    vNormal = aUp + uExag * (aSlope.x * east + aSlope.y * north);
    vUp = aUp;
    vUv = aUv;
    vPos = p;
    // On the ellipsoid, as the tiles are chosen by.
    vGround = uOffset + aPos;
    gl_Position = uViewProj * vec4(p, 1.0);
}"""

        private val TERRAIN_FS = """#version 300 es
precision highp float;
in vec2 vUv;
in vec3 vNormal;
in vec3 vUp;
in vec3 vPos;
in vec3 vGround;
uniform sampler2D uTexA;
uniform sampler2D uTexB;
uniform sampler2D uTexP;
uniform sampler2D uTexL;
uniform vec4 uUvA;
uniform vec4 uUvB;
uniform vec4 uUvP;
uniform vec4 uUvL;
uniform float uMix;
uniform float uZoom;
uniform float uLowest;
uniform vec4 uEdge;
uniform float uLodK;
uniform vec3 uLight;
uniform float uHazeDist;
uniform float uHazeMax;
uniform float uRim;
uniform vec3 uHaze;
uniform vec3 uRimColor;
uniform float uFade;
out vec4 fragColor;
void main() {
    vec3 n = normalize(vNormal);
    float light = 0.72 + 0.38 * dot(n, uLight);
    // Its picture (or the part of an ancestor's it lies in), crossfading from the one worn before.
    vec3 t = texture(uTexB, uUvB.xy + vUv * uUvB.zw).rgb;
    if (uMix < 1.0) t = mix(texture(uTexA, uUvA.xy + vUv * uUvA.zw).rgb, t, uMix);
    // Farther out, its parent's picture, then a coarser one: the zoom the tiles are chosen at by
    // the distance, held back near a coarser tile across an edge (PictureBlend). So the map runs
    // on across edges between tiles of different zooms.
    float u = log2(uLodK * max(length(normalize(vUp).xy), 0.1) / max(length(vGround), 1.0)) - ${PictureBlend.MARGIN};
    float f = floor(u);
    float zoom = f + smoothstep(0.0, ${PictureBlend.RAMP}, u - f);
    vec4 e = uEdge + vec4(vUv.x, 1.0 - vUv.x, vUv.y, 1.0 - vUv.y) / ${PictureBlend.EDGE_RAMP};
    zoom = clamp(min(zoom, min(min(e.x, e.y), min(e.z, e.w))), uLowest, uZoom);
    vec3 parent = texture(uTexP, uUvP.xy + vUv * uUvP.zw).rgb;
    vec3 coarsest = texture(uTexL, uUvL.xy + vUv * uUvL.zw).rgb;
    t = zoom >= uZoom - 1.0 ? mix(parent, t, zoom - uZoom + 1.0) : mix(coarsest, parent, (zoom - uLowest) / max(uZoom - 1.0 - uLowest, 1.0));
    vec3 c = t * clamp(light, 0.45, 1.1);
    float d = length(vPos);
    c = mix(c, uHaze, uHazeMax * (1.0 - exp(-d / uHazeDist)));
    // The atmosphere, seen edge-on at the globe's rim.
    float facing = clamp(dot(normalize(-vPos), normalize(vUp)), 0.0, 1.0);
    c = mix(c, uRimColor, uRim * pow(1.0 - facing, 3.0));
    // Fading in: from the haze, where nothing was shown before.
    fragColor = vec4(mix(uHaze, c, uFade), 1.0);
}"""

        private const val BUILDING_VS = """#version 300 es
layout(location = 0) in vec4 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uViewProj;
uniform vec3 uOffset;
uniform mat3 uBasis;
uniform float uExag;
out vec3 vNormal;
out vec3 vPos;
out float vRoof;
void main() {
    vec3 p = uOffset + uBasis * vec3(aPos.xy, aPos.z * uExag + aPos.w);
    vNormal = uBasis * aNormal;
    vRoof = aNormal.z;
    vPos = p;
    gl_Position = uViewProj * vec4(p, 1.0);
}"""

        private const val BUILDING_FS = """#version 300 es
precision highp float;
in vec3 vNormal;
in vec3 vPos;
in float vRoof;
uniform vec3 uLight;
uniform float uHazeDist;
uniform float uHazeMax;
uniform vec3 uHaze;
out vec4 fragColor;
void main() {
    vec3 n = normalize(vNormal);
    vec3 base = vRoof > 0.5 ? vec3(0.80, 0.70, 0.64) : vec3(0.93, 0.90, 0.85);
    float light = 0.55 + 0.45 * max(dot(n, uLight), 0.0) + 0.1 * vRoof;
    vec3 c = base * light;
    float d = length(vPos);
    c = mix(c, uHaze, uHazeMax * (1.0 - exp(-d / uHazeDist)));
    fragColor = vec4(c, 1.0);
}"""

        private const val SKY_VS = """#version 300 es
out vec2 vNdc;
void main() {
    vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
    vNdc = p;
    gl_Position = vec4(p, 0.0, 1.0);
}"""

        private const val SKY_FS = """#version 300 es
precision highp float;
in vec2 vNdc;
uniform mat4 uInvViewProj;
uniform vec3 uUp;
uniform float uHorizon;
uniform float uSpace;
uniform vec3 uHorizonColor;
uniform vec3 uZenithColor;
uniform vec3 uSpaceColor;
uniform vec3 uEarthColor;
out vec4 fragColor;
void main() {
    vec4 a = uInvViewProj * vec4(vNdc, -1.0, 1.0);
    vec4 b = uInvViewProj * vec4(vNdc, 1.0, 1.0);
    vec3 dir = normalize(b.xyz / b.w - a.xyz / a.w);
    float above = dot(dir, uUp) - uHorizon;
    vec3 col;
    if (above < 0.0) {
        // The Earth where no tile is drawn (yet, or near the poles), through the haze.
        col = mix(uEarthColor, uHorizonColor, exp(above * 14.0) * (1.0 - 0.5 * uSpace));
    } else {
        float t = clamp(above / mix(0.55, 0.12, uSpace), 0.0, 1.0);
        vec3 sky = mix(uHorizonColor, uZenithColor, pow(t, 0.55));
        // From space: dark, with a thin glowing band above the Earth's rim.
        float band = exp(-above / mix(0.5, 0.025, uSpace));
        col = mix(sky, mix(uSpaceColor, uHorizonColor * 0.95, band), uSpace);
    }
    fragColor = vec4(col, 1.0);
}"""
    }
}
