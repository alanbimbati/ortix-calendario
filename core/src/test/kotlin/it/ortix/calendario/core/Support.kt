package it.ortix.calendario.core

import java.time.LocalDateTime
import java.time.ZoneId

val ROME: ZoneId = ZoneId.of("Europe/Rome")
fun t(s: String): LocalDateTime = LocalDateTime.parse(s)
fun at(start: String, end: String, zone: ZoneId? = ROME) = When(t(start), t(end), zone, false)
fun Event.starts(from: String, to: String, device: ZoneId = ROME) =
    between(t(from).atZone(device).toInstant(), t(to).atZone(device).toInstant(), device).sortedBy { it.start }.map { it.start.toLocalDateTime().toString() }

/** Una cartella in memoria, con i guasti che servono ai test. */
class TestFolder : Folder {
    class F(var bytes: ByteArray, var modified: Long)
    val files = sortedMapOf<String, F>()
    var clock = 1L
    var available = true
    var cutNextWrite = -1
    var beforeWrite: ((String) -> Unit)? = null

    override fun list(): List<Entry> {
        if (!available) throw FolderUnavailable("permesso revocato")
        return files.map { Entry(it.key, it.value.bytes.size.toLong(), it.value.modified) }
    }
    override fun read(path: String) = files[path]?.bytes?.copyOf()
    override fun write(path: String, bytes: ByteArray) {
        beforeWrite?.let { beforeWrite = null; it(path) }
        if (cutNextWrite >= 0) {
            files[path] = F(bytes.copyOf(cutNextWrite), ++clock)
            cutNextWrite = -1
            error("app chiusa durante la scrittura")
        }
        files[path] = F(bytes, ++clock)
    }
    override fun delete(path: String) { files.remove(path) }
    fun text(path: String) = String(files.getValue(path).bytes)
    fun put(path: String, text: String) { files[path] = F(text.toByteArray(), ++clock) }
}

class Device(val name: String, val folder: TestFolder = TestFolder()) {
    var time = 1_800_000_000_000L
    val store = MemoryStore(name)
    val edits = Edits(store::nextDot) { java.time.Instant.ofEpochMilli(time) }
    val engine = SyncEngine(store, folder) { time }

    fun sync(full: Boolean = false): SyncReport { var r = engine.sync(full); var n = 0; while (r.again && n++ < 5) r = engine.sync(); return r }
    fun save(s: ItemState) = store.merge(s)
    fun save(l: List<ItemState>) = l.forEach(store::merge)
    fun event(uid: String) = Event(store.row(uid)!!.state)
    fun visible() = store.rows().values.filter { !it.state.deleted }.map { Event(it.state) }
    fun change(uid: String, f: (Draft) -> Draft) {
        val e = event(uid)
        val o = e.occurrence(if (e.recurring) e.keyOf(e.master!!.time.start) else null, ROME)!!
        save(edits.save(o, f(o.data.copy(rule = e.rule)), Scope.ALL))
    }
}

/**
 * Riproduce le regole di Syncthing tra due cartelle: versioni per file, copia `.sync-conflict-` per il perdente
 * (scelto dall'orario di modifica, qui volutamente inaffidabile), e la modifica che vince sull'eliminazione.
 */
class FakeSyncthing(private val a: TestFolder, private val b: TestFolder, private val tag: String) {
    private val last = HashMap<String, Pair<String?, String?>>()
    private var n = 0

    fun run(only: (String) -> Boolean = { true }) {
        for (p in (a.files.keys + b.files.keys + last.keys).toSortedSet()) {
            if (!only(p)) continue
            val x = a.files[p]?.let { String(it.bytes) }
            val y = b.files[p]?.let { String(it.bytes) }
            if (x != y) {
                val (lx, ly) = last[p] ?: (null to null)
                val xChanged = x != lx
                val yChanged = y != ly
                when {
                    xChanged && !yChanged -> copy(a, b, p)
                    yChanged && !xChanged -> copy(b, a, p)
                    x == null -> copy(b, a, p)
                    y == null -> copy(a, b, p)
                    else -> {
                        val (win, lose) = if (a.files[p]!!.modified >= b.files[p]!!.modified) a to b else b to a
                        val copy = p.removeSuffix(".ics") + ".sync-conflict-20261224-1010%02d-%s.ics".format(++n % 60, "$tag$n")
                        lose.files[copy] = lose.files[p]!!
                        copy(win, lose, p)
                        copy(lose, win, copy)
                        last[copy] = lose.files[copy]!!.let { String(it.bytes) to String(it.bytes) }
                    }
                }
            }
            last[p] = a.files[p]?.let { String(it.bytes) } to b.files[p]?.let { String(it.bytes) }
        }
    }

    private fun copy(from: TestFolder, to: TestFolder, p: String) {
        val f = from.files[p]
        if (f == null) to.files.remove(p) else to.files[p] = TestFolder.F(f.bytes, f.modified)
    }
}
