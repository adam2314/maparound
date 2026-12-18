package app.maparound.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import app.maparound.data.LocalMap
import app.maparound.data.LocalOfflineData
import app.maparound.map.AheadView
import app.maparound.map.HouseNumber
import app.maparound.map.HouseNumbers
import app.maparound.map.MapSurface
import app.maparound.routing.NavGlide
import app.maparound.routing.NavView
import app.maparound.routing.NavigationSession
import app.maparound.sensors.GeoFix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// The house numbers round us, written on their buildings: on the map while navigating, and in the 3D view.

/**
 * While [navigating]: the house numbers ahead of our marker (round it while we stand) on [map],
 * clear of it, from the installed [maps]. [location]: the GPS's fix.
 */
@Composable
internal fun HouseNumbersOnMap(map: MapSurface, maps: List<LocalMap>, navigating: Boolean, location: () -> GeoFix?) {
    val paths = remember(maps) { mapPaths(maps) }
    LaunchedEffect(map, paths, navigating) {
        try {
            // Navigation's map: tilted (or flat, then they're a little further on than need be).
            val view = { lat: Double -> map.viewFrame()?.let { AheadView.of(it.zoom, lat, NavView.PITCH) } }
            if (navigating) {
                val glides = map.glidesNavigation
                val where = combine(snapshotFlow(location), NavigationSession.state) { fix, s -> if (glides) asShown(fix, s) else fix }
                houseNumbersAround(paths, where, view).collect(map::setHouseNumbers)
            }
        } finally {
            map.setHouseNumbers(emptyList())
        }
    }
}

/** The house numbers round [me] (the 3D view's), from the installed maps. */
@Composable
internal fun rememberHouseNumbers(me: GeoFix?): List<HouseNumber> {
    val maps by LocalOfflineData.current.maps.files.collectAsState()
    val paths = remember(maps) { mapPaths(maps) }
    val fix = rememberUpdatedState(me)
    val numbers by produceState(emptyList<HouseNumber>(), paths) {
        houseNumbersAround(paths, snapshotFlow { fix.value }).collect { value = it }
    }
    return numbers
}

private fun mapPaths(maps: List<LocalMap>): List<String> = maps.filterNot { it.isWorld }.map { it.path }

/**
 * [fix] where navigation's gliding map shows us ([NavGlide]): held on the route, going its way (the
 * GPS's fix can be a street off); off the route, as it is.
 */
private fun asShown(fix: GeoFix?, s: NavigationSession.State): GeoFix? {
    if (fix == null || !NavGlide.heldOnRoute(s)) return fix
    val p = s.progress ?: return fix
    val points = s.route?.points ?: return fix
    val way = NavView.bearingAhead(points, p.alongM) ?: return fix
    return fix.copy(lat = p.onRoute.lat, lon = p.onRoute.lon, bearingDeg = way.toFloat())
}

/** Looked at again when we've moved this far. */
private const val MOVE_M = 8.0

/** How far on (seconds at our speed) our marker gets from a fix: the fix's age, and the next one's coming. */
private const val LEAD_S = 1.5

private const val M_PER_DEG = 111_320.0

/** Moving at least this fast, the way we go is known: the GPS's course, else the way we moved. */
private const val MOVING_MPS = 1.0f

/**
 * The house numbers round each of [fixes] (with a [view], navigation's: ahead of it while moving, as
 * the map shows the way ahead at a fix's latitude) when it's [MOVE_M] from the last one looked at
 * (none without a fix), read from the offline maps at [paths] off the main thread.
 */
private fun houseNumbersAround(
    paths: List<String>,
    fixes: Flow<GeoFix?>,
    view: ((Double) -> AheadView?)? = null,
): Flow<List<HouseNumber>> = flow {
    if (paths.isEmpty()) {
        emit(emptyList())
        return@flow
    }
    val numbers = withContext(Dispatchers.Default) { HouseNumbers(paths) }
    try {
        var lastLat = Double.NaN
        var lastLon = 0.0
        fixes.collect { fix ->
            if (fix == null) {
                if (!lastLat.isNaN()) emit(emptyList())
                lastLat = Double.NaN
                return@collect
            }
            var moved: Double? = null
            if (!lastLat.isNaN()) {
                val dy = (fix.lat - lastLat) * M_PER_DEG
                val dx = (fix.lon - lastLon) * M_PER_DEG * cos(fix.lat * PI / 180)
                if (hypot(dx, dy) < MOVE_M) return@collect
                moved = atan2(dx, dy) * 180 / PI
            }
            lastLat = fix.lat
            lastLon = fix.lon
            // No speed (some browsers): having moved [MOVE_M] says we're going.
            val moving = view != null && (fix.speedMps?.let { it >= MOVING_MPS } ?: true)
            val heading = if (moving) fix.bearingDeg?.toDouble() ?: moved else null
            if (heading == null) {
                emit(withContext(Dispatchers.Default) { numbers.near(fix.lat, fix.lon) })
                return@collect
            }
            // The map's scale read here, on the collector's (main) thread.
            val shown = view?.invoke(fix.lat)
            // Our marker glides on from the fix till the next one: looked at from where it'll be.
            val lead = (fix.speedMps ?: 0f) * LEAD_S
            val r = heading * PI / 180
            val lat = fix.lat + lead * cos(r) / M_PER_DEG
            val lon = fix.lon + lead * sin(r) / (M_PER_DEG * cos(fix.lat * PI / 180))
            emit(withContext(Dispatchers.Default) { numbers.ahead(lat, lon, heading, shown) })
        }
    } finally {
        numbers.close()
    }
}
