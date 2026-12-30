package it.ortix.calendario.cronologia

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.CalendarViewMonth
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.ortix.calendario.core.Kind
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.data.Snapshot
import it.ortix.calendario.ui.Model
import it.ortix.calendario.ui.PickDate
import it.ortix.calendario.ui.Screen
import it.ortix.calendario.ui.Text as Texts
import java.time.LocalDate

/* La sezione conta come Nuova Cronologia: i giorni sono numeri giuliani (J), i calcoli stanno in Dates e Feasts. */

private val LocalDate.j get() = Dates.jdnGreg(this)
private fun date(j: Long): LocalDate = Dates.gregOf(j)
private fun julian(j: Long): String = Dates.julianOf(j).let { "giuliano ${it[2]} ${Dates.MONTHS_G[it[1] - 1]}" }
private fun subtitle(j: Long) = "${Dates.gregLong(j)} · ${julian(j)}"
private fun monthTitle(f: Dates.FDate) = "Mese ${Dates.ROMAN[Dates.page(f)]} · ${f.year}"

/** Feste e giorni speciali per giorno, con gli anni già calcolati. */
private class Feste(pagan: Boolean) {
    private val cals = if (pagan) setOf(Feasts.PAGAN) else emptySet()
    private val years = HashMap<Long, Map<Int, List<Dates.Ev>>>()
    fun of(j: Long): List<Dates.Ev> {
        val f = Dates.FDate(j)
        return years.getOrPut(f.start) { Dates.yearEvents(f, cals) }[f.doy].orEmpty()
    }
}

private fun byDay(s: Snapshot, from: Long, to: Long, hidden: Set<String>): Map<Long, List<Occurrence>> {
    val out = HashMap<Long, MutableList<Occurrence>>()
    s.between(date(from), date(to), hidden).forEach { o ->
        for (j in maxOf(o.firstDay.j, from)..minOf(o.lastDay.j, to)) out.getOrPut(j) { ArrayList() } += o
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CronologiaHome(m: Model, s: Snapshot, today: LocalDate, menu: () -> Unit) {
    val sel = (m.sectionDay ?: today).j
    var pick by remember { mutableStateOf(false) }
    var feast by remember { mutableStateOf<Dates.Ev?>(null) }
    val pagan = m.settings.paganFeasts
    val feste = remember(pagan) { Feste(pagan) }
    val tabs = listOf("Oggi" to Icons.Outlined.Today, "13 mesi" to Icons.Outlined.CalendarViewMonth, "Orologio" to Icons.Outlined.Schedule, "Widget" to Icons.Outlined.Widgets)
    val tab = m.sectionTab.coerceIn(0, tabs.lastIndex)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    if (tab == 1) Text(monthTitle(Dates.FDate(sel)), Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Vai a una data") { pick = true }.padding(4.dp))
                    else Text(when (tab) { 2 -> "Orologio di Praga"; 3 -> "Widget"; else -> "Cronologia" })
                },
                navigationIcon = { IconButton(menu) { Icon(Icons.Default.Menu, "Menu") } },
                actions = {
                    if (tab == 1) {
                        IconButton({ m.open(Screen.Search) }) { Icon(Icons.Default.Search, "Cerca") }
                        IconButton({ m.sectionDay = null }) { Icon(Icons.Outlined.Today, "Vai a oggi") }
                    }
                    IconButton({ m.open(Screen.Cronologia) }) { Icon(Icons.Outlined.Settings, "Impostazioni Cronologia") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (label, icon) -> NavigationBarItem(tab == i, { m.sectionTab = i }, { Icon(icon, null) }, label = { Text(label, maxLines = 1) }) }
            }
        },
        floatingActionButton = {
            if (tab == 1) FloatingActionButton({ m.date = date(sel); m.new(Kind.EVENT) }, containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                Icon(Icons.Default.Add, "Nuovo evento")
            }
        },
    ) { p ->
        Box(Modifier.fillMaxSize().padding(p)) {
            if (!s.loaded) return@Box
            if (tab == 0) Today(m, s, today.j, feste) { feast = it }
            else if (tab == 2) Studi(m)
            else if (tab == 3) WidgetTab(m)
            else Column(Modifier.fillMaxSize()) {
                val views = listOf("Mese", "Settimana", "Agenda")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    views.forEachIndexed { i, label ->
                        SegmentedButton(m.sectionView == i, { m.sectionView = i }, SegmentedButtonDefaults.itemShape(i, views.size), icon = {}) { Text(label, maxLines = 1) }
                    }
                }
                when (m.sectionView) {
                    0 -> Month(m, s, today.j, sel, feste) { feast = it }
                    1 -> Week(m, s, today.j, sel, feste) { feast = it }
                    else -> Agenda(m, s, sel, feste) { feast = it }
                }
            }
        }
    }
    if (pick) PickDate(date(sel), { pick = false }) { m.sectionDay = it }
    feast?.let { Story(it) { feast = null } }
}

@Composable
private fun Today(m: Model, s: Snapshot, today: Long, feste: Feste, open: (Dates.Ev) -> Unit) {
    val f = Dates.FDate(today)
    val events = byDay(s, today, today, m.settings.hidden)[today].orEmpty()
    val last = (today - 1 downTo today - 90).firstOrNull { j -> feste.of(j).any { it.cal == Feasts.PAGAN } }
    val next = (today + 1..today + 90).firstOrNull { j -> feste.of(j).any { it.cal == Feasts.PAGAN } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Dial(Quadrante.OROLOGIO, 720, Modifier.fillMaxWidth(0.8f).widthIn(max = 360.dp))
        Text(Dates.fixed(today), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text("anno ${f.year} dalla Natività", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        Text(subtitle(today), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        val left = f.length - f.doy - 1
        Text("Giorno ${f.doy + 1} di ${f.length} · " + when (left) { 0 -> "domani è Capodanno"; 1 -> "manca 1 giorno alla fine dell'anno"; else -> "mancano $left giorni alla fine dell'anno" },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        events.forEach { EventCard(m, it) }
        feste.of(today).forEach { FeastCard(it, null, open) }
        last?.let { j -> feste.of(j).filter { it.cal == Feasts.PAGAN }.forEach { FeastCard(it, ago(today - j), open) } }
        next?.let { j -> feste.of(j).filter { it.cal == Feasts.PAGAN }.forEach { FeastCard(it, ago(today - j), open) } }
        Text("Conteggio della Nuova Cronologia di Fomenko e Nosovskij, che gli storici respingono.", Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

private fun ago(days: Long) = when {
    days == 1L -> "ieri"
    days == -1L -> "domani"
    days > 0 -> "$days giorni fa"
    else -> "fra ${-days} giorni"
}

@Composable
private fun Month(m: Model, s: Snapshot, today: Long, sel: Long, feste: Feste, open: (Dates.Ev) -> Unit) {
    val f = Dates.FDate(sel)
    val first = Dates.pageStart(f)
    val days = Dates.pageDays(f)
    val events = remember(s, first, m.settings.hidden) { byDay(s, first, first + days - 1, m.settings.hidden) }
    fun choose(j: Long) { m.sectionDay = date(j) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 88.dp)) {
        // La striscia dei 13 mesi, più i giorni fuori dal tempo.
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (n in 1..14) {
                val on = if (n == 14) f.month == 0 else f.month != 0 && f.month == n
                val label = if (n == 14) "✶" else Dates.ROMAN[n]
                Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                    .selectable(on, role = Role.Tab) { val y = Dates.FDate(sel); choose(if (n == 14) y.start + 364 else Dates.monthStart(y, n)) }
                    .semantics { contentDescription = if (n == 14) "Giorni fuori dal tempo" else "Mese $label" }, contentAlignment = Alignment.Center) {
                    // Larghezza fissa: l'ingrandimento dei caratteri non deve spezzare "VIII".
                    val size = MaterialTheme.typography.labelSmall.fontSize / LocalFontScale()
                    Text(label, Modifier.clearAndSetSemantics { }, fontSize = size, maxLines = 1, softWrap = false, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Text(Dates.fmtG(first) + " " + date(first).year + " – " + Dates.fmtG(first + 27) + " " + date(first + 27).year +
            if (days > 28) " · poi ${if (days == 29) "1 giorno" else "${days - 28} giorni"} fuori dal tempo" else "",
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        var drag = remember { 0f }
        Column(Modifier.padding(horizontal = 8.dp).pointerInput(first) {
            detectHorizontalDragGestures(onDragStart = { drag = 0f }, onDragEnd = { if (kotlin.math.abs(drag) > 80) choose(Dates.addMonths(sel, if (drag < 0) 1 else -1)) }) { _, d -> drag += d }
        }) {
            Row(Modifier.fillMaxWidth()) { for (k in 1..7) Text(Dates.ROMAN[k], Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            for (w in 0 until 4) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                for (d in 0 until 7) { val n = w * 7 + d; Day(Modifier.weight(1f).fillMaxHeight(), first + n, "${n + 1}", today, sel, events[first + n].orEmpty(), feste.of(first + n), ::choose) }
            }
            for (n in 28 until days) Day(Modifier.fillMaxWidth(), first + n, Dates.fixed(first + n) + " · fuori dal tempo", today, sel, events[first + n].orEmpty(), feste.of(first + n), ::choose)
        }
        Column(Modifier.padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(Dates.fixed(sel), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(subtitle(sel), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            events[sel].orEmpty().forEach { EventCard(m, it) }
            feste.of(sel).forEach { FeastCard(it, null, open) }
        }
    }
}

@Composable
private fun LocalFontScale() = androidx.compose.ui.platform.LocalDensity.current.fontScale

@Composable
private fun Day(modifier: Modifier, j: Long, label: String, today: Long, sel: Long, events: List<Occurrence>, feasts: List<Dates.Ev>, choose: (Long) -> Unit) {
    val now = j == today
    val g = date(j)
    val fg = if (now) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val pagan = feasts.any { it.cal == Feasts.PAGAN }
    Column(modifier.padding(2.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(8.dp))
        .background(if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
        .then(if (j == sel && !now) Modifier.border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), RoundedCornerShape(8.dp)) else Modifier)
        .clickable { choose(j) }
        .semantics {
            selected = j == sel
            contentDescription = "${Dates.fixed(j)}, ${Dates.gregLong(j)}" + (if (events.isEmpty()) "" else ", ${Texts.events(events.size)}") + feasts.joinToString("") { ", ${it.name()}" }
        }
        .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleSmall, color = fg, textAlign = TextAlign.Center)
        val small = MaterialTheme.typography.labelSmall
        val fit = small.fontSize / LocalFontScale().coerceAtLeast(1f).let { if (it > 1.15f) it / 1.15f else 1f }
        Text("${g.dayOfMonth}/${g.monthValue}", Modifier.clearAndSetSemantics { }, fontSize = fit, maxLines = 1, softWrap = false, color = if (now) fg else MaterialTheme.colorScheme.onSurfaceVariant)
        // Un punto per evento (al massimo tre) e un anello per la festa.
        Row(Modifier.padding(top = 3.dp).height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            events.take(3).forEach { Box(Modifier.size(6.dp).background(Color(Texts.color(it)), CircleShape).then(if (now) Modifier.border(1.dp, fg, CircleShape) else Modifier)) }
            if (pagan) Box(Modifier.size(6.dp).border(1.5.dp, if (now) fg else MaterialTheme.colorScheme.primary, CircleShape))
        }
    }
}

@Composable
private fun Week(m: Model, s: Snapshot, today: Long, sel: Long, feste: Feste, open: (Dates.Ev) -> Unit) {
    val first = Dates.weekStart(sel)
    val days = Dates.weekDays(first)
    val events = remember(s, first, m.settings.hidden) { byDay(s, first, first + days - 1, m.settings.hidden) }
    fun choose(j: Long) { m.sectionDay = date(j) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ choose(Dates.weekStart(first - 1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Settimana prima") }
            Text(Dates.fmtG(first) + " – " + Dates.fmtG(first + days - 1) + " " + date(first + days - 1).year, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            IconButton({ choose(first + days) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Settimana dopo") }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items((0 until days).toList()) { i -> DayList(m, first + i, today, sel, events[first + i].orEmpty(), feste.of(first + i), ::choose, open) }
        }
    }
}

@Composable
private fun Agenda(m: Model, s: Snapshot, sel: Long, feste: Feste, open: (Dates.Ev) -> Unit) {
    val events = remember(s, sel, m.settings.hidden) { byDay(s, sel, sel + 90, m.settings.hidden) }
    val days = (sel..sel + 90).filter { it == sel || events[it] != null || feste.of(it).isNotEmpty() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(days, key = { it }) { j -> DayList(m, j, LocalDate.now().j, sel, events[j].orEmpty(), feste.of(j), { m.sectionDay = date(it); m.sectionView = 0 }, open) }
    }
}

@Composable
private fun DayList(m: Model, j: Long, today: Long, sel: Long, events: List<Occurrence>, feasts: List<Dates.Ev>, choose: (Long) -> Unit, open: (Dates.Ev) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { choose(j) }.padding(vertical = 4.dp)) {
            Text(Dates.fixed(j) + if (j == today) " · oggi" else "", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                color = if (j == today || j == sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(subtitle(j), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        events.forEach { EventCard(m, it) }
        feasts.forEach { FeastCard(it, null, open) }
    }

@Composable
private fun Card(onClick: () -> Unit, lead: Color?, title: String, below: String) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(14.dp, 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (lead != null) Box(Modifier.padding(end = 12.dp).size(10.dp).background(lead, CircleShape))
    Column(Modifier.weight(1f)) {
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EventCard(m: Model, o: Occurrence) = Card({ m.open(o) }, Color(Texts.color(o)), Texts.title(o),
    (if (o.allDay) "Tutto il giorno" else "${Texts.time(o.start.toLocalTime())} – ${Texts.time(o.end.toLocalTime())}") + " · " + it.ortix.calendario.data.Repo.snapshot.value.calendar(o.event.calendar).name)

@Composable
private fun FeastCard(e: Dates.Ev, time: String?, open: (Dates.Ev) -> Unit) =
    Card({ open(e) }, null, "✶ " + e.name(), listOfNotNull(time, e.trad.ifEmpty { e.why }.ifEmpty { null }).joinToString(" · "))

/** Come si festeggia, perché e la fonte. */
@Composable
private fun Story(e: Dates.Ev, close: () -> Unit) = AlertDialog(
    onDismissRequest = close, confirmButton = { TextButton(close) { Text("Chiudi") } }, title = { Text(e.name()) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (e.how.isNotEmpty()) { Text("Come si festeggia", style = MaterialTheme.typography.titleSmall); Text(e.how) }
            if (e.why.isNotEmpty()) { if (e.how.isNotEmpty()) Text("Perché", style = MaterialTheme.typography.titleSmall); Text(e.why) }
            if (e.src.isNotEmpty()) Text("Fonte: ${e.src}", style = MaterialTheme.typography.bodySmall)
        }
    },
)
