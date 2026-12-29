package it.ortix.calendario.core

import java.security.MessageDigest
import java.util.Base64
import java.util.SortedMap
import java.util.TreeMap

/** Una scrittura: chi l'ha fatta e il suo contatore. Mai un orario: gli orologi possono essere sbagliati. */
data class Dot(val dev: String, val n: Long) : Comparable<Dot> {
    override fun compareTo(other: Dot) = compareValuesBy(this, other, Dot::n, Dot::dev)
    override fun toString() = "$dev.$n"

    /** Scritto da un'importazione: cede sempre a ciò che ha scritto una persona. */
    val imported: Boolean get() = dev.startsWith("g")

    /** Eliminato annullando un'importazione, non a mano. */
    val undone: Boolean get() = dev.startsWith("u")

    companion object {
        fun parse(s: String): Dot? {
            val n = s.substringAfterLast('.', "").toLongOrNull() ?: return null
            return Dot(s.substringBeforeLast('.'), n)
        }
    }
}

/** Vettore di versioni: per ogni dispositivo, l'ultima scrittura già vista. */
data class Seen(val map: Map<String, Long> = emptyMap()) {
    operator fun contains(d: Dot) = (map[d.dev] ?: 0) >= d.n
    operator fun plus(d: Dot) = if (d in this) this else Seen(map + (d.dev to d.n))
    operator fun plus(o: Seen): Seen {
        val m = HashMap(map)
        o.map.forEach { (k, v) -> m[k] = maxOf(m[k] ?: 0, v) }
        return Seen(m)
    }
    override fun toString() = map.toSortedMap().entries.joinToString(";") { "${it.key}=${it.value}" }

    companion object {
        fun parse(s: String) = Seen(s.split(';').mapNotNull { p ->
            p.substringAfter('=', "").toLongOrNull()?.let { p.substringBefore('=') to it }
        }.toMap())
    }
}

/**
 * Un campo con tutte le scritture non ancora superate. Di solito è una sola; se due dispositivi hanno scritto
 * senza vedersi sono due, e se i valori sono diversi è un conflitto.
 */
data class Field(val writes: Map<Dot, String>) {
    /** Due telefoni che importano per conto loro non aprono conflitti: vale la scrittura a mano, o l'importazione più recente. */
    private val strong: Map<Dot, String> get() =
        if (writes.size < 2 || writes.keys.none { it.imported }) writes
        else writes.filterKeys { !it.imported }.ifEmpty { writes.maxBy { it.key }.let { mapOf(it.key to it.value) } }

    val values: List<String> get() = strong.entries.sortedByDescending { it.key }.map { it.value }.distinct()

    /** Valore mostrato finché l'utente non sceglie: identico su ogni dispositivo. */
    val primary: String get() = values.let { v -> v.firstOrNull { it.isNotEmpty() } ?: v.first() }
    val conflict: Boolean get() = writes.size > 1 && values.size > 1
}

enum class Kind { EVENT, TASK, CALENDAR }

/**
 * Lo stato di un elemento. Chiavi dei campi:
 * SUMMARY, LOCATION, DESCRIPTION, TIME, RRULE, STATUS, ALARMS, P/<PROPRIETÀ>, EX/<giorno> (occorrenza eliminata),
 * R/<giorno>/<campo> (occorrenza modificata), CAL (calendario), DEL (eliminazione), LM (ultima modifica, solo informativa).
 */
data class ItemState(
    val uid: String,
    val kind: Kind,
    val seen: Seen,
    val fields: SortedMap<String, Field>,
) {
    operator fun get(key: String): String = when (key) {
        DEL -> deletion?.toString() ?: ""
        LM -> fields[LM]?.writes?.values?.max() ?: ""
        else -> fields[key]?.primary ?: ""
    }

    /** Cosa aveva visto chi ha eliminato; null se non eliminato (o se qualcuno ha ripristinato). */
    private val deletion: Seen?
        get() {
            val v = fields[DEL]?.values ?: return null
            if (v.any { it.isEmpty() }) return null
            return v.map(Seen::parse).reduce(Seen::plus)
        }

    private val unseenByDeletion: Boolean
        get() {
            val d = deletion ?: return false
            return fields.any { (k, f) -> k != DEL && k != LM && f.writes.keys.any { it !in d && !it.imported } }
        }

    val deleted: Boolean get() = deletion != null && !unseenByDeletion

    /** Eliminato su un dispositivo e modificato su un altro: resta visibile e si chiede. */
    val deleteConflict: Boolean get() = deletion != null && unseenByDeletion

    val conflicts: List<String> get() = fields.filter { (k, f) -> k != DEL && k != LM && f.conflict }.keys.toList()

    /** Scrive i campi che cambiano davvero. Un campo in conflitto è risolto solo se [force] o se il valore è nuovo. */
    fun edit(dot: Dot, changes: Map<String, String>, force: Boolean = false): ItemState {
        val real = changes.filter { (k, v) -> force || k == DEL || this[k] != v }
        if (real.isEmpty()) return this
        val f = TreeMap(fields)
        real.forEach { (k, v) -> f[k] = Field(mapOf(dot to v)) }
        return copy(seen = seen + dot, fields = f)
    }

    fun delete(dot: Dot, stamp: String) = edit(dot, mapOf(DEL to seen.toString(), LM to stamp))
    fun restore(dot: Dot, stamp: String) = edit(dot, mapOf(DEL to "", LM to stamp))

    /** Unione: commutativa, associativa e idempotente. */
    fun join(o: ItemState): ItemState {
        require(uid == o.uid)
        if (this == o) return this
        val f = TreeMap<String, Field>()
        for (k in fields.keys + o.fields.keys) {
            val a = fields[k]?.writes ?: emptyMap()
            val b = o.fields[k]?.writes ?: emptyMap()
            val alive = HashMap<Dot, String>()
            a.forEach { (d, v) -> if (d in b || d !in o.seen) alive[d] = v }
            b.forEach { (d, v) ->
                if (d in a || d !in seen) alive.merge(d, v) { x, y -> maxOf(x, y) }
            }
            if (alive.isNotEmpty()) f[k] = Field(alive)
        }
        return ItemState(uid, minOf(kind, o.kind), seen + o.seen, f)
    }

    companion object {
        const val CAL = "CAL"
        const val DEL = "DEL"
        const val LM = "LM"

        fun new(uid: String, kind: Kind, dot: Dot, values: Map<String, String>) =
            ItemState(uid, kind, Seen() + dot, TreeMap(values.filterValues { it.isNotEmpty() }.mapValues { Field(mapOf(dot to it.value)) }))
    }
}

fun sha(s: String, len: Int = 8): String = sha(s.toByteArray(), len)
fun sha(b: ByteArray, len: Int): String =
    MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }.take(len)

/** Da e verso il testo .ics. Lo stesso stato produce sempre gli stessi byte. */
object Codec {
    private const val EPOCH = "19700101T000000Z"
    private val timeProps = setOf("DTSTART", "DTEND", "DURATION", "DUE")
    private val statusProps = setOf("STATUS", "COMPLETED", "PERCENT-COMPLETE")
    private val plain = setOf("SUMMARY", "LOCATION", "DESCRIPTION", "RRULE")
    private val skipped = setOf("UID", "RECURRENCE-ID", "DTSTAMP", "LAST-MODIFIED", "SEQUENCE", "EXDATE")

    private fun keyOf(name: String) = when (name) {
        in plain -> name
        in timeProps -> "TIME"
        in statusProps -> "STATUS"
        else -> "P/$name"
    }

    fun lines(value: String): List<Line> = if (value.isEmpty()) emptyList() else value.split('\n').mapNotNull(Line::parse)

    // --- scrittura ---

    fun encode(s: ItemState): String {
        val out = ArrayList<Line>()
        out += Line("BEGIN", "", "VCALENDAR")
        out += Line("VERSION", "", "2.0")
        out += Line("PRODID", "", "-//Ortix Calendario//IT")
        out += Line("X-ORTIX-UID", "", s.uid)
        out += Line("X-ORTIX-KIND", "", s.kind.name)
        out += Line("X-ORTIX-SEEN", "", s.seen.toString())
        out += Line("X-ORTIX-META", "", s.fields.entries.joinToString(",") { (k, f) ->
            val v = shown(k, f)
            "$k=${f.writes.filterValues { it == v }.keys.sorted().joinToString("+")}:${sha(v)}"
        })
        for ((k, f) in s.fields) {
            val v = shown(k, f)
            f.writes.filterValues { it != v }.toSortedMap().forEach { (d, alt) ->
                out += Line("X-ORTIX-ALT", "K=\"$k\";D=\"$d\"", Base64.getEncoder().encodeToString(alt.toByteArray()))
            }
        }
        for (k in listOf(ItemState.CAL, ItemState.DEL, ItemState.LM)) {
            s.fields[k]?.let { out += Line("X-ORTIX-$k", "", shown(k, it)) }
        }
        out += body(s)
        out += Line("END", "", "VCALENDAR")
        return Ics.write(out)
    }

    /** Il valore messo "in chiaro" nel file; gli altri vanno in X-ORTIX-ALT. */
    private fun shown(k: String, f: Field) = if (k == ItemState.DEL || k == ItemState.LM) f.writes.values.max() else f.primary

    /** Solo i componenti standard, senza metadati: usato anche dall'esportazione. */
    fun body(s: ItemState): List<Line> {
        if (s.kind == Kind.CALENDAR) return s.fields.filterKeys { it.startsWith("P/") }.values.flatMap { lines(it.primary) }
        val name = if (s.kind == Kind.TASK) "VTODO" else "VEVENT"
        val stamp = s[ItemState.LM].ifEmpty { EPOCH }
        val time = lines(s["TIME"])
        val start = time.firstOrNull { it.name == "DTSTART" } ?: time.firstOrNull { it.name == "DUE" }
        val out = ArrayList<Line>()
        val main = s.fields.filterKeys { !it.startsWith("R/") && !it.startsWith("EX/") && it !in special }
        if (main.values.any { it.primary.isNotEmpty() }) {
            val ex = s.fields.filter { (k, f) -> k.startsWith("EX/") && f.primary.isNotEmpty() }.keys
                .map { recurrenceLine("EXDATE", it.removePrefix("EX/"), start) }
            out += component(name, s.uid, stamp, ex, main.mapValues { it.value.primary })
        }
        s.fields.filterKeys { it.startsWith("R/") }.entries.groupBy { it.key.split('/')[1] }.forEach { (day, entries) ->
            val f = entries.associate { it.key.split('/', limit = 3)[2] to it.value.primary }
            if (f.values.any { it.isNotEmpty() }) {
                val rid = f["RID"]?.ifEmpty { null }?.let(Line::parse) ?: recurrenceLine("RECURRENCE-ID", day, start)
                out += component(name, s.uid, stamp, listOf(rid), f - "RID")
            }
        }
        return out
    }

    private val special = setOf(ItemState.CAL, ItemState.DEL, ItemState.LM)

    private fun component(name: String, uid: String, stamp: String, extra: List<Line>, f: Map<String, String>) = buildList {
        add(Line("BEGIN", "", name))
        add(Line("UID", "", uid))
        add(Line("DTSTAMP", "", stamp))
        addAll(extra)
        f.toSortedMap().forEach { (k, v) -> if (k != "ALARMS") addAll(lines(v)) }
        addAll(lines(f["ALARMS"] ?: ""))
        add(Line("END", "", name))
    }

    /** [day] è `yyyyMMdd` (basta il giorno: una serie non oraria ha un'occorrenza al giorno) o `yyyyMMddTHHmmss`. */
    private fun recurrenceLine(prop: String, day: String, start: Line?): Line {
        val v = start?.value ?: return Line(prop, "VALUE=DATE", day.take(8))
        if (v.length == 8) return Line(prop, "VALUE=DATE", day.take(8))
        val value = (if (day.length > 8) day else day + v.substring(8, 15)) + if (v.endsWith("Z")) "Z" else ""
        return Line(prop, "", value).withParam("TZID", start.param("TZID"))
    }

    // --- lettura ---

    /** Legge un file della cartella. Null se contiene più elementi diversi (va importato dal menu, non sincronizzato). */
    fun decode(text: String): ItemState? {
        val cal = Ics.parse(text).singleOrNull() ?: return null
        val kindLine = cal.first("X-ORTIX-KIND")
        val uid = cal.first("X-ORTIX-UID")?.value
        if (kindLine == null || uid == null) return foreign(cal).singleOrNull()
        val kind = runCatching { Kind.valueOf(kindLine.value) }.getOrNull() ?: return null

        val raw = TreeMap<String, String>()
        if (kind == Kind.CALENDAR) {
            cal.lines.filter { !it.name.startsWith("X-ORTIX-") && it.name != "VERSION" && it.name != "PRODID" }
                .groupBy { "P/${it.name}" }.forEach { (k, v) -> raw[k] = v.joinToString("\n") }
        } else raw += extract(cal.children.filter { it.name == "VEVENT" || it.name == "VTODO" })
        special.forEach { k -> cal.first("X-ORTIX-$k")?.let { raw[k] = it.value } }

        val alts = cal.lines.filter { it.name == "X-ORTIX-ALT" }.mapNotNull { l ->
            val d = l.param("D")?.let(Dot::parse) ?: return@mapNotNull null
            Triple(l.param("K") ?: return@mapNotNull null, d,
                runCatching { String(Base64.getDecoder().decode(l.value)) }.getOrNull() ?: return@mapNotNull null)
        }.groupBy { it.first }

        var seen = Seen.parse(cal.first("X-ORTIX-SEEN")?.value ?: "")
        val fields = TreeMap<String, Field>()
        val changed = TreeMap<String, String>()
        for (entry in (cal.first("X-ORTIX-META")?.value ?: "").split(',')) {
            val k = entry.substringBefore('=', "")
            if (k.isEmpty()) continue
            val rest = entry.substringAfter('=')
            val value = raw.remove(k) ?: ""
            if (sha(value) == rest.substringAfterLast(':')) {
                val writes = rest.substringBeforeLast(':').split('+').mapNotNull(Dot::parse).associateWith { value } +
                    (alts[k]?.associate { it.second to it.third } ?: emptyMap())
                if (writes.isNotEmpty()) { fields[k] = Field(writes); continue }
            }
            changed[k] = value
        }
        changed += raw
        if (changed.isNotEmpty()) {
            // Un altro programma ha toccato il file: nuova scrittura, con lo stesso nome su ogni dispositivo.
            val dot = Dot("x" + sha("$seen|$changed", 12), 1)
            changed.forEach { (k, v) -> fields[k] = Field(mapOf(dot to v)) }
            seen += dot
        }
        return ItemState(uid, kind, seen, fields)
    }

    /** Un .ics qualunque: un elemento per UID. Lo stesso file dà lo stesso risultato ovunque. */
    fun foreign(cal: Component): List<ItemState> {
        val zones = Zones(cal)
        val items = cal.children.filter { it.name == "VEVENT" || it.name == "VTODO" }
        items.forEach { zones.normalize(it) }
        return items.groupBy { c -> c.first("UID")?.value?.trim()?.ifEmpty { null } ?: ("senza-uid-" + sha(c.flatten().joinToString("\n"), 24)) }
            .map { (uid, comps) ->
                val raw = extract(comps)
                raw[ItemState.LM] = comps.mapNotNull { (it.first("LAST-MODIFIED") ?: it.first("DTSTAMP"))?.value }.maxOrNull() ?: EPOCH
                val kind = if (comps.all { it.name == "VTODO" }) Kind.TASK else Kind.EVENT
                ItemState.new(uid, kind, Dot("x" + sha("$uid|$raw", 12), 1), raw)
            }
    }

    private fun extract(comps: List<Component>): TreeMap<String, String> {
        val out = TreeMap<String, String>()
        val master = comps.firstOrNull { it.first("RECURRENCE-ID") == null }
        val start = master?.let { it.first("DTSTART") ?: it.first("DUE") }
        val hourly = Regex("FREQ=(HOURLY|MINUTELY|SECONDLY)|BYHOUR|BYMINUTE|BYSECOND")
            .containsMatchIn(master?.first("RRULE")?.value ?: "")
        fun fieldsOf(c: Component, prefix: String) {
            c.lines.filter { it.name !in skipped }.groupBy { keyOf(it.name) }
                .forEach { (k, v) -> out[prefix + k] = v.joinToString("\n") }
            if (c.children.isNotEmpty()) out[prefix + "ALARMS"] = c.children.flatMap { it.flatten() }.joinToString("\n")
        }
        if (master != null) {
            fieldsOf(master, "")
            master.lines.filter { it.name == "EXDATE" }.forEach { l ->
                l.value.split(',').forEach { v -> recurrenceKey(l.copy(value = v.trim()), start, hourly)?.let { out["EX/$it"] = "1" } }
            }
        }
        comps.filter { it !== master }.forEach { c ->
            val rid = c.first("RECURRENCE-ID") ?: return@forEach
            val key = recurrenceKey(rid, start ?: rid, hourly) ?: return@forEach
            fieldsOf(c, "R/$key/")
            if (master == null) out["R/$key/RID"] = rid.toString()
        }
        return out
    }

    /** Porta EXDATE/RECURRENCE-ID nel fuso della serie e ne prende il giorno. */
    private fun recurrenceKey(l: Line, start: Line?, hourly: Boolean): String? {
        val t = IcsTime.parse(l) ?: return null
        val zone = start?.let(IcsTime::parse)?.zone
        val local = if (t.zone != null && zone != null && t.zone != zone) t.local.atZone(t.zone).withZoneSameInstant(zone).toLocalDateTime() else t.local
        return if (hourly) IcsTime.stamp(local) else IcsTime.day(local.toLocalDate())
    }
}
