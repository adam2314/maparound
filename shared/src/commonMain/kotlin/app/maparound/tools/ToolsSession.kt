package app.maparound.tools

import app.maparound.data.TerrainData
import app.maparound.i18n.T
import app.maparound.routing.GeoPoint
import app.maparound.terrain.DemIndex
import app.maparound.terrain.GeoBounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos

/**
 * The map tools (azimuth & range, line of sight, viewshed, coordinate converter, drainage basin).
 * Lives outside the UI so it survives tab switches; terrain work runs off the main thread. The
 * basin at A is worked out and drawn by the map screen (app.maparound.ui.rememberBasin).
 */
object ToolsSession {
    enum class Mode {
        MEASURE, SIGHT, VIEW, COORDS, BASIN;

        /** The mode's name on its button, in the app's language. */
        val label: String
            get() = when (this) {
                MEASURE -> T.tools.modeAzimuth
                SIGHT -> T.tools.modeSight
                VIEW -> T.tools.modeViewshed
                COORDS -> T.tools.modeCoords
                BASIN -> T.tools.modeBasin
            }
    }
    enum class Slot { A, B }

    data class State(
        val active: Boolean = false,
        val mode: Mode = Mode.MEASURE,
        val a: GeoPoint? = null,
        val b: GeoPoint? = null,
        /** Which point the next tap on the map sets. */
        val next: Slot = Slot.A,
        val observerHeightM: Double = 1.7,
        val targetHeightM: Double = 1.7,
        val radiusM: Double = 3_000.0,
        /** Line of sight as a radio link between antennas: Fresnel zone and losses at [frequencyMHz]. */
        val radio: Boolean = false,
        val frequencyMHz: Double = 868.0,
        /** Line of sight with the offline map's buildings and trees in the way (else bare terrain). */
        val surface: Boolean = true,
        /** Ground heights at A and B from terrain data, when there is some. */
        val aGround: Double? = null,
        val bGround: Double? = null,
        val los: LineOfSight? = null,
        val viewshed: Viewshed? = null,
        val busy: Boolean = false,
        /** Line of sight / viewshed need terrain data at A (and B). */
        val needsTerrain: Boolean = false,
        /** The area's terrain is downloading for them (done, total 1° cells). */
        val terrainProgress: Pair<Int, Int>? = null,
        /** Why the area's terrain couldn't be fetched (offline, Wi‑Fi only…), with a retry. */
        val terrainProblem: String? = null,
        /** Ground near A that is higher than A (and may block the view), with its height. */
        val higherNearA: Pair<GeoPoint, Double>? = null,
    ) {
        /** The points of the current mode (COORDS, VIEW and BASIN use A only). */
        val usesB: Boolean get() = mode == Mode.MEASURE || mode == Mode.SIGHT
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    private var dem: DemIndex? = null
    private var demVersion = -1

    /**
     * Where the elevation tiles are, and a number that changes whenever they change. Set by the
     * platform at start-up (Android: the terrain repository).
     */
    var terrainSource: () -> Pair<String, Int>? = { null }

    /**
     * The platform's elevation data, to fetch what line of sight and viewshed need without asking.
     * Set at start-up, with [terrainSource].
     */
    var terrainData: TerrainData? = null
        set(value) {
            field = value
            watchJob?.cancel()
            watchJob = value?.let { t ->
                scope.launch {
                    var version = t.state.value.version
                    t.state.collect { st ->
                        val s = _state.value
                        if (s.active && s.terrainProgress != null) {
                            _state.value = s.copy(terrainProgress = st.progress?.let { it.done to it.total } ?: s.terrainProgress)
                        }
                        // New elevation data (or a download ended): try again with it.
                        if (st.version != version) {
                            version = st.version
                            if (_state.value.active) recompute()
                        }
                    }
                }
            }
        }
    private var watchJob: Job? = null

    /**
     * What stands on the ground along A–B (buildings, woods, trees) in the offline maps, for the
     * line of sight; null where it can't be read. Set by the platform at start-up (it reads the
     * maps where its tile server does).
     */
    var surfaceSource: (suspend (GeoPoint, GeoPoint) -> SurfaceAlong?)? = null

    /** The last line's surface (reading it takes a while): A, B and what was read. */
    private var surfaceCache: Triple<GeoPoint, GeoPoint, SurfaceAlong?>? = null

    /** 1° cells already fetched for the tools this session that didn't come: not again until [retryTerrain]. */
    private val triedCells = HashSet<Pair<Int, Int>>()

    /** Tries again to fetch the terrain that didn't come. */
    fun retryTerrain() {
        triedCells.clear()
        recompute()
    }

    fun open(mode: Mode? = null, a: GeoPoint? = null) {
        val s = _state.value
        _state.value = s.copy(
            active = true,
            mode = mode ?: s.mode,
            a = a ?: s.a,
            next = if ((a ?: s.a) != null) Slot.B else Slot.A,
        )
        recompute()
    }

    fun close() {
        job?.cancel()
        val s = _state.value
        // Keep the settings, drop the points and results.
        _state.value = State(
            mode = s.mode, observerHeightM = s.observerHeightM, targetHeightM = s.targetHeightM, radiusM = s.radiusM,
            radio = s.radio, frequencyMHz = s.frequencyMHz, surface = s.surface,
        )
        // The maps may change before the next time.
        surfaceCache = null
    }

    fun setMode(mode: Mode) {
        val s = _state.value
        if (s.mode == mode) return
        // Sight checks are usually done for someone else standing at B; a viewshed for the ground.
        val target = when (mode) {
            Mode.SIGHT -> if (s.mode == Mode.VIEW && s.targetHeightM == 0.0) 1.7 else s.targetHeightM
            Mode.VIEW -> if (s.mode == Mode.SIGHT && s.targetHeightM == 1.7) 0.0 else s.targetHeightM
            else -> s.targetHeightM
        }
        val usesB = mode == Mode.MEASURE || mode == Mode.SIGHT
        _state.value = s.copy(
            mode = mode,
            targetHeightM = target,
            // With A already placed, the next tap places (or moves) B.
            next = if (usesB && s.a != null) Slot.B else Slot.A,
            los = null,
            viewshed = null,
        )
        recompute()
    }

    /** A tap on the map while the tools are open. */
    fun tap(p: GeoPoint) {
        val s = _state.value
        if (!s.usesB || s.next == Slot.A) setA(p) else setB(p)
    }

    fun select(slot: Slot) {
        _state.value = _state.value.copy(next = slot)
    }

    /**
     * The point (A, or B where the mode has one) within [radiusM] of [p], the nearest; null when
     * there's none (a press there is for the map, or places the selected point).
     */
    fun pointNear(p: GeoPoint, radiusM: Double): Slot? {
        val s = _state.value
        if (!s.active) return null
        return listOfNotNull(
            s.a?.let { Slot.A to app.maparound.routing.Geo.distance(p, it) },
            s.b?.takeIf { s.usesB }?.let { Slot.B to app.maparound.routing.Geo.distance(p, it) },
        ).filter { it.second <= radiusM }.minByOrNull { it.second }?.first
    }

    /** Where [slot]'s point is now, or null. */
    fun pointOf(slot: Slot): GeoPoint? = _state.value.let { if (slot == Slot.A) it.a else it.b }

    /**
     * Moves [slot]'s point to [p] as a finger drags it; it stays the selected one (the next tap
     * moves it again), unlike placing it with a tap.
     */
    fun drag(slot: Slot, p: GeoPoint) {
        val s = _state.value
        _state.value = when (slot) {
            Slot.A -> s.copy(a = p, next = Slot.A, los = null, viewshed = null, higherNearA = null, aGround = null)
            Slot.B -> s.copy(b = p, next = Slot.B, los = null, bGround = null)
        }
        recompute()
    }

    // Moving a point drops the old results at once, so nothing stale stays drawn while recomputing.

    fun setA(p: GeoPoint) {
        val s = _state.value
        _state.value = s.copy(
            a = p,
            next = if (s.usesB && (s.b == null || s.next == Slot.A)) Slot.B else s.next,
            los = null, viewshed = null, higherNearA = null, aGround = null,
        )
        recompute()
    }

    fun setB(p: GeoPoint) {
        _state.value = _state.value.copy(b = p, los = null, bGround = null)
        recompute()
    }

    fun swap() {
        val s = _state.value
        _state.value = s.copy(
            a = s.b, b = s.a, aGround = s.bGround, bGround = s.aGround,
            observerHeightM = s.targetHeightM, targetHeightM = s.observerHeightM,
            los = null, viewshed = null, higherNearA = null,
        )
        recompute()
    }

    fun setHeights(observerM: Double, targetM: Double) {
        val s = _state.value
        val o = observerM.coerceIn(0.0, 5_000.0)
        val t = targetM.coerceIn(0.0, 5_000.0)
        if (o == s.observerHeightM && t == s.targetHeightM) return
        _state.value = s.copy(observerHeightM = o, targetHeightM = t)
        recompute()
    }

    /** Line of sight as a radio link (antenna heights, Fresnel zone, losses) or by eye. */
    fun setRadio(on: Boolean) {
        val s = _state.value
        if (s.radio == on) return
        _state.value = s.copy(radio = on, los = null)
        recompute()
    }

    /** Line of sight with the offline map's buildings and trees, or over bare terrain. */
    fun setSurface(on: Boolean) {
        val s = _state.value
        if (s.surface == on) return
        _state.value = s.copy(surface = on)
        recompute()
    }

    fun setFrequency(mhz: Double) {
        val f = mhz.coerceIn(MIN_MHZ, MAX_MHZ)
        if (f == _state.value.frequencyMHz) return
        _state.value = _state.value.copy(frequencyMHz = f)
        recompute()
    }

    fun setRadius(m: Double) {
        val r = m.coerceIn(MIN_RADIUS, MAX_RADIUS)
        if (r == _state.value.radiusM) return
        _state.value = _state.value.copy(radiusM = r)
        recompute()
    }

    // A point's ground (the map's query).

    /** The ground's height at [p] in metres, from the elevation data on the device; null without it there. */
    fun elevationAt(p: GeoPoint): Double? = terrain()?.elevation(p.lat, p.lon)?.takeIf { !it.isNaN() }?.toDouble()

    /**
     * How steep the ground is at [p] (degrees) and which way it faces (degrees from north, downhill),
     * from the heights [SLOPE_STEP_M] to each side; null without the elevation data there.
     */
    fun slopeAt(p: GeoPoint): Pair<Double, Double>? {
        val dem = terrain() ?: return null
        val dLat = SLOPE_STEP_M / 111_320.0
        val dLon = dLat / cos(p.lat * PI / 180).coerceAtLeast(0.01)
        fun h(lat: Double, lon: Double) = dem.elevation(lat, lon).toDouble().takeIf { !it.isNaN() }
        val n = h(p.lat + dLat, p.lon) ?: return null
        val s = h(p.lat - dLat, p.lon) ?: return null
        val e = h(p.lat, p.lon + dLon) ?: return null
        val w = h(p.lat, p.lon - dLon) ?: return null
        val east = (e - w) / (2 * SLOPE_STEP_M)
        val north = (n - s) / (2 * SLOPE_STEP_M)
        val slope = kotlin.math.atan(kotlin.math.sqrt(east * east + north * north)) * 180 / PI
        return slope to (kotlin.math.atan2(-east, -north) * 180 / PI).mod(360.0)
    }

    /** Gets the elevation data around [p] if it's missing, without asking: null when it's there or coming, else why not. */
    fun fetchTerrainAt(p: GeoPoint): String? {
        val t = terrainData ?: return null
        return t.ensure(T.tools.thisArea, GeoBounds(p.lat - 0.01, p.lon - 0.01, p.lat + 0.01, p.lon + 0.01))
    }

    /** Whether elevation data that exists for around [p] isn't on the device yet. */
    fun terrainMissingAt(p: GeoPoint): Boolean =
        terrainData?.missingCells(GeoBounds(p.lat - 0.01, p.lon - 0.01, p.lat + 0.01, p.lon + 0.01))?.isNotEmpty() == true

    /** Changes whenever more elevation data arrives. */
    val terrainVersion: Int get() = terrainSource()?.second ?: -1

    private const val SLOPE_STEP_M = 30.0

    private fun terrain(): DemIndex? {
        val (dir, version) = terrainSource() ?: return null
        if (version != demVersion || dem == null) {
            dem = DemIndex(dir).takeUnless { it.isEmpty }
            demVersion = version
        }
        return dem
    }

    /** The ground line of sight or the viewshed need, or null. */
    private fun neededArea(s: State): GeoBounds? = when {
        s.mode == Mode.SIGHT && s.a != null && s.b != null ->
            GeoBounds(minOf(s.a.lat, s.b.lat), minOf(s.a.lon, s.b.lon), maxOf(s.a.lat, s.b.lat), maxOf(s.a.lon, s.b.lon))
        s.mode == Mode.VIEW && s.a != null -> {
            val dLat = s.radiusM / 111_320.0
            val dLon = dLat / cos(s.a.lat * PI / 180).coerceAtLeast(0.05)
            GeoBounds(s.a.lat - dLat, s.a.lon - dLon, s.a.lat + dLat, s.a.lon + dLon)
        }
        else -> null
    }

    /**
     * Starts fetching the terrain [s] needs, if some is missing: true while it downloads (the
     * results wait for it). Cells that didn't come are left to [retryTerrain].
     */
    private fun fetchTerrain(s: State): Boolean {
        val t = terrainData ?: return false
        val area = neededArea(s) ?: return false
        val missing = t.missingCells(area)
        if (missing.isEmpty()) {
            _state.value = _state.value.copy(terrainProgress = null, terrainProblem = null)
            return false
        }
        val fresh = missing.filterNot { it in triedCells }
        if (fresh.isEmpty()) {
            // Tried and they didn't come (no connection?): compute with what there is.
            if (_state.value.terrainProblem == null) {
                _state.value = _state.value.copy(terrainProgress = null, terrainProblem = T.tools.terrainNoConnection)
            }
            return false
        }
        val problem = t.ensure(T.tools.thisArea, area)
        if (problem != null) {
            _state.value = _state.value.copy(terrainProgress = null, terrainProblem = problem)
            return false
        }
        triedCells += fresh
        val p = t.state.value.progress
        _state.value = _state.value.copy(
            busy = true, needsTerrain = true, los = null, viewshed = null, terrainProblem = null,
            terrainProgress = (p?.done ?: 0) to (p?.total ?: missing.size),
        )
        return true
    }

    private fun recompute() {
        job?.cancel()
        val s = _state.value
        if (!s.active) return
        if (fetchTerrain(s)) return
        _state.value = _state.value.copy(busy = s.mode == Mode.SIGHT || s.mode == Mode.VIEW, terrainProgress = null)
        job = scope.launch {
            delay(150) // let slider drags and quick taps settle
            try {
                val result = withContext(Dispatchers.Default) { compute(s) }
                _state.value = _state.value.copy(
                    aGround = result.aGround, bGround = result.bGround,
                    los = result.los, viewshed = result.viewshed,
                    needsTerrain = result.needsTerrain, higherNearA = result.higherNearA, busy = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false, los = null, viewshed = null)
            }
        }
    }

    private class Result(
        val aGround: Double?,
        val bGround: Double?,
        val los: LineOfSight?,
        val viewshed: Viewshed?,
        val needsTerrain: Boolean,
        val higherNearA: Pair<GeoPoint, Double>?,
    )

    private suspend fun compute(s: State): Result {
        val dem = terrain()
        val elevation = Elevation { lat, lon -> dem?.elevation(lat, lon) ?: Float.NaN }
        fun ground(p: GeoPoint?) = p?.let { elevation.at(it.lat, it.lon).toDouble().takeUnless(Double::isNaN) }
        val aGround = ground(s.a)
        val bGround = if (s.usesB) ground(s.b) else null
        val needs = (s.mode == Mode.SIGHT && s.a != null && s.b != null && (aGround == null || bGround == null)) ||
            (s.mode == Mode.VIEW && s.a != null && aGround == null)
        // Sample about as finely as the terrain data (30 m for 1″ tiles, 90 m for 3″).
        val stepM = ((dem?.finestStep ?: (1.0 / 1200)) * 111_000 * 0.8).coerceAtLeast(20.0)
        val los = if (s.mode == Mode.SIGHT && s.a != null && s.b != null && !needs) {
            val surface = if (s.surface) surface(s.a, s.b) else null
            LineOfSight.compute(elevation, s.a, s.b, s.observerHeightM, s.targetHeightM, stepM, s.frequencyMHz.takeIf { s.radio }, surface)
        } else {
            null
        }
        val ctx = coroutineContext
        val viewshed = if (s.mode == Mode.VIEW && s.a != null && !needs) {
            val size = (2 * s.radiusM / stepM).toInt().coerceIn(41, 601)
            Viewshed.compute(elevation, s.a, s.radiusM, s.observerHeightM, s.targetHeightM, size, stepM) { !ctx.isActive }
        } else {
            null
        }
        // Standing just below a rounded-off top hides a lot: offer to move up (3 m+ higher within 100 m).
        val higher = if ((s.mode == Mode.SIGHT || s.mode == Mode.VIEW) && s.a != null && aGround != null) {
            highestNear(elevation, s.a)?.takeIf { it.second > aGround + 3 }
        } else {
            null
        }
        return Result(aGround, bGround, los, viewshed, needs, higher)
    }

    /** What stands along A–B, read once a line ([surfaceCache]); null where it can't be read. */
    private suspend fun surface(a: GeoPoint, b: GeoPoint): SurfaceAlong? {
        surfaceCache?.let { (ca, cb, found) -> if (ca == a && cb == b) return found }
        val source = surfaceSource ?: return null
        val found = try {
            source(a, b)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        surfaceCache = Triple(a, b, found)
        return found
    }

    const val MIN_RADIUS = 250.0
    const val MAX_RADIUS = 25_000.0
    const val MIN_MHZ = 1.0
    const val MAX_MHZ = 100_000.0

    /** Common bands for the frequency picker: label (in the app's language) and MHz. */
    val BANDS: List<Pair<String, Double>>
        get() = listOf(
            T.tools.bandVhfAmateur to 145.0,
            T.tools.bandMarineVhf to 156.8,
            "LoRa 433 MHz (EU433)" to 433.0,
            "PMR446" to 446.0,
            "FRS / GMRS" to 462.6,
            "LoRa 868 MHz (EU868)" to 868.0,
            "LoRa 915 MHz (US / ANZ)" to 915.0,
            "2.4 GHz (LoRa 2.4, Wi-Fi)" to 2_440.0,
            T.tools.band5800 to 5_800.0,
        )
}
