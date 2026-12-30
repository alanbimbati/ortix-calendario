package it.ortix.calendario.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import it.ortix.calendario.core.*
import it.ortix.calendario.notify.Notifier
import it.ortix.calendario.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.zip.ZipInputStream

const val HOLIDAYS = "festivita"

/** Tutto ciò che l'interfaccia mostra, immutabile. */
class Snapshot(
    val loaded: Boolean = false,
    val events: List<Event> = emptyList(),
    val trash: List<Event> = emptyList(),
    val calendars: List<CalendarInfo> = emptyList(),
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    val byUid = events.associateBy { it.uid }
    val needChoice = events.filter { it.needsChoice }
    private val calendarById = calendars.associateBy { it.id }
    private val recurring = events.filter { it.recurring }
    private val single = events.filter { !it.recurring && it.master != null }
    private val starts = LongArray(single.size) { single[it].master!!.time.startAt(zone).toEpochMilli() }
    private val ends = LongArray(single.size) { single[it].master!!.time.endAt(zone).toEpochMilli() }

    fun calendar(id: String) = if (id == HOLIDAYS) holidays else calendarById[id] ?: CalendarInfo(id, id, "#616161", null)

    /** Le voci visibili nei giorni [from]..[to] compresi, in ordine. */
    fun between(from: LocalDate, to: LocalDate, hidden: Set<String>): List<Occurrence> {
        val a = from.atStartOfDay(zone).toInstant()
        val b = to.plusDays(1).atStartOfDay(zone).toInstant()
        val lo = a.toEpochMilli()
        val hi = b.toEpochMilli()
        val out = ArrayList<Occurrence>()
        for (i in single.indices) if (starts[i] < hi && ends[i] >= lo && single[i].calendar !in hidden) out += single[i].between(a, b, zone)
        for (e in recurring) if (e.calendar !in hidden) out += e.between(a, b, zone)
        if (HOLIDAYS !in hidden) Holidays.between(from, to).mapNotNullTo(out) { (d, name) ->
            holiday(d, name).occurrence(null, zone)
        }
        return out.sortedWith(compareBy({ it.firstDay }, { !it.allDay }, { it.start }, { it.data.title }))
    }

    companion object {
        val holidays = CalendarInfo(HOLIDAYS, "Festività in Italia", "#0B8043", null)
        private fun holiday(d: LocalDate, name: String) = Event(ItemState.new("festa:$d", Kind.EVENT, Dot("festa", 1),
            Draft(title = name, calendar = HOLIDAYS, time = When.allDay(d)).toFields()))
    }
}

data class SyncStatus(
    val folder: Uri? = null,
    val running: Boolean = false,
    val last: Long? = null,
    val error: String? = null,
    val report: SyncReport? = null,
)

/** Cosa si può annullare: gli stati prima della modifica e gli elementi toccati. */
class Undo(val before: List<ItemState>, val touched: List<String>)

@SuppressLint("StaticFieldLeak")
object Repo {
    private lateinit var context: Context
    lateinit var settings: Settings private set
    private lateinit var store: SqlStore
    lateinit var edits: Edits private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncLock = Mutex()
    private val editLock = Mutex()
    private var folder: SafFolder? = null
    private var pending: Job? = null
    private var lastFull = 0L
    private val cache = HashMap<String, Event>()

    val snapshot = MutableStateFlow(Snapshot())
    val status = MutableStateFlow(SyncStatus())
    /** Che cosa si sa di Syncthing; null finché non si è guardato. */
    val syncthing = MutableStateFlow<StView?>(null)
    val signals = MutableStateFlow(Signals())
    lateinit var key: SyncthingKey

    fun init(app: Context) {
        context = app
        settings = Settings(app)
        key = SyncthingKey(app)
        scope.launch {
            store = SqlStore.open(app)
            edits = Edits(store::nextDot)
            store.batch { CalendarInfo.defaults.forEach { if (store.row(it.uid) == null) store.merge(it) } }
            openFolder()
            refresh()
        }
    }

    suspend fun loaded(): Snapshot = snapshot.first { it.loaded }

    @Synchronized private fun rebuild() {
        val rows = store.rows().values
        val alive = ArrayList<Event>()
        val trash = ArrayList<Event>()
        val calendars = ArrayList<CalendarInfo>()
        for (r in rows) {
            val s = r.state
            if (s.kind == Kind.CALENDAR) { if (!s.deleted) calendars += CalendarInfo.of(s); continue }
            val e = cache[s.uid]?.takeIf { it.state === s } ?: Event(s).also { cache[s.uid] = it }
            if (s.deleted) { if (e.master != null || e.overrides.isNotEmpty()) trash += e } else if (e.master != null || e.overrides.isNotEmpty()) alive += e
        }
        // Una cartella con eventi ma senza scheda (per esempio creata da un altro programma) è comunque un calendario.
        val known = calendars.map { it.id }.toSet()
        alive.map { it.calendar }.distinct().filter { it !in known }.forEach { calendars += CalendarInfo(it, it, "#616161", null) }
        val order = listOf("personale", "attivita", "compleanni")
        calendars.sortWith(compareBy({ order.indexOf(it.id).let { i -> if (i < 0) 99 else i } }, { it.name.lowercase() }))
        snapshot.value = Snapshot(true, alive, trash.sortedByDescending { it.state[ItemState.LM] }, calendars, ZoneId.systemDefault())
    }

    suspend fun refresh() {
        rebuild()
        Notifier.update(context, snapshot.value)
        Widgets.update(context)
        it.ortix.calendario.cronologia.Componenti.refresh(context)
    }

    /** Esegue una modifica: prima l'indice, poi la cartella. Restituisce quanto serve per annullare. */
    suspend fun edit(block: Edits.() -> List<ItemState>): Undo = withContext(Dispatchers.IO) {
        loaded()
        editLock.withLock {
            val new = edits.block()
            val before = new.mapNotNull { store.row(it.uid)?.state }
            store.batch { new.forEach { store.merge(it) } }
            refresh()
            requestSync()
            Undo(before, new.map { it.uid })
        }
    }

    suspend fun undo(u: Undo) = edit {
        val old = u.before.associateBy { it.uid }
        u.touched.mapNotNull { uid ->
            val now = store.row(uid)?.state ?: return@mapNotNull null
            val was = old[uid] ?: return@mapNotNull delete(now)
            val back = (now.fields.keys + was.fields.keys).filter { it != ItemState.DEL && it != ItemState.LM }.associateWith { was[it] }.filter { (k, v) -> now[k] != v }
            var s = if (now.deleted && !was.deleted) restore(now) else now
            if (back.isNotEmpty()) s = s.edit(store.nextDot(), back + (ItemState.LM to IcsTime.utc(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS))))
            s
        }
    }

    // --- cartella ---

    private fun openFolder() {
        val uri = settings.folder?.toUri()
        folder = uri?.let { SafFolder(context, it) }
        status.value = SyncStatus(folder = uri)
    }

    /** Null se va bene, altrimenti un file estraneo trovato nella cartella. */
    suspend fun checkFolder(uri: Uri): String? = withContext(Dispatchers.IO) { runCatching { SafFolder(context, uri).foreignContent() }.getOrNull() }

    /** La cartella di adesso, e quali file diversi può unire il motore anziché copiarli. */
    class Move(val folder: Uri, val mergeable: (String) -> Boolean)

    /**
     * Prima di spostare: porta nella cartella e nell'indice tutto ciò che c'è. Se qualcosa resta
     * in sospeso lo dice, perché la copia sarebbe indietro.
     */
    suspend fun prepareMove(): Move {
        sync(full = true)
        val s = status.value
        val folder = s.folder ?: throw java.io.IOException("Nessuna cartella scelta")
        s.error?.let { throw java.io.IOException(it) }
        val report = s.report ?: throw java.io.IOException("La cartella non è stata controllata")
        if (report.vanished.isNotEmpty()) throw java.io.IOException("Ci sono eventi spariti dalla cartella: prima decidi che cosa farne in Sincronizzazione")
        if (report.again || store.rows().values.any { it.dirty }) throw java.io.IOException("La cartella sta ancora cambiando: riprova tra poco")
        val skipped = (report.broken + report.multi).toSet()
        return Move(folder) { it.endsWith(".ics", true) && SyncEngine.relevant(it) && it !in skipped }
    }

    suspend fun chooseFolder(uri: Uri) = withContext(Dispatchers.IO) {
        loaded()
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        syncLock.withLock {
            if (settings.folder != uri.toString()) store.batch { store.forgetFolder() }
            settings.folder = uri.toString()
            openFolder()
        }
        sync(full = true)
    }

    suspend fun leaveFolder() = withContext(Dispatchers.IO) {
        syncLock.withLock {
            settings.folder?.let { runCatching { context.contentResolver.releasePersistableUriPermission(it.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
            store.batch { store.forgetFolder() }
            settings.folder = null
            // Chi smette di usare la cartella non se la ritrova alla prossima apertura.
            settings.ortix = "mai"
            openFolder()
        }
    }

    fun requestSync() {
        if (folder == null) return
        pending?.cancel()
        pending = scope.launch { delay(400); sync() }
    }

    /** Non si interrompe a metà: chiudere l'app durante il controllo non deve lasciare lo schermo indietro. */
    suspend fun sync(full: Boolean = false) = withContext(NonCancellable + Dispatchers.IO) {
        loaded()
        syncLock.withLock {
            val f = folder ?: return@withLock
            status.value = status.value.copy(running = true)
            // Una volta al giorno si rilegge tutto, nel caso un file sia cambiato senza cambiare data e dimensione.
            val all = full || System.currentTimeMillis() - lastFull > 86_400_000
            try {
                val engine = SyncEngine(store, f)
                var r = engine.sync(all)
                var changed = r.changed
                var tries = 0
                while (r.again && tries++ < 3) { delay(300); r = engine.sync(); changed = changed + r.changed }
                if (all) lastFull = System.currentTimeMillis()
                status.value = status.value.copy(running = false, last = System.currentTimeMillis(), error = null, report = r.copy(changed = changed))
                if (changed.isNotEmpty()) refresh()
            } catch (e: FolderUnavailable) {
                status.value = status.value.copy(running = false, error = e.message)
            } catch (e: Exception) {
                status.value = status.value.copy(running = false, error = "Controllo interrotto: ${e.message}")
            }
        }
    }

    suspend fun settleVanished(uids: List<String>, restore: Boolean) = withContext(Dispatchers.IO) {
        syncLock.withLock { folder?.let { SyncEngine(store, it).settleVanished(uids, restore) } }
        refresh(); sync()
    }

    // --- Syncthing ---

    /** Guarda il segnale nella cartella e, solo se c'è una chiave, chiede conferma a Syncthing. Non blocca mai il resto. */
    suspend fun checkSyncthing() = withContext(Dispatchers.IO) {
        loaded()
        val link = key.load()
        val f = folder
        if (f == null) { signals.value = Signals(); syncthing.value = StView(); return@withContext }
        try {
            val s = f.signals()
            // L'elenco condivide con la sincronizzazione gli identificativi dei file.
            val recent = if (link == null) emptyList() else syncLock.withLock { f.recent() }
            val view = Syncthing.check(s, f.path, recent, link)
            if (f === folder) { signals.value = s; syncthing.value = view }
        } catch (_: FolderUnavailable) {
            if (f === folder) { signals.value = Signals(); syncthing.value = StView(details = listOf("La cartella non è raggiungibile.")) }
        }
    }

    val folderPath get() = folder?.path

    /** Prova la chiave e la conserva solo se Syncthing la accetta. Restituisce il messaggio da mostrare in caso di errore. */
    suspend fun linkSyncthing(text: String, port: Int): String? = withContext(Dispatchers.IO) {
        val clean = Syncthing.cleanKey(text) ?: return@withContext "Non sembra una chiave API: copiala di nuovo da Syncthing."
        try {
            key.save(StClient.link(port, clean))
            checkSyncthing()
            null
        } catch (_: WrongKey) {
            "Syncthing non accetta questa chiave. Copiala di nuovo."
        } catch (_: java.io.IOException) {
            "Syncthing spento o non raggiungibile. Aprilo, controlla che sia in esecuzione e riprova."
        } catch (_: java.security.GeneralSecurityException) {
            "Il telefono non riesce a cifrare la chiave, quindi non è stata salvata."
        }
    }

    suspend fun forgetSyncthing() = withContext(Dispatchers.IO) { key.forget(); checkSyncthing() }

    /** Solo la chiave API; null se il file non la contiene o è protetto da password. */
    suspend fun keyFromExport(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openInputStream(uri)?.use(Syncthing::keyFromExport) }.getOrNull()
    }

    // --- importazione ed esportazione ---

    suspend fun readPhone(): List<Incoming> = withContext(Dispatchers.IO) {
        loaded()
        PhoneCalendars.read(context, settings.alarms.firstOrNull()?.let { -it }, settings.alarmsAllDay.firstOrNull()?.let { -it })
    }

    /** I calendari di un file .ics, o di uno .zip che ne contiene. Un file rovinato non ferma gli altri. */
    suspend fun readFile(uri: Uri): List<Incoming> = withContext(Dispatchers.IO) {
        loaded()
        val broken = ArrayList<Problem>()
        val read = readIcs(uri).flatMap { (key, text) ->
            runCatching { Exchange.parse(text) }.getOrElse { broken += Problem(key, "file rovinato o incompleto: ${it.message}"); emptyList() }.map { Triple(key, it.name ?: key, it) }
        }
        if (read.isEmpty()) error(if (broken.isEmpty()) "Nessun calendario nel file" else broken.first().let { "${it.title}: ${it.reason}" })
        val targets = Importer.targets(read.map { it.first to it.second }, setOf(HOLIDAYS))
        read.mapIndexed { i, (key, name, p) -> Incoming(key, Source(name, p.items, targets[i], problems = p.problems + if (i == 0) broken else emptyList()), holidays = "#holiday@" in key) }
    }

    /** Che cosa cambierebbe, senza cambiare niente. */
    suspend fun plan(sources: List<Source>): Plan = withContext(Dispatchers.Default) { loaded(); Importer.plan(sources, store.rows()) }

    class Imported(val plan: Plan, val id: String?)

    /** Tutto o niente, e non si interrompe se si chiude la schermata. L'elenco per annullare è scritto prima di confermare. */
    suspend fun import(sources: List<Source>): Imported = withContext(NonCancellable + Dispatchers.IO) {
        loaded()
        editLock.withLock {
            val plan = Importer.plan(sources, store.rows())
            if (plan.changes.isEmpty()) return@withLock Imported(plan, null)
            // Un calendario nasce, o torna dal cestino, solo se riceve qualcosa.
            val filled = plan.changes.filter { it.added }.map { it.after[ItemState.CAL] }.toSet()
            val calendars = sources.distinctBy { it.calendar }.filter { it.calendar in filled }.mapNotNull { s ->
                val old = store.row("cal:${s.calendar}")?.state
                val color = s.color ?: Palette.calendars[Math.floorMod(s.calendar.hashCode(), Palette.calendars.size)]
                if (old?.deleted == false) null else Change(old, Importer.calendar(s.calendar, s.name, color, old), old == null)
            }
            val log = ImportLog.write(context, plan.changes, calendars)
            store.batch { (calendars + plan.changes).forEach { store.merge(it.after) } }
            Imported(plan, log)
        }.also { if (it.id != null) { refresh(); requestSync() } }
    }

    fun lastImport(): ImportLog? = ImportLog.last(context)
    fun import(id: String): ImportLog? = ImportLog.find(context, id)

    /** Gli eventi arrivati con quell'importazione vanno nel cestino, tranne quelli cambiati dopo. */
    suspend fun undoImport(log: ImportLog): Importer.Undone = withContext(NonCancellable + Dispatchers.IO) {
        loaded()
        editLock.withLock {
            val stamp = IcsTime.utc(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS))
            val (calendars, events) = log.before.entries.partition { it.key.startsWith("cal:") }
            val undone = Importer.undo(events.associate { it.key to it.value }, store.rows(), stamp, store::nextDot)
            store.batch {
                undone.states.forEach { store.merge(it) }
                val used = store.rows().values.filter { it.state.kind != Kind.CALENDAR && !it.state.deleted }.map { it.state[ItemState.CAL] }.toSet()
                val empty = calendars.filter { it.key.removePrefix("cal:") !in used }.associate { it.key to it.value }
                Importer.undo(empty, store.rows(), stamp, store::nextDot).states.forEach { store.merge(it) }
            }
            log.forget()
            undone
        }.also { refresh(); requestSync() }
    }

    private fun readIcs(uri: Uri): List<Pair<String, String>> {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("File non leggibile")
        if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            val out = ArrayList<Pair<String, String>>()
            ZipInputStream(bytes.inputStream()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name.endsWith(".ics", true)) out += e.name.substringAfterLast('/').dropLast(4) to String(z.readBytes())
                }
            }
            return out.ifEmpty { error("Nessun file .ics nell'archivio") }
        }
        return listOf(displayName(uri).removeSuffix(".ics") to String(bytes))
    }

    fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    suspend fun export(uri: Uri, calendar: String?) = withContext(Dispatchers.IO) {
        val s = loaded()
        val list = s.events.filter { calendar == null || it.calendar == calendar }.map { it.state }
        val text = Exchange.export(list, calendar?.let { s.calendar(it).name } ?: "Ortix Calendario")
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
        list.size
    }

    // --- allegati ---

    val hasFolder get() = folder != null

    suspend fun attach(uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val f = folder ?: error("Per gli allegati serve la cartella di sincronizzazione")
        val name = displayName(uri).replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").takeLast(80)
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("File non leggibile")
        val path = "${SyncEngine.ATTACHMENTS}/${sha(bytes, 16)}-$name"
        syncLock.withLock { if (f.read(path)?.size != bytes.size) f.write(path, bytes) }
        Attachment(name, path)
    }

    fun attachmentUri(a: Attachment): Uri? = if (a.local) folder?.document(a.target) else a.target.toUri()
}

/** Le importazioni fatte su questo telefono, per annullarle dalla più recente. Fuori dalla cartella sincronizzata. */
class ImportLog private constructor(private val file: File) {
    val at: Long = file.name.removeSuffix(".txt").toLong()
    /** Com'era ogni elemento prima; null se non c'era. */
    val before: Map<String, ItemState?> by lazy {
        file.readLines().filter { it.isNotEmpty() }.associate { l ->
            val (uid, state) = l.split(' ').map { String(Base64.getDecoder().decode(it)) }
            uid to if (state.isEmpty()) null else Codec.decode(state)
        }
    }
    val count by lazy { before.keys.count { !it.startsWith("cal:") } }
    fun forget() { file.delete() }

    companion object {
        private fun dir(c: Context) = File(c.filesDir, "importazioni")
        fun last(c: Context) = dir(c).listFiles().orEmpty().filter { it.name.endsWith(".txt") }.maxByOrNull { it.name }?.let(::ImportLog)
        fun find(c: Context, id: String) = File(dir(c), id).takeIf { it.exists() }?.let(::ImportLog)

        fun write(c: Context, events: List<Change>, calendars: List<Change>): String {
            fun b(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())
            dir(c).mkdirs()
            val f = File(dir(c), "${System.currentTimeMillis()}.txt")
            f.writeText((calendars + events).joinToString("\n") { "${b(it.after.uid)} ${it.before?.let { s -> b(Codec.encode(s)) }.orEmpty()}" })
            return f.name
        }
    }
}

/** Colori degli eventi: nome italiano, nome CSS scritto nel file (RFC 7986), tinta. */
object Palette {
    val events = listOf(
        Triple("Rosso", "red", 0xFFD50000), Triple("Rosa", "lightcoral", 0xFFE67C73), Triple("Arancione", "orangered", 0xFFF4511E),
        Triple("Giallo", "gold", 0xFFF6BF26), Triple("Verde chiaro", "mediumseagreen", 0xFF33B679), Triple("Verde", "green", 0xFF0B8043),
        Triple("Azzurro", "deepskyblue", 0xFF039BE5), Triple("Blu", "royalblue", 0xFF3F51B5), Triple("Lavanda", "mediumpurple", 0xFF7986CB),
        Triple("Viola", "purple", 0xFF8E24AA), Triple("Grigio", "dimgray", 0xFF616161),
    )
    val calendars = listOf("#039BE5", "#3F51B5", "#33B679", "#F4511E", "#8E24AA", "#F6BF26", "#D50000", "#0B8043", "#E67C73", "#7986CB", "#795548", "#616161")
    private val css = events.associate { it.second to it.third } + mapOf(
        "tomato" to 0xFFD50000, "blue" to 0xFF3F51B5, "yellow" to 0xFFF6BF26, "orange" to 0xFFF4511E, "pink" to 0xFFE67C73,
        "turquoise" to 0xFF039BE5, "gray" to 0xFF616161, "grey" to 0xFF616161, "violet" to 0xFF8E24AA, "brown" to 0xFF795548,
    )

    /** Il nome del colore più vicino fra quelli che l'app sa scrivere. */
    fun nearest(argb: Int): String = events.minBy { (_, _, c) -> listOf(16, 8, 0).sumOf { s -> (((c shr s) and 255) - ((argb.toLong() shr s) and 255)).let { it * it } } }.second

    fun argb(css: String, calendar: String): Int = (this.css[css]?.toInt())
        ?: runCatching { android.graphics.Color.parseColor(css) }.getOrNull()
        ?: runCatching { android.graphics.Color.parseColor(calendar.take(7)) }.getOrDefault(0xFF616161.toInt())
}
