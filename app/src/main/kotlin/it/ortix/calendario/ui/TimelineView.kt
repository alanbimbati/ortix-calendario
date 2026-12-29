package it.ortix.calendario.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import it.ortix.calendario.core.Kind
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.core.startOfWeek
import it.ortix.calendario.data.Snapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private val HOUR = 60.dp
private val GUTTER = 52.dp
private const val PAGES = 60000

private class Block(val o: Occurrence, val top: Int, val bottom: Int, var column: Int = 0, var columns: Int = 1)

/** Eventi contemporanei affiancati, ognuno largo quanto permette il suo gruppo. */
private fun blocks(items: List<Occurrence>, day: LocalDate): List<Block> {
    val list = items.filter { !it.banner && it.firstDay <= day && it.lastDay >= day }.map { o ->
        val a = if (o.firstDay < day) 0 else o.start.hour * 60 + o.start.minute
        val b = if (o.lastDay > day) 1440 else o.end.let { if (it.toLocalDate() > day) 1440 else it.hour * 60 + it.minute }
        Block(o, a.coerceAtMost(1410), maxOf(b, a + 30).coerceAtMost(1440))
    }.sortedWith(compareBy({ it.top }, { -it.bottom }))
    var group = ArrayList<Block>()
    var end = -1
    fun close() { val n = (group.maxOfOrNull { it.column } ?: 0) + 1; group.forEach { it.columns = n }; group = ArrayList() }
    for (b in list) {
        if (b.top >= end) { close(); end = -1 }
        b.column = generateSequence(0) { it + 1 }.first { c -> group.none { it.column == c && it.bottom > b.top } }
        group += b
        end = maxOf(end, b.bottom)
    }
    close()
    return list
}

@Composable
fun TimelineView(m: Model, s: Snapshot, today: LocalDate, days: Int) {
    val first = m.settings.firstDay
    val base = remember(days, first) { today.minusDays(days.toLong() * (PAGES / 2)).let { if (days == 7) it.startOfWeek(first) else it } }
    fun pageOf(d: LocalDate) = Math.floorDiv(ChronoUnit.DAYS.between(base, d), days.toLong()).toInt().coerceIn(0, PAGES - 1)
    fun startOf(p: Int) = base.plusDays(p.toLong() * days)
    val pager = rememberPagerState(pageOf(m.date)) { PAGES }
    LaunchedEffect(m.jumps) { pageOf(m.date).let { if (it != pager.currentPage) { if (kotlin.math.abs(it - pager.currentPage) > 5) pager.scrollToPage(it) else pager.animateScrollToPage(it) } } }
    LaunchedEffect(pager.settledPage) { if (pageOf(m.date) != pager.settledPage) m.date = startOf(pager.settledPage).let { a -> if (today in a..a.plusDays(days - 1L)) today else a } }

    val density = LocalDensity.current
    val scroll = rememberScrollState(with(density) { (HOUR * (LocalTime.now().hour - 2).coerceIn(0, 15)).roundToPx() })
    val hidden = m.settings.hidden
    fun items(p: Int) = s.between(startOf(p), startOf(p).plusDays(days - 1L), hidden)
    val rows = remember(s, pager.currentPage, hidden, base) { (lanes(items(pager.currentPage).filter { it.banner }, startOf(pager.currentPage), days).maxOfOrNull { it.lane } ?: -1) + 1 }
    var expanded by remember { mutableStateOf(false) }
    val shown = if (expanded) rows else minOf(rows, 3)
    val header by animateDpAsState(62.dp + 22.dp * shown + (if (rows > 3) 20.dp else 0.dp) + 6.dp, label = "fascia")

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(GUTTER)) {
            Box(Modifier.height(header).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                if (rows > 3) Text(if (expanded) "meno" else "+${rows - 3}", Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(6.dp), textAlign = TextAlign.Center, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            }
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(HOUR * 24 + 88.dp)) {
                    (1..23).forEach { h -> Text(Text.time(LocalTime.of(h, 0)), Modifier.offset(y = HOUR * h - 8.dp).fillMaxWidth().padding(end = 8.dp), fontSize = 10.sp, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { p ->
            val start = startOf(p)
            val list = remember(s, p, hidden, base) { items(p) }
            Column(Modifier.fillMaxSize()) {
                Header(m, list, start, days, today, header, if (expanded) 99 else 3)
                Grid(m, list, start, days, today, scroll)
            }
        }
    }
}

@Composable
private fun Header(m: Model, list: List<Occurrence>, start: LocalDate, days: Int, today: LocalDate, height: Dp, limit: Int) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(height).clipToBounds()) {
        val w = maxWidth / days
        repeat(days) { i ->
            val d = start.plusDays(i.toLong())
            val now = d == today
            Column(Modifier.offset(x = w * i).width(w).clickable(enabled = days > 1) { m.show(ViewMode.DAY, d) }, horizontalAlignment = if (days == 1) Alignment.Start else Alignment.CenterHorizontally) {
                Text((if (days == 1) Text.weekday(d.dayOfWeek, java.time.format.TextStyle.FULL) else Text.weekday(d.dayOfWeek)) + Text.real(d)?.let { " $it" }.orEmpty(), Modifier.padding(start = if (days == 1) 6.dp else 0.dp, top = 4.dp), fontSize = if (days == 7 && Text.real(d) != null) 9.sp else 11.sp, maxLines = 1, softWrap = false, lineHeight = 14.sp, color = if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.size(36.dp).background(if (now) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                    Text(Text.day(d), fontSize = 21.sp, color = if (now) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        lanes(list.filter { it.banner }, start, days).filter { it.lane < limit }.forEach { b ->
            Chip(b.o, Modifier.offset(w * b.from, 62.dp + 22.dp * b.lane).width(w * (b.to - b.from + 1)).height(22.dp).padding(1.dp).clickable { m.open(b.o) })
        }
    }
}

private enum class Grip { MOVE, TOP, BOTTOM }
private class Drag(val o: Occurrence?, val grip: Grip, val start: LocalDateTime, val end: LocalDateTime) {
    var dx by mutableFloatStateOf(0f)
    var dy by mutableFloatStateOf(0f)
    var begun = false
}

private fun id(o: Occurrence) = "${o.event.uid}|${o.key}"

@Composable
private fun Grid(m: Model, list: List<Occurrence>, first: LocalDate, days: Int, today: LocalDate, scroll: ScrollState) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var drag by remember { mutableStateOf<Drag?>(null) }
    var viewport by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val col = maxWidth / days
        val colPx = with(density) { col.toPx() }
        val hourPx = with(density) { HOUR.toPx() }
        viewport = with(density) { maxHeight.toPx() }

        fun preview(d: Drag): Pair<LocalDateTime, LocalDateTime> {
            val minutes = (d.dy / hourPx * 4).roundToInt() * 15L
            val shift = (d.dx / colPx).roundToInt().toLong()
            return when (d.grip) {
                Grip.MOVE -> {
                    val day = d.start.toLocalDate().plusDays(shift).let { x -> maxOf(first, minOf(x, first.plusDays(days - 1L))) }.let { x -> if (d.start.toLocalDate() < first) d.start.toLocalDate() else x }
                    val at = day.atStartOfDay().plusMinutes((d.start.hour * 60 + d.start.minute + minutes).coerceIn(0, 1425))
                    at to at.plus(Duration.between(d.start, d.end))
                }
                Grip.TOP -> minOf(maxOf(d.start.plusMinutes(minutes), d.start.toLocalDate().atStartOfDay()), d.end.minusMinutes(15)) to d.end
                Grip.BOTTOM -> d.start to maxOf(d.end.plusMinutes(minutes), d.start.plusMinutes(15))
            }
        }

        fun finish() {
            val d = drag ?: return
            val (a, b) = preview(d)
            if (d.o == null) { m.slot = Slot(a, b); drag = null; return }
            if (a == d.start && b == d.end) { drag = null; return }
            val zone = d.o.start.zone
            // Si trascina nell'orario del telefono; l'evento resta scritto nel proprio fuso.
            val t = d.o.data.time
            val ez = t.zone ?: zone
            val new = t.copy(
                start = a.atZone(zone).withZoneSameInstant(ez).toLocalDateTime(),
                end = b.atZone(zone).withZoneSameInstant(t.endZone ?: zone).toLocalDateTime(),
            ).let { if (d.grip == Grip.MOVE) t.movedTo(it.start) else it }
            m.apply(d.o, d.o.data.copy(rule = d.o.event.rule, time = new), if (d.grip == Grip.MOVE) "Evento spostato" else "Durata modificata")
            drag = null
        }

        fun moved(change: PointerInputChange, by: Offset, blockTop: Float) {
            change.consume()
            val d = drag ?: return
            d.dx += by.x; d.dy += by.y
            // Vicino ai bordi la griglia scorre da sola.
            val y = blockTop + d.dy - scroll.value
            val step = if (by.y < 0 && y < hourPx / 2) -hourPx / 6 else if (by.y > 0 && y > viewport - hourPx * 1.5f) hourPx / 6 else 0f
            if (step != 0f) scope.launch { d.dy += scroll.dispatchRawDelta(step) }
        }

        Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(
                Modifier.fillMaxWidth().height(HOUR * 24 + 88.dp).drawBehind {
                    (0..24).forEach { h -> drawLine(line, Offset(0f, h * hourPx), Offset(size.width, h * hourPx), 1f) }
                    (0 until days).forEach { i -> drawLine(line, Offset(i * colPx, 0f), Offset(i * colPx, 24 * hourPx), 1f) }
                }.pointerInput(first, days, m.settings.duration) {
                    detectTapGestures { p ->
                        if (m.selected != null) { m.selected = null; return@detectTapGestures }
                        val minute = ((p.y / hourPx) * 2).toInt().coerceIn(0, 47) * 30
                        val at = first.plusDays((p.x / colPx).toInt().coerceIn(0, days - 1).toLong()).atStartOfDay().plusMinutes(minute.toLong())
                        m.slot = Slot(at, at.plusMinutes(m.settings.duration.toLong()))
                    }
                },
            ) {
                repeat(days) { i ->
                    val day = first.plusDays(i.toLong())
                    remember(list, day) { blocks(list, day) }.forEach { b ->
                        val o = b.o
                        val dragging = drag?.o == o
                        val top = HOUR * (b.top / 60f)
                        val width = (col - 4.dp) / b.columns
                        val canMove = !o.data.birthday
                        Box(Modifier.offset(col * i + width * b.column, top).width(width).height(HOUR * ((b.bottom - b.top) / 60f)).padding(1.dp)
                            .pointerInput(o, days) {
                                detectTapGestures { m.open(o) }
                            }
                            .then(if (!canMove) Modifier else Modifier.pointerInput(o, days) {
                                val topPx = with(density) { top.toPx() }
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); m.selected = id(o); m.slot = null; drag = Drag(o, Grip.MOVE, o.start.toLocalDateTime(), o.end.toLocalDateTime()) },
                                    onDrag = { c, d -> moved(c, d, topPx) }, onDragCancel = { drag = null }, onDragEnd = { finish() },
                                )
                            }),
                        ) { EventBlock(o, b.bottom - b.top, Modifier.fillMaxSize(), dim = dragging) }
                    }
                }

                // Anteprima durante il trascinamento, evento selezionato o spazio nuovo, con le maniglie.
                val d = drag
                val chosen = list.firstOrNull { id(it) == m.selected && !it.banner && !it.data.birthday }
                val range = when {
                    d != null -> preview(d)
                    chosen != null -> chosen.start.toLocalDateTime() to chosen.end.toLocalDateTime()
                    else -> m.slot?.let { it.start to it.end }
                }
                if (range != null && range.first.toLocalDate() in first..first.plusDays(days - 1L)) {
                    val (a, b) = range
                    val minutes = Duration.between(a, b).toMinutes().toInt()
                    val x = col * ChronoUnit.DAYS.between(first, a.toLocalDate()).toInt()
                    val top = HOUR * ((a.hour * 60 + a.minute) / 60f)
                    val height = HOUR * (maxOf(minutes, 15) / 60f)
                    val topPx = with(density) { top.toPx() }
                    val resizable = (d?.o ?: chosen)?.data?.kind != Kind.TASK
                    Box(Modifier.zIndex(2f).offset(x, top).width(col - 2.dp).height(height)) {
                        val o = d?.o ?: chosen
                        if (o != null) Box(Modifier.fillMaxSize().border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(6.dp)).then(if (d == null) Modifier.pointerInput(o) { detectTapGestures { m.open(o) } } else Modifier)) {
                            EventBlock(o, minutes, Modifier.fillMaxSize(), times = a to b)
                        } else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.primaryContainer).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                            .semantics { contentDescription = "Nuovo evento, ${Text.time(a.toLocalTime())}" }
                            .pointerInput(m.slot) { detectTapGestures { m.slot?.let { s -> m.new(Kind.EVENT, at = s) } } }
                            .pointerInput(m.slot) {
                                detectDragGesturesAfterLongPress(onDragStart = { m.slot?.let { drag = Drag(null, Grip.MOVE, it.start, it.end) } }, onDrag = { c, v -> moved(c, v, topPx) }, onDragCancel = { drag = null }, onDragEnd = { finish() })
                            }, contentAlignment = Alignment.Center) {
                            if (days < 7) Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text("Nuovo evento", color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 13.sp, maxLines = 1)
                            } else Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        if (resizable) {
                            @Composable fun handle(grip: Grip, at: Modifier) = Box(at.size(32.dp).semantics { contentDescription = if (grip == Grip.TOP) "Cambia inizio" else "Cambia fine" }
                                .pointerInput(chosen, m.slot, grip) {
                                    detectDragGestures(onDragStart = {
                                        drag = if (chosen != null) Drag(chosen, grip, chosen.start.toLocalDateTime(), chosen.end.toLocalDateTime()) else m.slot?.let { Drag(null, grip, it.start, it.end) }
                                    }, onDrag = { c, v ->
                                        // Compose scarta il primo tratto del dito: senza recuperarlo, tirare di un'ora ne darebbe 45 minuti.
                                        drag?.takeIf { !it.begun }?.let { it.begun = true; it.dy += viewConfiguration.touchSlop * kotlin.math.sign(v.y) }
                                        moved(c, v, topPx)
                                    }, onDragCancel = { drag = null }, onDragEnd = { finish() })
                                }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.surface, CircleShape).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
                            }
                            handle(Grip.TOP, Modifier.align(Alignment.TopEnd).offset(y = (-16).dp))
                            handle(Grip.BOTTOM, Modifier.align(Alignment.BottomStart).offset(y = 16.dp))
                        }
                    }
                }

                if (today in first..first.plusDays(days - 1L)) {
                    var now by remember { mutableStateOf(LocalTime.now()) }
                    LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalTime.now() } }
                    val y = HOUR * ((now.hour * 60 + now.minute) / 60f)
                    val i = ChronoUnit.DAYS.between(first, today).toInt()
                    val red = if (isDark()) Color(0xFFF28B82) else Color(0xFFEA4335)
                    Box(Modifier.zIndex(1f).offset(col * i, y - 1.dp).width(col).height(2.dp).background(red))
                    Box(Modifier.zIndex(1f).offset(col * i - 5.dp, y - 5.dp).size(10.dp).background(red, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun EventBlock(o: Occurrence, minutes: Int, modifier: Modifier, dim: Boolean = false, times: Pair<LocalDateTime, LocalDateTime>? = null) {
    val c = Color(Text.color(o))
    val on = c.onIt()
    val a = (times?.first ?: o.start.toLocalDateTime()).toLocalTime()
    val b = (times?.second ?: o.end.toLocalDateTime()).toLocalTime()
    val task = o.data.kind == Kind.TASK
    val title = (if (o.event.needsChoice) "⚠ " else "") + (if (task) (if (o.data.done) "✓ " else "○ ") else "") + Text.title(o)
    val time = if (task || a == b) Text.time(a) else "${Text.time(a)} – ${Text.time(b)}"
    Column(modifier.clip(RoundedCornerShape(6.dp)).background(c.copy(alpha = if (dim) .4f else if (o.data.done) .55f else 1f)).padding(horizontal = 4.dp, vertical = if (minutes < 45) 1.dp else 3.dp)) {
        if (minutes < 45) Text("$title, $time", fontSize = 11.sp, lineHeight = 13.sp, color = on, maxLines = 1, overflow = TextOverflow.Ellipsis, textDecoration = if (o.data.done) TextDecoration.LineThrough else null)
        else {
            Text(title, fontSize = 12.sp, lineHeight = 14.sp, color = on, fontWeight = FontWeight.Medium, maxLines = maxOf(1, minutes / 20 - 1), overflow = TextOverflow.Ellipsis, textDecoration = if (o.data.done) TextDecoration.LineThrough else null)
            Text(time, fontSize = 11.sp, lineHeight = 13.sp, color = on, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (o.data.location.isNotEmpty() && minutes >= 60) Text(o.data.location, fontSize = 11.sp, lineHeight = 13.sp, color = on, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
