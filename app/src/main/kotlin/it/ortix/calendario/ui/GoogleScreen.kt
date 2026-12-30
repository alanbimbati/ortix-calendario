package it.ortix.calendario.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.ortix.calendario.core.Plan
import it.ortix.calendario.core.Problem
import it.ortix.calendario.data.Incoming
import it.ortix.calendario.data.PhoneCalendars
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.Snapshot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

val CALENDAR_FILES = arrayOf("application/zip", "application/x-zip-compressed", "text/calendar", "application/octet-stream", "*/*")
private const val COPY_PHONE = "È una copia fatta una volta: i calendari del telefono restano come sono, e le modifiche fatte lì dopo non arrivano qui."
private const val COPY = "È una copia fatta una volta: su Google non cambia niente, e le modifiche fatte lì dopo non arrivano qui."

/** Il riepilogo finale. [id]: per annullare; null se non è cambiato niente. */
class Report(val plan: Plan, val calendars: Int, val problems: List<Problem>, val id: String?)

@Composable
fun WelcomeScreen(m: Model, s: Snapshot, today: LocalDate) {
    // Chi chiude senza scegliere la ritrova fra tre giorni.
    LaunchedEffect(Unit) { m.settings.google = "${today.toEpochDay() + 3}" }
    fun leave(state: String?) { state?.let { m.settings.google = it }; m.back(); m.message("La trovi quando vuoi nel menu: Importa da Google Calendar") }
    val here = remember(s) { s.events.count { it.uid.endsWith("@google.com") } }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            Icon(Icons.Outlined.EventAvailable, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Porta qui il tuo Google Calendar", style = MaterialTheme.typography.headlineMedium)
            Text("Se Google Calendar è già su questo telefono bastano pochi tocchi: Android ti chiede il permesso di leggere i calendari, poi scegli e confermi. Non serve accedere a Google.")
            Text(COPY, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (here > 0) Text("Qui ci ${if (here == 1) "è" else "sono"} già ${Text.events(here)} di Google: rifarla non crea doppioni.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button({ m.back(); m.open(Screen.Google(ask = true)) }, Modifier.fillMaxWidth().height(52.dp)) { Text("Importa") }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ leave("no") }) { Text("No grazie") }
            TextButton({ leave(null) }) { Text("Più tardi") }
        }
    }
}

/** I calendari già presenti sul telefono. */
@Composable
fun GoogleScreen(m: Model, ask: Boolean) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(PhoneCalendars.allowed(context)) }
    var denied by remember { mutableStateOf(false) }
    // Dopo il secondo rifiuto Android non mostra più la domanda: restano le impostazioni.
    var blocked by remember { mutableStateOf(false) }
    val activity = LocalActivity.current
    var last by remember { mutableStateOf(Repo.lastImport()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; denied = !it; blocked = !it && activity?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR) == false }
    LifecycleResumeEffect(Unit) { allowed = PhoneCalendars.allowed(context); onPauseOrDispose {} }
    LaunchedEffect(Unit) { if (ask && !allowed) permission.launch(Manifest.permission.READ_CALENDAR) }
    var failed by remember { mutableStateOf<String?>(null) }
    val list by produceState<List<Incoming>?>(null, allowed) {
        if (allowed) runCatching { Repo.readPhone() }.onSuccess { value = it }.onFailure { failed = it.message; value = emptyList() }
    }
    Page("Importa da Google Calendar", { m.back() }) {
        @Composable fun undo() = last?.let { l ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Ultima importazione: ${Text.dayPlain(Instant.ofEpochMilli(l.at).atZone(ZoneId.systemDefault()).toLocalDate())}, ${Text.events(l.count)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                UndoButton(m, l.file()) { last = Repo.lastImport() }
            }
        }
        val l = list
        when {
            !allowed -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                undo()
                Note(if (denied) "Senza il permesso Ortix non può leggere i calendari del telefono. Puoi darlo ora, oppure usare il file di Google."
                    else "Se Google Calendar è già su questo telefono, basta il permesso di leggere i calendari. Non serve accedere a Google.")
                Button({
                    if (blocked) context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    else permission.launch(Manifest.permission.READ_CALENDAR)
                }, Modifier.padding(16.dp, 4.dp)) { Text(if (blocked) "Apri le impostazioni" else "Mostra i calendari") }
                if (blocked) Note("Nelle impostazioni tocca Autorizzazioni, poi Calendario, poi Consenti.")
                FileGuide(m)
            }
            l == null -> { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); Note("Leggo i calendari…") }
            l.none { it.google } -> {
                val others = l.filter { it.count > 0 }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                    undo()
                    Note(failed?.let { "Calendari del telefono non leggibili: $it" } ?: "Su questo telefono non c'è nessun calendario di Google. Se lo usi su un computer o altrove, porta qui il file.")
                    FileGuide(m)
                    if (others.isNotEmpty()) {
                        Section("Altri calendari di questo telefono")
                        others.forEach { Note("${it.name}: ${Text.events(it.count)}") }
                        var show by remember { mutableStateOf(false) }
                        if (show) Column(Modifier.height(480.dp)) { Pick(m, others, null, phone = true, last = last?.at) {} }
                        else TextButton({ show = true }, Modifier.padding(horizontal = 8.dp)) { Text("Importa questi") }
                    }
                }
            }
            else -> Pick(m, l, "Voglio anche gli eventi più vecchi", phone = true, last = last?.at) { undo() }
        }
    }
}

private fun it.ortix.calendario.data.ImportLog.file() = "$at.txt"

/** I calendari del file scelto. */
@Composable
fun FromFileScreen(m: Model, uri: Uri) {
    var failed by remember { mutableStateOf<String?>(null) }
    val list by produceState<List<Incoming>?>(null, uri) { runCatching { Repo.readFile(uri) }.onSuccess { value = it }.onFailure { failed = it.message ?: "errore" } }
    Page("Importa da Google Calendar", { m.back() }) {
        val l = list
        when {
            failed != null -> { Note("Non riesco a leggere ${remember { Repo.displayName(uri) }}: $failed."); FileButton(m) }
            l == null -> { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); Note("Leggo il file…") }
            else -> Pick(m, l, null, phone = false) {}
        }
    }
}

/** Elenco già spuntato, anteprima e conferma nella stessa schermata. [last]: l'ultima importazione; se la si annulla il confronto si rifà. */
@Composable
private fun ColumnScope.Pick(m: Model, list: List<Incoming>, older: String?, phone: Boolean, last: Long? = null, top: @Composable () -> Unit) {
    var chosen by remember(list) { mutableStateOf(list.filter { it.count > 0 && !it.holidays && (it.google || list.none { x -> x.google }) }.toSet()) }
    var busy by remember { mutableStateOf(false) }
    val picked = list.filter { it in chosen }
    val plan by produceState<Plan?>(null, chosen, last) { value = null; value = Repo.plan(picked.map { it.source }) }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
        top()
        Note(if (phone && list.none { it.google }) COPY_PHONE else COPY)
        list.groupBy { it.account }.forEach { (account, calendars) ->
            if (account.isNotEmpty()) Text(account, Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp), style = MaterialTheme.typography.labelLarge)
            calendars.forEach { c ->
                val color = c.source.color?.let(::hex) ?: MaterialTheme.colorScheme.primary
                Row(Modifier.fillMaxWidth().toggleable(c in chosen, enabled = !busy && c.count > 0, role = Role.Checkbox) { on -> chosen = if (on) chosen + c else chosen - c }.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(c in chosen, null, enabled = c.count > 0, colors = CheckboxDefaults.colors(checkedColor = color, uncheckedColor = color, checkmarkColor = color.onIt()))
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(c.name)
                        Text(when {
                            !c.synced -> "Non sincronizzato su questo telefono" + if (c.count > 0) ": ${Text.events(c.count)}" else ", quindi vuoto. Attivalo in Google Calendar o usa il file"
                            c.holidays -> "${Text.events(c.count)}. Ortix ha già le festività italiane"
                            else -> Text.events(c.count) + (c.first?.let { ", dal ${Text.dayPlain(it)}" } ?: "")
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (older != null) {
            val first = list.filter { it.google }.mapNotNull { it.first }.minOrNull()
            Card(Modifier.fillMaxWidth().padding(16.dp, 12.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer)) {
                Text("Qui può mancare una parte degli eventi", Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp), fontWeight = FontWeight.Medium)
                Text("Google tiene sul telefono soprattutto l'ultimo anno." + (first?.let { " Il primo che trovo è del ${Text.dayPlain(it)}." } ?: "") + " Per tutta la storia serve il file di Google: puoi importarlo anche dopo, senza doppioni.", Modifier.padding(16.dp, 4.dp))
                TextButton({ m.open(Screen.FileGuide) }, Modifier.padding(horizontal = 4.dp), enabled = !busy) { Text(older) }
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val p = plan
            val total = picked.sumOf { it.count }
            val from = picked.mapNotNull { it.first }.minOrNull(); val to = picked.mapNotNull { it.last }.maxOrNull()
            Text(if (picked.isEmpty()) "Nessun calendario scelto" else Text.events(total) + (if (from != null && to != null) ", dal ${Text.dayPlain(from)} al ${Text.dayPlain(to)}" else ""), fontWeight = FontWeight.Medium)
            Text(when {
                picked.isEmpty() -> "Spunta almeno un calendario."
                p == null -> "Confronto con quelli già qui…"
                p.changes.isEmpty() -> "Sono già tutti qui: non c'è niente da aggiungere."
                else -> listOfNotNull("${Text.number(p.added)} da aggiungere", p.updated.takeIf { it > 0 }?.let { "${Text.number(it)} da aggiornare" },
                    (total - p.changes.size).takeIf { it > 0 }?.let { "${Text.number(it)} già qui" }).joinToString(", ") + ". Le serie contano una volta."
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button({
                busy = true
                val notes = buildList {
                    list.filter { !it.synced }.forEach { add(Problem(it.name, "calendario non sincronizzato su questo telefono")) }
                    if (phone) add(Problem("Allegati e collegamenti alle videochiamate", "Android non li mostra alle altre app"))
                    else if (picked.none { c -> c.source.items.any { it["P/COLOR"].isNotEmpty() } }) add(Problem("Colori scelti per i singoli eventi", "nel file non ci sono: prendono il colore del calendario", lost = false))
                }
                m.import(picked.map { it.source }, list.map { it.source }, notes, google = true) { busy = false }
            }, Modifier.fillMaxWidth().height(52.dp), enabled = !busy && picked.isNotEmpty() && p != null) {
                Text(if (busy) "Importo…" else if (p == null) "Importa" else if (p.changes.isEmpty()) "Fine" else "${if (p.added == 0) "Aggiorna" else "Importa"} ${Text.events(p.changes.size)}")
            }
        }
    }
}

@Composable
fun FileGuideScreen(m: Model) = Page("Tutta la storia, dal file di Google", { m.back() }) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) { FileGuide(m) }
}

@Composable
private fun FileGuide(m: Model) {
    Section("Con il file di Google, completo")
    Note("Google lo fa scaricare solo da un computer.")
    listOf(
        "Al computer apri calendar.google.com ed entra con il tuo account.",
        "In alto a destra clicca la rotellina, poi Impostazioni.",
        "A sinistra clicca «Importa ed esporta», poi «Esporta». Si scarica un file .zip.",
        "Porta il file su questo telefono: con il cavo, con Syncthing o mandandotelo. Non aprirlo.",
        "Tocca il pulsante qui sotto e scegli il file.",
    ).forEachIndexed { i, t ->
        Row(Modifier.padding(16.dp, 6.dp)) { Text("${i + 1}", Modifier.width(28.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary); Text(t) }
    }
    FileButton(m)
    Note("Contiene tutti gli anni, ma solo i calendari che gestisci tu. Quelli condivisi da altri si prendono dal telefono: puoi usare entrambe le strade.")
}

@Composable
private fun FileButton(m: Model) {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) m.open(Screen.FromFile(it)) }
    Button({ runCatching { open.launch(CALENDAR_FILES) }.onFailure { m.message("Manca il selettore di file di Android") } }, Modifier.padding(16.dp, 8.dp)) { Text("Scegli il file .zip") }
}

@Composable
private fun UndoButton(m: Model, id: String, after: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    TextButton({ ask = true }, enabled = !busy) { Text(if (busy) "Annullo…" else "Annulla importazione") }
    if (ask) Confirm("Annullare l'importazione?", "Gli eventi arrivati con questa importazione vanno nel cestino. Quelli che hai cambiato dopo restano, e i tuoi non vengono toccati.", "Annulla importazione", { ask = false }, cancel = "Tieni tutto") {
        Repo.import(id)?.let { busy = true; m.undoImport(it) { busy = false; after() } }
    }
}

@Composable
fun DoneScreen(m: Model, r: Report) = Page(if (r.id == null) "Era già tutto qui" else "Importazione finita", { m.back() }) {
    val p = r.plan
    val groups = remember(r) {
        (r.problems + p.twins.map { Problem(it, "stesso evento in più calendari: tenuto una volta", lost = false) }).groupBy { it.lost }.mapValues { (_, l) -> l.groupBy({ it.reason }, { it.title }).toList() }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        item {
            Text("${Text.events(p.added)} ${if (p.added == 1) "aggiunto" else "aggiunti"}", Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.headlineSmall)
            val lines = listOfNotNull(
                p.updated.takeIf { it > 0 }?.let { "${Text.events(it)} ${if (it == 1) "aggiornato" else "aggiornati"}" },
                p.same.takeIf { it > 0 }?.let { "${Text.events(it)} già qui, uguali" },
                p.mine.takeIf { it > 0 }?.let { "${Text.events(it)} con tue modifiche: ho tenuto le tue" },
                p.deleted.takeIf { it > 0 }?.let { "${Text.events(it)} che avevi eliminato: non li ho rimessi" },
            )
            if (lines.isNotEmpty()) Note(lines.joinToString("\n"))
            Note(COPY)
        }
        for (lost in listOf(true, false)) groups[lost]?.let { l ->
            item { Section(if (lost) "Non importati" else "Da sapere") }
            l.forEach { (reason, titles) ->
                item { Text(reason.replaceFirstChar { it.uppercase() } + if (titles.size > 1) " (${Text.number(titles.size)})" else "", Modifier.padding(16.dp, 10.dp, 16.dp, 2.dp), style = MaterialTheme.typography.labelLarge) }
                items(titles) { Text("• $it", Modifier.padding(16.dp, 2.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Button({ m.stack.clear() }, Modifier.fillMaxWidth().height(52.dp)) { Text("Vai al calendario") }
        r.id?.let { UndoButton(m, it) { m.stack.clear() } }
    }
}
