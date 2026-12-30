package it.ortix.calendario.ui

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarViewDay
import androidx.compose.material.icons.outlined.CalendarViewMonth
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import it.ortix.calendario.core.*
import it.ortix.calendario.data.ImportLog
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.Undo
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

enum class ViewMode(val label: String, val icon: ImageVector, val days: Int) {
    AGENDA("Agenda", Icons.Outlined.ViewAgenda, 0),
    DAY("Giorno", Icons.Outlined.CalendarViewDay, 1),
    THREE("3 giorni", Icons.Outlined.ViewColumn, 3),
    WEEK("Settimana", Icons.Outlined.CalendarViewWeek, 7),
    MONTH("Mese", Icons.Outlined.CalendarViewMonth, 0),
    YEAR("Anno", Icons.Outlined.GridView, 0),
}

/** Una modifica in corso. [occ] null: elemento nuovo. */
class Session(val occ: Occurrence?, start: Draft) {
    val original = start
    var draft by mutableStateOf(start)
    val isNew get() = occ == null
    val changed get() = draft != original
}

sealed interface Screen {
    data class Detail(val uid: String, val key: String?) : Screen
    data class Edit(val session: Session) : Screen
    data class Import(val uri: Uri) : Screen
    /** [ask]: chiede subito il permesso, perché l'utente ha appena scelto di importare. */
    data class Google(val ask: Boolean = false) : Screen
    data object Welcome : Screen
    data object FileGuide : Screen
    data class FromFile(val uri: Uri) : Screen
    data class Done(val report: Report) : Screen
    data object Search : Screen
    data object Settings : Screen
    data object Sync : Screen
    data object Move : Screen
    data object Trash : Screen
    data object Conflicts : Screen
    data object Calendars : Screen
    data object Cronologia : Screen
    /** Una pagina di studio della sezione Cronologia, dentro l'APK. */
    data class Pagine(val page: String, val title: String) : Screen
}

/** "Solo questo", "questo e i successivi", "tutti". */
class ScopeAsk(val title: String, val scopes: List<Scope>, val task: Boolean, val done: (Scope) -> Unit, val cancel: () -> Unit = {})

class Slot(val start: LocalDateTime, val end: LocalDateTime)

class Model : ViewModel() {
    val settings get() = Repo.settings
    var mode by mutableStateOf(runCatching { ViewMode.valueOf(Repo.settings.view) }.getOrDefault(ViewMode.MONTH)); private set
    var date: LocalDate by mutableStateOf(LocalDate.now())
    /** Cresce a ogni salto esplicito, così "Oggi" riporta in vista anche se la data è già quella. */
    var jumps by mutableIntStateOf(0); private set
    val stack = mutableStateListOf<Screen>()
    /** La sezione Cronologia al posto del calendario: la pagina aperta e il giorno scelto (null: oggi). */
    var section by mutableStateOf(false)
    var sectionTab by mutableIntStateOf(0)
    var sectionView by mutableIntStateOf(0)
    var sectionDay by mutableStateOf<LocalDate?>(null)
    val snack = SnackbarHostState()
    var ask by mutableStateOf<ScopeAsk?>(null)
    var slot by mutableStateOf<Slot?>(null)
    var selected by mutableStateOf<String?>(null)

    fun show(m: ViewMode, d: LocalDate = date) { section = false; mode = m; settings.view = m.name; slot = null; selected = null; go(d) }
    fun go(d: LocalDate) { date = d; jumps++ }
    fun open(s: Screen) { stack += s }
    fun back() { stack.removeLastOrNull() }

    fun open(o: Occurrence) {
        selected = null; slot = null
        if (o.event.state.uid.startsWith("festa:")) message(o.data.title + ", " + Text.dateLong(o.firstDay).lowercase())
        else open(Screen.Detail(o.event.uid, o.key))
    }

    fun message(text: String) { viewModelScope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(text) } }

    private fun undoable(text: String, u: Undo) = viewModelScope.launch {
        snack.currentSnackbarData?.dismiss()
        if (snack.showSnackbar(text, "Annulla", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) Repo.undo(u)
    }

    fun edit(text: String?, block: Edits.() -> List<ItemState>) = viewModelScope.launch {
        val u = Repo.edit(block)
        if (text != null) undoable(text, u)
    }

    /** [all]: anche i calendari non scelti, da ricordare nel riepilogo. */
    fun import(chosen: List<Source>, all: List<Source>, notes: List<Problem>, google: Boolean, done: (Boolean) -> Unit) = viewModelScope.launch {
        runCatching { Repo.import(chosen) }.onSuccess { r ->
            if (google) settings.google = "fatta"
            stack.removeAll { it is Screen.Google || it is Screen.FromFile || it is Screen.FileGuide || it is Screen.Import || it is Screen.Settings }
            done(true)
            val left = all.filter { it !in chosen && it.items.isNotEmpty() }.map { Problem(it.name, "calendario non scelto, ${Text.events(it.items.size)}") }
            open(Screen.Done(Report(r.plan, chosen.size, chosen.flatMap { it.problems } + left + notes, r.id)))
        }.onFailure { done(false); message("Importazione non riuscita: ${it.message}") }
    }

    fun undoImport(log: ImportLog, after: () -> Unit) = viewModelScope.launch {
        runCatching { Repo.undoImport(log) }.onSuccess { u ->
            after()
            message("Importazione annullata: ${Text.events(u.removed)} nel cestino" + if (u.kept > 0) ". ${Text.events(u.kept)} con tue modifiche: ${if (u.kept == 1) "resta" else "restano"} qui" else "")
        }.onFailure { message("Annullamento non riuscito: ${it.message}") }
    }

    // --- nuovi elementi ---

    fun new(kind: Kind, birthday: Boolean = false, at: Slot? = null) {
        val zone = ZoneId.systemDefault()
        val next = LocalTime.now().let { if (it.hour < 23) it.withMinute(0).plusHours(1) else it }.withMinute(0).withSecond(0).withNano(0)
        val start = at?.start ?: date.atTime(next)
        val end = at?.end ?: start.plusMinutes(settings.duration.toLong())
        slot = null
        open(Screen.Edit(Session(null, when {
            birthday -> Draft(birthday = true, calendar = "compleanni", time = When.allDay(start.toLocalDate()),
                rule = Rule.birthday(start.toLocalDate()), alarms = listOf(Alarm(9 * 60)))
            kind == Kind.TASK -> Draft(Kind.TASK, calendar = "attivita", time = if (at != null) When(start, start, zone, false) else When.allDay(start.toLocalDate()),
                alarms = listOf(Alarm(if (at != null) 0 else 9 * 60)))
            else -> Draft(calendar = settings.lastCalendar.takeIf { id -> Repo.snapshot.value.calendars.any { it.id == id } } ?: "personale",
                time = When(start, end, zone, false), alarms = settings.alarms.map { Alarm(it) })
        })))
    }

    fun editOccurrence(o: Occurrence) {
        // Di un compleanno si modifica sempre la data di nascita, non la ricorrenza aperta.
        val x = if (o.data.birthday) o.event.occurrence(null, o.start.zone) ?: o else o
        open(Screen.Edit(Session(x, x.data.copy(rule = x.event.rule))))
    }

    fun duplicate(o: Occurrence) = open(Screen.Edit(Session(null, o.data.copy(rule = null))))

    fun save(s: Session) {
        val d = s.draft
        fun close() { stack.remove(stack.lastOrNull { it is Screen.Edit && it.session === s }) }
        if (s.occ == null) {
            if (d.kind == Kind.EVENT && !d.birthday) settings.lastCalendar = d.calendar
            close()
            date = d.time.start.toLocalDate().let { if (d.birthday) date else it }; jumps++
            edit(if (d.birthday) "Compleanno salvato" else if (d.kind == Kind.TASK) "Attività salvata" else "Evento salvato") { listOf(create(d)) }
            return
        }
        if (!s.changed) { close(); return }
        apply(s.occ, d, "Modifiche salvate") { close(); if (stack.lastOrNull() is Screen.Detail && it != Scope.ALL) back() }
    }

    /** Salva [new] su [o], chiedendo l'ambito se l'evento si ripete. */
    fun apply(o: Occurrence, new: Draft, text: String, cancel: () -> Unit = {}, after: (Scope) -> Unit = {}) {
        val e = o.event
        if (e.rule == null) { after(Scope.ALL); edit(text) { save(o, new, Scope.ALL) }; return }
        val scopes = when {
            new.birthday -> listOf(Scope.ALL)
            new.calendar != o.data.calendar -> listOf(Scope.ALL)
            new.rule != e.rule -> listOf(Scope.FOLLOWING, Scope.ALL)
            else -> Scope.entries
        }
        if (scopes.size == 1) { after(Scope.ALL); edit(text) { save(o, new, Scope.ALL) }; return }
        ask = ScopeAsk(if (new.kind == Kind.TASK) "Modifica attività ricorrente" else "Modifica evento ricorrente", scopes, new.kind == Kind.TASK,
            { sc -> after(sc); edit(text) { save(o, new, sc) } }, cancel)
    }

    fun delete(o: Occurrence) {
        fun go(sc: Scope) { if (stack.lastOrNull() is Screen.Detail) back(); edit(if (o.data.kind == Kind.TASK) "Attività eliminata" else "Evento eliminato") { listOf(delete(o, sc)) } }
        if (o.event.rule == null || o.data.birthday) go(Scope.ALL)
        else ask = ScopeAsk(if (o.data.kind == Kind.TASK) "Elimina attività ricorrente" else "Elimina evento ricorrente", Scope.entries, o.data.kind == Kind.TASK, ::go)
    }

    fun toggle(o: Occurrence) = edit(if (o.data.done) "Attività da completare" else "Attività completata") { listOf(setDone(o, !o.data.done)) }
}
