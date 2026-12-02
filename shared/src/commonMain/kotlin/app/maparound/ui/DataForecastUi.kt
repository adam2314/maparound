package app.maparound.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.maparound.i18n.T
import app.maparound.i18n.TimeFormat
import app.maparound.i18n.Units
import app.maparound.i18n.ltr
import app.maparound.shared.util.nowMillis
import app.maparound.stats.DayWeather
import app.maparound.stats.Forecast
import app.maparound.stats.HourWeather
import app.maparound.stats.StatsData
import app.maparound.stats.Weather
import app.maparound.stats.WeatherNow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// The data view's forecast card (a tapped weather point, or the map under a weather map): the
// weather now; every hour as a chart (the temperature and what it feels like, the wind and its
// gusts, rain); and Weather.FORECAST_DAYS days, a tap on one taking the hours to it. Times are by
// the clocks there.

/** Each hour's width in the hours' chart. */
private val HOUR_WIDTH = 48.dp

/** The temperature's orange, readable on light and dark cards alike. */
private val TEMP_INK = Color(0xFFF57C00)

/** Rain in the map's water blue (as the basin's rain). */
private val RAIN_INK = Color(0xFF42A5F5)

/** Wind this strong (km/h), or gusts this strong, is shown in the warning colour. */
private const val STRONG_WIND_KMH = 40.0
private const val STRONG_GUST_KMH = 60.0

private const val HOUR_MS = 3_600_000L

/**
 * A place's forecast: the weather now (what it's like, feels like, wind and gusts, humidity,
 * clouds) and today's sunrise and sunset; every hour from now on as a chart; and every day.
 */
@Composable
fun WeatherCard(lat: Double, lon: Double, stats: StatsData, onClose: () -> Unit) {
    val l = T.live
    var forecast by remember(lat, lon) { mutableStateOf<Forecast?>(null) }
    var failed by remember(lat, lon) { mutableStateOf(false) }
    LaunchedEffect(lat, lon) {
        forecast = stats.forecast(lat, lon)
        failed = forecast == null
    }
    val f = forecast
    Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 12.dp)) {
            CardTitle(
                l.weatherHere,
                listOfNotNull(ltr(Fmt.point(lat, lon)), f?.elevationM?.let { l.atHeight(Fmt.height(it)) }).joinToString(" · "),
                onClose,
            )
            if (f == null) {
                Text(if (failed) l.couldntGet else l.gettingWeather, style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            // From the hour under way on.
            val hours = remember(f) { nowMillis().let { now -> f.hours.filter { it.timeMillis > now - HOUR_MS } } }
            val strip = rememberLazyListState()
            val scope = rememberCoroutineScope()
            // The day the chart shows (its first hour in view), lit in the days' list.
            val shownDay by remember(f, hours) {
                derivedStateOf { hours.getOrNull(strip.firstVisibleItemIndex)?.localDay }
            }
            val showDay = { day: Long ->
                val i = f.firstHourOf(day, hours)
                if (i >= 0) scope.launch { strip.animateScrollToItem(i) }
            }
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(end = 12.dp)) {
                f.now?.let { n -> WeatherNowLines(n) }
                SunLine(f)
                if (hours.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Text(l.nextHours, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        // Earlier on the left, as in the chart, in Hebrew too.
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row {
                                val day = shownDay
                                val before = day?.let { d -> (d - 1).takeIf { f.firstHourOf(it, hours) >= 0 } }
                                val after = day?.let { d -> (d + 1).takeIf { f.firstHourOf(it, hours) >= 0 } }
                                Tip(l.dayBefore) {
                                    IconButton(onClick = { before?.let(showDay) }, enabled = before != null, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = l.dayBefore)
                                    }
                                }
                                Tip(l.dayAfter) {
                                    IconButton(onClick = { after?.let(showDay) }, enabled = after != null, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = l.dayAfter)
                                    }
                                }
                            }
                        }
                    }
                    HourChart(f, hours, strip)
                    Small(l.hoursKey(Units.current.speed.label), Modifier.padding(top = 4.dp))
                }
                if (f.days.isNotEmpty()) {
                    Text(l.nextDays(f.days.size), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 10.dp))
                    Small(l.tapDay, Modifier.padding(bottom = 2.dp))
                    f.days.forEachIndexed { i, d ->
                        val n = f.dayNumber(d)
                        DayRow(d, today = i == 0, shown = n == shownDay, onClick = { showDay(n) })
                    }
                }
                Small(l.weatherCredit, Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** The weather now: the temperature and what it's like, then what it feels like, wind, humidity, clouds. */
@Composable
private fun WeatherNowLines(n: WeatherNow) {
    val l = T.live
    Row(verticalAlignment = Alignment.Bottom) {
        n.tempC?.let { Text(ltr(Weather.degrees(it)), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium) }
        n.code?.let {
            Text(l.weatherKinds[Weather.kindOf(it)], style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 10.dp, bottom = 3.dp))
        }
    }
    Text(
        listOfNotNull(n.feelsC?.let { l.feelsLike(Weather.degrees(it)) }, windWords(n.windKmh, n.windFrom, n.gustKmh)).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
    )
    val more = listOfNotNull(n.humidityPct?.let(l::humidity), n.cloudPct?.let(l::clouds), n.precipMm?.takeIf { it > 0 }?.let { l.mm(Fmt.oneDecimal(it)) })
    if (more.isNotEmpty()) Text(more.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
}

/** Today's sunrise and sunset, by the clocks there. */
@Composable
private fun SunLine(f: Forecast) {
    val today = f.days.firstOrNull() ?: return
    val rise = today.sunriseMillis ?: return
    val set = today.sunsetMillis ?: return
    val r = at(rise, f.utcOffsetSeconds)
    val s = at(set, f.utcOffsetSeconds)
    Text(
        T.live.sun(Fmt.clock(r.hour, r.minute, null), Fmt.clock(s.hour, s.minute, null)),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 2.dp),
    )
}

/** "Wind NW 20 km/h, gusts 45 km/h" (the gusts when they're well over the wind); null without wind. */
private fun windWords(kmh: Double?, from: Double?, gustKmh: Double?): String? {
    kmh ?: return null
    val l = T.live
    val dir = from?.takeIf { kmh >= 1 }?.let { Fmt.heading(it.toFloat()) }.orEmpty()
    return listOfNotNull(
        l.wind(dir, Fmt.speed(kmh / 3.6)).replace("  ", " "),
        gustKmh?.takeIf { it > kmh + 5 }?.let { l.gusts(Fmt.speed(it / 3.6)) },
    ).joinToString(", ")
}

/**
 * The temperature's and the rain's scales: those of the hours in view (and one more on each side,
 * which the lines run to), easing to the new ones as the chart scrolls. Read while drawing, so a
 * change redraws the chart without composing it again.
 */
private class ChartScale(val lowC: State<Float>, val highC: State<Float>, val topMm: State<Float>)

/**
 * Every hour in [hours], side by side, scrolling sideways: the day where it starts, the hour, the
 * temperature as a line (and what it feels like, dashed), the wind as an arrow the way it blows with
 * its speed and gusts, and the rain as a bar with its chance. Time runs left to right, in Hebrew too
 * (as the basin's rain).
 */
@Composable
private fun HourChart(f: Forecast, hours: List<HourWeather>, strip: LazyListState) {
    // The hours in view, and their neighbours.
    val inView by remember(hours) {
        derivedStateOf {
            val items = strip.layoutInfo.visibleItemsInfo
            val first = (items.firstOrNull()?.index ?: 0) - 1
            val last = (items.lastOrNull()?.index ?: 8) + 1
            hours.subList(first.coerceIn(0, hours.size), (last + 1).coerceIn(0, hours.size))
        }
    }
    val temps = inView.flatMap { listOfNotNull(it.tempC, it.feelsC) }
    val low = temps.minOrNull() ?: 0.0
    // At least 6° from bottom to top, so a still day draws flat, not a zigzag.
    val high = maxOf(temps.maxOrNull() ?: 0.0, low + 6.0)
    // The wettest hour fills the bar, or 2 mm when none is wetter (so a drizzle doesn't look like a storm).
    val wet = maxOf(inView.maxOfOrNull { it.precipMm ?: 0.0 } ?: 0.0, 2.0)
    val lowC = animateFloatAsState(low.toFloat(), label = "low")
    val highC = animateFloatAsState(high.toFloat(), label = "high")
    val topMm = animateFloatAsState(wet.toFloat(), label = "wet")
    val scale = remember(lowC, highC, topMm) { ChartScale(lowC, highC, topMm) }
    // Scrolled into a day: its name stays at the left, until the next day's comes close.
    val held by remember(hours) {
        derivedStateOf {
            val i = strip.firstVisibleItemIndex
            val h = hours.getOrNull(i)
            val ownInView = h != null && (i == 0 || hours[i - 1].localDay != h.localDay) && strip.firstVisibleItemScrollOffset == 0
            val nextClose = h != null && (i + 1..i + 2).any { it < hours.size && hours[it].localDay != h.localDay }
            h?.takeUnless { ownInView || nextClose }?.let { it to (i == 0 || hours[0].localDay == it.localDay) }
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box {
            LazyRow(state = strip, modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(hours) { i, h -> HourColumn(f, h, hours.getOrNull(i - 1), hours.getOrNull(i + 1), scale) }
            }
            held?.let { (h, today) ->
                DayName(f, h, today, Modifier.background(CardDefaults.cardColors().containerColor).padding(start = 4.dp, end = 6.dp))
            }
        }
    }
}

/** The day [h] is in ("Thu 3 Dec", or Today), over the hours' chart. */
@Composable
private fun DayName(f: Forecast, h: HourWeather, today: Boolean, modifier: Modifier = Modifier) {
    val l = T.live
    val date = at(h.timeMillis, h.offsetSeconds).date
    Text(
        if (today && f.days.firstOrNull()?.let(f::dayNumber) == h.localDay) l.today
        else "${l.weekdays[date.dayOfWeek.ordinal]} ${Fmt.day(date, withYear = false)}",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

/** One hour of [HourChart]; [before] and [after] are its neighbours, which its lines run to. */
@Composable
private fun HourColumn(f: Forecast, h: HourWeather, before: HourWeather?, after: HourWeather?, scale: ChartScale) {
    val t = at(h.timeMillis, h.offsetSeconds)
    val newDay = before == null || before.localDay != h.localDay
    val rule = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    Column(
        Modifier.width(HOUR_WIDTH).drawBehind {
            // A line where a day starts.
            if (newDay && before != null) drawLine(rule, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1.dp.toPx())
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The day where it starts: wider than an hour, it runs on over the next ones.
        Box(Modifier.fillMaxWidth().height(18.dp)) {
            if (newDay) DayName(f, h, today = before == null, Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = 4.dp))
        }
        Cell(hourLabel(t.hour, first = before == null))
        TempLines(h, before, after, scale)
        Cell(h.feelsC?.let { Weather.degrees(it) }.orEmpty())
        WindMark(h)
        Cell(h.gustKmh?.takeIf { it >= 1 }?.let { Weather.windNumber(it).toString() }.orEmpty())
        RainBar(h, scale)
        Cell(h.precipMm?.takeIf { it >= 0.1 }?.let { Fmt.oneDecimal(it) }.orEmpty())
        Cell(h.chancePct?.takeIf { it > 0 }?.let { "$it%" }.orEmpty(), RAIN_INK)
    }
}

/** A line of an hour's column: always one line (so the columns keep in step), centred, running over its edges if it must. */
@Composable
private fun Cell(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.wrapContentWidth(unbounded = true),
    )

/**
 * "14:00"; on a 12-hour clock "2", with AM or PM only at the [first] hour and at 12 (midnight and
 * noon), where they change, so it fits an hour's width in every language.
 */
private fun hourLabel(hour: Int, first: Boolean): String = when (Units.current.time) {
    TimeFormat.H24 -> Fmt.clock(hour, 0, null)
    TimeFormat.H12 -> {
        val h12 = "${(hour + 11) % 12 + 1}"
        if (first || hour % 12 == 0) T.common.timeAmPm(h12, am = hour < 12) else h12
    }
}

/**
 * The hour's piece of the temperature's line (solid, with its value over a dot) and of what it
 * feels like (dashed): from halfway to the hour before, through this hour's middle, to halfway to
 * the next, so the pieces join up.
 */
@Composable
private fun TempLines(h: HourWeather, before: HourWeather?, after: HourWeather?, scale: ChartScale) {
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    Canvas(Modifier.fillMaxWidth().height(60.dp)) {
        val top = 18.dp.toPx()
        val bottom = 4.dp.toPx()
        val low = scale.lowC.value
        val span = (scale.highC.value - low).coerceAtLeast(1f)
        fun y(c: Double) = top + (1 - (c.toFloat() - low) / span) * (size.height - top - bottom)
        val mid = size.width / 2
        val stroke = 2.dp.toPx()
        fun line(prev: Double?, cur: Double?, next: Double?, ink: Color, effect: PathEffect?) {
            cur ?: return
            val yc = y(cur)
            prev?.let { drawLine(ink, Offset(0f, (y(it) + yc) / 2), Offset(mid, yc), stroke, StrokeCap.Round, effect) }
            next?.let { drawLine(ink, Offset(mid, yc), Offset(size.width, (yc + y(it)) / 2), stroke, StrokeCap.Round, effect) }
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
        line(before?.feelsC, h.feelsC, after?.feelsC, TEMP_INK.copy(alpha = 0.55f), dash)
        line(before?.tempC, h.tempC, after?.tempC, TEMP_INK, null)
        h.tempC?.let { c ->
            val yc = y(c)
            drawCircle(TEMP_INK, radius = 3.dp.toPx(), center = Offset(mid, yc))
            val text = measurer.measure(Weather.degrees(c), label)
            drawText(text, topLeft = Offset(mid - text.size.width / 2f, yc - text.size.height - 3.dp.toPx()))
        }
    }
}

/** The wind: an arrow the way it blows (none when calm) and its speed in the unit chosen, red when strong. */
@Composable
private fun WindMark(h: HourWeather) = Box(Modifier.height(22.dp), contentAlignment = Alignment.BottomCenter) {
    val kmh = h.windKmh ?: return@Box
    val strong = kmh >= STRONG_WIND_KMH || (h.gustKmh ?: 0.0) >= STRONG_GUST_KMH
    val ink = if (strong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically) {
        h.windFrom?.takeIf { kmh >= 1 }?.let { from ->
            Canvas(Modifier.size(11.dp)) {
                // Pointing where it blows to: away from where it comes from.
                rotate((from + 180).toFloat()) {
                    val w = size.width
                    val ht = size.height
                    drawPath(
                        Path().apply {
                            moveTo(w / 2, 0f)
                            lineTo(w * 0.9f, ht)
                            lineTo(w / 2, ht * 0.72f)
                            lineTo(w * 0.1f, ht)
                            close()
                        },
                        ink,
                    )
                }
            }
        }
        Text(
            Weather.windNumber(kmh).toString(),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = ink,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(start = 2.dp),
        )
    }
}

/** The hour's rain as a bar on a common baseline. */
@Composable
private fun RainBar(h: HourWeather, scale: ChartScale) {
    val rule = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    Canvas(Modifier.fillMaxWidth().height(22.dp).padding(top = 4.dp)) {
        val bar = ((h.precipMm ?: 0.0).toFloat() / scale.topMm.value).coerceIn(0f, 1f) * size.height
        if (bar > 0f) {
            drawRoundRect(
                RAIN_INK,
                topLeft = Offset(size.width * 0.25f, size.height - bar),
                size = Size(size.width * 0.5f, bar),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }
        drawLine(rule, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
    }
}

/**
 * A day: its name, what it's like, low and high, and its rain; under them what it feels like, the
 * wind, the rain's chance and the UV index. [shown]: the day the hours' chart shows, lit.
 */
@Composable
private fun DayRow(d: DayWeather, today: Boolean, shown: Boolean, onClick: () -> Unit) {
    val l = T.live
    val date = at(d.dayMillis, 0).date
    val wet = d.precipMm?.takeIf { it >= 0.1 }
    Column(
        Modifier.fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(if (shown) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (today) l.today else "${l.weekdays[date.dayOfWeek.ordinal]} ${Fmt.day(date, withYear = false)}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                modifier = Modifier.weight(0.27f),
            )
            Text(
                d.code?.let { l.weatherKinds[Weather.kindOf(it)] }.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.3f),
            )
            Text(
                ltr("${d.minC?.let { Weather.degrees(it) } ?: "–"} / ${d.maxC?.let { Weather.degrees(it) } ?: "–"}"),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(0.21f),
            )
            Text(
                wet?.let { l.mm(Fmt.oneDecimal(it)) } ?: d.chancePct?.takeIf { it > 0 }?.let { ltr("$it%") }.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = RAIN_INK,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.22f),
            )
        }
        val feels = d.feelsMinC?.let { lo -> d.feelsMaxC?.let { hi -> l.feelsRange(Weather.degrees(lo), Weather.degrees(hi)) } }
        val more = listOfNotNull(
            feels,
            windWords(d.windMaxKmh, d.windFrom, d.gustMaxKmh),
            d.chancePct?.takeIf { wet != null && it > 0 }?.let(l::rainChance),
            d.uvMax?.takeIf { it >= 1 }?.let { l.uv(it.roundToInt()) },
        )
        if (more.isNotEmpty()) Small(more.joinToString(" · "))
    }
}
