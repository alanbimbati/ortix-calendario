package it.ortix.calendario.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Una riga dell'archivio calendari di Android, con i nomi e le stranezze di CalendarContract. */
data class PhoneEvent(
    val id: Long,
    val syncId: String? = null,
    val uid: String? = null,
    val title: String = "",
    val description: String = "",
    val location: String = "",
    val start: Long,
    val end: Long? = null,
    val duration: String? = null,
    val allDay: Boolean = false,
    val zone: String? = null,
    val rrule: String? = null,
    val exrule: String? = null,
    val rdate: String? = null,
    val exdate: String? = null,
    val color: String? = null,
    val cancelled: Boolean = false,
    /** Eccezione di una serie: la serie e l'orario previsto in origine. */
    val originalId: Long? = null,
    val originalSyncId: String? = null,
    val originalTime: Long? = null,
    val originalAllDay: Boolean = false,
    /** Minuti prima dell'inizio; negativi se dopo. */
    val reminders: List<Int> = emptyList(),
)

/** Traduce gli eventi del telefono in .ics, così l'importazione è la stessa dei file. */
object Phone {
    fun toIcs(calendar: String, events: List<PhoneEvent>, google: Boolean, device: ZoneId): String {
        val byId = events.associateBy { it.id }
        val bySync = events.filter { it.syncId != null }.associateBy { it.syncId }
        fun master(e: PhoneEvent) = (e.originalId?.let(byId::get) ?: e.originalSyncId?.let(bySync::get))?.takeIf { it !== e }
        val changes = events.filter { it.originalTime != null }.groupBy(::master)

        val out = arrayListOf(Line("BEGIN", "", "VCALENDAR"), Line("VERSION", "", "2.0"), Line("X-WR-CALNAME", "", Ics.escape(calendar)))
        for (e in events) {
            if (e.cancelled || master(e) != null && e.originalTime != null) continue
            if (e.originalTime != null && e.originalSyncId != null) {
                // La serie non è sul telefono: resta agganciata al suo identificativo, così il file esportato la completa.
                out += event(e, uid(e.copy(uid = null, syncId = e.originalSyncId), google), device, e.copy(allDay = e.originalAllDay), emptyList())
                continue
            }
            val own = changes[e].orEmpty()
            out += event(e, uid(e, google), device, null, own.filter { it.cancelled }.mapNotNull { it.originalTime })
            own.filter { !it.cancelled }.forEach { out += event(it, uid(e, google), device, e, emptyList()) }
        }
        out += Line("END", "", "VCALENDAR")
        return Ics.write(out)
    }

    /** Lo stesso identificativo che Google scrive nel file esportato: le due strade non creano doppioni. */
    private fun uid(e: PhoneEvent, google: Boolean): String = e.uid?.ifBlank { null }
        ?: e.syncId?.ifBlank { null }?.let { if (google && '@' !in it) "$it@google.com" else it }
        ?: "telefono-${e.id}"

    private fun zone(e: PhoneEvent, device: ZoneId): ZoneId = e.zone?.let(Zones::iana) ?: device

    private fun stamp(name: String, at: LocalDateTime, allDay: Boolean, zone: ZoneId): Line =
        IcsTime(at, if (zone == ZoneOffset.UTC) IcsTime.UTC else zone, allDay).line(name)

    /** I giorni interi sono scritti a mezzanotte UTC. */
    private fun local(ms: Long, allDay: Boolean, zone: ZoneId): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), if (allDay) ZoneOffset.UTC else zone)

    private fun event(e: PhoneEvent, uid: String, device: ZoneId, master: PhoneEvent?, skipped: List<Long>): List<Line> {
        val z = zone(e, device)
        val out = arrayListOf(Line("BEGIN", "", "VEVENT"), Line("UID", "", uid))
        val length = seconds(e.duration)
        val end = when {
            e.end != null && e.end >= e.start -> e.end
            length != null -> e.start + length * 1000
            else -> e.start
        }
        // Nell'ora che si ripete quando finisce l'ora legale l'orario locale non basta: quei singoli eventi si scrivono in UTC.
        val single = e.rrule.isNullOrBlank() && e.rdate.isNullOrBlank()
        val t = if (!e.allDay && single && listOf(e.start, end).any { local(it, false, z).atZone(z).toInstant().toEpochMilli() != it }) ZoneOffset.UTC else z
        out += stamp("DTSTART", local(e.start, e.allDay, t), e.allDay, t)
        out += stamp("DTEND", local(if (e.allDay) maxOf(end, e.start + DAY) else end, e.allDay, t), e.allDay, t)
        if (master != null) {
            val mz = zone(master, device)
            out += stamp("RECURRENCE-ID", local(e.originalTime!!, master.allDay, mz), master.allDay, mz)
        } else {
            // Più regole sono separate da a capo.
            e.rrule?.lines()?.filter { it.isNotBlank() }?.forEach { out += Line("RRULE", "", it.trim().removePrefix("RRULE:")) }
            e.exrule?.lines()?.filter { it.isNotBlank() }?.forEach { out += Line("EXRULE", "", it.trim().removePrefix("EXRULE:")) }
            dates(e.rdate, e.allDay, z).forEach { out += stamp("RDATE", it, e.allDay, z) }
            (dates(e.exdate, e.allDay, z) + skipped.map { local(it, e.allDay, z) }).distinct().forEach { out += stamp("EXDATE", it, e.allDay, z) }
        }
        fun text(name: String, v: String) { if (v.isNotBlank()) out += Line(name, "", Ics.escape(v)) }
        text("SUMMARY", e.title); text("DESCRIPTION", e.description); text("LOCATION", e.location)
        e.color?.let { out += Line("COLOR", "", it) }
        e.reminders.distinct().sorted().forEach {
            out += listOf(Line("BEGIN", "", "VALARM"), Line("ACTION", "", "DISPLAY"), Line("TRIGGER", "", "${if (it < 0) "" else "-"}PT${kotlin.math.abs(it)}M"), Line("END", "", "VALARM"))
        }
        out += Line("END", "", "VEVENT")
        return out
    }

    private const val DAY = 86_400_000L

    /** Android scrive anche "P3600S", senza la T richiesta dallo standard. */
    fun seconds(d: String?): Long? {
        val m = Regex("""P(?:(\d+)W)?(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""").matchEntire(d?.trim()?.removePrefix("+") ?: return null) ?: return null
        val n = m.groupValues.drop(1).map { it.toLongOrNull() ?: 0 }
        return n[0] * 604_800 + n[1] * 86_400 + n[2] * 3600 + n[3] * 60 + n[4]
    }

    /** "20260101T080000Z,…", oppure "Europe/Rome;20260101T090000,…"; una serie per riga. */
    private fun dates(field: String?, allDay: Boolean, zone: ZoneId): List<LocalDateTime> = field.orEmpty().lines().filter { it.isNotBlank() }.flatMap { l ->
        val from = l.substringBefore(';', "").removePrefix("TZID=").let(Zones::iana) ?: zone
        l.substringAfter(';').split(',').mapNotNull { v ->
            val s = v.trim()
            val t = runCatching {
                if (s.length < 15) LocalDateTime.of(java.time.LocalDate.parse(s, java.time.format.DateTimeFormatter.BASIC_ISO_DATE), java.time.LocalTime.MIN)
                else LocalDateTime.parse(s.take(15), java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
            }.getOrNull() ?: return@mapNotNull null
            if (allDay || s.length < 15) t else t.atZone(if (s.endsWith('Z')) ZoneOffset.UTC else from).withZoneSameInstant(zone).toLocalDateTime()
        }
    }
}
