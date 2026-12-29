package it.ortix.calendario.core

import java.time.Instant

data class Entry(val path: String, val size: Long, val modified: Long)

/** La cartella non c'è più o il permesso è stato revocato. Non significa che gli eventi sono stati eliminati. */
class FolderUnavailable(message: String, cause: Throwable? = null) : Exception(message, cause)

/** La cartella condivisa. I percorsi hanno al massimo un livello: `personale/abc.ics`. */
interface Folder {
    /** Lancia [FolderUnavailable] se non si riesce a leggere TUTTO: un elenco parziale sembrerebbe un'eliminazione. */
    fun list(): List<Entry>
    fun read(path: String): ByteArray?
    fun write(path: String, bytes: ByteArray)
    fun delete(path: String)
}

data class Row(val state: ItemState, val path: String? = null, val dirty: Boolean = true, val missingSince: Long? = null)
data class SeenFile(val path: String, val size: Long, val modified: Long, val uid: String?, val hash: String, val brokenSince: Long? = null)

/** L'indice locale, fuori dalla cartella. Ogni operazione è atomica e già su disco quando ritorna. */
interface Store {
    fun rows(): Map<String, Row>
    fun row(uid: String): Row?

    /** Unisce [state] a quello presente. Se cambia qualcosa, la riga diventa da scrivere nella cartella. */
    fun merge(state: ItemState): ItemState
    fun mark(uid: String, dirty: Boolean? = null, missingSince: Long? = null)

    /** Segna come scritto in [path], ma solo se nel frattempo lo stato non è cambiato. */
    fun written(uid: String, state: ItemState, path: String)
    fun files(): Map<String, SeenFile>
    fun putFile(f: SeenFile)
    fun dropFile(path: String)
    fun nextDot(): Dot
}

data class SyncReport(
    val changed: Set<String> = emptySet(),
    val written: Int = 0,
    val removed: Int = 0,
    val merged: Int = 0,
    /** File illeggibili, lasciati dove sono. */
    val broken: List<String> = emptyList(),
    /** File con più eventi: vanno importati dal menu. */
    val multi: List<String> = emptyList(),
    /** Molti eventi spariti insieme dalla cartella: decide l'utente. */
    val vanished: List<String> = emptyList(),
    val again: Boolean = false,
)

class SyncEngine(
    private val store: Store,
    private val folder: Folder,
    private val now: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val TRASH = "_cestino"
        const val CALENDARS = "_calendari"
        const val ATTACHMENTS = "_allegati"
        const val GRACE = 10 * 60 * 1000L
        private const val MASS = 5

        fun fileName(uid: String): String =
            (if (Regex("[a-z0-9][a-z0-9._@-]{0,99}").matches(uid) && ".sync-conflict-" !in uid) uid else "h-" + sha(uid, 40)) + ".ics"

        fun pathOf(s: ItemState): String = when {
            s.kind == Kind.CALENDAR -> "$CALENDARS/" + fileName(s.uid.removePrefix("cal:"))
            s.deleted -> "$TRASH/" + fileName(s.uid)
            else -> (s[ItemState.CAL].ifEmpty { "personale" }) + "/" + fileName(s.uid)
        }

        /** I file che il motore legge e unisce. */
        fun relevant(path: String): Boolean {
            val dir = path.substringBefore('/', "")
            val name = path.substringAfterLast('/')
            return name.endsWith(".ics", true) && !name.startsWith(".") && !name.startsWith("~") &&
                !dir.startsWith(".") && (!dir.startsWith("_") || dir == TRASH || dir == CALENDARS)
        }
    }

    private class Read(val state: ItemState?, val hash: String)

    fun sync(full: Boolean = false): SyncReport {
        val entries = folder.list().filter { relevant(it.path) }
        val known = store.files()
        (known.keys - entries.map { it.path }.toSet()).forEach(store::dropFile)

        val rowsByPath = store.rows().entries.filter { it.value.path != null }.associate { it.value.path!! to it.key }
        val present = HashMap<String, HashMap<String, String>>() // uid → percorso → impronta
        val touched = HashSet<String>()
        val changed = HashSet<String>()
        val broken = ArrayList<String>()
        val multi = ArrayList<String>()
        val brokenUids = HashSet<String>()
        var merged = 0
        var again = false

        for (e in entries) {
            val k = known[e.path]
            val same = k != null && k.size == e.size && k.modified == e.modified
            if (same && !full && k!!.brokenSince == null) {
                if (k.uid == null) multi += e.path else present.getOrPut(k.uid) { HashMap() }[e.path] = k.hash
                continue
            }
            val bytes = folder.read(e.path)
            if (bytes == null) { again = true; continue }
            val hash = sha(bytes, 40)
            val state = try {
                Codec.decode(String(bytes))?.let { placed(it, e.path) }
            } catch (_: Exception) {
                val since = k?.takeIf { it.hash == hash }?.brokenSince ?: now()
                store.putFile(SeenFile(e.path, e.size, e.modified, null, hash, since))
                val uid = rowsByPath[e.path] ?: store.rows().keys.firstOrNull { e.path.endsWith("/" + fileName(it)) }
                if (uid != null) brokenUids += uid
                if (uid == null || !repair(uid, e.path, bytes, since)) broken += e.path
                continue
            }
            store.putFile(SeenFile(e.path, e.size, e.modified, state?.uid, hash))
            if (state == null) { multi += e.path; continue }
            val before = store.row(state.uid)?.state
            if (store.merge(state) != before) {
                changed += state.uid
                if (before != null) merged++
            }
            present.getOrPut(state.uid) { HashMap() }[e.path] = hash
            touched += state.uid
        }

        val rows = store.rows()
        val gone = rows.filter { (uid, r) -> !r.dirty && r.path != null && uid !in present && uid !in brokenUids }
        for ((uid, r) in rows) if (r.missingSince != null && uid in present) store.mark(uid, missingSince = null)
        val vanished = missing(gone, rows.size, changed)

        var written = 0
        var removed = 0
        for ((uid, row) in store.rows()) {
            val files = present[uid] ?: emptyMap()
            if (uid in vanished) continue
            if (!row.dirty && uid !in touched && files.size <= 1) continue
            if (row.path == null && files.isEmpty() && !row.dirty) continue
            if (uid in brokenUids && !row.dirty) continue
            if (row.missingSince != null && files.isEmpty() && !row.dirty) continue
            val state = row.state
            val target = pathOf(state)
            val bytes = Codec.encode(state).toByteArray()
            val hash = sha(bytes, 40)
            if (files[target] != hash) {
                // Syncthing può aver appena sostituito il file: in quel caso si rilegge al prossimo giro.
                val current = folder.read(target)
                if (current != null && sha(current, 40) != files[target] && !isPrefix(current, bytes)) { again = true; continue }
                folder.write(target, bytes)
                if (folder.read(target)?.contentEquals(bytes) != true) { again = true; continue }
                store.putFile(SeenFile(target, bytes.size.toLong(), -1, uid, hash))
                written++
            }
            for (extra in files.keys - target) {
                val content = folder.read(extra)
                val safe = content == null || runCatching { Codec.decode(String(content))?.let { placed(it, extra) } }.getOrNull()
                    ?.let { state.join(it) == state } == true
                if (!safe) { again = true; continue }
                folder.delete(extra)
                store.dropFile(extra)
                removed++
            }
            store.written(uid, state, target)
        }
        return SyncReport(changed, written, removed, merged, broken, multi, vanished, again)
    }

    private fun isPrefix(part: ByteArray, whole: ByteArray) =
        part.size <= whole.size && part.indices.all { part[it] == whole[it] }

    /** La cartella in cui si trova il file dice il calendario, anche se a metterlo lì è stato un altro programma. */
    private fun placed(s: ItemState, path: String): ItemState {
        val dir = path.substringBefore('/', "personale")
        if (s.kind == Kind.CALENDAR || dir.startsWith("_") || s[ItemState.CAL] == dir) return s
        return s.edit(Dot("x" + sha("${s.seen}|$dir", 12), 1), mapOf(ItemState.CAL to dir))
    }

    /** File rotto di un evento che conosciamo: si riscrive, conservando la copia rotta se non è un nostro pezzo. */
    private fun repair(uid: String, path: String, bytes: ByteArray, since: Long): Boolean {
        val row = store.row(uid) ?: return false
        val good = Codec.encode(row.state).toByteArray()
        val ours = isPrefix(bytes, good)
        if (!(ours && row.dirty) && now() - since < GRACE) return false
        if (!ours) folder.write("$TRASH/${path.substringAfterLast('/')}.rotto-${sha(bytes, 8)}.txt", bytes)
        folder.delete(path)
        store.dropFile(path)
        store.mark(uid, dirty = true)
        return true
    }

    private fun missing(gone: Map<String, Row>, total: Int, changed: MutableSet<String>): List<String> {
        val (events, others) = gone.entries.partition { it.value.state.kind != Kind.CALENDAR && !it.value.state.deleted }
        others.forEach { store.mark(it.key, dirty = true) } // lapidi e calendari si riscrivono e basta
        val expired = events.filter { (uid, r) ->
            if (r.missingSince == null) store.mark(uid, missingSince = now())
            r.missingSince != null && now() - r.missingSince >= GRACE
        }
        if (events.size > maxOf(MASS, total / 5)) return events.map { it.key }
        expired.forEach { (uid, r) ->
            store.merge(r.state.delete(store.nextDot(), IcsTime.utc(Instant.ofEpochMilli(now()))))
            changed += uid
        }
        return emptyList()
    }

    /** Risposta dell'utente quando molti eventi sono spariti insieme. */
    fun settleVanished(uids: List<String>, restore: Boolean) {
        for (uid in uids) {
            val r = store.row(uid) ?: continue
            if (restore) store.mark(uid, dirty = true, missingSince = null)
            else store.merge(r.state.delete(store.nextDot(), IcsTime.utc(Instant.ofEpochMilli(now()))))
        }
    }
}

/** Indice in memoria; le sottoclassi lo rendono permanente. */
open class MemoryStore(private val device: String) : Store {
    protected val rows = LinkedHashMap<String, Row>()
    protected val files = HashMap<String, SeenFile>()
    protected var counter = 0L

    protected open fun save(row: Row) {}
    protected open fun save(file: SeenFile) {}
    protected open fun forget(path: String) {}
    protected open fun saveCounter(n: Long) {}

    private fun put(r: Row) { save(r); rows[r.state.uid] = r }

    @Synchronized override fun rows(): Map<String, Row> = LinkedHashMap(rows)
    @Synchronized override fun row(uid: String) = rows[uid]

    @Synchronized override fun merge(state: ItemState): ItemState {
        val old = rows[state.uid]
        val joined = old?.state?.join(state) ?: state
        if (old == null || joined != old.state) put(Row(joined, old?.path, true, null))
        return joined
    }

    @Synchronized override fun mark(uid: String, dirty: Boolean?, missingSince: Long?) {
        val r = rows[uid] ?: return
        put(r.copy(dirty = dirty ?: r.dirty, missingSince = missingSince))
    }

    @Synchronized override fun written(uid: String, state: ItemState, path: String) {
        val r = rows[uid] ?: return
        put(r.copy(path = path, dirty = r.state != state, missingSince = null))
    }

    @Synchronized override fun files(): Map<String, SeenFile> = HashMap(files)
    @Synchronized override fun putFile(f: SeenFile) { save(f); files[f.path] = f }
    @Synchronized override fun dropFile(path: String) { forget(path); files.remove(path) }
    @Synchronized override fun nextDot(): Dot { saveCounter(counter + 1); return Dot(device, ++counter) }

    /** Nuova cartella: nulla è ancora stato scritto lì. */
    @Synchronized open fun forgetFolder() {
        files.keys.toList().forEach { dropFile(it) }
        rows.values.toList().forEach { put(it.copy(path = null, dirty = true, missingSince = null)) }
    }
}
