package it.ortix.calendario.core

import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.TimeZone

val DAY_CODES = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
val DayOfWeek.code: String get() = DAY_CODES[value - 1]

/** Una RRULE come mappa ordinata, così le parti che non conosciamo restano al loro posto. */
data class Rule(val parts: Map<String, String>) {
    val freq get() = parts["FREQ"] ?: "DAILY"
    val interval get() = parts["INTERVAL"]?.toIntOrNull() ?: 1
    val count get() = parts["COUNT"]?.toIntOrNull()
    val byDay get() = parts["BYDAY"]?.split(',')?.filter { it.isNotEmpty() } ?: emptyList()
    val hourly get() = freq in setOf("HOURLY", "MINUTELY", "SECONDLY") || listOf("BYHOUR", "BYMINUTE", "BYSECOND").any { it in parts }

    fun with(key: String, value: String?): Rule = Rule(if (value == null) parts - key else parts + (key to value))
    fun endless() = with("COUNT", null).with("UNTIL", null)
    override fun toString() = parts.entries.joinToString(";") { "${it.key}=${it.value}" }

    /** Ultimo giorno (compreso) nel fuso dell'evento. */
    fun until(zone: ZoneId?): LocalDateTime? {
        val l = parts["UNTIL"] ?: return null
        val t = IcsTime.parse(Line("UNTIL", "", l)) ?: return null
        return when {
            t.allDay -> t.local.toLocalDate().atTime(23, 59, 59)
            t.zone != null && zone != null -> t.local.atZone(t.zone).withZoneSameInstant(zone).toLocalDateTime()
            else -> t.local
        }
    }

    fun withUntil(last: LocalDateTime, w: When): Rule = with("COUNT", null).with(
        "UNTIL",
        when {
            w.allDay -> IcsTime.day(last.toLocalDate())
            w.zone == null -> IcsTime.stamp(last)
            else -> IcsTime.utc(last.atZone(w.zone).toInstant())
        },
    )

    /** Adatta la regola quando tutta la serie si sposta di giorno (settimanale di lunedì → martedì, ecc.). */
    fun shifted(from: LocalDate, to: LocalDate): Rule {
        val delta = ChronoUnit.DAYS.between(from, to)
        if (delta == 0L) return this
        var r = this
        if (freq == "WEEKLY" && byDay.isNotEmpty()) r = r.with("BYDAY", byDay.mapNotNull { c ->
            DAY_CODES.indexOf(c).takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1).plus(delta) }
        }.sorted().joinToString(",") { it.code })
        if (freq == "MONTHLY" || freq == "YEARLY") {
            if (byDay.size == 1 && byDay[0].length > 2) r = r.with("BYDAY", nth(to, last = byDay[0].startsWith("-")))
            else if ("BYSETPOS" in parts && byDay.size == 1) r = r.with("BYDAY", to.dayOfWeek.code).with("BYSETPOS", if (parts["BYSETPOS"] == "-1") "-1" else "${(to.dayOfMonth - 1) / 7 + 1}")
            if (parts["BYMONTHDAY"]?.toIntOrNull()?.let { it > 0 } == true) r = r.with("BYMONTHDAY", "${to.dayOfMonth}")
            if ("BYMONTH" in parts && ',' !in parts["BYMONTH"]!!) r = r.with("BYMONTH", "${to.monthValue}")
        }
        return r
    }

    companion object {
        fun parse(s: String): Rule? {
            val body = s.trim().removePrefix("RRULE:")
            val m = LinkedHashMap<String, String>()
            body.split(';').forEach { p -> if ('=' in p) m[p.substringBefore('=').uppercase()] = p.substringAfter('=').uppercase() }
            return if ("FREQ" in m) Rule(m) else null
        }

        fun of(freq: String, vararg more: Pair<String, String>) = Rule(linkedMapOf("FREQ" to freq, *more))

        /** "2TU" = secondo martedì; con [last] "-1TU" = ultimo martedì. */
        fun nth(d: LocalDate, last: Boolean = false) = (if (last) "-1" else "${(d.dayOfMonth - 1) / 7 + 1}") + d.dayOfWeek.code

        fun isLastOfKind(d: LocalDate) = d.plusDays(7).month != d.month

        /** Compleanni: il 29 febbraio cade il 28 negli anni non bisestili. */
        fun birthday(d: LocalDate) =
            if (d.monthValue == 2 && d.dayOfMonth == 29) of("YEARLY", "BYMONTH" to "2", "BYMONTHDAY" to "-1") else of("YEARLY")
    }
}

object Recurrence {
    private val utc = TimeZone.getTimeZone("UTC")
    private const val LIMIT = 20000

    private fun ms(t: LocalDateTime) = t.toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun local(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneOffset.UTC)

    /**
     * Inizi (orario locale dell'evento) tra [from] e [to] compresi. Il calcolo avviene sull'orario locale:
     * una riunione alle 9 resta alle 9 anche dopo il cambio dell'ora. Il primo evento conta sempre (RFC 5545).
     */
    fun starts(w: When, rule: Rule, from: LocalDateTime, to: LocalDateTime): Sequence<LocalDateTime> = sequence {
        val until = rule.until(w.zone)
        var clean = rule
        if (until != null) clean = clean.with("UNTIL", IcsTime.stamp(until) + "Z")
        if (until != null && clean.count != null) clean = clean.with("COUNT", null)
        val iterator = runCatching { RecurrenceRule(clean.toString(), RecurrenceRule.RfcMode.RFC5545_LAX).iterator(ms(w.start), utc) }.getOrNull()
        if (iterator == null) {
            if (w.start in from..to) yield(w.start)
            return@sequence
        }
        var first = true
        if (from > w.start) {
            if (clean.count == null) iterator.fastForward(ms(from))
            first = false
        }
        var n = 0
        while (iterator.hasNext() && n++ < LIMIT) {
            val t = local(iterator.nextMillis())
            if (first) {
                first = false
                if (t > w.start && w.start in from..to) yield(w.start)
            }
            if (t > to) break
            if (t >= from) yield(t)
        }
    }

    fun valid(rule: Rule) = runCatching { RecurrenceRule(rule.toString(), RecurrenceRule.RfcMode.RFC5545_LAX) }.isSuccess

    fun first(w: When, rule: Rule) = starts(w, rule, w.start, w.start.plusYears(30)).firstOrNull()
}

/** Festività nazionali italiane, calcolate senza rete. */
object Holidays {
    fun easter(year: Int): LocalDate {
        val a = year % 19; val b = year / 100; val c = year % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(year, n / 31, n % 31 + 1)
    }

    fun of(year: Int): List<Pair<LocalDate, String>> {
        val e = easter(year)
        return listOfNotNull(
            LocalDate.of(year, 1, 1) to "Capodanno",
            LocalDate.of(year, 1, 6) to "Epifania",
            e to "Pasqua",
            e.plusDays(1) to "Lunedì dell'Angelo",
            LocalDate.of(year, 4, 25) to "Festa della Liberazione",
            LocalDate.of(year, 5, 1) to "Festa dei lavoratori",
            LocalDate.of(year, 6, 2) to "Festa della Repubblica",
            LocalDate.of(year, 8, 15) to "Ferragosto",
            // Di nuovo festività nazionale dal 2026 (legge 151/2025).
            if (year >= 2026) LocalDate.of(year, 10, 4) to "San Francesco d'Assisi" else null,
            LocalDate.of(year, 11, 1) to "Ognissanti",
            LocalDate.of(year, 12, 8) to "Immacolata Concezione",
            LocalDate.of(year, 12, 25) to "Natale",
            LocalDate.of(year, 12, 26) to "Santo Stefano",
        ).sortedBy { it.first }
    }

    fun between(from: LocalDate, to: LocalDate) =
        (from.year..to.year).flatMap(::of).filter { it.first in from..to }
}

fun LocalDate.startOfWeek(first: DayOfWeek): LocalDate = with(TemporalAdjusters.previousOrSame(first))
