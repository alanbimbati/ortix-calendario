package it.ortix.calendario.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.zone.ZoneOffsetTransitionRule

/** Importazione ed esportazione di file .ics per altri programmi. */
object Exchange {
    data class Parsed(val name: String?, val items: List<ItemState>, val problems: List<Problem> = emptyList())
    data class ImportResult(val added: Int, val updated: Int, val unchanged: Int)

    fun parse(text: String): List<Parsed> = Ics.parse(text).map { cal ->
        val problems = ArrayList<Problem>()
        cal.children.filter { it.name !in setOf("VEVENT", "VTODO", "VTIMEZONE") }.groupBy { it.name }.forEach { (n, l) -> problems += Problem(l.first().title() + if (l.size > 1) " e altri ${l.size - 1}" else "", "elemento $n, che un calendario non mostra") }
        cal.children.filter { it.first("RECURRENCE-ID")?.param("RANGE") != null }.forEach { problems += Problem(it.title(), "modifica valida anche per le date successive: applicata solo alla prima", lost = false) }
        val items = Codec.foreign(cal).filter { s ->
            val title = Codec.lines(s["SUMMARY"]).firstOrNull()?.let { Ics.unescape(it.value) }.orEmpty().ifBlank { "(Senza titolo)" }
            val e = Event(s)
            if (e.master == null && e.overrides.isEmpty()) { problems += Problem(title, if (s["TIME"].isEmpty()) "senza data" else "data non leggibile"); return@filter false }
            when {
                e.rule != null && !Recurrence.valid(e.rule) || e.rule == null && s["RRULE"].isNotEmpty() -> problems += Problem(title, "ripetizione non riconosciuta: c'è solo la prima data", lost = false)
                Codec.lines(s["RRULE"]).size > 1 || s["P/EXRULE"].isNotEmpty() -> problems += Problem(title, "ripetizione con più regole: vale solo la prima, controlla le date", lost = false)
            }
            true
        }
        Parsed(cal.first("X-WR-CALNAME")?.value?.let(Ics::unescape), items, problems)
    }

    private fun Component.title() = first("SUMMARY")?.let { Ics.unescape(it.value) }.orEmpty().ifBlank { "(Senza titolo)" }

    /** Reimportare lo stesso file non tocca ciò che l'utente ha cambiato dopo; un file più nuovo aggiorna gli altri campi. */
    fun import(items: List<ItemState>, calendar: String, store: Store): ImportResult {
        val p = Importer.plan(listOf(Source(calendar, items, calendar)), store.rows())
        p.changes.forEach { store.merge(it.after) }
        return ImportResult(p.added, p.updated, items.size - p.added - p.updated)
    }

    fun export(states: List<ItemState>, name: String? = null, device: ZoneId = ZoneId.systemDefault()): String {
        val body = states.flatMap(Codec::body)
        val zones = body.mapNotNull { it.param("TZID") }.distinct().sorted()
        val out = ArrayList<Line>()
        out += Line("BEGIN", "", "VCALENDAR")
        out += Line("VERSION", "", "2.0")
        out += Line("PRODID", "", "-//Ortix Calendario//IT")
        out += Line("CALSCALE", "", "GREGORIAN")
        if (name != null) out += Line("X-WR-CALNAME", "", Ics.escape(name))
        out += Line("X-WR-TIMEZONE", "", device.id)
        zones.forEach { out += timezone(it) }
        out += body.filter { !it.name.startsWith("X-ORTIX-") && !(it.name == "ATTACH" && it.value.startsWith("_allegati/")) }
        out += Line("END", "", "VCALENDAR")
        return Ics.write(out)
    }

    private fun offset(o: ZoneOffset): String = o.id.replace("Z", "+0000").replace(":", "")

    /** VTIMEZONE con le regole in vigore, richiesto da programmi come Outlook. */
    fun timezone(id: String): List<Line> {
        val rules = runCatching { ZoneId.of(id).rules }.getOrNull() ?: return emptyList()
        val out = arrayListOf(Line("BEGIN", "", "VTIMEZONE"), Line("TZID", "", id))
        if (rules.transitionRules.isEmpty()) {
            val o = offset(rules.getOffset(Instant.now()))
            out += listOf(Line("BEGIN", "", "STANDARD"), Line("DTSTART", "", "19700101T000000"),
                Line("TZOFFSETFROM", "", o), Line("TZOFFSETTO", "", o), Line("END", "", "STANDARD"))
        } else rules.transitionRules.forEach { r ->
            val part = if (r.offsetAfter.totalSeconds > r.standardOffset.totalSeconds) "DAYLIGHT" else "STANDARD"
            out += listOf(
                Line("BEGIN", "", part),
                Line("DTSTART", "", IcsTime.stamp(r.createTransition(1996).dateTimeBefore)),
                Line("RRULE", "", "FREQ=YEARLY;BYMONTH=${r.month.value};BYDAY=${byDay(r)}"),
                Line("TZOFFSETFROM", "", offset(r.offsetBefore)),
                Line("TZOFFSETTO", "", offset(r.offsetAfter)),
                Line("END", "", part),
            )
        }
        out += Line("END", "", "VTIMEZONE")
        return out
    }

    private fun byDay(r: ZoneOffsetTransitionRule): String {
        val day = r.dayOfWeek?.code ?: return LocalDate.of(2000, r.month, r.dayOfMonthIndicator).dayOfWeek.code
        val d = r.dayOfMonthIndicator
        return if (d < 0 || d >= 25) "-1$day" else "${(d - 1) / 7 + 1}$day"
    }
}
