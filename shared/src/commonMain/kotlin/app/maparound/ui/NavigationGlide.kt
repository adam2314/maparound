package app.maparound.ui

import androidx.compose.runtime.withFrameNanos
import app.maparound.map.MapSurface
import app.maparound.party.PartyIcon
import app.maparound.routing.NavGlide
import app.maparound.routing.NavView
import app.maparound.routing.RouteProfile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow

/**
 * While navigating, on a map that can move every frame ([MapSurface.glidesNavigation]): our
 * marker, and the view while [following], drawn where [glide] has us, up to 30 times a second
 * (nothing is drawn again until it has moved a third of a pixel). The view comes from where the map is each time
 * [following] starts (navigation's start, back from a look around). [clock]: [app.maparound.sensors.GeoFix.elapsedMs]'s.
 * Runs until cancelled.
 */
internal suspend fun glideNavigation(
    map: MapSurface,
    glide: NavGlide,
    view: NavView,
    clock: () -> Long,
    following: () -> Boolean,
    tilted: () -> Boolean,
    icon: () -> Int,
) {
    var followed = false
    var lastMs = Long.MIN_VALUE
    var shown: NavGlide.Frame? = null
    var shownIcon = -1
    var viewed: NavGlide.Frame? = null
    while (true) {
        val now = withFrameNanos { clock() }
        if (lastMs != Long.MIN_VALUE && now - lastMs < FRAME_MS) continue
        lastMs = now
        val follow = following()
        if (follow && !followed) {
            val at = map.position()
            glide.cameraAt(at.lat, at.lon, map.zoomLevel(), map.viewFrame()?.bearing ?: 0.0)
            viewed = null
        }
        followed = follow
        val f = glide.frame(now, view.bearing, view.zoom, tilted()) ?: continue
        val i = icon()
        val s = shown
        if (s == null || i != shownIcon || moved(s.lat, s.lon, f.lat, f.lon, f.zoom) || turned(s.heading, f.heading, 0.5)) {
            map.showMe(f.lat, f.lon, f.heading, i)
            shown = f
            shownIcon = i
        }
        if (follow && (viewed == null || cameraMoved(viewed, f))) {
            map.navigationFrame(f.camLat, f.camLon, f.zoom, f.bearing, f.pitch, f.anchor)
            viewed = f
        }
    }
}

/** Our marker's icon on a route for [profile]: [mine] (my party icon) when it's one for that way of travelling (a 4×4 for the car), else the usual one; on a drawn line mine, or the plain dot. */
internal fun travelIcon(profile: RouteProfile, mine: Int?): Int {
    val my = mine?.let(PartyIcon::of)?.takeIf { it != PartyIcon.LETTER }
    val (group, usual) = when (profile) {
        RouteProfile.CAR -> PartyIcon.Group.VEHICLE to PartyIcon.CAR
        RouteProfile.JEEP -> PartyIcon.Group.VEHICLE to PartyIcon.OFFROAD
        RouteProfile.BIKE -> PartyIcon.Group.BIKE to PartyIcon.CYCLIST
        RouteProfile.HIKE -> PartyIcon.Group.PERSON to PartyIcon.HIKE
        RouteProfile.LINE -> return my?.code ?: 0
    }
    return (my?.takeIf { it.group == group } ?: usual).code
}

/**
 * Moved [MIN_PX] of a pixel or more at [zoom]. Less can't be seen, and drawing the map again for
 * it 30 times a second ran the battery down: walking moves ~5 cm a frame, and a pixel is ~½ m at
 * zoom 17, so on foot the map moves ~5 times a second (in a car, every frame).
 */
private fun moved(lat1: Double, lon1: Double, lat2: Double, lon2: Double, zoom: Double): Boolean {
    val k = cos(lat2 * PI / 180)
    val metresPerPx = 78_271.517 * k / 2.0.pow(zoom)
    val dy = (lat2 - lat1) * 111_320.0
    val dx = (lon2 - lon1) * 111_320.0 * k
    val min = MIN_PX * metresPerPx
    return dx * dx + dy * dy >= min * min
}

/** Turned by more than [min] degrees (or now known, or no longer). */
private fun turned(a: Double?, b: Double?, min: Double): Boolean =
    if (a == null || b == null) a != b else abs((a - b + 540.0) % 360.0 - 180.0) > min

/** The view changed by about a third of a pixel or more, at the screen's edge too. */
private fun cameraMoved(a: NavGlide.Frame, b: NavGlide.Frame): Boolean =
    moved(a.camLat, a.camLon, b.camLat, b.camLon, b.zoom) || turned(a.bearing, b.bearing, 0.02) ||
        abs(a.zoom - b.zoom) > 0.0005 || abs(a.pitch - b.pitch) > 0.02 || a.anchor != b.anchor

private const val MIN_PX = 0.3

/** About 30 frames a second (a frame of 60, 90 or 120 a second comes a little early). */
private const val FRAME_MS = 28L
