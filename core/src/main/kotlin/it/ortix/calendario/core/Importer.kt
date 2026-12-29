package it.ortix.calendario.core

/** Qualcosa che non è arrivato ([lost]) o che è arrivato in modo approssimato. */
data class Problem(val title: String, val reason: String, val lost: Boolean = true)

/**
 * Un calendario letto dal telefono o da un file. [calendar] è quello di destinazione.
 * [complete]: contiene anche tutte le eccezioni, quindi ciò che manca è stato tolto davvero.
 */
class Source(val name: String, val items: List<ItemState>, val calendar: String, val color: String? = null, val complete: Boolean = true, val problems: List<Problem> = emptyList())

class Change(val before: ItemState?, val after: ItemState, val added: Boolean)

/** Che cosa farebbe un'importazione, senza farla. */
class Plan(
    val changes: List<Change>,
    /** Già qui e uguali. */
    val same: Int,
    /** Cambiati dall'utente: le sue modifiche restano. */
    val mine: Int,
    /** Eliminati dall'utente: restano eliminati. */
    val deleted: Int,
    /** Lo stesso evento in più calendari: tenuto una volta. */
    val twins: List<String>,
) {
    val added get() = changes.count { it.added }
    val updated get() = changes.size - added
}

/**
 * Importazione ripetibile. Ogni evento conserva l'identificativo d'origine, e ogni scrittura è firmata con l'impronta
 * del contenuto: due telefoni che importano lo stesso evento producono lo stesso file, byte per byte.
 */
object Importer {
    /** Impronta d'origine: riconosce lo stesso evento quando telefono e file gli danno identificativi diversi. */
    const val SOURCE = "P/X-ORTIX-SRC"
    private val texts = setOf("SUMMARY", "LOCATION", "DESCRIPTION")
    private val schedule = setOf("TIME", "RRULE", "P/RDATE")
    private val special = setOf(ItemState.CAL, ItemState.DEL, ItemState.LM, SOURCE)

    fun plan(sources: List<Source>, rows: Map<String, Row>): Plan {
        val incoming = sources.flatMapTo(HashSet()) { s -> s.items.map { it.uid } }
        val twinsOf = HashMap<String, ArrayDeque<ItemState>>()
        for ((uid, r) in rows) if (r.state.kind != Kind.CALENDAR && uid !in incoming && !uid.endsWith("@ortix"))
            (sourceOf(r.state) ?: continue).let { twinsOf.getOrPut(it) { ArrayDeque() }.add(r.state) }

        val changes = ArrayList<Change>()
        val twins = ArrayList<String>()
        val done = HashSet<String>()
        var same = 0; var mine = 0; var deleted = 0
        for (s in sources) for (item in s.items) {
            if (!done.add(item.uid)) { twins += title(item); continue }
            val src = signature(item, s.calendar)
            val values = item.fields.keys.filter { it != ItemState.LM }.associateWith { item[it] } + (ItemState.CAL to s.calendar) +
                (if (src == null) emptyMap() else mapOf(SOURCE to "X-ORTIX-SRC:$src"))
            val old = rows[item.uid]?.state ?: src?.let { twinsOf[it]?.removeFirstOrNull() }
            val dot = dot(item, values, old)
            val stamp = mapOf(ItemState.LM to item[ItemState.LM])
            when {
                old == null -> changes += Change(null, ItemState.new(item.uid, item.kind, dot, values + stamp), true)
                old.deleted && old.fields.getValue(ItemState.DEL).writes.keys.all { it.undone } -> {
                    val gone = old.fields.keys.filter { it !in values && it !in special }.associateWith { "" }
                    changes += Change(old, old.edit(dot, gone + values + stamp + (ItemState.DEL to ""), force = true), true)
                }
                old.deleted -> deleted++
                else -> {
                    val (edits, kept) = merge(old, values, s.complete)
                    if (edits.isNotEmpty()) changes += Change(old, old.edit(dot, edits + stamp + values.filterKeys { it == SOURCE }, force = true), false)
                    else if (kept) mine++ else same++
                }
            }
        }
        return Plan(changes, same, mine, deleted, twins)
    }

    /** Firma uguale su ogni telefono; il contatore segue la data di modifica scritta da Google, se c'è. */
    private fun dot(item: ItemState, values: Map<String, String>, old: ItemState?): Dot {
        val dev = "g" + sha("${item.uid}|${values.toSortedMap()}", 12)
        val modified = IcsTime.parse(Line("X", "", item[ItemState.LM]))?.local?.toEpochSecond(java.time.ZoneOffset.UTC)
        return Dot(dev, maxOf(modified ?: 1, (old?.seen?.map?.get(dev) ?: 0) + 1))
    }

    /** Prima della 0.3.1 le importazioni firmavano "x": è una di quelle solo se è l'unica firma esterna. */
    private fun legacy(s: ItemState) = !s.uid.endsWith("@ortix") && s.seen.map.keys.let { k -> k.none { it.startsWith("g") } && k.count { it.startsWith("x") } == 1 }

    private fun byHand(s: ItemState, legacy: Boolean): (String) -> Boolean =
        { k -> s.fields[k]?.writes?.keys?.any { !it.imported && !(legacy && it.dev.startsWith("x")) } == true }

    private fun occurrence(k: String) = if (k.startsWith("R/") || k.startsWith("EX/")) k.split('/')[1] else null

    /** Campi da aggiornare, e se qualcosa è rimasto com'era perché l'ha cambiato l'utente. */
    private fun merge(old: ItemState, new: Map<String, String>, complete: Boolean): Pair<Map<String, String>, Boolean> {
        val legacy = legacy(old)
        val hand = byHand(old, legacy)
        val moved = schedule.any(hand)
        val touched = old.fields.keys.filter(hand).mapNotNull(::occurrence).toSet()
        val recurring = old["RRULE"].isNotEmpty() || new["RRULE"].orEmpty().isNotEmpty()
        val days = new.keys.mapNotNull { k -> occurrence(k)?.let { it to k.startsWith("EX/") } }.toSet()

        val wanted = LinkedHashMap<String, String>()
        new.forEach { (k, v) -> if (k !in special && !same(k, old[k], v, recurring)) wanted[k] = v }
        for (k in old.fields.keys) {
            if (k in new || k in special || old[k].isEmpty()) continue
            val day = occurrence(k)
            val gone = when {
                day == null -> k in texts || k == "RRULE"
                k.startsWith("EX/") -> complete || (day to false) in days
                else -> complete && (day to false) !in days || (day to true) in days || (day to false) in days && k.substringAfterLast('/') in texts
            }
            if (gone) wanted[k] = ""
        }
        val out = wanted.filterKeys { k -> !hand(k) && !(moved && (k in schedule || occurrence(k) != null)) && occurrence(k) !in touched }
        val kept = out.size < wanted.size
        if (out.isEmpty() || !legacy) return out to kept
        return old.fields.keys.filter { it !in special && !hand(it) }.associateWith { old[it] } + out to kept
    }

    /** Uguali per chi legge, anche se telefono e file li scrivono in modo diverso. */
    private fun same(key: String, a: String, b: String, recurring: Boolean): Boolean {
        if (a == b) return true
        val name = if (key.startsWith("R/")) key.split('/', limit = 3)[2] else key
        fun text(v: String) = Codec.lines(v).firstOrNull()?.let { Ics.unescape(it.value).trim() }.orEmpty()
        return when (name) {
            "TIME" -> {
                val x = When.parse(a); val y = When.parse(b)
                x != null && y != null && x.allDay == y.allDay && x.startAt(IcsTime.UTC) == y.startAt(IcsTime.UTC) && x.endAt(IcsTime.UTC) == y.endAt(IcsTime.UTC) &&
                    (x.zone == null) == (y.zone == null) && (!recurring || key != name || x.zone == y.zone)
            }
            "RRULE" -> Rule.parse(text(a))?.parts == Rule.parse(text(b))?.parts
            "ALARMS" -> triggers(a) == triggers(b)
            in texts -> text(a) == text(b)
            else -> false
        }
    }

    private fun triggers(v: String) = Codec.lines(v).filter { it.name == "TRIGGER" }.map { l -> IcsTime.duration(l.value)?.toString() ?: l.value }.toSet()

    private fun title(s: ItemState) = (Codec.lines(s["SUMMARY"]).firstOrNull() ?: s.fields.entries.firstOrNull { it.key.endsWith("/SUMMARY") }?.let { Codec.lines(it.value.primary).firstOrNull() })
        ?.let { Ics.unescape(it.value) }.orEmpty().ifBlank { "(Senza titolo)" }

    private fun sourceOf(s: ItemState): String? = Codec.lines(s[SOURCE]).firstOrNull()?.value ?: if (legacy(s)) signature(s, s[ItemState.CAL]) else null

    private fun signature(s: ItemState, calendar: String): String? {
        val w = When.parse(s["TIME"]) ?: return null
        val name = Codec.lines(s["SUMMARY"]).firstOrNull()?.let { Ics.unescape(it.value).trim() }.orEmpty()
        val freq = Codec.lines(s["RRULE"]).firstOrNull()?.let { Rule.parse(it.value)?.freq }
        return sha("$calendar|$name|${w.allDay}|${w.startAt(IcsTime.UTC)}|${w.endAt(IcsTime.UTC)}|$freq", 16)
    }

    // --- annullamento ---

    class Undone(val states: List<ItemState>, val removed: Int, val kept: Int)

    /**
     * [log]: per ogni evento importato, com'era prima (null se non c'era). Gli eventi che l'utente ha poi cambiato restano.
     * [next] dà un contatore nuovo di questo dispositivo.
     */
    fun undo(log: Map<String, ItemState?>, rows: Map<String, Row>, stamp: String, next: () -> Dot): Undone {
        val out = ArrayList<ItemState>()
        var removed = 0; var kept = 0
        for ((uid, before) in log) {
            val now = rows[uid]?.state ?: continue
            if (now.deleted) continue
            val hand = byHand(now, legacy(now))
            if (before == null || before.deleted) {
                if (now.fields.keys.any { it != ItemState.LM && hand(it) }) { kept++; continue }
                out += now.delete(next().let { Dot("u" + it.dev, it.n) }, stamp); removed++
            } else {
                val back = (now.fields.keys + before.fields.keys).filter { it != ItemState.DEL && now[it] != before[it] && !hand(it) }.associateWith { before[it] }
                if (back.isNotEmpty()) out += now.edit(next().let { Dot("g" + it.dev, it.n) }, back, force = true)
            }
        }
        return Undone(out, removed, kept)
    }

    /** Il calendario di un'importazione, identico su ogni telefono. */
    fun calendar(id: String, name: String, color: String, old: ItemState?): ItemState {
        val f = mapOf("P/X-WR-CALNAME" to "X-WR-CALNAME:${Ics.escape(name)}", "P/X-APPLE-CALENDAR-COLOR" to "X-APPLE-CALENDAR-COLOR:$color", ItemState.LM to "19700101T000000Z")
        val dev = "g" + sha("$id|$f", 12)
        if (old == null) return ItemState.new("cal:$id", Kind.CALENDAR, Dot(dev, 1), f)
        return old.edit(Dot(dev, (old.seen.map[dev] ?: 0) + 1), mapOf(ItemState.DEL to ""))
    }

    /** Destinazione per ogni calendario ([key], nome): stesso nome in due account, due calendari distinti. */
    fun targets(calendars: List<Pair<String, String>>, reserved: Set<String>): List<String> {
        val first = calendars.groupBy { CalendarInfo.slug(it.second) }.mapValues { (_, l) -> l.minOf { it.first } }
        return calendars.map { (key, name) -> CalendarInfo.slug(name).let { if (first[it] == key && it !in reserved) it else "$it-${sha(key, 4)}" } }
    }
}
