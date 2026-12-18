package app.maparound.three

/**
 * A marker on the 3D view's ground: my position, a party member, a meeting point, a house number.
 * [image] is the 2D map's marker image name ([app.maparound.map.maplibre.MarkerIcons]): it looks the
 * same, centred on its point, [aboveM] over the ground (a house number on its building's roof).
 * [minor]: shown only where it keeps clear of the others (the house numbers).
 */
data class Marker3D(val lat: Double, val lon: Double, val image: String, val aboveM: Float = 0f, val minor: Boolean = false)
