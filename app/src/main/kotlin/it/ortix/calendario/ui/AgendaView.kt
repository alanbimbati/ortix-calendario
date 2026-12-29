package it.ortix.calendario.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Cake
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.ortix.calendario.core.Kind
import it.ortix.calendario.core.MonthSpan
import it.ortix.calendario.core.Months
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.core.startOfWeek
import it.ortix.calendario.data.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

private sealed interface Item { val day: LocalDate; val id: String }
private data class MonthItem(override val day: LocalDate) : Item { override val id = "m$day" }
private data class WeekItem(override val day: LocalDate) : Item { override val id = "w$day" }
private data class DayItem(override val day: LocalDate, val list: List<Occurrence>) : Item { override val id = "d$day" }

private fun build(s: Snapshot, from: YearMonth, to: YearMonth, hidden: Set<String>, first: DayOfWeek, today: LocalDate, focus: LocalDate, months: Months): List<Item> {
    val a = from.atDay(1); val b = to.atEndOfMonth()
    val byDay = HashMap<LocalDate, ArrayList<Occurrence>>()
    s.between(a, b, hidden).forEach { o ->
        var d = maxOf(o.firstDay, a)
        while (d <= minOf(o.lastDay, b)) { byDay.getOrPut(d) { ArrayList() } += o; d = d.plusDays(1) }
    }
    val out = ArrayList<Item>()
    var d = a
    while (d <= b) {
        if (d == a || months.day(d) == 1) out += MonthItem(d)
        if (d == a || d.dayOfWeek == first || months.day(d) == 1) out += WeekItem(d)
        val l = byDay[d]
        if (l != null || d == today || d == focus) out += DayItem(d, l ?: emptyList())
        d = d.plusDays(1)
    }
    return out
}

@Composable
fun AgendaView(m: Model, s: Snapshot, today: LocalDate) {
    var from by remember { mutableStateOf(YearMonth.from(m.date).minusMonths(2)) }
    var to by remember { mutableStateOf(YearMonth.from(m.date).plusMonths(6)) }
    var focus by remember { mutableStateOf(m.date) }
    val hidden = m.settings.hidden
    val first = m.settings.firstDay
    val months = Text.months
    val list by produceState(emptyList<Item>(), s, from, to, hidden, first, today, focus, months) {
        value = withContext(Dispatchers.Default) { build(s, from, to, hidden, first, today, focus, months) }
    }
    val state = rememberLazyListState()
    LaunchedEffect(m.jumps) {
        val target = m.date
        focus = target
        if (YearMonth.from(target) !in from..to) { from = YearMonth.from(target).minusMonths(2); to = YearMonth.from(target).plusMonths(6) }
        // Si aspetta che l'elenco sia anche disegnato: scorrere prima lascerebbe la vista in cima, a due mesi fa.
        val l = snapshotFlow { list to state.layoutInfo.totalItemsCount }.first { (l, drawn) -> l.size == drawn && l.any { it is DayItem && it.day == target } }.first
        state.requestScrollToItem(l.indexOfFirst { it is DayItem && it.day == target })
    }
    // Il titolo segue lo scorrimento; vicino ai bordi si caricano altri mesi.
    LaunchedEffect(Unit) {
        snapshotFlow { state.firstVisibleItemIndex to state.isScrollInProgress }.collect { (i, moving) ->
            val l = list
            if (l.isEmpty() || !moving) return@collect
            l.getOrNull(i)?.let { if (it.day != m.date) m.date = it.day }
            if (i < 12) from = from.minusMonths(4)
            if (i > l.size - 40) to = to.plusMonths(6)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 96.dp)) {
        items(list, { it.id }) { item ->
            when (item) {
                is MonthItem -> MonthBanner(Text.span(item.day))
                is WeekItem -> {
                    val start = item.day
                    val end = minOf(start.startOfWeek(first).plusDays(6), Text.span(start).last)
                    Text("${Text.day(start)}–${Text.day(end)} ${Text.monthShort(end)}".uppercase(), Modifier.padding(start = 72.dp, top = 12.dp, bottom = 8.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is DayItem -> DayRow(m, item, today)
            }
        }
    }
}

private val seasons = listOf(0xFF7BA7D9, 0xFF8FB3D9, 0xFF8CC084, 0xFF6DB57A, 0xFF4FA36B, 0xFFE0A93B, 0xFFE58E3C, 0xFFE07B4A, 0xFFB98249, 0xFFB5653A, 0xFF8D6E63, 0xFF5E86B8)

@Composable
private fun MonthBanner(month: MonthSpan) {
    val a = Color(seasons[month.first.monthValue - 1]); val b = Color(seasons[month.first.monthValue % 12])
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(96.dp).background(Brush.linearGradient(listOf(a, b)))) {
        Text(Text.month(month), Modifier.padding(start = 72.dp, top = 16.dp), color = Color.White, fontSize = 22.sp)
    }
}

@Composable
private fun DayRow(m: Model, item: DayItem, today: LocalDate) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
    Column(Modifier.width(60.dp).clickable { m.show(ViewMode.DAY, item.day) }, horizontalAlignment = Alignment.CenterHorizontally) {
        val now = item.day == today
        Text(Text.weekday(item.day.dayOfWeek), fontSize = 11.sp, color = if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.size(36.dp).background(if (now) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
            Text(Text.day(item.day), fontSize = 20.sp, textAlign = TextAlign.Center, color = if (now) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
        }
        Text.real(item.day)?.let { Text(it, fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Column(Modifier.weight(1f).padding(start = 4.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (item.list.isEmpty()) Text("Nessun evento in programma. Tocca per crearne uno.", Modifier.fillMaxWidth().clickable { m.date = item.day; m.new(Kind.EVENT) }.padding(vertical = 14.dp, horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        item.list.forEach { OccurrenceCard(it, item.day) { m.open(it) } }
    }
}

/** La scheda colorata usata da Agenda e ricerca. */
@Composable
fun OccurrenceCard(o: Occurrence, day: LocalDate, onClick: () -> Unit) {
    val c = Color(Text.color(o))
    val on = c.onIt()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = if (o.data.done) .55f else 1f)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (o.data.kind == Kind.TASK) Icon(if (o.data.done) Icons.Default.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null, Modifier.padding(end = 8.dp).size(18.dp), tint = on)
        if (o.data.birthday) Icon(Icons.Outlined.Cake, null, Modifier.padding(end = 8.dp).size(18.dp), tint = on)
        Column(Modifier.weight(1f)) {
            Text((if (o.event.needsChoice) "⚠ " else "") + Text.title(o), color = on, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = if (o.data.done) TextDecoration.LineThrough else null)
            val sub = listOf(Text.rowTime(o, day), o.data.location).filter { it.isNotEmpty() }.joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = on, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
