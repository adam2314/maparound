package app.maparound.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconToggleButton
import androidx.compose.material.icons.filled.Grid4x4
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.maparound.data.LocalPrefs
import app.maparound.i18n.T
import app.maparound.i18n.ltr
import app.maparound.routing.Geo
import androidx.compose.ui.text.style.TextOverflow
import app.maparound.routing.GeoPoint
import app.maparound.sensors.DeviceSensors
import app.maparound.sensors.GeoFix
import app.maparound.sensors.LocalDeviceSensors
import app.maparound.share.Shared
import app.maparound.share.SharedLinks
import app.maparound.shared.util.fixed
import app.maparound.shared.util.localFixed
import app.maparound.shared.util.localSigned
import app.maparound.shared.util.nowMillis
import app.maparound.shared.util.toDegrees
import app.maparound.tools.CoordFormat
import app.maparound.tools.Coords
import app.maparound.tools.Geodesy
import app.maparound.tools.LineOfSight
import app.maparound.tools.ToolsSession
import app.maparound.tools.ToolsSession.Mode
import app.maparound.tools.ToolsSession.Slot
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal val Visible = Color(0xFF2E7D32)
internal val Hidden = Color(0xFFC62828)
internal val Partial = Color(0xFFE08600)
/** The Fresnel zone on the profile. */
internal val ZoneColor = Color(0xFF1E88E5)

/** Magnetic declination (degrees east) at a point, from the World Magnetic Model built into Android. */
fun declinationAt(sensors: DeviceSensors, p: GeoPoint): Float = sensors.declination(p.lat, p.lon, 0.0, nowMillis())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsPanel(
    state: ToolsSession.State,
    myLocation: GeoFix?,
    mapCenter: () -> GeoPoint,
    onShowPoint: (GeoPoint) -> Unit,
    onShare: (GeoPoint) -> Unit,
    /** Goes to where terrain is downloaded; null where the platform has no such place yet. */
    onGetTerrain: (() -> Unit)?,
    /** Folded away to one line, so the map shows ([MapDrawer]). */
    folded: Boolean = false,
    onFold: (Boolean) -> Unit = {},
    /** The drainage basin at A (Mode.BASIN), worked out by the map screen; null: none (no tap, no elevation data). */
    basin: BasinView? = null,
    /** Pins a point of the basin's (its highest, where its water ends) on the map. */
    onPin: (GeoPoint, String) -> Unit = { _, _ -> },
) {
    val format by LocalPrefs.current.coordFormat.collectAsState()
    val bearing = rememberCompassBearing()
    MapDrawer(
        folded, onFold,
        summary = {
            Text(state.mode.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text(toolsSummary(state, format, bearing, basin), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Tip(T.tools.closeTools) { IconButton(onClick = { ToolsSession.close() }) { Icon(Icons.Filled.Close, contentDescription = T.tools.closeTools) } }
        },
    ) {
        Column(
            Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    Mode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = state.mode == m,
                            onClick = { ToolsSession.setMode(m) },
                            shape = SegmentedButtonDefaults.itemShape(i, Mode.entries.size),
                            icon = {},
                        ) { Text(m.label, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                    }
                }
                Tip(T.tools.closeTools) { IconButton(onClick = { ToolsSession.close() }) { Icon(Icons.Filled.Close, contentDescription = T.tools.closeTools) } }
            }
            when (state.mode) {
                Mode.MEASURE -> MeasureBody(state, myLocation)
                Mode.SIGHT -> SightBody(state, myLocation, onGetTerrain, bearing)
                Mode.VIEW -> ViewshedBody(state, myLocation, onGetTerrain)
                Mode.COORDS -> CoordsBody(state, myLocation, mapCenter, onShowPoint, onShare)
                Mode.BASIN -> when {
                    state.a == null -> Hint(T.tools.basinHint)
                    basin == null -> Text(T.stats.basinNoData, style = MaterialTheme.typography.bodyMedium)
                    else -> BasinContent(basin, onPin)
                }
            }
        }
    }
}

/** The tool's result in a line, for its folded drawer: "1.2 km · 45°", "B is in sight from A · 3 km"… */
private fun toolsSummary(s: ToolsSession.State, format: CoordFormat, bearing: (GeoPoint, GeoPoint) -> String, basin: BasinView?): String {
    val a = s.a
    val b = s.b
    return when (s.mode) {
        Mode.MEASURE, Mode.SIGHT -> when {
            a == null -> T.tools.chipTapMap("A")
            b == null -> T.tools.chipTapMap("B")
            s.mode == Mode.SIGHT && s.needsTerrain -> T.tools.terrainNeeded
            s.mode == Mode.SIGHT -> s.los?.let { los ->
                (if (los.targetVisible) T.tools.bInSight else T.tools.bHidden) + " · " + Fmt.distance(los.distanceM.toFloat())
            } ?: "…"
            else -> "${Fmt.distance(Geo.distance(a, b).toFloat())} · ${bearing(a, b)}"
        }
        Mode.VIEW -> when {
            a == null -> T.tools.chipTapMap(T.tools.observer)
            s.needsTerrain -> T.tools.terrainNeeded
            else -> s.viewshed?.let { vs ->
                T.tools.percentInSight((vs.visibleFraction * 100).roundToInt()) + " " + T.tools.within(Fmt.distance(vs.radiusM.toFloat()))
            } ?: "…"
        }
        Mode.COORDS -> a?.let { formatPoint(it.lat, it.lon, format) } ?: T.tools.chipTapMap("A")
        Mode.BASIN -> when {
            a == null -> T.tools.basinTapMap
            basin == null -> T.stats.basinNoData
            else -> basinSummary(basin)
        }
    }
}

// ---- A / B points ------------------------------------------------------------------------------------

@Composable
private fun PointsRow(state: ToolsSession.State, myLocation: GeoFix?, onProject: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PointChip("A", state.a, state.aGround, state.next == Slot.A) { ToolsSession.select(Slot.A) }
        PointChip("B", state.b, state.bGround, state.next == Slot.B) { ToolsSession.select(Slot.B) }
        Spacer(Modifier.weight(1f))
        Tip(T.tools.putAtMyLocation(state.next.name)) { IconButton(
            onClick = { myLocation?.let { val p = GeoPoint(it.lat, it.lon); if (state.next == Slot.A) ToolsSession.setA(p) else ToolsSession.setB(p) } },
            enabled = myLocation != null,
        ) { Icon(Icons.Filled.MyLocation, contentDescription = T.tools.putAtMyLocation(state.next.name)) } }
        Tip(T.tools.swapAB) { IconButton(onClick = { ToolsSession.swap() }, enabled = state.a != null || state.b != null) {
            Icon(Icons.Filled.SwapHoriz, contentDescription = T.tools.swapAB)
        } }
        if (onProject != null) {
            Tip(T.tools.placeBByBearing) { IconButton(onClick = onProject, enabled = state.a != null) {
                Icon(Icons.Filled.Explore, contentDescription = T.tools.placeBByBearing)
            } }
        }
    }
}

@Composable
private fun PointChip(name: String, p: GeoPoint?, ground: Double?, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                when {
                    p == null -> T.tools.chipTapMap(name)
                    ground != null -> T.tools.chipHeight(name, Fmt.height(ground))
                    else -> name
                },
                maxLines = 1,
            )
        },
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---- azimuth & range ----------------------------------------------------------------------------------

/** The magnetic bearing for a true one, at [at] (WMM declination). */
private fun magnetic(sensors: DeviceSensors, trueDeg: Double, at: GeoPoint): Double =
    ((trueDeg - declinationAt(sensors, at)) % 360 + 360) % 360

/**
 * A bearing from A to B as the compass shows it, to follow it with one: from the north it's set to
 * (true or magnetic, on its screen or the azimuth tool's), in degrees or mils ([Fmt.compass]).
 */
@Composable
private fun rememberCompassBearing(): (GeoPoint, GeoPoint) -> String {
    val sensors = LocalDeviceSensors.current
    val trueNorth by LocalPrefs.current.trueNorth.collectAsState()
    return { a, b ->
        val az = Geodesy.bearing(a, b)
        Fmt.compass((if (trueNorth) az else magnetic(sensors, az, a)).toFloat())
    }
}

@Composable
private fun MeasureBody(state: ToolsSession.State, myLocation: GeoFix?) {
    val sensors = LocalDeviceSensors.current
    val prefs = LocalPrefs.current
    val trueNorth by prefs.trueNorth.collectAsState()
    var project by remember { mutableStateOf(false) }
    PointsRow(state, myLocation, onProject = { project = true })
    val a = state.a
    val b = state.b
    if (a == null || b == null) {
        Hint(if (a == null) T.tools.measureTapA else T.tools.measureTapB)
    } else {
        val dist = Geo.distance(a, b)
        // From the north the compass is set to (and the back bearing too, as at B), in its units.
        val az = Geodesy.bearing(a, b)
        val back = Geodesy.bearing(b, a)
        val main = if (trueNorth) az else magnetic(sensors, az, a)
        val other = if (trueNorth) magnetic(sensors, az, a) else az
        val backMain = if (trueNorth) back else magnetic(sensors, back, b)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(Fmt.distance(dist.toFloat()), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(Fmt.compass(main.toFloat()), style = MaterialTheme.typography.headlineSmall)
        }
        // The same switch as the compass's: either one sets both.
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(selected = !trueNorth, onClick = { prefs.setTrueNorth(false) }, shape = SegmentedButtonDefaults.itemShape(0, 2), icon = {}) {
                Text(T.sensors.magneticNorth, maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
            SegmentedButton(selected = trueNorth, onClick = { prefs.setTrueNorth(true) }, shape = SegmentedButtonDefaults.itemShape(1, 2), icon = {}) {
                Text(T.sensors.trueNorth, maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
        }
        Text(
            // The other north; mils besides, unless directions are in mils already.
            T.tools.otherNorthMilsBack(
                trueOther = !trueNorth,
                other = Fmt.compass(other.toFloat()),
                mils = Geodesy.mils(main).takeIf { app.maparound.i18n.Units.current.direction != app.maparound.i18n.DirectionFormat.MILS },
                back = Fmt.compass(backMain.toFloat()),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        val ga = state.aGround
        val gb = state.bGround
        if (ga != null && gb != null && dist > 1) {
            val dh = gb - ga
            val angle = toDegrees(atan2(dh, dist))
            Text(
                T.tools.heightChange(
                    Fmt.height(ga), Fmt.height(gb), "${signed(Fmt.heightNumber(dh))} ${Fmt.heightUnit}", localSigned(angle, 1),
                    if (abs(dh) > dist * 0.05) Fmt.distance(sqrt(dist * dist + dh * dh).toFloat()) else null,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            T.tools.bearingNote(magnetic = !trueNorth, declination = localSigned(declinationAt(sensors, a).toDouble(), 1)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (project && a != null) {
        ProjectDialog(a, trueNorth, onDismiss = { project = false }) { ToolsSession.setB(it); project = false }
    }
}

private fun signed(v: Int) = if (v > 0) "+$v" else "$v"

@Composable
private fun ProjectDialog(from: GeoPoint, trueNorth: Boolean, onDismiss: () -> Unit, onPlace: (GeoPoint) -> Unit) {
    val sensors = LocalDeviceSensors.current
    var bearing by remember { mutableStateOf("") }
    var distance by remember { mutableStateOf("") }
    // As the compass reads, to start with.
    var mils by remember { mutableStateOf(app.maparound.i18n.Units.current.direction == app.maparound.i18n.DirectionFormat.MILS) }
    var magnetic by remember { mutableStateOf(!trueNorth) }
    val b = bearing.replace(',', '.').toDoubleOrNull()
    val d = parseDistance(distance)
    val max = if (mils) 6400.0 else 360.0
    val valid = b != null && b >= 0 && b < max && d != null && d > 0 && d <= 2_000_000
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T.tools.placeBTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !mils, onClick = { mils = false }, shape = SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text(T.tools.degrees) }
                    SegmentedButton(selected = mils, onClick = { mils = true }, shape = SegmentedButtonDefaults.itemShape(1, 2), icon = {}) { Text(T.tools.mils6400) }
                }
                OutlinedTextField(
                    bearing, { bearing = it.take(8) },
                    label = { Text(if (mils) T.tools.bearingMils else T.tools.bearingDegrees) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(T.tools.magneticBearing, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = magnetic, onCheckedChange = { magnetic = it })
                }
                OutlinedTextField(
                    distance, { distance = it.take(12) },
                    label = { Text(T.tools.distanceField) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                var trueBearing = if (mils) b!! * 360 / 6400 else b!!
                if (magnetic) trueBearing += declinationAt(sensors, from)
                onPlace(Geodesy.destination(from, (trueBearing + 360) % 360, d!!))
            }) { Text(T.tools.placeB) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(T.common.cancel) } },
    )
}

private fun parseDistance(text: String): Double? {
    val m = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*(km|m|mi|nm)?\s*$""", RegexOption.IGNORE_CASE).find(text) ?: return null
    val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    return when (m.groupValues[2].lowercase()) {
        "km" -> v * 1000
        "mi" -> v * 1609.344
        "nm" -> v * 1852
        else -> v
    }
}

// ---- line of sight -------------------------------------------------------------------------------------

@Composable
private fun SightBody(state: ToolsSession.State, myLocation: GeoFix?, onGetTerrain: (() -> Unit)?, bearing: (GeoPoint, GeoPoint) -> String) {
    PointsRow(state, myLocation)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CellTower, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(T.tools.radioLink, style = MaterialTheme.typography.bodyLarge)
            Text(T.tools.radioLinkDetail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(state.radio, ToolsSession::setRadio)
    }
    if (state.radio) {
        HeightsRow(state, T.tools.antennaA, T.tools.antennaB)
        FrequencyPicker(state.frequencyMHz)
    } else {
        HeightsRow(state, T.tools.eyeA, T.tools.targetB)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Park, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(T.tools.buildingsAndTrees, style = MaterialTheme.typography.bodyLarge)
            Text(T.tools.buildingsAndTreesDetail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(state.surface, ToolsSession::setSurface)
    }
    HigherGroundHint(state)
    val a = state.a
    val b = state.b
    when {
        a == null -> Hint(if (state.radio) T.tools.radioTapA else T.tools.sightTapA)
        b == null -> Hint(if (state.radio) T.tools.radioTapB else T.tools.sightTapB)
        state.needsTerrain -> TerrainNeeded(state, onGetTerrain)
        state.los?.fresnel != null -> RadioResult(state.los, a, b, bearing)
        state.los != null -> {
            val los = state.los
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (los.targetVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                    contentDescription = null,
                    tint = if (los.targetVisible) Visible else Hidden,
                )
                Text(
                    if (los.targetVisible) T.tools.bInSight else T.tools.bHidden,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (los.targetVisible) Visible else Hidden,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text("${Fmt.distance(los.distanceM.toFloat())} · ${bearing(a, b)}", style = MaterialTheme.typography.bodyMedium)
            }
            val o = los.obstacle
            val cover = o?.cover?.takeIf { coverInTheWay(los, o) }
            Text(
                when {
                    los.targetVisible && los.surface?.isEmpty == false -> T.tools.clearsAllBy(Fmt.height(max(0.0, los.marginM)))
                    los.targetVisible -> T.tools.clearsBy(Fmt.height(max(0.0, los.marginM)))
                    o != null && cover != null -> T.tools.blockedByCover(
                        coverInSentence(cover.kind), Fmt.distance(o.distanceM.toFloat()), coverHeight(cover), Fmt.height(-los.marginM),
                    )
                    o != null -> T.tools.blockedAt(Fmt.distance(o.distanceM.toFloat()), Fmt.height(o.groundM), Fmt.height(groundAbove(los, o)))
                    else -> T.tools.blockedByTerrain
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!los.targetVisible && los.bareVisible) {
                Text(T.tools.bareWouldSee, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SightProfile(los, 170.dp, ToolsSession::setHeights)
            Text(
                sightNote(los, radio = false),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}

/** A radio link's verdict: how much of the first Fresnel zone is clear, and the path loss. */
@Composable
private fun RadioResult(los: LineOfSight, a: GeoPoint, b: GeoPoint, bearing: (GeoPoint, GeoPoint) -> String) {
    val f = los.fresnel ?: return
    val t = f.tightest
    val (title, color) = when {
        !los.targetVisible -> T.tools.radioBlocked to Hidden
        f.clearance >= LineOfSight.Fresnel.RULE -> T.tools.radioClear to Visible
        else -> T.tools.fresnelPartlyBlocked to Partial
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.CellTower, contentDescription = null, tint = color)
        Text(title, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("${Fmt.distance(los.distanceM.toFloat())} · ${bearing(a, b)}", style = MaterialTheme.typography.bodyMedium)
    }
    // The tightest point's distance from A.
    val where = t?.let { Fmt.distance(it.distanceM.toFloat()) } ?: ""
    val extra = f.obstructionLossDb.roundToInt()
    // A building or trees at the tightest point: named, with their height (unless the ground under them is in the way too).
    val what = t?.takeIf { coverInTheWay(los, it) }?.cover?.let { T.tools.coverHigh(coverStart(it.kind), coverHeight(it)) }
    Text(
        when {
            t == null || f.clearance >= 1 -> T.tools.fresnelAllClear
            f.clearance >= LineOfSight.Fresnel.RULE -> T.tools.fresnelMostlyClear(percent(f.clearance), where)
            f.clearance > 0 && what != null -> T.tools.fresnelPartlyBy(what, where, percent(f.clearance), extra)
            f.clearance > 0 -> T.tools.fresnelPartly(where, percent(f.clearance), extra)
            else -> {
                val above = Fmt.height(if (what == null && t.cover != null) groundAbove(los, t) else -f.clearance * f.radiusAt(t.distanceM, los.distanceM))
                if (what != null) T.tools.fresnelAboveBy(what, where, above, extra) else T.tools.fresnelAbove(where, above, extra)
            }
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        T.tools.pathLoss(f.totalLossDb.roundToInt(), f.freeSpaceLossDb.roundToInt(), extra.takeIf { it > 0 }, Fmt.height(f.midRadiusM)),
        style = MaterialTheme.typography.bodyMedium,
    )
    SightProfile(los, 180.dp, ToolsSession::setHeights)
    Text(
        sightNote(los, radio = true),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Whether what stands at [s] (a building, trees) is what's in the way there: the ground under it
 * is below the sight line. Else it's the ground that's named.
 */
private fun coverInTheWay(los: LineOfSight, s: LineOfSight.Sample): Boolean =
    s.cover != null && s.groundM - los.drop(s.distanceM) < los.lineAt(s.distanceM)

/** How far the ground at [s] (not what stands on it) rises above the sight line. */
private fun groundAbove(los: LineOfSight, s: LineOfSight.Sample): Double =
    s.groundM - los.drop(s.distanceM) - los.lineAt(s.distanceM)

/** What the line of sight counted: bare terrain, or the offline map's buildings and trees too. */
private fun sightNote(los: LineOfSight, radio: Boolean): String {
    val surface = los.surface
    return when {
        surface == null -> if (radio) T.tools.radioNote else T.tools.sightNote
        !surface.covered -> if (radio) T.tools.radioNote else T.tools.sightNoteNoMap
        else -> if (radio) T.tools.radioNoteSurface else T.tools.sightNoteSurface
    }
}

internal fun percent(share: Double) = "${(share * 100).roundToInt().coerceAtLeast(0)}%"

/** "868 MHz", "2.44 GHz". */
private fun frequencyText(mhz: Double): String = when {
    mhz >= 1000 -> "${trimZeros(fixed(mhz / 1000, 2))} GHz"
    else -> "${trimZeros(fixed(mhz, 3))} MHz"
}

private fun trimZeros(s: String) = if ('.' in s) s.trimEnd('0').trimEnd('.') else s

/** Common bands in a menu, and any frequency typed in. */
@Composable
private fun FrequencyPicker(mhz: Double) {
    var open by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(false) }
    val band = ToolsSession.BANDS.firstOrNull { it.second == mhz }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    (band?.first?.let { "$it · " } ?: "") + frequencyText(mhz),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = T.tools.chooseFrequency)
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                ToolsSession.BANDS.forEach { (label, f) ->
                    DropdownMenuItem(
                        text = { Text("$label · ${frequencyText(f)}") },
                        onClick = { open = false; other = false; ToolsSession.setFrequency(f) },
                    )
                }
                DropdownMenuItem(text = { Text(T.tools.otherFrequency) }, onClick = { open = false; other = true })
            }
        }
        if (other || band == null) {
            NumberField("MHz", mhz, Modifier.width(110.dp), maxLength = 9) { ToolsSession.setFrequency(it) }
        }
    }
}

@Composable
private fun HeightsRow(state: ToolsSession.State, observerLabel: String, targetLabel: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HeightField(observerLabel, state.observerHeightM, Modifier.weight(1f)) { ToolsSession.setHeights(it, state.targetHeightM) }
        HeightField(targetLabel, state.targetHeightM, Modifier.weight(1f)) { ToolsSession.setHeights(state.observerHeightM, it) }
    }
}

@Composable
private fun HeightField(label: String, value: Double, modifier: Modifier, onChange: (Double) -> Unit) =
    NumberField(label, value, modifier, maxLength = 6, onChange = onChange)

@Composable
private fun NumberField(label: String, value: Double, modifier: Modifier, maxLength: Int, onChange: (Double) -> Unit) {
    fun show(v: Double) = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else trimZeros(fixed(v, 3))
    var text by remember { mutableStateOf(show(value)) }
    // Follow outside changes (swap, mode switch) unless the field already says the same.
    LaunchedEffect(value) { if (text.replace(',', '.').toDoubleOrNull() != value) text = show(value) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        text,
        { t ->
            text = t.take(maxLength)
            text.replace(',', '.').toDoubleOrNull()?.let(onChange)
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
}

/** "Ground 12 m higher is 40 m away" with a button to move A onto it. */
@Composable
private fun HigherGroundHint(state: ToolsSession.State) {
    val (p, z) = state.higherNearA ?: return
    val a = state.a ?: return
    val ground = state.aGround ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            T.tools.higherGround(Fmt.height(z - ground), Fmt.distance(Geo.distance(a, p).toFloat())),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { ToolsSession.setA(p) }) { Text(T.tools.moveAUp) }
    }
}

/**
 * The terrain line of sight or the viewshed need: downloading on its own (with progress), or why
 * it couldn't be (with a retry), or where to get it.
 */
@Composable
private fun TerrainNeeded(state: ToolsSession.State, onGetTerrain: (() -> Unit)?) {
    val progress = state.terrainProgress
    if (progress != null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Terrain, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    T.tools.gettingTerrain(progress.first, progress.second),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (progress.first == 0) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { progress.first.toFloat() / progress.second }, modifier = Modifier.fillMaxWidth())
            }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Terrain, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(
            state.terrainProblem ?: T.tools.terrainNeeded,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (state.terrainProblem != null) {
            TextButton(onClick = { ToolsSession.retryTerrain() }) { Text(T.common.retry) }
        } else if (onGetTerrain != null) {
            TextButton(onClick = onGetTerrain) { Text(T.tools.getTerrain) }
        }
    }
}

// ---- viewshed ----------------------------------------------------------------------------------------------

@Composable
private fun ViewshedBody(state: ToolsSession.State, myLocation: GeoFix?, onGetTerrain: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PointChip(T.tools.observer, state.a, state.aGround, true) {}
        Spacer(Modifier.weight(1f))
        Tip(T.tools.observeFromMyLocation) { IconButton(onClick = { myLocation?.let { ToolsSession.setA(GeoPoint(it.lat, it.lon)) } }, enabled = myLocation != null) {
            Icon(Icons.Filled.MyLocation, contentDescription = T.tools.observeFromMyLocation)
        } }
    }
    // Logarithmic slider: fine control at short range, up to 25 km.
    val lnMin = ln(ToolsSession.MIN_RADIUS)
    val lnMax = ln(ToolsSession.MAX_RADIUS)
    var slider by remember { mutableFloatStateOf(((ln(state.radiusM) - lnMin) / (lnMax - lnMin)).toFloat()) }
    fun radiusOf(t: Float): Double {
        val r = kotlin.math.exp(lnMin + t * (lnMax - lnMin))
        val step = when { r < 1_000 -> 50.0; r < 5_000 -> 250.0; else -> 1_000.0 }
        return (r / step).roundToInt() * step
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(T.tools.radius(Fmt.distance(radiusOf(slider).toFloat())), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(110.dp))
        Slider(
            value = slider,
            onValueChange = { slider = it },
            onValueChangeFinished = { ToolsSession.setRadius(radiusOf(slider)) },
            modifier = Modifier.weight(1f),
        )
    }
    HeightsRow(state, T.tools.eyeHeight, T.tools.targetHeight)
    HigherGroundHint(state)
    when {
        state.a == null -> Hint(T.tools.viewshedTap)
        state.needsTerrain -> TerrainNeeded(state, onGetTerrain)
        state.viewshed != null -> {
            val vs = state.viewshed
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    T.tools.percentInSight((vs.visibleFraction * 100).roundToInt()),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(T.tools.within(Fmt.distance(vs.radiusM.toFloat())), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.weight(1f))
                Legend(Visible, T.tools.seen)
                Legend(Hidden, T.tools.hidden)
            }
            Text(
                T.tools.viewshedNote(
                    if (state.targetHeightM > 0) heightText(state.targetHeightM) else null,
                    heightText(state.observerHeightM),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}

/** An eye or target height: "1.7 m", "2 m"; "5.6 ft" (to a tenth). */
private fun heightText(m: Double): String {
    val v = if (Fmt.heightUnit == T.common.unitFt) m / Fmt.FOOT_M else m
    val r = (v * 10).roundToInt() / 10.0
    return (if (r == r.roundToInt().toDouble()) r.roundToInt().toString() else localFixed(r, 1)) + " " + Fmt.heightUnit
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color.copy(alpha = 0.6f), RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

// ---- coordinate converter ------------------------------------------------------------------------------------

@Composable
private fun CoordsBody(
    state: ToolsSession.State,
    myLocation: GeoFix?,
    mapCenter: () -> GeoPoint,
    onShowPoint: (GeoPoint) -> Unit,
    onShare: (GeoPoint) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val prefs = LocalPrefs.current
    val preferred by prefs.coordFormat.collectAsState()
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    // The format the typed text was read as, for the point it produced.
    var readAs by remember { mutableStateOf<Pair<GeoPoint, CoordFormat>?>(null) }
    // What typed text is read as: any format (null), or the one chosen (numbers several grids use).
    var inputFormat by remember { mutableStateOf<CoordFormat?>(null) }
    var choosingInput by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // The point shown in every format: the one set, else where you are, else the map's centre.
    val centre = remember(state.a, myLocation == null) { mapCenter() }
    val shown = state.a ?: myLocation?.let { GeoPoint(it.lat, it.lon) } ?: centre

    fun go() {
        val text = input.trim()
        if (text.isEmpty()) return
        val reference = state.a ?: mapCenter()
        val parsed = inputFormat?.let { Coords.parseAs(text, it, reference) } ?: if (inputFormat == null) Coords.parse(text, reference = reference) else null
        val point = parsed?.point ?: (SharedLinks.parse(text) as? Shared.Point)?.let { GeoPoint(it.lat, it.lon) }
        if (point == null) {
            message = T.tools.couldntReadCoords
            return
        }
        message = null
        readAs = parsed?.let { point to it.format }
        focus.clearFocus()
        ToolsSession.setA(point)
        onShowPoint(point)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            input, { input = it; message = null },
            placeholder = { Text(T.tools.coordsPlaceholder) },
            singleLine = true,
            modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }),
            isError = message != null,
        )
        Tip(T.tools.findCoords) { IconButton(onClick = { go() }) { Icon(Icons.Filled.Search, contentDescription = T.tools.findCoords) } }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    // Read as: any format, or one chosen (with what the point looks like in each, to recognise it).
    TextButton(onClick = { choosingInput = true }) {
        Text(T.tools.readAsLabel + ": " + (inputFormat?.label ?: T.tools.readAsAutomatic))
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
    }
    if (choosingInput) {
        FormatPicker(shown, inputFormat, onDismiss = { choosingInput = false }) {
            inputFormat = it
            choosingInput = false
            message = null
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { myLocation?.let { ToolsSession.setA(GeoPoint(it.lat, it.lon)) } }, enabled = myLocation != null) {
            Icon(Icons.Filled.MyLocation, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(T.tools.myLocation)
        }
        TextButton(onClick = { ToolsSession.setA(mapCenter()) }) {
            Icon(Icons.Filled.CenterFocusStrong, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(T.tools.mapCentre)
        }
        Spacer(Modifier.weight(1f))
        // The grid of the format chosen below, over the map.
        val grid by prefs.showGrid.collectAsState()
        Tip(T.map.coordinateGrid) { IconToggleButton(checked = grid, onCheckedChange = { prefs.setShowGrid(it) }) {
            Icon(Icons.Filled.Grid4x4, contentDescription = T.map.coordinateGrid, tint = if (grid) MaterialTheme.colorScheme.primary else LocalContentColor.current)
        } }
        state.a?.let { a ->
            Tip(T.tools.sharePoint) { IconButton(onClick = { onShare(a) }) { Icon(Icons.Filled.Share, contentDescription = T.tools.sharePoint) } }
        }
    }

    val a = state.a
    if (a == null) {
        // Nothing set: where you are (else the map's centre), in every format.
        Hint(if (myLocation != null) T.tools.showingMyLocation else T.tools.showingMapCentre)
    } else {
        val details = listOfNotNull(
            readAs?.takeIf { it.first == a }?.let { T.tools.readAs(it.second.label) },
            state.aGround?.let { T.tools.groundHeight(Fmt.height(it)) },
        )
        if (details.isNotEmpty()) Hint(details.joinToString(" · "))
    }
    // The formats, found by name ("swiss", "UTM", "geohash", "רשת").
    OutlinedTextField(
        query, { query = it },
        placeholder = { Text(T.tools.findFormat) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    val found = CoordFormat.entries.filter { formatMatches(it, query) }
    if (found.isEmpty()) Hint(T.tools.noFormatFound)
    for (f in found) {
        val value = Coords.format(shown, f)
        if (value == null) {
            // A grid of another country: listed only when looked for.
            if (query.isNotBlank()) {
                Column(Modifier.fillMaxWidth().padding(start = 48.dp, top = 4.dp, bottom = 4.dp)) {
                    Text(f.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(T.tools.notCoveredHere, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            continue
        }
        Row(
            Modifier.fillMaxWidth().clickable { prefs.setCoordFormat(f) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = preferred == f, onClick = { prefs.setCoordFormat(f) })
            Column(Modifier.weight(1f)) {
                Text(f.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Left to right in a right-to-left language too (display only: the copy stays plain).
                Text(ltr(value), style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
            }
            Tip(T.tools.copyFormat(f.label)) { IconButton(onClick = { clipboard.setText(AnnotatedString(value)) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = T.tools.copyFormat(f.label))
            } }
        }
    }
    Text(
        T.tools.coordsNote,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Whether [f] is what's looked for: every word of [query] in its name or its other names. */
private fun formatMatches(f: CoordFormat, query: String): Boolean {
    val words = query.trim().lowercase().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val name = f.label.lowercase() + " " + f.keywords
    return words.all { it in name }
}

/**
 * What typed coordinates are read as: any format, or one of them, each with [point] written in it
 * (to recognise yours); found by name.
 */
@Composable
private fun FormatPicker(point: GeoPoint, chosen: CoordFormat?, onDismiss: () -> Unit, onPick: (CoordFormat?) -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T.tools.readAsLabel) },
        text = {
            Column {
                OutlinedTextField(
                    query, { query = it },
                    placeholder = { Text(T.tools.findFormat) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (query.isBlank()) {
                        Row(Modifier.fillMaxWidth().clickable { onPick(null) }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = chosen == null, onClick = { onPick(null) })
                            Text(T.tools.readAsAutomatic, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    for (f in CoordFormat.entries.filter { formatMatches(it, query) }) {
                        Row(Modifier.fillMaxWidth().clickable { onPick(f) }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = chosen == f, onClick = { onPick(f) })
                            Column {
                                Text(f.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    // Here in it, or (a grid of elsewhere) what it looks like.
                                    Coords.format(point, f)?.let(::ltr) ?: T.tools.forExample(ltr(f.example)),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(T.common.close) } },
    )
}

/** A point in [format], with decimal degrees as the fallback. */
fun formatPoint(lat: Double, lon: Double, format: CoordFormat): String =
    Coords.format(GeoPoint(lat, lon), format) ?: Fmt.latLon(lat, lon)
