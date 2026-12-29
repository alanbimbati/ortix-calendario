package it.ortix.calendario.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.ortix.calendario.core.MonthSpan
import it.ortix.calendario.core.Months
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.core.startOfWeek
import it.ortix.calendario.data.HOLIDAYS
import it.ortix.calendario.data.Snapshot
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import kotlin.math.roundToInt

/** Una barra nella riga di una settimana. */
class Bar(val o: Occurrence, val from: Int, val to: Int, val lane: Int)

/** Dispone le voci su righe senza sovrapporle: prima quelle di più giorni, poi in ordine di orario. */
fun lanes(items: List<Occurrence>, start: LocalDate, days: Int): List<Bar> {
    val end = start.plusDays(days - 1L)
    val used = Array(days) { HashSet<Int>() }
    return items.filter { it.firstDay <= end && it.lastDay >= start }
        .sortedWith(compareBy({ !(it.banner && it.lastDay > it.firstDay) }, { it.firstDay }, { -ChronoUnit.DAYS.between(it.firstDay, it.lastDay) }, { !it.allDay }, { it.start }, { it.data.title }))
        .map { o ->
            val a = ChronoUnit.DAYS.between(start, maxOf(o.firstDay, start)).toInt()
            val b = ChronoUnit.DAYS.between(start, minOf(o.lastDay, end)).toInt()
            var lane = 0
            while ((a..b).any { lane in used[it] }) lane++
            (a..b).forEach { used[it] += lane }
            Bar(o, a, b, lane)
        }
}

@Composable
fun MonthView(m: Model, s: Snapshot, today: LocalDate) {
    val months = Text.months
    val pager = rememberPagerState(monthPage(months.of(m.date))) { monthPages(months) }
    LaunchedEffect(m.jumps) { monthPage(months.of(m.date)).let { if (it != pager.currentPage) { if (kotlin.math.abs(it - pager.currentPage) > 6) pager.scrollToPage(it) else pager.animateScrollToPage(it) } } }
    LaunchedEffect(pager.settledPage) {
        val month = months.at(pager.settledPage)
        if (m.date !in month) m.date = if (today in month) today else month.first
    }
    val first = m.settings.firstDay
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = if (m.settings.weekNumbers) 24.dp else 0.dp, top = 4.dp, bottom = 2.dp)) {
            repeat(7) { i ->
                val d = first.plus(i.toLong())
                Text(Text.initial(d), Modifier.weight(1f), fontSize = 11.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium,
                    color = if (d == today.dayOfWeek && today in months.of(m.date)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { p -> MonthPage(m, s, months.at(p), today) }
    }
}

@Composable
private fun MonthPage(m: Model, s: Snapshot, month: MonthSpan, today: LocalDate) {
    val real = m.settings.thirteen
    val first = m.settings.firstDay
    val hidden = m.settings.hidden
    val start = month.first.startOfWeek(first)
    val weeks = ((ChronoUnit.DAYS.between(start, month.last) / 7) + 1).toInt()
    val items = remember(s, month, first, hidden) { s.between(start, start.plusDays(weeks * 7L - 1), hidden) }
    val rows = remember(items, start) { (0 until weeks).map { lanes(items, start.plusDays(it * 7L), 7) } }
    var drag by remember { mutableStateOf<Pair<Occurrence, Offset>?>(null) }
    var grabbed by remember { mutableStateOf<LocalDate?>(null) }

    Row(Modifier.fillMaxSize()) {
        if (m.settings.weekNumbers) Column(Modifier.width(24.dp).fillMaxHeight()) {
            repeat(weeks) { w -> Text("${start.plusDays(w * 7L).get(WeekFields.of(first, 4).weekOfWeekBasedYear())}", Modifier.weight(1f).fillMaxWidth().padding(top = 5.dp), fontSize = 9.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val cellW = maxWidth / 7
            val cellH = maxHeight / weeks
            val head = 26.dp
            val barH = 17.dp
            val fit = ((cellH - head - 2.dp) / barH).toInt().coerceAtLeast(1)
            fun dayAt(o: Offset): LocalDate = with(density) {
                start.plusDays((o.y / cellH.toPx()).toInt().coerceIn(0, weeks - 1) * 7L + (o.x / cellW.toPx()).toInt().coerceIn(0, 6))
            }
            fun barAt(o: Offset): Occurrence? = with(density) {
                val w = (o.y / cellH.toPx()).toInt().coerceIn(0, weeks - 1)
                val col = (o.x / cellW.toPx()).toInt().coerceIn(0, 6)
                val lane = ((o.y - w * cellH.toPx() - head.toPx()) / barH.toPx())
                if (lane < 0) null else rows[w].firstOrNull { it.lane == lane.toInt() && col in it.from..it.to && it.lane < fit }?.o
            }
            val line = MaterialTheme.colorScheme.outlineVariant
            Box(
                Modifier.fillMaxSize().pointerInput(rows, fit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { at -> barAt(at)?.takeIf { it.event.calendar != HOLIDAYS && !it.data.birthday }?.let { drag = it to at; grabbed = dayAt(at) } },
                        onDrag = { c, d -> drag?.let { c.consume(); drag = it.first to it.second + d } },
                        onDragCancel = { drag = null },
                        onDragEnd = {
                            drag?.let { (o, at) ->
                                val days = ChronoUnit.DAYS.between(grabbed, dayAt(at))
                                if (days != 0L) m.apply(o, o.data.copy(rule = o.event.rule, time = o.data.time.movedTo(o.data.time.start.plusDays(days))), "Evento spostato")
                            }
                            drag = null
                        },
                    )
                },
            ) {
                repeat(weeks) { w ->
                    repeat(7) { i ->
                        val d = start.plusDays(w * 7L + i)
                        val target = drag?.let { dayAt(it.second) } == d
                        Box(Modifier.offset(cellW * i, cellH * w).size(cellW, cellH).border(.5.dp, line)
                            .background(if (target) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent)
                            .clickable { m.show(ViewMode.DAY, d) }, contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.padding(top = 3.dp).offset(x = if (real) (-7).dp else 0.dp).size(21.dp).background(if (d == today) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                                Text(Text.day(d), fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Medium, color = when {
                                    d == today -> MaterialTheme.colorScheme.onPrimary
                                    d !in month -> MaterialTheme.colorScheme.outline
                                    else -> MaterialTheme.colorScheme.onSurface
                                })
                            }
                            Text.real(d)?.let { Text(it, Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 2.dp), fontSize = 7.sp, lineHeight = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    val bars = rows[w]
                    val overflow = IntArray(7) { i -> bars.count { i in it.from..it.to } .let { n -> if (bars.any { i in it.from..it.to && it.lane >= fit }) n - bars.count { i in it.from..it.to && it.lane < fit - 1 } else 0 } }
                    bars.forEach { b ->
                        // L'ultima riga cede il posto a "+N" solo nei giorni che non ci stanno.
                        val cut = b.lane >= fit || (b.lane == fit - 1 && (b.from..b.to).any { overflow[it] > 0 })
                        if (!cut) Chip(b.o, Modifier.offset(cellW * b.from, cellH * w + head + barH * b.lane).width(cellW * (b.to - b.from + 1)).height(barH).padding(horizontal = 1.dp, vertical = .75.dp)
                            .clickable { m.open(b.o) }, dim = drag?.first == b.o)
                    }
                    repeat(7) { i -> if (overflow[i] > 0) Text("+${overflow[i]}", Modifier.offset(cellW * i, cellH * w + head + barH * (fit - 1)).size(cellW, barH).padding(start = 4.dp), fontSize = 10.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                drag?.let { (o, at) -> Chip(o, Modifier.offset { IntOffset(at.x.roundToInt() - 40, at.y.roundToInt() - 60) }.width(cellW * 1.6f).height(22.dp)) }
            }
        }
    }
}

@Composable
fun Chip(o: Occurrence, modifier: Modifier, dim: Boolean = false, big: Boolean = false) {
    val c = Color(Text.color(o))
    Box(modifier.clip(RoundedCornerShape(if (big) 8.dp else 4.dp)).background(c.copy(alpha = if (dim) .4f else if (o.data.done) .55f else 1f)).padding(horizontal = if (big) 12.dp else 3.dp), contentAlignment = Alignment.CenterStart) {
        Text((if (o.event.needsChoice) "⚠ " else "") + Text.title(o), fontSize = if (big) 14.sp else 10.sp, lineHeight = if (big) 18.sp else 12.sp, maxLines = 1,
            overflow = if (big) TextOverflow.Ellipsis else TextOverflow.Clip, softWrap = false, fontWeight = FontWeight.Medium, color = c.onIt(), textDecoration = if (o.data.done) TextDecoration.LineThrough else null)
    }
}
