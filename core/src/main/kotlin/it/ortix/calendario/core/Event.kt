package it.ortix.calendario.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Minuti rispetto all'inizio: negativo = prima. Per "tutto il giorno" si parte dalla mezzanotte. */
data class Alarm(val offset: Int, val fromEnd: Boolean = false, val at: Instant? = null)

data class Attachment(val name: String, val target: String) {
    /** Copiato nella cartella `_allegati`, quindi disponibile su tutti i dispositivi. */
    val local: Boolean get() = target.startsWith("_allegati/")
}

/** I dati di un evento (o di una sua occorrenza) come li vede l'interfaccia e come li modifica l'editor. */
data class Draft(
    val kind: Kind = Kind.EVENT,
    val birthday: Boolean = false,
    val title: String = "",
    val calendar: String = "",
    val time: When,
    val rule: Rule? = null,
    val alarms: List<Alarm> = emptyList(),
    val location: String = "",
    val description: String = "",
    val color: String = "",
    val done: Boolean = false,
    val attachments: List<Attachment> = emptyList(),
    val attendees: List<String> = emptyList(),
) {
    /** I campi del file. L'editor salva solo quelli diversi tra prima e dopo: così le unioni restano possibili. */
    fun toFields(): Map<String, String> = linkedMapOf(
        "SUMMARY" to text("SUMMARY", title),
        "LOCATION" to text("LOCATION", location),
        "DESCRIPTION" to text("DESCRIPTION", description),
        "TIME" to time.toField(kind, rule != null),
        "RRULE" to (rule?.let { "RRULE:$it" } ?: ""),
        "STATUS" to if (kind == Kind.TASK) (if (done) "STATUS:COMPLETED\nPERCENT-COMPLETE:100" else "STATUS:NEEDS-ACTION") else "",
        "ALARMS" to alarms.sortedBy { it.offset }.joinToString("\n") { a ->
            val trigger = if (a.at != null) "TRIGGER;VALUE=DATE-TIME:${IcsTime.utc(a.at)}"
            else "TRIGGER${if (a.fromEnd) ";RELATED=END" else ""}:${if (a.offset < 0) "-" else ""}PT${kotlin.math.abs(a.offset)}M"
            "BEGIN:VALARM\nACTION:DISPLAY\nDESCRIPTION:Promemoria\n$trigger\nEND:VALARM"
        },
        "P/COLOR" to if (color.isEmpty()) "" else "COLOR:$color",
        "P/X-ORTIX-TYPE" to if (birthday) "X-ORTIX-TYPE:BIRTHDAY" else "",
        "P/ATTACH" to attachments.joinToString("\n") { Line("ATTACH", "", it.target).withParam("FILENAME", it.name.replace("\"", "'")).toString() },
        ItemState.CAL to calendar,
    )

    private fun text(name: String, v: String) = if (v.isEmpty()) "" else "$name:${Ics.escape(v)}"
}

/** Una voce da disegnare. [key] identifica l'occorrenza nella serie; null se l'evento non si ripete. */
data class Occurrence(
    val event: Event,
    val key: String?,
    val data: Draft,
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val slot: LocalDateTime,
) {
    val allDay get() = data.time.allDay
    val firstDay: LocalDate get() = start.toLocalDate()
    val lastDay: LocalDate get() = if (end > start) end.minusNanos(1).toLocalDate() else firstDay

    /** Va nella fascia in alto: tutto il giorno oppure almeno 24 ore. */
    val banner get() = allDay || java.time.Duration.between(start, end).toHours() >= 24
}

class Event(val state: ItemState) {
    val uid get() = state.uid
    val calendar: String = state[ItemState.CAL]
    val master: Draft? = draft("", null)
    val rule: Rule? = master?.rule
    private val extraDates: List<LocalDateTime> = Codec.lines(state["P/RDATE"]).flatMap { l ->
        l.value.split(',').mapNotNull { v -> IcsTime.parse(l.copy(value = v.substringBefore('/')))?.local }
    }
    val excluded: Set<String> = state.fields.filter { it.key.startsWith("EX/") && it.value.primary.isNotEmpty() }.keys.map { it.drop(3) }.toSet()
    val overrides: Map<String, Draft> = state.fields.keys.filter { it.startsWith("R/") }.map { it.split('/')[1] }.distinct()
        .filter { k -> state.fields.any { (f, v) -> f.startsWith("R/$k/") && !f.endsWith("/RID") && v.primary.isNotEmpty() } }
        .mapNotNull { k -> draft("R/$k/", k)?.let { k to it } }.toMap()
    val recurring get() = rule != null || extraDates.isNotEmpty() || overrides.isNotEmpty()

    /** Occorrenze eliminate su un dispositivo e modificate su un altro: restano visibili. */
    val excludedButEdited: Set<String> get() = overrides.keys.filter { it in excluded }.toSet()
    val needsChoice get() = state.conflicts.isNotEmpty() || state.deleteConflict || excludedButEdited.isNotEmpty()

    fun keyOf(slot: LocalDateTime) = if (rule?.hourly == true) IcsTime.stamp(slot) else IcsTime.day(slot.toLocalDate())
    fun slotOf(key: String): LocalDateTime? {
        val t = IcsTime.parse(Line("X", "", key))?.local ?: return null
        return if (key.length == 8 && master != null) t.toLocalDate().atTime(master.time.start.toLocalTime()) else t
    }

    private fun draft(prefix: String, key: String?): Draft? {
        fun raw(k: String) = state[prefix + k]
        fun text(k: String) = Codec.lines(raw(k)).firstOrNull()?.let { Ics.unescape(it.value) } ?: ""
        val base = if (key == null) null else master
        val time = When.parse(raw("TIME")) ?: when {
            base == null -> return null
            else -> base.time.movedTo(slotOf(key!!) ?: return null)
        }
        // Occorrenza rimasta a metà dopo un'eliminazione concorrente: i campi mancanti vengono dalla serie.
        val partial = key != null && raw("TIME").isEmpty()
        return Draft(
            kind = state.kind,
            birthday = (raw("P/X-ORTIX-TYPE").ifEmpty { state["P/X-ORTIX-TYPE"] }).endsWith("BIRTHDAY"),
            title = text("SUMMARY").ifEmpty { if (partial) base!!.title else "" },
            calendar = state[ItemState.CAL],
            time = time,
            rule = if (key == null) Codec.lines(raw("RRULE")).firstOrNull()?.let { Rule.parse(it.value) } else null,
            alarms = if (partial && raw("ALARMS").isEmpty()) base!!.alarms else alarms(raw("ALARMS")),
            location = text("LOCATION").ifEmpty { if (partial) base!!.location else "" },
            description = text("DESCRIPTION").ifEmpty { if (partial) base!!.description else "" },
            color = Codec.lines(raw("P/COLOR")).firstOrNull()?.value?.lowercase() ?: "",
            done = Codec.lines(raw("STATUS")).any { it.name == "STATUS" && it.value.equals("COMPLETED", true) || it.name == "COMPLETED" },
            attachments = Codec.lines(raw("P/ATTACH")).filter { it.param("VALUE") != "BINARY" }.map {
                Attachment(it.param("FILENAME") ?: it.param("X-FILENAME") ?: it.value.substringAfterLast('/'), it.value)
            },
            attendees = Codec.lines(raw("P/ATTENDEE")).map { l ->
                l.param("CN") ?: l.value.removePrefix("mailto:").removePrefix("MAILTO:")
            },
        )
    }

    private fun alarms(field: String): List<Alarm> = Codec.lines(field).filter { it.name == "TRIGGER" }.mapNotNull { l ->
        if (l.value.firstOrNull()?.isDigit() == true) IcsTime.parse(l)?.let { Alarm(0, at = it.local.atZone(it.zone ?: IcsTime.UTC).toInstant()) }
        else IcsTime.duration(l.value)?.let { Alarm(Math.floorDiv(it, 60L).toInt(), l.param("RELATED").equals("END", true)) }
    }

    private fun occurrence(key: String?, d: Draft, slot: LocalDateTime, device: ZoneId) =
        Occurrence(this, key, d, d.time.startAt(device).atZone(device), d.time.endAt(device).atZone(device), slot)

    /** Tutto ciò che tocca l'intervallo [from, to). */
    fun between(from: Instant, to: Instant, device: ZoneId): List<Occurrence> {
        val out = ArrayList<Occurrence>()
        fun add(o: Occurrence) {
            val s = o.start.toInstant()
            val e = o.end.toInstant()
            if (s < to && (e > from || (e == s && s >= from))) out += o
        }
        if (master != null) {
            if (rule == null && extraDates.isEmpty()) {
                add(occurrence(if (overrides.isEmpty()) null else keyOf(master.time.start), master, master.time.start, device))
            } else {
                val z = master.time.zone ?: device
                val length = java.time.Duration.between(master.time.startAt(device), master.time.endAt(device))
                val lo = from.minus(length).atZone(z).toLocalDateTime().minusDays(1)
                val hi = to.atZone(z).toLocalDateTime().plusDays(1)
                val base = if (rule != null) Recurrence.starts(master.time, rule, lo, hi) else sequenceOf(master.time.start)
                (base + extraDates.asSequence().filter { it in lo..hi }).distinct().forEach { s ->
                    val k = keyOf(s)
                    if (k !in excluded && k !in overrides) add(occurrence(k, master.copy(time = master.time.movedTo(s)), s, device))
                }
            }
        }
        overrides.forEach { (k, d) -> slotOf(k)?.let { add(occurrence(k, d, it, device)) } }
        return out
    }

    fun occurrence(key: String?, device: ZoneId): Occurrence? {
        if (key == null) return master?.let { occurrence(null, it, it.time.start, device) }
        val slot = slotOf(key) ?: return null
        overrides[key]?.let { return occurrence(key, it, slot, device) }
        val m = master ?: return null
        return occurrence(key, m.copy(time = m.time.movedTo(slot)), slot, device)
    }
}

data class Reminder(val occurrence: Occurrence, val at: Instant)

object Reminders {
    /** Promemoria con orario in (after, until], in ordine. */
    fun between(events: Collection<Event>, after: Instant, until: Instant, device: ZoneId): List<Reminder> {
        val out = ArrayList<Reminder>()
        for (e in events) {
            val all = (listOfNotNull(e.master) + e.overrides.values).flatMap { it.alarms }
            if (all.isEmpty()) continue
            val early = all.minOf { it.offset }.coerceAtMost(0)
            val late = all.maxOf { it.offset }.coerceAtLeast(0)
            val absolute = all.any { it.at != null }
            val lo = after.minusSeconds(late * 60L + 86400)
            val hi = until.plusSeconds(-early * 60L + 86400)
            val list = if (absolute) listOfNotNull(e.occurrence(null, device)) + e.between(lo, hi, device) else e.between(lo, hi, device)
            for (o in list.distinctBy { it.key to it.start }) {
                if (o.data.kind == Kind.TASK && o.data.done) continue
                o.data.alarms.forEach { a ->
                    val at = a.at ?: (if (a.fromEnd) o.end else o.start).let { base ->
                        if (o.allDay) base.toLocalDateTime().plusMinutes(a.offset.toLong()).atZone(device).toInstant()
                        else base.toInstant().plusSeconds(a.offset * 60L)
                    }
                    if (at > after && at <= until) out += Reminder(o, at)
                }
            }
        }
        return out.distinctBy { Triple(it.occurrence.event.uid, it.occurrence.start, it.at) }.sortedBy { it.at }
    }
}
