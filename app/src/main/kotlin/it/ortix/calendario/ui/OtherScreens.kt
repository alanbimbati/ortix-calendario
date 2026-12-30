package it.ortix.calendario.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.ortix.calendario.BuildConfig
import it.ortix.calendario.core.*
import it.ortix.calendario.data.HOLIDAYS
import it.ortix.calendario.data.Incoming
import it.ortix.calendario.data.Palette
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.Snapshot
import it.ortix.calendario.data.SyncStatus
import it.ortix.calendario.notify.Notifier
import it.ortix.centro.CentroOrtix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

@Composable
internal fun Note(text: String) = Text(text, Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun SearchScreen(m: Model, s: Snapshot, today: LocalDate) {
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val found by produceState<List<Occurrence>?>(null, s, q) {
        if (q.isBlank()) { value = null; return@produceState }
        delay(150)
        value = withContext(Dispatchers.Default) { search(s, q, today) }
    }
    Page("Cerca", { m.back() }) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(16.dp, 4.dp).focusRequester(focus), placeholder = { Text("Titolo, luogo, descrizione, invitati") }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) }, trailingIcon = { if (q.isNotEmpty()) IconButton({ q = "" }) { Icon(Icons.Default.Close, "Cancella") } })
        if (q.isNotBlank() && found?.isEmpty() == true) Note("Nessun risultato")
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(found.orEmpty()) { o ->
                Column {
                    Text(Text.dateFull(o.firstDay) + if (o.event.rule != null) " · si ripete" else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OccurrenceCard(o, o.firstDay) { m.open(o) }
                }
            }
        }
    }
}

/** Per le serie mostra la prossima occorrenza (o l'ultima passata) più quelle modificate che corrispondono. */
fun search(s: Snapshot, q: String, today: LocalDate): List<Occurrence> {
    fun norm(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    val words = norm(q).split(' ').filter { it.isNotEmpty() }
    fun hit(d: Draft) = norm(listOf(d.title, d.location, d.description, d.attendees.joinToString(" "), if (d.birthday) "compleanno" else "").joinToString(" ")).let { t -> words.all { it in t } }
    val now = today.atStartOfDay(s.zone).toInstant()
    return s.events.flatMap { e ->
        val out = ArrayList<Occurrence>()
        if (e.master != null && hit(e.master!!)) {
            if (!e.recurring) out += e.occurrence(null, s.zone)!!
            else (e.between(now, now.plusSeconds(400L * 86400), s.zone).minByOrNull { it.start } ?: e.between(now.minusSeconds(3660L * 86400), now, s.zone).maxByOrNull { it.start })?.let { out += it }
        }
        e.overrides.filter { (k, d) -> hit(d) && out.none { it.key == k } }.keys.forEach { k -> e.occurrence(k, s.zone)?.let { out += it } }
        out
    }.sortedBy { kotlin.math.abs(it.start.toEpochSecond() - now.epochSecond) }.take(300)
}

@Composable
fun SyncScreen(m: Model, s: Snapshot, status: SyncStatus) {
    val scope = rememberCoroutineScope()
    var foreign by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var leave by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val centro = remember { CentroOrtix(context) }
    val ortix = rememberOrtix(centro)
    fun choose(uri: Uri) { scope.launch { val f = Repo.checkFolder(uri); if (f != null) foreign = uri to f else { Repo.chooseFolder(uri); Repo.checkSyncthing() } } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) choose(uri) }
    fun browse(uri: Uri?) { runCatching { pick.launch(uri) }.onFailure { m.message("Manca il selettore di cartelle di Android") } }
    // L'accesso dato da Ortix, se c'è; altrimenti il selettore, già sulla cartella giusta.
    fun use(state: CentroOrtix.Stato) { scope.launch {
        val uri = withContext(Dispatchers.IO) { centro.accesso(state)?.uri }
        if (uri != null) choose(uri) else browse(initialFolder(centro, state))
    } }
    // Vero da «Usa la cartella di Ortix» fino al ritorno: la conferma lì vale anche qui.
    var wanted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ortix) {
        val state = ortix?.answer ?: return@LaunchedEffect
        if (wanted) { wanted = false; if (state.assegnata && status.folder == null) use(state) }
        // Rinnova l'accesso alla cartella, se è quella di Ortix.
        else if (status.folder != null && status.folder.toString() == state.uri?.toString()) withContext(Dispatchers.IO) { centro.accesso(state) }
    }
    Page("Sincronizzazione", { m.back() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            val r = status.report
            val folder = status.folder?.toString()
            ortix?.let { OrtixBox(m, centro, it, folder, Repo.folderPath, { wanted = true }, ::use) { m.open(Screen.Move) } }
            if (status.folder == null) {
                Note("Gli eventi sono solo su questo telefono. Per averli anche altrove scegli una cartella e condividila con Syncthing: ogni evento diventa un file .ics.")
                Note("1. Crea una cartella vuota, per esempio «Calendario».\n2. Sceglila qui.\n3. Aggiungila in Syncthing e condividila con l'altro dispositivo.\n4. Sull'altro dispositivo scegli la stessa cartella in questa app.")
            } else {
                Line(Icons.Outlined.Folder) {
                    Column { Text(folderName(status.folder, ortix), fontWeight = FontWeight.Medium)
                        Text(when {
                            status.running -> "Controllo in corso…"
                            status.error != null -> status.error
                            status.last != null -> "Controllata alle " + Text.time(Instant.ofEpochMilli(status.last).atZone(s.zone).toLocalTime())
                            else -> "In attesa"
                        }, style = MaterialTheme.typography.bodySmall, color = if (status.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (status.error != null) Note("Gli eventi restano sul telefono e le modifiche verranno scritte appena la cartella torna. Se il permesso è stato tolto, scegli di nuovo la stessa cartella.")
            }
            Row(Modifier.padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button({ browse(status.folder ?: initialFolder(centro, ortix?.answer)) }) { Text(if (status.folder == null) "Scegli cartella" else "Cambia cartella") }
                if (status.folder != null) OutlinedButton({ scope.launch { Repo.sync(full = true); Repo.checkSyncthing() } }, enabled = !status.running) { Text("Controlla ora") }
            }
            if (status.folder != null) TextButton({ m.open(Screen.Move) }, Modifier.padding(horizontal = 8.dp)) { Text("Sposta in un'altra cartella") }
            // Se Ortix segue già questa cartella, il segnale e la chiave servono solo a chi l'aveva inserita.
            if (ortix?.covers(folder, Repo.folderPath) != true || Repo.key.saved) SyncthingSection(m, status)
            if (r != null && r.vanished.isNotEmpty()) Card(Modifier.padding(16.dp).fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("${r.vanished.size} eventi non sono più nella cartella", fontWeight = FontWeight.Medium)
                    Text("Sono ancora su questo telefono. Se la cartella è stata svuotata per sbaglio, rimettili.", Modifier.padding(vertical = 8.dp))
                    r.vanished.take(5).forEach { u -> s.byUid[u]?.let { Text("• " + Text.title(it.master ?: it.overrides.values.first())) } }
                    Row(Modifier.padding(top = 8.dp)) {
                        Button({ scope.launch { Repo.settleVanished(r.vanished, true) } }) { Text("Rimetti") }
                        TextButton({ scope.launch { Repo.settleVanished(r.vanished, false) } }) { Text("Sposta nel cestino") }
                    }
                }
            }
            if (r != null && r.broken.isNotEmpty()) { Section("File incompleti"); Note("Di solito è una copia ancora in corso. Vengono riprovati da soli:\n" + r.broken.joinToString("\n")) }
            if (r != null && r.multi.isNotEmpty()) { Section("File con più eventi"); Note("Non vengono toccati. Per usarli, importali da Impostazioni:\n" + r.multi.joinToString("\n")) }
            if (status.folder != null) {
                Note("Con l'app aperta la cartella viene controllata ogni 30 secondi; con l'app chiusa circa ogni 15 minuti, meno spesso se il telefono è a riposo. Un promemoria creato altrove poco prima dell'evento può quindi arrivare tardi.")
                TextButton({ leave = true }, Modifier.padding(horizontal = 8.dp)) { Text("Smetti di usare la cartella") }
            }
        }
    }
    foreign?.let { (uri, name) -> Confirm("La cartella non è vuota", "Contiene già altro, per esempio «$name». È meglio usare una cartella dedicata: i file .ics nelle sue sottocartelle verrebbero letti come calendari.", "Usa comunque", { foreign = null }) { scope.launch { Repo.chooseFolder(uri); Repo.checkSyncthing() } } }
    if (leave) Confirm("Smettere di usare la cartella?", "Gli eventi restano sia qui sia nella cartella, ma le modifiche non passeranno più.", "Smetti", { leave = false }) { scope.launch { Repo.leaveFolder(); Repo.checkSyncthing() } }
}

private val fieldNames = mapOf("SUMMARY" to "Titolo", "LOCATION" to "Luogo", "DESCRIPTION" to "Descrizione", "TIME" to "Data e ora", "RRULE" to "Ripetizione",
    "STATUS" to "Completamento", "ALARMS" to "Promemoria", "P/COLOR" to "Colore", "P/ATTACH" to "Allegati", "P/ATTENDEE" to "Invitati", ItemState.CAL to "Calendario")

private fun describe(s: Snapshot, e: Event, key: String, value: String): String {
    val k = key.substringAfterLast('/').let { if (key.startsWith("R/")) key.split('/', limit = 3)[2] else key }
    if (value.isEmpty()) return if (key.startsWith("EX/")) "Occorrenza presente" else "(vuoto)"
    val lines = Codec.lines(value)
    return when {
        key.startsWith("EX/") -> "Occorrenza eliminata"
        k == ItemState.CAL -> s.calendar(value).name
        k == "TIME" -> When.parse(value)?.let { w -> Text.whenLine(Occurrence(e, null, Draft(e.state.kind, time = w), w.startAt(s.zone).atZone(s.zone), w.endAt(s.zone).atZone(s.zone), w.start)) } ?: value
        k == "RRULE" -> Text.rule(Rule.parse(lines.first().value), e.master?.time ?: return value)
        k == "STATUS" -> if (value.contains("COMPLETED")) "Completata" else "Da completare"
        k == "ALARMS" -> lines.filter { it.name == "TRIGGER" }.mapNotNull { l -> IcsTime.duration(l.value)?.let { Text.alarm(Alarm((it / 60).toInt()), e.master?.time?.allDay == true) } }.joinToString(", ").ifEmpty { "Nessuno" }
        k == "P/ATTACH" -> lines.joinToString(", ") { it.param("FILENAME") ?: it.value }
        k == "P/COLOR" -> Palette.events.firstOrNull { it.second == lines.first().value }?.first ?: lines.first().value
        else -> lines.joinToString("\n") { Ics.unescape(it.value) }
    }
}

@Composable
fun ConflictsScreen(m: Model, s: Snapshot) = Page("Versioni da scegliere", { m.back() }) {
    if (s.needChoice.isEmpty()) { Note("Niente da scegliere: tutte le modifiche sono state unite."); return@Page }
    Note("Lo stesso dato è stato cambiato in modo diverso su due dispositivi. Nessuna versione è andata persa: scegli quale tenere.")
    LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(s.needChoice, { it.uid }) { e ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(Text.title(e.master ?: e.overrides.values.first()), style = MaterialTheme.typography.titleMedium)
                    if (e.state.deleteConflict) {
                        Text("Eliminato su un dispositivo e modificato su un altro.", Modifier.padding(top = 8.dp))
                        Row { TextButton({ m.edit(null) { listOf(restore(e.state)) } }) { Text("Tieni") }; TextButton({ m.edit("Evento eliminato") { listOf(delete(e.state)) } }) { Text("Elimina") } }
                    }
                    e.excludedButEdited.forEach { k ->
                        Text("Occorrenza del ${e.slotOf(k)?.toLocalDate()?.let(Text::dateFull) ?: k}: eliminata su un dispositivo e modificata su un altro.", Modifier.padding(top = 8.dp))
                        Row { TextButton({ m.edit(null) { listOf(resolveExcluded(e.state, k, true)) } }) { Text("Tieni") }; TextButton({ m.edit(null) { listOf(resolveExcluded(e.state, k, false)) } }) { Text("Elimina") } }
                    }
                    e.state.conflicts.forEach { key ->
                        val base = if (key.startsWith("R/")) key.split('/', limit = 3)[2] else key
                        val day = if (key.startsWith("R/") || key.startsWith("EX/")) e.slotOf(key.split('/')[1])?.toLocalDate()?.let { " (" + Text.dateFull(it) + ")" } ?: "" else ""
                        Text((fieldNames[base] ?: if (key.startsWith("EX/")) "Occorrenza" else base.removePrefix("P/")) + day, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        e.state.fields.getValue(key).values.forEach { v ->
                            OutlinedButton({ m.edit("Scelta salvata") { listOf(resolve(e.state, key, v)) } }, Modifier.fillMaxWidth().padding(top = 6.dp)) { Text(describe(s, e, key, v), Modifier.fillMaxWidth()) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrashScreen(m: Model, s: Snapshot) {
    var purge by remember { mutableStateOf<List<Event>?>(null) }
    Page("Cestino", { m.back() }, { if (s.trash.isNotEmpty()) TextButton({ purge = s.trash }) { Text("Svuota") } }) {
        Note(if (s.trash.isEmpty()) "Il cestino è vuoto." else "Gli eventi eliminati restano qui finché non svuoti il cestino.")
        LazyColumn {
            items(s.trash, { it.uid }) { e ->
                val d = e.master ?: e.overrides.values.first()
                Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(hex(s.calendar(e.calendar).color), 14)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(Text.title(d))
                        Text(Text.dateFull(d.time.start.toLocalDate()) + if (e.rule != null) " · si ripete" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ m.edit("Evento ripristinato") { listOf(restore(e.state)) } }) { Icon(Icons.Outlined.RestoreFromTrash, "Ripristina") }
                    IconButton({ purge = listOf(e) }) { Icon(Icons.Outlined.DeleteForever, "Elimina definitivamente") }
                }
            }
        }
    }
    purge?.let { l -> Confirm("Eliminare definitivamente?", if (l.size == 1) "L'evento non si potrà recuperare, su nessun dispositivo." else "${l.size} eventi non si potranno recuperare, su nessun dispositivo.", "Elimina", { purge = null }) { m.edit(null) { l.map { purge(it.state) } } } }
}

@Composable
fun CalendarsScreen(m: Model, s: Snapshot) {
    var edit by remember { mutableStateOf<CalendarInfo?>(null) }
    var remove by remember { mutableStateOf<CalendarInfo?>(null) }
    Page("Calendari", { m.back() }, { IconButton({ edit = CalendarInfo("", "", Palette.calendars[s.calendars.size % Palette.calendars.size], null) }) { Icon(Icons.Default.Add, "Nuovo calendario") } }) {
        LazyColumn {
            items(s.calendars, { it.id }) { c ->
                Row(Modifier.fillMaxWidth().clickable { edit = c }.padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(hex(c.color)); Text(c.name, Modifier.weight(1f).padding(start = 16.dp))
                    Text("${s.events.count { it.calendar == c.id }}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    edit?.let { c ->
        var name by remember(c) { mutableStateOf(c.name) }
        var color by remember(c) { mutableStateOf(c.color.take(7)) }
        AlertDialog({ edit = null }, title = { Text(if (c.id.isEmpty()) "Nuovo calendario" else "Modifica calendario") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true)
                    ColorRow(Palette.calendars.map { it to hex(it) }, color) { color = it }
                    if (c.id.isNotEmpty() && c.id !in setOf("personale", "attivita", "compleanni")) TextButton({ edit = null; remove = c }) { Text("Elimina calendario", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton({
                edit = null
                val id = c.id.ifEmpty { CalendarInfo.slug(name).let { base -> generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { x -> x != HOLIDAYS && s.calendars.none { it.id == x } } } }
                m.edit(null) { listOf(calendar(id, name.trim(), color, c.state)) }
            }, enabled = name.isNotBlank()) { Text("Salva") } }, dismissButton = { TextButton({ edit = null }) { Text("Annulla") } })
    }
    remove?.let { c ->
        val list = s.events.filter { it.calendar == c.id }
        Confirm("Eliminare «${c.name}»?", "I suoi ${list.size} eventi vanno nel cestino.", "Elimina", { remove = null }) { m.edit("Calendario eliminato") { list.map { delete(it.state) } + listOfNotNull(c.state?.let(::delete)) } }
    }
}

@Composable
fun ImportDialog(m: Model, s: Snapshot, uri: Uri) {
    var target by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val read by produceState<Result<List<Incoming>>?>(null, uri) { value = runCatching { Repo.readFile(uri) } }
    val list = read?.getOrNull()
    read?.exceptionOrNull()?.let { LaunchedEffect(it) { m.back(); m.message("Importazione non riuscita: ${it.message}") } }
    AlertDialog({ if (!busy) m.back() }, title = { Text("Importa eventi") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Da ${Repo.displayName(uri)}${list?.let { l -> ": " + Text.events(l.sumOf { it.count }) } ?: ""}. In quale calendario?")
            (listOf("" to "Uno per ogni file, con il suo nome") + s.calendars.map { it.id to it.name }).forEach { (id, name) ->
                Row(Modifier.fillMaxWidth().clickable { target = id }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(target == id, null); Text(name, Modifier.padding(start = 12.dp)) }
            }
            if (busy || list == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton({
        busy = true
        val chosen = list.orEmpty().map { if (target.isEmpty()) it.source else Source(it.name, it.source.items, target, problems = it.source.problems) }
        m.import(chosen, chosen, emptyList(), google = false) { ok -> if (!ok) busy = false }
    }, enabled = !busy && list != null) { Text("Importa") } }, dismissButton = { TextButton({ m.back() }, enabled = !busy) { Text("Annulla") } })
}

@Composable
fun SettingsScreen(m: Model, s: Snapshot) {
    val p = m.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<String?>(null) }
    var advanced by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) m.open(Screen.Import(it)) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri != null) scope.launch { runCatching { Repo.export(uri, target) }.onSuccess { m.message("$it eventi esportati") }.onFailure { m.message("Esportazione non riuscita: ${it.message}") } }
    }
    @Composable fun row(title: String, value: String, click: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp, 12.dp)) {
        Text(title); Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Page("Impostazioni", { m.back() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            row("Sincronizzazione", "Cartella condivisa con Syncthing") { m.open(Screen.Sync) }
            Section("Generali")
            row("Tema", when (p.theme) { "chiaro" -> "Chiaro"; "scuro" -> "Scuro"; else -> "Come il telefono" }) { ask = "tema" }
            row("Inizio della settimana", Text.weekday(p.firstDay, java.time.format.TextStyle.FULL).replaceFirstChar { it.uppercase() }) { ask = "primo" }
            row("Durata dei nuovi eventi", Text.minutes(p.duration)) { ask = "durata" }
            Section("Sezioni")
            row("Cronologia", "13 mesi, anni di Fomenko, feste pagane · " + if (p.cronologia) "Accesa" else "Spenta") { m.open(Screen.Cronologia) }
            Section("Promemoria predefiniti")
            row("Eventi con orario", p.alarms.joinToString(", ") { Text.alarm(Alarm(it), false) }.ifEmpty { "Nessuno" }) { ask = "p" }
            row("Eventi di tutto il giorno", p.alarmsAllDay.joinToString(", ") { Text.alarm(Alarm(it), true) }.ifEmpty { "Nessuno" }) { ask = "pg" }
            row("Notifiche", when { !Notifier.allowed(context) -> "Disattivate: tocca per attivarle"; !Notifier.exact(context) -> "Attive, ma senza sveglie esatte possono arrivare in ritardo"; else -> "Attive" }) {
                context.startActivity(if (android.os.Build.VERSION.SDK_INT >= 26) Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                    else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)))
            }
            row("Importa da Google Calendar", "Dai calendari del telefono o dal file .zip di Google") { m.open(Screen.Google()) }
            Row(Modifier.fillMaxWidth().toggleable(advanced, role = Role.Button) { advanced = it }.padding(16.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Avanzate", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(if (advanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (advanced) "Chiudi" else "Apri")
            }
            if (advanced) {
                Row(Modifier.fillMaxWidth().clickable { p.weekNumbers = !p.weekNumbers }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { Text("Mostra numeri delle settimane", Modifier.weight(1f)); Switch(p.weekNumbers, null) }
                row("Importa un file", "File .ics di un altro calendario, o uno .zip che ne contiene") { open.launch(CALENDAR_FILES) }
                row("Esporta", "Un file .ics leggibile da altri calendari") { ask = "esporta" }
            }
            Section("Informazioni")
            Note("Ortix Calendario ${BuildConfig.VERSION_NAME}. Nessun account. Il permesso di rete serve solo a parlare con Syncthing su questo telefono, quello dei calendari solo a importarli. Usa lib-recur di dmfs (Apache 2.0) e le librerie AndroidX (Apache 2.0).")
        }
    }
    val close = { ask = "" }
    when (ask) {
        "tema" -> Choose("Tema", listOf("sistema" to "Come il telefono", "chiaro" to "Chiaro", "scuro" to "Scuro"), p.theme, close) { p.theme = it }
        "primo" -> Choose("Inizio della settimana", listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.SATURDAY).map { it to Text.weekday(it, java.time.format.TextStyle.FULL) }, p.firstDay, close) { p.firstDay = it }
        "durata" -> Choose("Durata", listOf(15, 30, 45, 60, 90, 120).map { it to Text.minutes(it) }, p.duration, close) { p.duration = it }
        "p", "pg" -> {
            val all = ask == "pg"
            var add by remember { mutableStateOf(false) }
            val list = if (all) p.alarmsAllDay else p.alarms
            fun set(l: List<Int>) { if (all) p.alarmsAllDay = l else p.alarms = l }
            if (add) PickAlarm(all, { add = false }) { set((list + it.offset).distinct()) }
            else AlertDialog(close, title = { Text("Promemoria predefiniti") }, confirmButton = { TextButton(close) { Text("Fine") } }, dismissButton = { TextButton({ add = true }) { Text("Aggiungi") } }, text = {
                Column { list.forEach { a -> Row(verticalAlignment = Alignment.CenterVertically) { Text(Text.alarm(Alarm(a), all), Modifier.weight(1f)); IconButton({ set(list - a) }) { Icon(Icons.Default.Close, "Rimuovi") } } }; if (list.isEmpty()) Text("Nessuno") }
            })
        }
        "esporta" -> Choose("Esporta", listOf("" to "Tutti i calendari") + s.calendars.map { it.id to it.name }, null, close) { target = it.ifEmpty { null }; save.launch((if (it.isEmpty()) "calendario" else it) + "-${LocalDate.now()}.ics") }
    }
}
