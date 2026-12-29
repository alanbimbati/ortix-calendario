package it.ortix.calendario.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Un valore DATE o DATE-TIME. [zone] null: tutto il giorno oppure orario "fluttuante" (vale il fuso del telefono). */
data class IcsTime(val local: LocalDateTime, val zone: ZoneId?, val allDay: Boolean) {
    fun line(name: String): Line = when {
        allDay -> Line(name, "VALUE=DATE", day(local.toLocalDate()))
        zone == null -> Line(name, "", stamp(local))
        zone == UTC -> Line(name, "", stamp(local) + "Z")
        else -> Line(name, "TZID=${zone.id}", stamp(local))
    }

    companion object {
        val UTC: ZoneId = ZoneId.of("UTC")
        private val dayFmt = DateTimeFormatter.BASIC_ISO_DATE
        private val stampFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

        fun day(d: LocalDate): String = dayFmt.format(d)
        fun stamp(t: LocalDateTime): String = stampFmt.format(t)
        fun utc(i: Instant): String = stamp(LocalDateTime.ofInstant(i, ZoneOffset.UTC)) + "Z"

        fun parse(l: Line): IcsTime? = runCatching {
            val v = l.value.trim()
            if (v.length == 8) IcsTime(LocalDate.parse(v, dayFmt).atStartOfDay(), null, true)
            else {
                val local = LocalDateTime.parse(v.removeSuffix("Z"), stampFmt)
                val zone = if (v.endsWith("Z")) UTC else l.param("TZID")?.let { Zones.iana(it) ?: UTC }
                IcsTime(local, zone, false)
            }
        }.getOrNull()

        /** Durata iCalendar in secondi: -PT15M, P1D, P1W, PT1H30M. */
        fun duration(s: String): Long? {
            val m = Regex("([+-]?)P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?").matchEntire(s.trim()) ?: return null
            fun g(i: Int) = m.groupValues[i].toLongOrNull() ?: 0
            val sec = g(2) * 604800 + g(3) * 86400 + g(4) * 3600 + g(5) * 60 + g(6)
            return if (m.groupValues[1] == "-") -sec else sec
        }
    }
}

/** Riconduce i fusi dei file esterni (Outlook, vecchi client) a nomi IANA. */
class Zones(cal: Component) {
    private val map = cal.children.filter { it.name == "VTIMEZONE" }.mapNotNull { z ->
        val id = z.first("TZID")?.value ?: return@mapNotNull null
        val known = iana(id) ?: z.first("X-LIC-LOCATION")?.value?.let(::iana)
        val offset = z.children.firstOrNull { it.name == "STANDARD" }?.first("TZOFFSETTO")?.value
        id to (known ?: offset?.let { runCatching { ZoneOffset.of(it.take(5)) }.getOrNull() } ?: IcsTime.UTC)
    }.toMap()

    fun normalize(c: Component) {
        c.lines.replaceAll { l ->
            val id = l.param("TZID") ?: return@replaceAll l
            l.withParam("TZID", (map[id] ?: iana(id) ?: IcsTime.UTC).id)
        }
    }

    companion object {
        private val windows = mapOf(
            "W. Europe Standard Time" to "Europe/Berlin", "Central Europe Standard Time" to "Europe/Budapest",
            "Romance Standard Time" to "Europe/Paris", "Central European Standard Time" to "Europe/Warsaw",
            "GMT Standard Time" to "Europe/London", "Greenwich Standard Time" to "Atlantic/Reykjavik",
            "E. Europe Standard Time" to "Europe/Chisinau", "GTB Standard Time" to "Europe/Bucharest",
            "FLE Standard Time" to "Europe/Kiev", "Russian Standard Time" to "Europe/Moscow",
            "Turkey Standard Time" to "Europe/Istanbul", "Eastern Standard Time" to "America/New_York",
            "Central Standard Time" to "America/Chicago", "Mountain Standard Time" to "America/Denver",
            "Pacific Standard Time" to "America/Los_Angeles", "Tokyo Standard Time" to "Asia/Tokyo",
            "China Standard Time" to "Asia/Shanghai", "India Standard Time" to "Asia/Kolkata",
            "Arabian Standard Time" to "Asia/Dubai", "AUS Eastern Standard Time" to "Australia/Sydney",
            "E. South America Standard Time" to "America/Sao_Paulo", "SA Pacific Standard Time" to "America/Bogota",
        )

        fun iana(id: String): ZoneId? {
            windows[id]?.let { return ZoneId.of(it) }
            val parts = id.trim('/').split('/')
            for (from in parts.indices) {
                runCatching { return ZoneId.of(parts.drop(from).joinToString("/")) }
            }
            return null
        }
    }
}

/** Quando si svolge un evento. Per "tutto il giorno" la fine è la mezzanotte del giorno dopo l'ultimo. */
data class When(
    val start: LocalDateTime,
    val end: LocalDateTime,
    val zone: ZoneId?,
    val allDay: Boolean,
    val endZone: ZoneId? = zone,
) {
    fun startAt(device: ZoneId): Instant = start.atZone(zone ?: device).toInstant()
    fun endAt(device: ZoneId): Instant =
        if (allDay) end.atZone(device).toInstant()
        else maxOf(startAt(device), end.atZone(endZone ?: device).toInstant())

    val days: Long get() = Duration.between(start, end).toDays()

    /** Lo stesso evento con un altro inizio. A orario: stessa durata effettiva, anche attraverso l'ora legale (RFC 5545). */
    fun movedTo(newStart: LocalDateTime): When {
        if (allDay) return copy(start = newStart, end = newStart.plusDays(days.coerceAtLeast(1)))
        val z = zone ?: ZoneOffset.UTC
        val ez = endZone ?: ZoneOffset.UTC
        val length = Duration.between(start.atZone(z), end.atZone(ez))
        val s = newStart.atZone(z)
        return copy(start = s.toLocalDateTime(), end = s.plus(length).withZoneSameInstant(ez).toLocalDateTime())
    }

    fun toField(kind: Kind, recurring: Boolean): String {
        val s = IcsTime(start, zone, allDay)
        if (kind == Kind.TASK) return (listOfNotNull(if (recurring) s.line("DTSTART") else null) + s.line("DUE")).joinToString("\n")
        return s.line("DTSTART").toString() + "\n" + IcsTime(end, endZone, allDay).line("DTEND")
    }

    companion object {
        fun allDay(from: LocalDate, days: Long = 1) = When(from.atStartOfDay(), from.plusDays(days).atStartOfDay(), null, true)

        fun parse(field: String): When? {
            val lines = Codec.lines(field)
            fun t(n: String) = lines.firstOrNull { it.name == n }?.let(IcsTime::parse)
            val s = t("DTSTART") ?: t("DUE") ?: return null
            val due = lines.any { it.name == "DUE" }
            val e = if (due) null else t("DTEND")
            if (s.allDay) {
                val byDuration = lines.firstOrNull { it.name == "DURATION" }?.let { IcsTime.duration(it.value) }?.div(86400)
                val end = e?.local ?: s.local.plusDays(byDuration ?: 1)
                return When(s.local, if (end > s.local) end else s.local.plusDays(1), null, true)
            }
            if (e != null) return When(s.local, e.local, s.zone, false, e.zone)
            val seconds = lines.firstOrNull { it.name == "DURATION" }?.let { IcsTime.duration(it.value) } ?: 0
            return When(s.local, s.local, s.zone, false).let { w ->
                val end = s.local.atZone(s.zone ?: ZoneOffset.UTC).plusSeconds(seconds)
                w.copy(end = end.toLocalDateTime())
            }
        }
    }
}
