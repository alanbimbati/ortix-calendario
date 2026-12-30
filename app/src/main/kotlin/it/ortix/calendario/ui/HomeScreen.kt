package it.ortix.calendario.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.outlined.HourglassEmpty
import it.ortix.calendario.cronologia.CronologiaHome
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.ortix.calendario.core.MonthSpan
import it.ortix.calendario.core.Months
import it.ortix.calendario.core.Kind
import it.ortix.calendario.core.startOfWeek
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.HOLIDAYS
import it.ortix.calendario.data.Snapshot
import it.ortix.calendario.data.SyncStatus
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(m: Model, s: Snapshot, status: SyncStatus, today: LocalDate) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf(false) }
    var plus by remember { mutableStateOf(false) }
    val section = m.section && m.settings.cronologia
    BackHandler(section) { m.section = false }
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(plus) { plus = false }

    ModalNavigationDrawer(
        drawerState = drawer, gesturesEnabled = drawer.isOpen,
        drawerContent = { Drawer(m, s, status) { scope.launch { drawer.close() } } },
    ) {
        if (section) CronologiaHome(m, s, today) { scope.launch { drawer.open() } }
        else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Menu") }
                    val title = if (m.mode == ViewMode.YEAR) Text.yearTitle(m.date.year) else Text.month(Text.span(m.date))
                    Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = m.mode != ViewMode.YEAR) { picker = !picker }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        if (m.mode != ViewMode.YEAR) Icon(if (picker) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown, "Scegli una data")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton({ m.open(Screen.Search) }) { Icon(Icons.Default.Search, "Cerca") }
                    IconButton({ m.go(today) }) {
                        Box(Modifier.size(22.dp).border(2.dp, MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(4.dp)).semantics { contentDescription = "Oggi" }, contentAlignment = Alignment.Center) {
                            Text(Text.day(today), fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                AnimatedVisibility(picker && m.mode != ViewMode.YEAR) { key(Text.months) { DateStrip(m, s, today) } }
                Notices(m, s, status)
                Box(Modifier.weight(1f)) {
                    if (s.loaded) key(Text.months) { when (m.mode) {
                        ViewMode.AGENDA -> AgendaView(m, s, today)
                        ViewMode.MONTH -> MonthView(m, s, today)
                        ViewMode.YEAR -> YearView(m, s, today)
                        else -> key(m.mode) { TimelineView(m, s, today, m.mode.days) }
                    } }
                }
            }
            if (plus) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = .85f))
                .clickable(remember { MutableInteractionSource() }, null) { plus = false })
            Column(Modifier.align(Alignment.BottomEnd).systemBarsPadding().padding(16.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                AnimatedVisibility(plus) {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        PlusItem("Compleanno", Icons.Outlined.Cake) { plus = false; m.new(Kind.EVENT, birthday = true) }
                        PlusItem("Attività", Icons.Outlined.TaskAlt) { plus = false; m.new(Kind.TASK) }
                        PlusItem("Evento", Icons.Outlined.Event) { plus = false; m.new(Kind.EVENT) }
                    }
                }
                FloatingActionButton({ plus = !plus }, containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                    Icon(if (plus) Icons.Default.Close else Icons.Default.Add, if (plus) "Chiudi" else "Crea")
                }
            }
        }
    }
}

@Composable
private fun PlusItem(label: String, icon: ImageVector, onClick: () -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleSmall)
    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** Avvisi che richiedono attenzione: mai un errore di sincronizzazione nascosto. */
@Composable
private fun Notices(m: Model, s: Snapshot, status: SyncStatus) {
    val vanished = status.report?.vanished?.size ?: 0
    when {
        s.needChoice.isNotEmpty() -> Notice(Icons.AutoMirrored.Outlined.CallSplit, if (s.needChoice.size == 1) "Un evento ha due versioni: scegli" else "${s.needChoice.size} eventi hanno due versioni: scegli") { m.open(Screen.Conflicts) }
        vanished > 0 -> Notice(Icons.Outlined.Warning, "$vanished eventi non sono più nella cartella") { m.open(Screen.Sync) }
        status.error != null -> Notice(Icons.Outlined.SyncProblem, "Cartella non raggiungibile. Gli eventi sono al sicuro sul telefono") { m.open(Screen.Sync) }
    }
}

@Composable
private fun Notice(icon: ImageVector, text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
        .clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    Text(text, Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
    Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
}

@Composable
private fun Drawer(m: Model, s: Snapshot, status: SyncStatus, close: () -> Unit) {
    ModalDrawerSheet(Modifier.width(320.dp), drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Ortix Calendario", Modifier.padding(24.dp, 20.dp, 24.dp, 12.dp), style = MaterialTheme.typography.titleLarge)
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            ViewMode.entries.forEach { v ->
                NavigationDrawerItem({ Text(v.label) }, !m.section && m.mode == v, { m.show(v); close() }, Modifier.height(48.dp).padding(end = 12.dp),
                    icon = { Icon(v.icon, null) }, shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                    colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent, selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer))
            }
            if (m.settings.cronologia) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                NavigationDrawerItem({ Text("Cronologia") }, m.section, { m.section = true; close() }, Modifier.height(48.dp).padding(end = 12.dp),
                    icon = { Icon(Icons.Outlined.HourglassEmpty, null) }, shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                    colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent, selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer))
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            NavigationDrawerItem({ Text("Importa da Google Calendar") }, false, { close(); m.open(Screen.Google()) }, Modifier.height(48.dp).padding(end = 12.dp),
                icon = { Icon(Icons.Outlined.FileDownload, null) }, shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent))
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            val hidden = m.settings.hidden
            (s.calendars.map { Triple(it.id, it.name, it.color) } + Triple(HOLIDAYS, Snapshot.holidays.name, Snapshot.holidays.color)).forEach { (id, name, color) ->
                val on = id !in hidden
                Row(Modifier.fillMaxWidth().clickable { m.settings.hidden = if (on) hidden + id else hidden - id }.padding(start = 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val c = hex(color)
                    Checkbox(on, null, Modifier.padding(vertical = 12.dp, horizontal = 8.dp), colors = CheckboxDefaults.colors(checkedColor = c, uncheckedColor = c, checkmarkColor = c.onIt()))
                    Text(name, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            val syncthing by Repo.syncthing.collectAsState()
            @Composable fun link(label: String, icon: ImageVector, screen: Screen, badge: String? = null, below: String? = null, note: String? = null) = NavigationDrawerItem(
                { Column { Text(label, maxLines = 1); below?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }; note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } } }, false, { close(); m.open(screen) }, Modifier.heightIn(min = 48.dp).padding(end = 12.dp), icon = { Icon(icon, null) }, badge = { badge?.let { Text(it, style = MaterialTheme.typography.bodySmall) } },
                colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent))
            link("Calendari", Icons.Outlined.Palette, Screen.Calendars)
            link("Sincronizzazione", if (status.error != null) Icons.Outlined.SyncProblem else Icons.Outlined.Sync, Screen.Sync, below = syncthing?.title, note = syncthing?.shortWarning)
            if (s.needChoice.isNotEmpty()) link("Versioni da scegliere", Icons.AutoMirrored.Outlined.CallSplit, Screen.Conflicts, "${s.needChoice.size}")
            link("Cestino", Icons.Outlined.Delete, Screen.Trash)
            link("Impostazioni", Icons.Outlined.Settings, Screen.Settings)
        }
    }
}

fun hex(c: String): Color = runCatching { Color(android.graphics.Color.parseColor(c.take(7))) }.getOrDefault(Color(0xFF616161))

fun monthPages(m: Months) = m.count * 300
fun monthPage(m: MonthSpan) = m.index.coerceIn(0, monthPages(m.months) - 1)

/** Il mese in miniatura sotto il titolo, per saltare a una data. */
@Composable
private fun DateStrip(m: Model, s: Snapshot, today: LocalDate) {
    val months = Text.months
    val pager = rememberPagerState(monthPage(months.of(m.date))) { monthPages(months) }
    LaunchedEffect(m.date, m.jumps) { monthPage(months.of(m.date)).let { if (it != pager.currentPage) pager.animateScrollToPage(it) } }
    HorizontalPager(pager, Modifier.fillMaxWidth().padding(bottom = 8.dp)) { p ->
        val month = months.at(p)
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (m.date !in month) Text(Text.month(month), Modifier.padding(start = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
            MiniMonth(month, m.settings.firstDay, today, m.date, remember(s, month, m.settings.hidden) { busyDays(s, month, m.settings.hidden) }, 34.dp, 12.sp) { m.go(it) }
        }
    }
}

fun busyDays(s: Snapshot, month: MonthSpan, hidden: Set<String>): Set<LocalDate> {
    val out = HashSet<LocalDate>()
    s.between(month.first, month.last, hidden).forEach { o ->
        var d = maxOf(o.firstDay, month.first)
        while (d <= minOf(o.lastDay, month.last)) { out += d; d = d.plusDays(1) }
    }
    return out
}

@Composable
fun MiniMonth(
    month: MonthSpan, first: DayOfWeek, today: LocalDate, selected: LocalDate?, busy: Set<LocalDate>,
    cell: androidx.compose.ui.unit.Dp, font: androidx.compose.ui.unit.TextUnit, onDay: ((LocalDate) -> Unit)?,
) {
    Column {
        Row { repeat(7) { i -> Text(Text.initial(first.plus(i.toLong())), Modifier.weight(1f), fontSize = font, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        val start = month.first.startOfWeek(first)
        repeat(6) { w ->
            Row(Modifier.height(cell)) {
                repeat(7) { i ->
                    val d = start.plusDays(w * 7L + i)
                    val inMonth = d in month
                    Box(Modifier.weight(1f).fillMaxHeight().then(if (onDay != null && inMonth) Modifier.clip(CircleShape).clickable { onDay(d) } else Modifier), contentAlignment = Alignment.Center) {
                        if (inMonth) {
                            val color = when (d) { today -> MaterialTheme.colorScheme.primary; selected -> MaterialTheme.colorScheme.primaryContainer; else -> Color.Transparent }
                            Box(Modifier.size(cell - 2.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                                Text(Text.day(d), fontSize = font, lineHeight = font, color = if (d == today) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                                if (d in busy) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (cell.value / 11).dp).size((cell.value / 10).dp)
                                    .background(if (d == today) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary, CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun YearView(m: Model, s: Snapshot, today: LocalDate) {
    val pager = rememberPagerState(m.date.year - 1900) { 300 }
    LaunchedEffect(m.jumps) { (m.date.year - 1900).let { if (it != pager.currentPage) pager.animateScrollToPage(it) } }
    LaunchedEffect(pager.settledPage) { (1900 + pager.settledPage).let { if (it != m.date.year) m.date = m.date.withYear(it) } }
    HorizontalPager(pager, Modifier.fillMaxSize()) { p ->
        val year = 1900 + p
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = if (maxWidth > 600.dp) 4 else 3
            val months = Text.months
            val rows = (months.count + columns - 1) / columns
            val cell = minOf(((maxHeight - (rows * 38).dp) / rows / 7), ((maxWidth - (columns * 12).dp) / columns / 7)).coerceIn(10.dp, 30.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.SpaceEvenly) {
                repeat(rows) { r ->
                    Row {
                        repeat(columns) { c ->
                            if (r * columns + c >= months.count) { Spacer(Modifier.weight(1f)); return@repeat }
                            val month = MonthSpan(months, year, r * columns + c + 1)
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { m.show(ViewMode.MONTH, if (today in month) today else month.first) }.padding(6.dp)) {
                                Text(Text.monthName(month), Modifier.padding(start = 4.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge,
                                    color = if (today in month) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                MiniMonth(month, m.settings.firstDay, today, null, remember(s, month, m.settings.hidden) { busyDays(s, month, m.settings.hidden) }, cell, (cell.value * .52f).coerceAtLeast(7f).sp, null)
                            }
                        }
                    }
                }
            }
        }
    }
}
