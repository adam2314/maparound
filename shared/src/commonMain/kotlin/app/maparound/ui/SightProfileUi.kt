package app.maparound.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.maparound.i18n.DistanceUnit
import app.maparound.i18n.HeightUnit
import app.maparound.i18n.T
import app.maparound.i18n.Units
import app.maparound.shared.util.localFixed
import app.maparound.tools.LineOfSight
import app.maparound.tools.SurfaceAlong
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// The side view of the line of sight (ToolsUi's SightBody and RadioResult show it).

/** What stands on the ground, in the side view and its key. */
internal fun coverColor(kind: SurfaceAlong.Kind): Color = when (kind) {
    SurfaceAlong.Kind.BUILDING -> Color(0xFF8D6E63)
    SurfaceAlong.Kind.FOREST -> Color(0xFF1B5E20)
    SurfaceAlong.Kind.ORCHARD -> Color(0xFF7CB342)
    SurfaceAlong.Kind.SCRUB -> Color(0xFFA1A33B)
    SurfaceAlong.Kind.TREE -> Color(0xFF388E3C)
}

/** "Building", "Woods"… */
internal fun coverName(kind: SurfaceAlong.Kind): String = when (kind) {
    SurfaceAlong.Kind.BUILDING -> T.tools.buildingName
    SurfaceAlong.Kind.FOREST -> T.tools.woodsName
    SurfaceAlong.Kind.ORCHARD -> T.tools.orchardName
    SurfaceAlong.Kind.SCRUB -> T.tools.scrubName
    SurfaceAlong.Kind.TREE -> T.tools.treeName
}

/** "a building", "woods"… (in a sentence). */
internal fun coverInSentence(kind: SurfaceAlong.Kind): String = when (kind) {
    SurfaceAlong.Kind.BUILDING -> T.tools.aBuilding
    SurfaceAlong.Kind.FOREST -> T.tools.woods
    SurfaceAlong.Kind.ORCHARD -> T.tools.anOrchard
    SurfaceAlong.Kind.SCRUB -> T.tools.scrub
    SurfaceAlong.Kind.TREE -> T.tools.aTree
}

/** "A building", "Woods"… (starting a sentence). */
internal fun coverStart(kind: SurfaceAlong.Kind): String = when (kind) {
    SurfaceAlong.Kind.BUILDING -> T.tools.aBuildingStart
    SurfaceAlong.Kind.FOREST -> T.tools.woodsStart
    SurfaceAlong.Kind.ORCHARD -> T.tools.anOrchardStart
    SurfaceAlong.Kind.SCRUB -> T.tools.scrubStart
    SurfaceAlong.Kind.TREE -> T.tools.aTreeStart
}

/** Its height: "14 m" from the map, "about 15 m" when the map gives none. */
internal fun coverHeight(item: SurfaceAlong.Item): String =
    Fmt.height(item.heightM).let { if (item.tagged) it else T.tools.about(it) }

/** The key's names: plural where it's several. */
private fun keyName(kind: SurfaceAlong.Kind): String = when (kind) {
    SurfaceAlong.Kind.BUILDING -> T.tools.buildingsKey
    SurfaceAlong.Kind.ORCHARD -> T.tools.orchardsKey
    SurfaceAlong.Kind.TREE -> T.tools.treesKey
    else -> coverName(kind)
}

/**
 * The terrain between A and B (Earth curvature applied), what stands on it (buildings, woods,
 * trees: [LineOfSight.surface]), and the straight sight line; for a radio link, the Fresnel zone.
 * With height and distance scales; + and − zoom in and out (around where it's pointed at), and a
 * slider moves along the line. Pointed at ([pointedAt]), it tells the distance from A there, the
 * ground's height, what stands there, and whether A sees it (a radio link: how much of the
 * Fresnel zone is clear there). With [onHeights], A's and B's ends are handles: dragged up or
 * down, they give the eye's (antenna's) and the target's heights above the ground.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SightProfile(los: LineOfSight, graphHeight: Dp, onHeights: ((observerM: Double, targetM: Double) -> Unit)? = null) {
    val total = los.distanceM
    // The same line keeps its zoom and place when the heights change.
    val line = remember(los) { listOf(los.samples.first().lat, los.samples.first().lon, los.samples.last().lat, los.samples.last().lon) }
    // Down to about 100 m across.
    val maxZoom = remember(line) { var z = 1; while (z < 64 && total / (z * 2) >= 100) z *= 2; z }
    var zoom by remember(line) { mutableIntStateOf(1) }
    // The middle of what's shown, as a share of the line.
    var middle by remember(line) { mutableFloatStateOf(0.5f) }
    val pointed = remember(line) { mutableStateOf<Float?>(null) }
    // The graph's width in pixels, for where it's pointed at along the line.
    val width = remember { FloatArray(1) }
    // Where zooming in and out keeps to (a share of the line): where it was pointed at.
    var focus by remember(line) { mutableStateOf<Double?>(null) }
    val span = 1.0 / zoom
    val start = (middle - span / 2).coerceIn(0.0, 1 - span)

    Column {
        Box(Modifier.fillMaxWidth().height(graphHeight)) {
            SightGraph(los, start * total, (start + span) * total, pointed, width, onHeights)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val kinds = remember(los) { los.surface?.items?.map { it.kind }?.distinct()?.sortedBy { it.ordinal }.orEmpty() }
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                kinds.forEach { kind ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(coverColor(kind).copy(alpha = 0.8f), RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(4.dp))
                        Text(keyName(kind), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (maxZoom > 1) {
                fun zoomTo(z: Int) {
                    // Around where it's pointed at (or was, last time); else around the middle.
                    val around = pointed.value?.takeIf { width[0] > 0 }?.let { start + (it / width[0]).coerceIn(0f, 1f) * span }
                        ?: focus?.takeIf { it in start..(start + span) }
                        ?: (start + span / 2)
                    focus = around
                    zoom = z
                    middle = around.toFloat()
                    pointed.value = null
                }
                Tip(T.tools.zoomOutProfile) {
                    IconButton(onClick = { zoomTo(zoom / 2) }, enabled = zoom > 1) {
                        Icon(Icons.Filled.Remove, contentDescription = T.tools.zoomOutProfile)
                    }
                }
                Text("×$zoom", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Tip(T.tools.zoomInProfile) {
                    IconButton(onClick = { zoomTo(zoom * 2) }, enabled = zoom < maxZoom) {
                        Icon(Icons.Filled.Add, contentDescription = T.tools.zoomInProfile)
                    }
                }
            }
        }
        if (zoom > 1) {
            // Along the line: A on the left, B on the right.
            Slider(
                value = (start / (1 - span)).toFloat(),
                onValueChange = { v ->
                    middle = (v * (1 - span) + span / 2).toFloat()
                    pointed.value = null
                    focus = null
                },
                modifier = Modifier.fillMaxWidth().height(32.dp),
            )
        }
        if (onHeights != null) {
            Text(T.tools.dragHeights, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * A height being dragged at A's or B's end ([atB]): from what to what, above the ground, on the
 * scale the drag began on ([bottom], [range]); [released] once let go, until the line of sight
 * is worked out again with it.
 */
private class HeightDrag(
    val atB: Boolean, val from: Double, val height: Double, val bottom: Double, val range: Double, val released: Boolean = false,
)

/** Where the side view last drew its ends and on what scale, for dragging their heights. */
private class ProfileFrame {
    var eye: Offset? = null
    var target: Offset? = null
    var observerM = 0.0
    var targetM = 0.0
    var bottom = 0.0
    var range = 1.0
    var metresPerPx = 1.0
}

/** A dragged height, rounded: to 10 cm below 10 m, 50 cm below 100 m, else whole metres. */
private fun snapHeight(m: Double): Double {
    val h = m.coerceIn(0.0, 5_000.0)
    val tenths = when {
        h < 10 -> (h * 10).roundToInt()
        h < 100 -> (h * 2).roundToInt() * 5
        else -> h.roundToInt() * 10
    }
    return tenths / 10.0
}

/** "1.7 m", "12 m", "40 ft". */
private fun heightLabel(m: Double): String =
    if (Units.current.height == HeightUnit.FT || m >= 10) Fmt.height(m) else "${localFixed(m, 1)} ${T.common.unitM}"

/** One sample in the side view: distance, ground and top (curvature applied), the top's colour. */
private class SightPoint(val d: Double, val ground: Double, val top: Double, val color: Color, val sample: LineOfSight.Sample)

/**
 * The graph from [from] to [to] metres along the line; [width]: its width in pixels, kept there.
 * [onHeights]: A's and B's ends can be dragged up and down (see [SightProfile]).
 */
@Composable
private fun SightGraph(
    los: LineOfSight, from: Double, to: Double, pointed: androidx.compose.runtime.MutableState<Float?>, width: FloatArray,
    onHeights: ((Double, Double) -> Unit)?,
) {
    val frame = remember { ProfileFrame() }
    val drag = remember { mutableStateOf<HeightDrag?>(null) }
    val heightsTo by rememberUpdatedState(onHeights)
    // A height let go is shown until the line of sight comes back with it.
    LaunchedEffect(los) { if (drag.value?.released == true) drag.value = null }
    val measurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val groundLine = colors.outline
    val fill = colors.surfaceVariant
    val grid = colors.outlineVariant.copy(alpha = 0.6f)
    val labelBack = colors.surface.copy(alpha = 0.7f)
    val label = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant, fontWeight = FontWeight.Bold)
    val tip = graphTipStyle()
    val fresnel = los.fresnel
    val total = los.distanceM
    val series = remember(los) {
        los.samples.filter { !it.groundM.isNaN() }.map {
            val color = when {
                fresnel == null -> if (it.visible) Visible else Hidden
                it.zone.isNaN() || it.zone >= LineOfSight.Fresnel.RULE -> Visible
                it.zone > 0 -> Partial
                else -> Hidden
            }
            val drop = los.drop(it.distanceM)
            SightPoint(it.distanceM, it.groundM - drop, it.topM - drop, color, it)
        }
    }
    if (series.size < 2) return
    val dragHandles = Modifier.pointerInput(Unit) {
        // A finger (or the mouse) pressed on A's or B's end and moved up or down: that end's height.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (heightsTo == null) return@awaitEachGesture
            val grab = 28.dp.toPx()
            fun near(p: Offset?) = p != null && abs(down.position.x - p.x) <= grab && abs(down.position.y - p.y) <= grab
            val atB = when {
                near(frame.eye) -> false
                near(frame.target) -> true
                else -> return@awaitEachGesture
            }
            val start = if (atB) frame.targetM else frame.observerM
            val perPx = frame.metresPerPx
            val bottom = frame.bottom
            val range = frame.range
            fun at(y: Float) = HeightDrag(atB, start, snapHeight(start - (y - down.position.y) * perPx), bottom, range)
            val moved = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                change.consume()
                drag.value = at(change.position.y)
            } ?: return@awaitEachGesture
            verticalDrag(moved.id) { change ->
                change.consume()
                drag.value = at(change.position.y)
            }
            val done = drag.value ?: return@awaitEachGesture
            if (done.height == done.from) {
                drag.value = null
            } else {
                drag.value = HeightDrag(done.atB, done.from, done.height, done.bottom, done.range, released = true)
                heightsTo?.invoke(if (done.atB) frame.observerM else done.height, if (done.atB) done.height else frame.targetM)
            }
        }
    }
    Canvas(Modifier.fillMaxSize().then(dragHandles).pointedAt(pointed)) {
        width[0] = size.width
        val dragged = drag.value
        val groundA = los.samples.first().groundM
        val groundB = los.samples.last().groundM
        // The eye (antenna) at A and the target's top at B: as dragged, while one is.
        val eyeM = if (dragged != null && !dragged.atB) groundA + dragged.height else los.eyeM
        val targetTopM = if (dragged != null && dragged.atB) groundB + dragged.height else los.targetTopM
        fun lineAt(d: Double) = eyeM + (targetTopM - los.drop(total) - eyeM) * d / total
        val axis = 16.dp.toPx() // the distances under the graph
        val plotH = size.height - axis
        val span = to - from
        // The points in view, and one beyond each side (the lines go on to the edge).
        val first = (series.indexOfFirst { it.d >= from } - 1).coerceAtLeast(0)
        val last = (series.indexOfLast { it.d <= to } + 1).coerceIn(first + 1, series.lastIndex)
        val shown = series.subList(first, last + 1)
        // Heights of what's in view: the scale follows the zoom.
        var lo = shown.minOf { it.ground }
        var hi = shown.maxOf { it.top }
        hi = max(hi, max(los.lineAt(from), los.lineAt(to)))
        lo = min(lo, min(los.lineAt(from), los.lineAt(to)))
        if (from <= 0.0) hi = max(hi, los.eyeM)
        if (fresnel != null) {
            for (i in 0..40) {
                val d = from + span * i / 40
                val r = fresnel.radiusAt(d, total)
                hi = max(hi, los.lineAt(d) + r)
                lo = min(lo, los.lineAt(d) - r)
            }
        }
        val pad = max((hi - lo) * 0.08, 3.0)
        // While a height is dragged, the scale stays as it was, so the end follows the finger.
        val bottom = dragged?.bottom ?: (lo - pad)
        val range = dragged?.range ?: (hi + pad - bottom)
        fun x(d: Double) = ((d - from) / span * size.width).toFloat()
        fun y(e: Double) = (plotH - (e - bottom) / range * plotH).toFloat()

        // Height lines, in the unit chosen, every round number (their numbers go on top, below).
        val unitM = if (Units.current.height == HeightUnit.FT) 0.3048 else 1.0
        val hStep = niceStep(range / unitM / 4) * unitM
        val heights = generateSequence(ceil(bottom / hStep) * hStep) { it + hStep }.takeWhile { it <= bottom + range }.toList()
        heights.forEach { h -> drawLine(grid, Offset(0f, y(h)), Offset(size.width, y(h)), strokeWidth = 1f) }

        clipRect(0f, 0f, size.width, plotH) {
            val ground = Path().apply {
                moveTo(x(shown.first().d), plotH)
                shown.forEach { lineTo(x(it.d), y(it.ground)) }
                lineTo(x(shown.last().d), plotH)
                close()
            }
            drawPath(ground, fill)
            drawPath(Path().apply { shown.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.d), y(p.ground)) else lineTo(x(p.d), y(p.ground)) } },
                groundLine.copy(alpha = 0.7f), style = Stroke(1.dp.toPx()))

            // What stands on the ground: each thing from its ground to its top.
            val minW = 1.5.dp.toPx()
            los.surface?.items?.forEach { item ->
                if (item.toM < from || item.fromM > to) return@forEach
                val color = coverColor(item.kind)
                val inside = shown.subList(firstAtOrAfter(shown, item.fromM), firstAtOrAfter(shown, item.toM + 1e-9))
                val g0 = groundAt(series, item.fromM)
                val g1 = groundAt(series, item.toM)
                var x0 = x(item.fromM)
                var x1 = x(item.toM)
                if (x1 - x0 < minW) { val c = (x0 + x1) / 2; x0 = c - minW / 2; x1 = c + minW / 2 }
                if (item.kind == SurfaceAlong.Kind.TREE) {
                    // A trunk and a crown.
                    val c = (x0 + x1) / 2
                    val g = (g0 + g1) / 2
                    val w = max(x1 - x0, 5.dp.toPx())
                    val crownTop = y(g + item.heightM)
                    val crownBottom = y(g + item.heightM * 0.35)
                    drawLine(Color(0xFF6D4C41), Offset(c, y(g)), Offset(c, crownBottom), strokeWidth = max(1f, w / 5))
                    drawOval(color.copy(alpha = 0.85f), Offset(c - w / 2, crownTop), Size(w, max(crownBottom - crownTop, 3.dp.toPx())))
                    return@forEach
                }
                val shape = Path().apply {
                    moveTo(x0, y(g0))
                    lineTo(x0, y(g0 + item.heightM))
                    inside.forEach { lineTo(x(it.d).coerceIn(x0, x1), y(it.ground + item.heightM)) }
                    lineTo(x1, y(g1 + item.heightM))
                    lineTo(x1, y(g1))
                    inside.asReversed().forEach { lineTo(x(it.d).coerceIn(x0, x1), y(it.ground)) }
                    close()
                }
                when (item.kind) {
                    SurfaceAlong.Kind.BUILDING -> {
                        drawPath(shape, color.copy(alpha = 0.85f))
                        drawPath(shape, color.copy(red = color.red * 0.6f, green = color.green * 0.6f, blue = color.blue * 0.6f), style = Stroke(1f))
                    }
                    else -> drawPath(shape, color.copy(alpha = if (item.tagged) 0.6f else 0.45f))
                }
            }

            if (fresnel != null) {
                // The zone as a lens, and the 60% that should stay clear (its lower edge dashed).
                val n = 80
                val zone = (0..n).map { i -> from + span * i / n }
                val lens = Path().apply {
                    zone.forEachIndexed { i, d -> val e = lineAt(d) + fresnel.radiusAt(d, total); if (i == 0) moveTo(x(d), y(e)) else lineTo(x(d), y(e)) }
                    zone.asReversed().forEach { d -> lineTo(x(d), y(lineAt(d) - fresnel.radiusAt(d, total))) }
                    close()
                }
                drawPath(lens, ZoneColor.copy(alpha = 0.16f))
                drawPath(lens, ZoneColor.copy(alpha = 0.6f), style = Stroke(1.dp.toPx()))
                val rule = Path().apply {
                    zone.forEachIndexed { i, d ->
                        val e = lineAt(d) - LineOfSight.Fresnel.RULE * fresnel.radiusAt(d, total)
                        if (i == 0) moveTo(x(d), y(e)) else lineTo(x(d), y(e))
                    }
                }
                drawPath(rule, ZoneColor.copy(alpha = 0.8f), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))))
            }
            // The top of what's there (ground, roofs, treetops): green where A can see it (radio:
            // clear of 60% of the zone), amber in the zone, red where hidden (radio: above the line).
            for (i in 1 until shown.size) {
                val p0 = shown[i - 1]
                val p1 = shown[i]
                drawLine(p1.color, Offset(x(p0.d), y(p0.top)), Offset(x(p1.d), y(p1.top)), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
            }
            // The sight line from the eye (or antenna) to the target (grey while a height is dragged:
            // the verdict comes when it's let go).
            val lineColor = when {
                dragged != null -> colors.onSurfaceVariant
                !los.targetVisible -> Hidden
                fresnel != null && fresnel.clearance < LineOfSight.Fresnel.RULE -> Partial
                else -> Visible
            }
            drawLine(
                lineColor,
                Offset(x(from), y(lineAt(from))), Offset(x(to), y(lineAt(to))),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())),
            )
            // What blocks the view, or for a radio link the tightest point when it's in the zone.
            val mark = if (fresnel != null) fresnel.tightest?.takeIf { fresnel.clearance < LineOfSight.Fresnel.RULE } else los.obstacle
            if (dragged == null) mark?.takeIf { it.distanceM in from..to }?.let { o ->
                drawCircle(lineColor, 4.dp.toPx(), Offset(x(o.distanceM), y(o.topM - los.drop(o.distanceM))), style = Stroke(2.dp.toPx()))
            }
        }

        // The height lines' numbers, readable over what's drawn (right of A's handle when it shows).
        val handles = onHeights != null
        val labelLeft = (if (handles && from <= 0.0) 18 else 2).dp.toPx()
        heights.forEach { h ->
            val t = measurer.measure(Fmt.height(h), label)
            val top = y(h) - t.size.height - 1.dp.toPx()
            if (top >= 0) {
                drawRoundRect(
                    labelBack, Offset(labelLeft, top), Size(t.size.width + 4.dp.toPx(), t.size.height.toFloat()),
                    androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
                )
                drawText(t, topLeft = Offset(labelLeft + 2.dp.toPx(), top))
            }
        }

        // A's and B's ends: the eye (antenna) and the target, handles when their heights can be dragged.
        val eye = if (from <= 0.0) Offset(if (handles) 7.dp.toPx() else 4.dp.toPx(), y(eyeM).coerceIn(0f, max(0f, plotH))) else null
        val target = if (to >= total) Offset(size.width - if (handles) 7.dp.toPx() else 4.dp.toPx(), y(targetTopM - los.drop(total)).coerceIn(0f, max(0f, plotH))) else null
        frame.eye = eye
        frame.target = target
        frame.observerM = los.eyeM - groundA
        frame.targetM = los.targetTopM - groundB
        frame.bottom = bottom
        frame.range = range
        frame.metresPerPx = range / plotH
        for ((p, color) in listOf(eye to Color(0xFF1565C0), target to Color(0xFFEF6C00))) {
            if (p == null) continue
            if (handles) {
                // Little arrows up and down: it can be dragged.
                val r = 4.dp.toPx()
                for (sign in listOf(-1f, 1f)) {
                    val tipY = p.y + sign * 14.dp.toPx()
                    val baseY = p.y + sign * 9.dp.toPx()
                    drawPath(Path().apply { moveTo(p.x, tipY); lineTo(p.x - r, baseY); lineTo(p.x + r, baseY); close() }, color.copy(alpha = 0.8f))
                }
                drawCircle(colors.surface, 7.dp.toPx(), p)
                drawCircle(color, 5.5.dp.toPx(), p)
            } else {
                drawCircle(color, 4.dp.toPx(), p)
            }
        }
        // The height being dragged, beside its end.
        if (dragged != null) {
            val p = if (dragged.atB) target else eye
            if (p != null) {
                val t = measurer.measure("${if (dragged.atB) "B" else "A"} · ${heightLabel(dragged.height)}", tip.text)
                val padX = 6.dp.toPx()
                val w = t.size.width + 2 * padX
                val h = t.size.height + 4.dp.toPx()
                val left = if (dragged.atB) p.x - 14.dp.toPx() - w else p.x + 14.dp.toPx()
                val top = (p.y - h / 2).coerceIn(0f, max(0f, plotH - h))
                drawRoundRect(tip.box, Offset(left, top), Size(w, h), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                drawText(t, topLeft = Offset(left + padX, top + 2.dp.toPx()))
            }
        }

        // Distances from A along the bottom, every round number.
        val (dStep, dText) = distanceScale(span)
        var d = ceil(from / dStep) * dStep
        while (d <= to + 0.001) {
            val xx = x(d)
            drawLine(groundLine, Offset(xx, plotH), Offset(xx, plotH + 3.dp.toPx()), strokeWidth = 1f)
            if (d > 0) {
                val t = measurer.measure(dText(d), label)
                val left = (xx - t.size.width / 2).coerceIn(0f, max(0f, size.width - t.size.width)) // a label wider than the graph: at its start
                drawText(t, topLeft = Offset(left, plotH + 3.dp.toPx()))
            }
            d += dStep
        }

        // Pointed at: the sample nearest.
        val px = pointed.value
        if (px != null && dragged == null) {
            val at = from + (px / size.width).coerceIn(0f, 1f) * span
            val p = shown.minBy { abs(it.d - at) }
            val s = p.sample
            val state = when {
                fresnel == null -> if (s.visible) T.tools.seenFromA else T.tools.hiddenFromA
                s.zone.isNaN() || s.zone >= 1 -> T.tools.zoneClearHere(percent(1.0))
                s.zone < 0 -> T.tools.groundAboveLine
                else -> T.tools.zoneClearHere(percent(s.zone))
            }
            graphTip(
                measurer, tip, x(p.d), y(p.top),
                listOfNotNull(
                    AnnotatedString("${Fmt.distance(p.d.toFloat())} · ${Fmt.height(s.groundM)}"),
                    s.cover?.let { tipLine("${coverName(it.kind)} · ${coverHeight(it)}", coverColor(it.kind)) },
                    tipLine(state, p.color),
                ),
                dot = p.color,
            )
        }
    }
}

/** The first of [points] at or beyond [d] metres from A (their size if none). */
private fun firstAtOrAfter(points: List<SightPoint>, d: Double): Int {
    var lo = 0
    var hi = points.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (points[mid].d < d) lo = mid + 1 else hi = mid
    }
    return lo
}

/** The ground (curvature applied) [d] metres from A, between the samples around it. */
private fun groundAt(series: List<SightPoint>, d: Double): Double {
    var lo = 0
    var hi = series.lastIndex
    if (d <= series[lo].d) return series[lo].ground
    if (d >= series[hi].d) return series[hi].ground
    while (hi - lo > 1) {
        val mid = (lo + hi) ushr 1
        if (series[mid].d <= d) lo = mid else hi = mid
    }
    val a = series[lo]
    val b = series[hi]
    return a.ground + (b.ground - a.ground) * ((d - a.d) / (b.d - a.d))
}

/**
 * Round steps for distances along [span] metres (about four of them), in the units chosen, and
 * how to write them: "1.5 km", "1050 m", "0.2 mi", "300 ft".
 */
private fun distanceScale(span: Double): Pair<Double, (Double) -> String> {
    val (big, bigUnit) = when (Units.current.distance) {
        DistanceUnit.METRIC -> 1000.0 to T.common.unitKm
        DistanceUnit.IMPERIAL -> 1609.344 to T.common.unitMi
        DistanceUnit.NAUTICAL -> 1852.0 to T.common.unitNm
    }
    if (span / 4 >= big / 10) {
        val step = niceStep(span / big / 4) * big
        val decimals = if (step >= big) 0 else 1
        return step to { d -> localFixed(d / big, decimals) + " " + bigUnit }
    }
    // Close by: metres or feet, like heights.
    val small = if (Units.current.distance != DistanceUnit.METRIC && Units.current.height == HeightUnit.FT) 0.3048 else 1.0
    return niceStep(span / small / 4) * small to { d -> "${(d / small).roundToInt()} ${if (small == 1.0) T.common.unitM else T.common.unitFt}" }
}

/** A round step (1, 2 or 5 × 10ⁿ) near [rough]. */
internal fun niceStep(rough: Double): Double {
    if (rough <= 0 || rough.isNaN()) return 1.0
    val p = 10.0.pow(floor(log10(rough)))
    val f = rough / p
    return p * when {
        f < 1.5 -> 1.0
        f < 3.5 -> 2.0
        f < 7.5 -> 5.0
        else -> 10.0
    }
}
