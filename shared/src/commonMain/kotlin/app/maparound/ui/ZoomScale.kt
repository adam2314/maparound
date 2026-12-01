package app.maparound.ui

import app.maparound.i18n.Units
import app.maparound.i18n.DistanceUnit
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.i18n.ltr
import app.maparound.i18n.UnitSystem
import app.maparound.i18n.HeightUnit
import app.maparound.map.ZoomTarget
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.maparound.shared.util.localDecimalSeparator
import kotlin.math.log2
import kotlin.math.roundToLong
import kotlinx.coroutines.delay

/** How long the scale line may be, at most. */
private val SCALE_MAX = 100.dp

/** The scale line's height: its label, and the line under it. */
val SCALE_HEIGHT = 30.dp

/** A small floating action button's size. */
private val BUTTON = 40.dp

/**
 * + and − for the button column: each zooms the map or the 3D view a step, to the next whole zoom.
 * (The scale is [ScaleLine], in the map's corner.)
 *
 * They're shown only where they fit above [bottomLimit] (px in the root's coordinates: where the
 * buttons or panel below them start).
 */
@Composable
fun ZoomButtons(map: ZoomTarget, modifier: Modifier = Modifier, bottomLimit: Float? = null) {
    val range = map.zoomRange
    var zoom by remember { mutableDoubleStateOf(map.zoomLevel()) }
    // The map moves by itself too (pinch, animations): follow it, so a press steps from where it is.
    LaunchedEffect(map) {
        while (true) {
            zoom = map.zoomLevel()
            delay(80)
        }
    }
    fun zoomTo(z: Double) {
        val c = z.coerceIn(range.start, range.endInclusive)
        map.setZoom(c)
        zoom = c
    }

    val density = LocalDensity.current
    var topPx by remember { mutableStateOf(0f) }
    // The room below the buttons' top, down to the limit (a margin kept).
    val room: Dp = bottomLimit?.let { with(density) { (it - topPx).toDp() } - 8.dp } ?: Dp.Infinity

    Column(modifier.onGloballyPositioned { topPx = it.positionInRoot().y }, horizontalAlignment = Alignment.End) {
        if (room < BUTTON * 2 + 8.dp) return@Column
        Tip(T.map.zoomIn) { SmallFloatingActionButton(onClick = { zoomTo(floor(zoom + 1.0001)) }) { Icon(Icons.Filled.Add, contentDescription = T.map.zoomIn) } }
        Box(Modifier.size(8.dp))
        Tip(T.map.zoomOut) { SmallFloatingActionButton(onClick = { zoomTo(ceil(zoom - 1.0001)) }) { Icon(Icons.Filled.Remove, contentDescription = T.map.zoomOut) } }
    }
}

/**
 * The map's scale as a line in its corner (the side away from the buttons): a round distance in the
 * distance unit chosen (Settings → Units & formats) above a line as long as it is on the map at the
 * view's middle, with a tick at each end; black on a white halo so it reads on any map.
 *
 * A tap on it offers the paper maps' scales ([MAP_SCALES]): the map goes to the one chosen.
 */
@Composable
fun ScaleLine(map: ZoomTarget, modifier: Modifier = Modifier) {
    var metresPerDp by remember { mutableDoubleStateOf(map.metresPerDp()) }
    LaunchedEffect(map) {
        while (true) {
            metresPerDp = map.metresPerDp()
            delay(80)
        }
    }
    if (!(metresPerDp > 0) || metresPerDp.isInfinite()) return
    val (length, label) = scaleLength(metresPerDp * SCALE_MAX.value)
    val w = (length / metresPerDp).toFloat().coerceAtMost(SCALE_MAX.value)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Tip(T.map.mapScale) {
            Box(
                Modifier.size(SCALE_MAX + 8.dp, SCALE_HEIGHT)
                    .clickable(onClickLabel = T.map.mapScale) { menu = true }
                    .semantics { contentDescription = label },
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val start = 3.dp.toPx()
                    val base = size.height - 4.dp.toPx()
                    val tick = 8.dp.toPx()
                    // From the corner's side: the right in a right-to-left language.
                    fun x(dp: Float) = if (rtl) size.width - start - dp.dp.toPx() else start + dp.dp.toPx()
                    for ((color, width) in listOf(Color.White to 5.dp.toPx(), Color.Black to 2.dp.toPx())) {
                        drawLine(color, Offset(x(0f), base), Offset(x(w), base), width, StrokeCap.Square)
                        drawLine(color, Offset(x(0f), base), Offset(x(0f), base - tick), width, StrokeCap.Square)
                        drawLine(color, Offset(x(w), base), Offset(x(w), base - tick), width, StrokeCap.Square)
                    }
                }
                HaloText(label, Modifier.align(Alignment.TopStart).padding(start = 8.dp))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            scaleRatio(metresPerDp)?.let { now ->
                Text(
                    T.map.scaleNow(ltr(ratioLabel(roughly(now)))),
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (ratio in MAP_SCALES) {
                DropdownMenuItem(
                    text = { Text(ltr(ratioLabel(ratio.toDouble()))) },
                    onClick = {
                        menu = false
                        zoomToScale(map, ratio)
                    },
                )
            }
        }
    }
}

/** The paper maps' scales the scale line offers, 1:n. */
val MAP_SCALES = listOf(250_000, 100_000, 50_000, 25_000)

private const val INCH_M = 0.0254

/** The map's scale on the screen as 1:n at [metresPerDp] ([dpPerInch]): n, or null. */
fun scaleRatio(metresPerDp: Double, dpInch: Double = dpPerInch()): Double? =
    (metresPerDp * dpInch / INCH_M).takeIf { it.isFinite() && it > 0 }

/** The zoom of [map] at which it's 1:[ratio] on the screen, from its zoom and scale now; or null. */
fun zoomForScale(map: ZoomTarget, ratio: Int, dpInch: Double = dpPerInch()): Double? {
    val now = map.metresPerDp()
    if (!(now > 0) || now.isInfinite()) return null
    val want = ratio * INCH_M / dpInch
    // A zoom step halves the ground a dp covers, in 2D and in the 3D view.
    val z = map.zoomLevel() + log2(now / want)
    return z.takeIf { it.isFinite() }?.coerceIn(map.zoomRange.start, map.zoomRange.endInclusive)
}

/** Zooms [map] about the middle of its view to 1:[ratio] on the screen. */
fun zoomToScale(map: ZoomTarget, ratio: Int) {
    zoomForScale(map, ratio)?.let(map::setZoom)
}

/** [n] to two significant digits: 63,412 → 63,000. */
internal fun roughly(n: Double): Double {
    if (n < 100) return n.roundToInt().toDouble()
    val p = 10.0.pow(floor(log10(n)) - 1)
    return (n / p).roundToInt() * p
}

/** "1:50,000": thousands set apart with a comma, or a thin space where the decimal point is one. */
internal fun ratioLabel(n: Double, decimal: Char = localDecimalSeparator()): String {
    val group = if (decimal == '.') "," else " "
    val digits = n.roundToLong().toString()
    val grouped = digits.reversed().chunked(3).joinToString(group).reversed()
    return "1:$grouped"
}

/**
 * The scale's length (metres) and label for a line of at most [maxM] metres, a round number in the
 * distance unit chosen: metres and km; miles, below a fifth of a mile feet (or metres, where heights
 * are in metres); nautical miles, below a tenth of one the same.
 */
fun scaleLength(maxM: Double, units: UnitSystem = Units.current): Pair<Double, String> {
    fun short(): Pair<Double, String> =
        if (units.height == HeightUnit.FT) nice(maxM / Fmt.FOOT_M).let { it * Fmt.FOOT_M to "${amount(it)} ${T.common.unitFt}" }
        else nice(maxM).let { it to metricLabel(it) }
    return when (units.distance) {
        DistanceUnit.METRIC -> nice(maxM).let { it to metricLabel(it) }
        DistanceUnit.IMPERIAL ->
            if (maxM >= 0.2 * Fmt.MILE_M) nice(maxM / Fmt.MILE_M).let { it * Fmt.MILE_M to "${amount(it)} ${T.common.unitMi}" } else short()
        DistanceUnit.NAUTICAL ->
            if (maxM >= 0.1 * Fmt.NAUTICAL_MILE_M) nice(maxM / Fmt.NAUTICAL_MILE_M).let { it * Fmt.NAUTICAL_MILE_M to "${amount(it)} ${T.common.unitNm}" } else short()
    }
}

/** Bold black text on a white halo. */
@Composable
private fun HaloText(text: String, modifier: Modifier) {
    val style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 14.sp)
    val halo = with(LocalDensity.current) { 3.dp.toPx() }
    Box(modifier) {
        Text(ltr(text), style = style.copy(color = Color.White, drawStyle = Stroke(width = halo, join = StrokeJoin.Round)), maxLines = 1)
        Text(ltr(text), style = style.copy(color = Color.Black), maxLines = 1)
    }
}

/** The largest 1, 2 or 5 × 10ⁿ not over [v]. */
internal fun nice(v: Double): Double {
    if (v <= 0) return 0.0
    val p = 10.0.pow(floor(log10(v)))
    val f = v / p
    return p * when {
        f >= 5 -> 5.0
        f >= 2 -> 2.0
        else -> 1.0
    }
}

internal fun metricLabel(m: Double): String =
    if (m >= 1000) "${amount(m / 1000)} ${T.common.unitKm}" else "${amount(m)} ${T.common.unitM}"

private fun amount(v: Double): String =
    if (v >= 1 || v == 0.0) v.roundToInt().toString() else ((v * 10).roundToInt() / 10.0).toString()
