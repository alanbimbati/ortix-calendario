package it.ortix.calendario.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.ortix.calendario.core.*
import it.ortix.calendario.data.Palette
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.Snapshot
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private enum class Ask { START_DATE, START_TIME, END_DATE, END_TIME, ZONE, END_ZONE, RULE, CUSTOM, ALARM, CALENDAR, COLOR, DISCARD }

@Composable
fun EditScreen(m: Model, s: Snapshot, session: Session) {
    var d by session::draft
    var ask by remember { mutableStateOf<Ask?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val device = remember { ZoneId.systemDefault() }
    fun leave() { if (session.changed && (d.title.isNotBlank() || !session.isNew)) ask = Ask.DISCARD else m.back() }
    BackHandler { leave() }
    LaunchedEffect(Unit) { if (session.isNew) focus.requestFocus() }
    val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { runCatching { Repo.attach(uri) }.onSuccess { a -> if (a !in session.draft.attachments) session.draft = session.draft.copy(attachments = session.draft.attachments + a) }.onFailure { m.message(it.message ?: "Allegato non aggiunto") } }
    }
    val t = d.time
    val task = d.kind == Kind.TASK

    fun setStart(w: When) {
        var n = d.copy(time = w)
        // In un evento nuovo la regola segue la data. In una serie esistente ci pensa il salvataggio, secondo l'ambito scelto.
        if (d.rule != null && (d.birthday || session.original.rule == null)) n = n.copy(rule = if (d.birthday) Rule.birthday(w.start.toLocalDate()) else d.rule!!.shifted(t.start.toLocalDate(), w.start.toLocalDate()))
        d = n
    }
    fun setAllDay(on: Boolean) {
        val w = if (on) When.allDay(t.start.toLocalDate(), maxOf(1, ChronoUnit.DAYS.between(t.start.toLocalDate(), t.end.toLocalDate()) + 1))
        else t.start.toLocalDate().atTime(9, 0).let { a -> When(a, if (task) a else t.end.toLocalDate().minusDays(1).atTime(9, 0).plusMinutes(m.settings.duration.toLong()), device, false) }
        val std = { all: Boolean -> if (task) listOf(Alarm(if (all) 540 else 0)) else (if (all) m.settings.alarmsAllDay else m.settings.alarms).map { Alarm(it) } }
        d = d.copy(time = w, alarms = if (d.alarms == std(!on)) std(on) else d.alarms.filter { on || it.offset <= 0 })
    }
    fun kind(k: Kind, birthday: Boolean) {
        val day = t.start.toLocalDate()
        d = d.copy(kind = k, birthday = birthday,
            calendar = if (birthday) "compleanni" else if (k == Kind.TASK) "attivita" else "personale",
            time = if (birthday) When.allDay(day) else if (k == Kind.TASK) (if (t.allDay) When.allDay(day) else t.copy(end = t.start, endZone = t.zone)) else if (t.allDay || t.end > t.start) t else t.copy(end = t.start.plusMinutes(m.settings.duration.toLong())),
            rule = if (birthday) Rule.birthday(day) else if (d.birthday) null else d.rule,
            alarms = if (birthday) listOf(Alarm(540)) else if (k == Kind.TASK) listOf(Alarm(if (t.allDay) 540 else 0)) else (if (t.allDay) m.settings.alarmsAllDay else m.settings.alarms).map { Alarm(it) })
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.surface, topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp, 4.dp, 12.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(::leave) { Icon(Icons.Default.Close, "Chiudi") }
            Spacer(Modifier.weight(1f))
            Button({ m.save(session) }, enabled = !d.birthday || d.title.isNotBlank()) { Text("Salva") }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 48.dp)) {
            Field(d.title, if (d.birthday) "Nome" else "Aggiungi titolo", Modifier.padding(start = 40.dp).focusRequester(focus), 24) { d = d.copy(title = it) }
            if (session.isNew) Row(Modifier.padding(start = 56.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!task && !d.birthday, { kind(Kind.EVENT, false) }, { Text("Evento") })
                FilterChip(task, { kind(Kind.TASK, false) }, { Text("Attività") })
                FilterChip(d.birthday, { kind(Kind.EVENT, true) }, { Text("Compleanno") })
            }
            HorizontalDivider()
            if (d.birthday) {
                val noYear = t.start.year < 1900
                Line(Icons.Outlined.Cake, onClick = { ask = Ask.START_DATE }) { Text(if (noYear) Text.dateLong(t.start.toLocalDate()).substringAfter(' ') else Text.dateFull(t.start.toLocalDate()).substringAfter(' ')) }
                Line(null, onClick = { setStart(When.allDay(t.start.toLocalDate().withYear(if (noYear) LocalDate.now().year else 1604))) }) {
                    Text("Includi l'anno di nascita", Modifier.weight(1f)); Switch(!noYear, null)
                }
                HorizontalDivider()
            } else {
                Line(Icons.Outlined.Schedule, onClick = { setAllDay(!t.allDay) }) { Text("Tutto il giorno", Modifier.weight(1f)); Switch(t.allDay, null) }
                Line(null) {
                    Text(Text.dateFull(t.start.toLocalDate()), Modifier.weight(1f).clickable { ask = Ask.START_DATE }.padding(vertical = 4.dp))
                    if (!t.allDay) Text(Text.time(t.start.toLocalTime()), Modifier.clickable { ask = Ask.START_TIME }.padding(8.dp, 4.dp))
                }
                if (!task) {
                    val wrong = t.endAt(device) < t.start.atZone(t.zone ?: device).toInstant() || (!t.allDay && t.end.atZone(t.endZone ?: device).toInstant() < t.startAt(device))
                    val c = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    Line(null) {
                        Text(Text.dateFull(if (t.allDay) t.end.toLocalDate().minusDays(1) else t.end.toLocalDate()), Modifier.weight(1f).clickable { ask = Ask.END_DATE }.padding(vertical = 4.dp), color = c)
                        if (!t.allDay) Text(Text.time(t.end.toLocalTime()), Modifier.clickable { ask = Ask.END_TIME }.padding(8.dp, 4.dp), color = c)
                    }
                }
                if (!t.allDay) {
                    Line(Icons.Outlined.Public, onClick = { ask = Ask.ZONE }) { Text(t.zone?.let(Text::zone) ?: "Fuso del telefono (ovunque ti trovi)") }
                    if (!task && (t.endZone != t.zone || t.zone != device)) Line(null, onClick = { ask = Ask.END_ZONE }) { Text("Fine: " + (t.endZone?.let(Text::zone) ?: "fuso del telefono")) }
                }
                Line(Icons.Outlined.Repeat, onClick = { ask = Ask.RULE }) { Text(Text.rule(d.rule, t)) }
                HorizontalDivider()
                if (!task) { Line(Icons.Outlined.LocationOn) { Field(d.location, "Aggiungi luogo", Modifier.offset(x = (-16).dp), 16) { d = d.copy(location = it) } }; HorizontalDivider() }
            }
            d.alarms.sortedByDescending { it.offset }.forEachIndexed { i, a ->
                Line(if (i == 0) Icons.Outlined.Notifications else null) {
                    Text(Text.alarm(a, t.allDay), Modifier.weight(1f))
                    Icon(Icons.Default.Close, "Rimuovi promemoria", Modifier.clickable { d = d.copy(alarms = d.alarms - a) }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Line(if (d.alarms.isEmpty()) Icons.Outlined.Notifications else null, onClick = { ask = Ask.ALARM }) { Text(if (d.alarms.isEmpty()) "Aggiungi promemoria" else "Aggiungi un altro promemoria", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            HorizontalDivider()
            val cal = s.calendar(d.calendar)
            Row(Modifier.fillMaxWidth().clickable { ask = Ask.CALENDAR }.padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.width(40.dp)) { Dot(hex(cal.color)) }; Text(cal.name) }
            Row(Modifier.fillMaxWidth().clickable { ask = Ask.COLOR }.padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(40.dp)) { Dot(Color(Palette.argb(d.color, cal.color))) }
                Text(if (d.color.isEmpty()) "Colore del calendario" else Palette.events.firstOrNull { it.second == d.color }?.first ?: d.color)
            }
            HorizontalDivider()
            Line(Icons.AutoMirrored.Outlined.Notes) { Field(d.description, "Aggiungi descrizione", Modifier.offset(x = (-16).dp), 16, single = false) { d = d.copy(description = it) } }
            HorizontalDivider()
            d.attachments.forEachIndexed { i, a ->
                Line(if (i == 0) Icons.Outlined.AttachFile else null) {
                    Text(a.name, Modifier.weight(1f)); Icon(Icons.Default.Close, "Togli allegato", Modifier.clickable { d = d.copy(attachments = d.attachments - a) })
                }
            }
            Line(if (d.attachments.isEmpty()) Icons.Outlined.AttachFile else null, onClick = {
                if (Repo.hasFolder) attach.launch(arrayOf("*/*")) else m.message("Per gli allegati scegli prima la cartella in Sincronizzazione")
            }) { Text("Aggiungi allegato", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }

    val close = { ask = null }
    when (ask) {
        Ask.START_DATE -> PickDate(if (t.start.year < 1900) t.start.toLocalDate().withYear(2024) else t.start.toLocalDate(), close) { x ->
            val day = if (d.birthday && t.start.year < 1900) x.withYear(1604) else x
            setStart(t.movedTo(day.atTime(t.start.toLocalTime())))
        }
        Ask.START_TIME -> PickTime(t.start.toLocalTime(), close) { x -> setStart(t.movedTo(t.start.toLocalDate().atTime(x))) }
        Ask.END_DATE -> PickDate(if (t.allDay) t.end.toLocalDate().minusDays(1) else t.end.toLocalDate(), close) { x ->
            if (t.allDay) d = d.copy(time = if (x < t.start.toLocalDate()) When.allDay(x) else t.copy(end = x.plusDays(1).atStartOfDay()))
            else x.atTime(t.end.toLocalTime()).let { e -> d = d.copy(time = if (e < t.start && t.zone == t.endZone) t.copy(start = x.atTime(t.start.toLocalTime()), end = maxOf(e, x.atTime(t.start.toLocalTime()))) else t.copy(end = e)) }
        }
        Ask.END_TIME -> PickTime(t.end.toLocalTime(), close) { x ->
            val e = t.end.toLocalDate().atTime(x)
            // Come in Google Calendar: una fine prima dell'inizio sposta l'inizio, mantenendo la durata.
            d = d.copy(time = if (e < t.start && t.zone == t.endZone) t.copy(start = e.minus(Duration.between(t.start, t.end)), end = e) else t.copy(end = e))
        }
        Ask.ZONE -> PickZone(close) { z -> d = d.copy(time = t.copy(zone = z, endZone = if (t.endZone == t.zone) z else t.endZone)) }
        Ask.END_ZONE -> PickZone(close) { z -> d = d.copy(time = t.copy(endZone = z)) }
        Ask.RULE -> {
            val day = t.start.toLocalDate()
            val presets = listOf<Rule?>(null, Rule.of("DAILY"), Rule.of("WEEKLY", "BYDAY" to day.dayOfWeek.code), Rule.of("MONTHLY"), Rule.of("MONTHLY", "BYDAY" to Rule.nth(day, last = day.dayOfMonth > 28)),
                Rule.of("YEARLY"), Rule.of("WEEKLY", "BYDAY" to "MO,TU,WE,TH,FR"))
            val all = presets + (if (d.rule != null && d.rule !in presets) listOf(d.rule) else emptyList())
            Choose("Ripetizione", all.map { it.toString() to Text.rule(it, t) } + ("x" to "Personalizza…"), d.rule.toString(), { if (ask == Ask.RULE) ask = null }) { v ->
                if (v == "x") ask = Ask.CUSTOM else d = d.copy(rule = all.first { it.toString() == v })
            }
        }
        Ask.CUSTOM -> CustomRule(d.rule, t, close) { d = d.copy(rule = it) }
        Ask.ALARM -> PickAlarm(t.allDay, close) { a -> if (a !in d.alarms) d = d.copy(alarms = d.alarms + a) }
        Ask.CALENDAR -> Choose("Calendario", s.calendars.map { it.id to it.name }, d.calendar, close, { Dot(hex(s.calendar(it).color)) }) { d = d.copy(calendar = it) }
        Ask.COLOR -> Choose("Colore", listOf("" to "Colore del calendario") + Palette.events.map { it.second to it.first }, d.color, close, { Dot(Color(Palette.argb(it, cal(s, d).color))) }) { d = d.copy(color = it) }
        Ask.DISCARD -> Confirm("Eliminare le modifiche?", "Le modifiche non salvate andranno perse.", "Elimina", close, "Continua a modificare") { m.back() }
        null -> {}
    }
}

private fun cal(s: Snapshot, d: Draft) = s.calendar(d.calendar)

@Composable
private fun Field(value: String, hint: String, modifier: Modifier, size: Int, single: Boolean = true, change: (String) -> Unit) = TextField(
    value, { change(if (single) it.replace("\n", " ") else it) }, modifier.fillMaxWidth(), placeholder = { Text(hint, fontSize = size.sp) }, textStyle = TextStyle(fontSize = size.sp, lineHeight = (size * 1.3f).sp),
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
)

@Composable
fun Number(value: Int, modifier: Modifier = Modifier, change: (Int) -> Unit) {
    var text by remember { mutableStateOf("$value") }
    OutlinedTextField(text, { v -> text = v.filter { it.isDigit() }.take(3); text.toIntOrNull()?.takeIf { it > 0 }?.let(change) }, modifier.width(80.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
private fun PickZone(close: () -> Unit, pick: (ZoneId?) -> Unit) {
    var q by remember { mutableStateOf("") }
    val zones = remember { ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("System") }.sorted().map { ZoneId.of(it) } }
    AlertDialog(onDismissRequest = close, confirmButton = {}, title = { Text("Fuso orario") }, text = {
        Column {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Cerca una città") }, singleLine = true)
            LazyColumn(Modifier.height(320.dp)) {
                if (q.isEmpty()) items(listOf(ZoneId.systemDefault(), null)) { z -> Text(z?.let { "Attuale: " + Text.zone(it) } ?: "Fuso del telefono (ovunque ti trovi)", Modifier.fillMaxWidth().clickable { pick(z); close() }.padding(vertical = 12.dp)) }
                items(zones.filter { q.isBlank() || it.id.replace('_', ' ').contains(q.trim(), true) }) { z ->
                    Text(z.id.substringBefore('/') + " · " + Text.zone(z), Modifier.fillMaxWidth().clickable { pick(z); close() }.padding(vertical = 12.dp))
                }
            }
        }
    })
}

@Composable
fun PickAlarm(allDay: Boolean, close: () -> Unit, pick: (Alarm) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    if (!custom) {
        val list = if (allDay) listOf(540, -420, -900, -2 * 1440 + 540, -7 * 1440 + 540) else listOf(0, -5, -10, -15, -30, -60, -1440)
        Choose("Promemoria", list.map { it to Text.alarm(Alarm(it), allDay) } + (1 to "Personalizza…"), null, { if (!custom) close() }) { if (it == 1) custom = true else pick(Alarm(it)) }
        return
    }
    var n by remember { mutableIntStateOf(if (allDay) 1 else 10) }
    var unit by remember { mutableIntStateOf(if (allDay) 1440 else 1) }
    var time by remember { mutableStateOf(java.time.LocalTime.of(9, 0)) }
    var clock by remember { mutableStateOf(false) }
    if (clock) { PickTime(time, { clock = false }) { time = it }; return }
    AlertDialog(onDismissRequest = close, title = { Text("Promemoria personalizzato") },
        confirmButton = { TextButton({ pick(Alarm(-n * unit + if (allDay) time.hour * 60 + time.minute else 0)); close() }) { Text("OK") } }, dismissButton = { TextButton(close) { Text("Annulla") } },
        text = {
            Column {
                Number(n) { n = it }
                (if (allDay) listOf(1440 to "giorni prima", 10080 to "settimane prima") else listOf(1 to "minuti prima", 60 to "ore prima", 1440 to "giorni prima", 10080 to "settimane prima")).forEach { (u, label) ->
                    Row(Modifier.fillMaxWidth().clickable { unit = u }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(unit == u, null); Text(label, Modifier.padding(start = 12.dp)) }
                }
                if (allDay) TextButton({ clock = true }) { Text("Alle ${Text.time(time)}") }
            }
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomRule(old: Rule?, t: When, close: () -> Unit, pick: (Rule) -> Unit) {
    val day = t.start.toLocalDate()
    var freq by remember { mutableStateOf(old?.freq?.takeIf { it in setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY") } ?: "WEEKLY") }
    var n by remember { mutableIntStateOf(old?.interval ?: 1) }
    var days by remember { mutableStateOf((if (old?.freq == "WEEKLY") old.byDay.mapNotNull { c -> DAY_CODES.indexOf(c).takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) } }.toSet() else emptySet()).ifEmpty { setOf(day.dayOfWeek) }) }
    val monthly = remember {
        listOfNotNull(emptyMap(), if (day.plusDays(1).dayOfMonth == 1) mapOf("BYMONTHDAY" to "-1") else null, mapOf("BYDAY" to Rule.nth(day)), if (Rule.isLastOfKind(day)) mapOf("BYDAY" to Rule.nth(day, last = true)) else null,
            mapOf("BYDAY" to "MO,TU,WE,TH,FR", "BYSETPOS" to "1"), mapOf("BYDAY" to "MO,TU,WE,TH,FR", "BYSETPOS" to "-1"))
    }
    var month by remember { mutableStateOf(old?.takeIf { it.freq == "MONTHLY" }?.let { r -> monthly.firstOrNull { it == r.parts.filterKeys { k -> k.startsWith("BY") } } } ?: emptyMap()) }
    var end by remember { mutableIntStateOf(if (old?.count != null) 2 else if (old?.parts?.contains("UNTIL") == true) 1 else 0) }
    var until by remember { mutableStateOf(old?.until(t.zone)?.toLocalDate() ?: day.plusMonths(3)) }
    var count by remember { mutableIntStateOf(old?.count ?: 10) }
    var picking by remember { mutableStateOf(false) }
    if (picking) { PickDate(until, { picking = false }) { until = maxOf(it, day) }; return }

    fun build(): Rule {
        var r = Rule.of(freq)
        if (n > 1) r = r.with("INTERVAL", "$n")
        if (freq == "WEEKLY") r = r.with("BYDAY", days.sorted().joinToString(",") { it.code })
        if (freq == "MONTHLY") month.forEach { (k, v) -> r = r.with(k, v) }
        if (freq == "YEARLY" && old?.freq == "YEARLY") old.parts.filterKeys { it.startsWith("BY") }.forEach { (k, v) -> r = r.with(k, v) }
        if (end == 1) r = r.withUntil(until.atTime(23, 59, 59), t)
        if (end == 2) r = r.with("COUNT", "$count")
        return r
    }
    AlertDialog(onDismissRequest = close, title = { Text("Ripetizione personalizzata") },
        confirmButton = { TextButton({ pick(build()); close() }) { Text("OK") } }, dismissButton = { TextButton(close) { Text("Annulla") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Text("Ogni"); Number(n) { n = it } }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("DAILY" to "giorni", "WEEKLY" to "settimane", "MONTHLY" to "mesi", "YEARLY" to "anni").forEach { (f, l) -> FilterChip(freq == f, { freq = f }, { Text(l) }) }
                }
                if (freq == "WEEKLY") FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEach { w -> FilterChip(w in days, { days = if (w in days && days.size > 1) days - w else days + w }, { Text(Text.weekday(w)) }) }
                }
                if (freq == "MONTHLY") monthly.forEach { o ->
                    Row(Modifier.fillMaxWidth().clickable { month = o }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(month == o, null); Text(Text.rule(Rule(mapOf("FREQ" to "MONTHLY") + o), t).substringAfter(", ").replaceFirstChar { it.uppercase() }, Modifier.padding(start = 12.dp))
                    }
                }
                Text("Fine", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth().clickable { end = 0 }, verticalAlignment = Alignment.CenterVertically) { RadioButton(end == 0, null); Text("Mai", Modifier.padding(12.dp)) }
                Row(Modifier.fillMaxWidth().clickable { end = 1 }, verticalAlignment = Alignment.CenterVertically) { RadioButton(end == 1, null); Text("Il", Modifier.padding(12.dp)); TextButton({ end = 1; picking = true }) { Text(Text.dateFull(until)) } }
                Row(Modifier.fillMaxWidth().clickable { end = 2 }, verticalAlignment = Alignment.CenterVertically) { RadioButton(end == 2, null); Text("Dopo", Modifier.padding(12.dp)); Number(count) { end = 2; count = it }; Text("volte", Modifier.padding(12.dp)) }
            }
        })
}
