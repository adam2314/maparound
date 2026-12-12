package app.maparound.ui

import androidx.compose.runtime.withFrameNanos
import app.maparound.map.MapSurface
import app.maparound.party.PartyIcon
import app.maparound.routing.NavGlide
import app.maparound.routing.NavView
import app.maparound.routing.RouteProfile
import kotlin.math.abs

/**
 * While navigating, on a map that can move every frame ([MapSurface.glidesNavigation]): our
 * marker, and the view while [following], drawn where [glide] has us, about 30 times a second
 * (nothing is drawn again while nothing moves). The view comes from where the map is each time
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
        if (s == null || i != shownIcon || !samePlace(s, f) || s.heading != f.heading) {
            map.showMe(f.lat, f.lon, f.heading, i)
            shown = f
            shownIcon = i
        }
        if (follow && f != viewed) {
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
        RouteProfile.BIKE -> PartyIcon.Group.BIKE to PartyIcon.CYCLIST
        RouteProfile.HIKE -> PartyIcon.Group.PERSON to PartyIcon.HIKE
        RouteProfile.LINE -> return my?.code ?: 0
    }
    return (my?.takeIf { it.group == group } ?: usual).code
}

private fun samePlace(a: NavGlide.Frame, b: NavGlide.Frame) = abs(a.lat - b.lat) < 1e-8 && abs(a.lon - b.lon) < 1e-8

/** About 30 frames a second (a frame of 60, 90 or 120 a second comes a little early). */
private const val FRAME_MS = 28L
