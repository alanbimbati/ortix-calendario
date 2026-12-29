package it.ortix.calendario.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class Scope { THIS, FOLLOWING, ALL }

/** Le modifiche dell'utente. Ogni funzione restituisce gli elementi da salvare. */
class Edits(private val nextDot: () -> Dot, private val now: () -> Instant = Instant::now) {
    private fun stamp() = IcsTime.utc(now().truncatedTo(ChronoUnit.SECONDS))

    fun create(d: Draft, uid: String = UUID.randomUUID().toString() + "@ortix"): ItemState =
        ItemState.new(uid, d.kind, nextDot(), d.toFields() + mapOf(ItemState.LM to stamp(), "P/CREATED" to "CREATED:${stamp()}"))

    private fun ItemState.with(changes: Map<String, String>): ItemState {
        val real = changes.filter { (k, v) -> this[k] != v }
        return if (real.isEmpty()) this else edit(nextDot(), real + (ItemState.LM to stamp()))
    }

    private fun diff(old: Draft, new: Draft): Map<String, String> {
        val before = old.toFields()
        return new.toFields().filter { (k, v) -> before[k] != v }
    }

    /** [occ] è l'occorrenza aperta, [new] ciò che l'utente ha salvato. */
    fun save(occ: Occurrence, new: Draft, scope: Scope): List<ItemState> {
        val e = occ.event
        val key = occ.key
        if (key == null || e.master == null || !e.recurring) {
            if (e.master != null) return listOf(e.state.with(diff(e.master, new)))
            return listOf(e.state.with(prefixed(key ?: return emptyList(), diff(occ.data, new))))
        }
        return when (scope) {
            Scope.THIS -> listOf(saveThis(e, occ, key, new))
            Scope.ALL -> listOf(saveAll(e, occ, new))
            Scope.FOLLOWING -> if (isFirst(e, occ)) listOf(saveAll(e, occ, new)) else saveFollowing(e, occ, key, new)
        }
    }

    private fun prefixed(key: String, m: Map<String, String>) = m.filterKeys { it != ItemState.CAL && it != "RRULE" }.mapKeys { "R/$key/${it.key}" }

    private fun isFirst(e: Event, occ: Occurrence) = occ.slot <= e.master!!.time.start

    private fun saveThis(e: Event, occ: Occurrence, key: String, new: Draft): ItemState {
        val changes = diff(occ.data.copy(rule = null), new.copy(rule = null))
        if (key in e.overrides) return e.state.with(prefixed(key, changes))
        if (changes.isEmpty()) return e.state
        val base = e.state.fields.keys.filter { !it.contains('/') || it.startsWith("P/") }
            .filter { it !in setOf(ItemState.CAL, ItemState.DEL, ItemState.LM, "RRULE", "P/RDATE") }.associateWith { e.state[it] }
        val full = base + ("TIME" to occ.data.copy(rule = null).toFields().getValue("TIME")) + changes
        return e.state.with(prefixed(key, full))
    }

    private fun saveAll(e: Event, occ: Occurrence, new: Draft): ItemState {
        val m = e.master!!
        // Ciò che l'utente ha cambiato rispetto all'occorrenza aperta, riportato sulla serie.
        val moved = new.time != occ.data.time
        val from = occ.data.time.start.toLocalDate()
        val days = ChronoUnit.DAYS.between(from, new.time.start.toLocalDate())
        val start = m.time.start.toLocalDate().plusDays(days).atTime(new.time.start.toLocalTime())
        val time = if (moved) new.time.movedTo(start) else m.time
        val sameRule = new.rule == m.rule
        var rule = if (sameRule && days != 0L) m.rule?.shifted(m.time.start.toLocalDate(), start.toLocalDate()) else new.rule
        // Il fuso cambia: la data di fine resta lo stesso giorno.
        if (rule != null && "UNTIL" in rule.parts && (m.time.zone != time.zone || m.time.allDay != time.allDay))
            rule.until(m.time.zone)?.let { u -> rule = rule!!.withUntil(u.toLocalDate().atTime(23, 59, 59), time) }

        val changes = HashMap(diff(occ.data.copy(rule = m.rule, time = m.time), new.copy(rule = rule, time = time)))
        val s = e.state
        val shared = changes.filterKeys { it != "TIME" && it != "RRULE" && it != ItemState.CAL }
        for (k in e.overrides.keys) shared.forEach { (f, v) -> if (s["R/$k/$f"] == s[f]) changes["R/$k/$f"] = v }
        if (moved) for ((k, d) in e.overrides) {
            val slot = e.slotOf(k) ?: continue
            if (d.time == m.time.movedTo(slot))
                changes["R/$k/TIME"] = time.movedTo(slot.toLocalDate().plusDays(days).atTime(time.start.toLocalTime())).toField(s.kind, false)
        }
        if (days != 0L && sameRule) rekey(s, changes, days)
        if (!sameRule && rule != null) {
            val valid = { k: String -> e.slotOf(k)?.let { slot ->
                val day = slot.toLocalDate()
                Recurrence.starts(time, rule!!, day.atStartOfDay(), day.atTime(23, 59, 59)).any()
            } ?: true }
            s.fields.keys.filter { it.startsWith("R/") && !valid(it.split('/')[1]) }.forEach { changes[it] = "" }
        }
        if (rule == null && m.rule != null) s.fields.keys.filter { it.startsWith("R/") || it.startsWith("EX/") }.forEach { changes[it] = "" }
        return s.with(changes)
    }

    /** Se la serie si sposta di giorno, si spostano anche le eccezioni. */
    private fun rekey(s: ItemState, changes: MutableMap<String, String>, days: Long) {
        val old = (s.fields.keys + changes.keys).filter { it.startsWith("R/") || it.startsWith("EX/") }
        val moved = old.associate { k -> shiftKey(k, days) to (changes[k] ?: s[k]) }
        old.forEach { changes[it] = "" }
        changes += moved
    }

    private fun shiftKey(k: String, days: Long): String {
        val p = k.split('/', limit = 3).toMutableList()
        val d = IcsTime.parse(Line("X", "", p[1])) ?: return k
        p[1] = if (p[1].length == 8) IcsTime.day(d.local.toLocalDate().plusDays(days)) else IcsTime.stamp(d.local.plusDays(days))
        return p.joinToString("/")
    }

    private fun before(e: Event, slot: LocalDateTime): Rule {
        val t = e.master!!.time
        // Fine del giorno prima: spostare poi l'orario della serie non fa ricomparire l'occorrenza tolta.
        return e.rule!!.withUntil(if (e.rule.hourly) slot.minusSeconds(1) else slot.toLocalDate().minusDays(1).atTime(23, 59, 59), t)
    }

    private fun laterKeys(e: Event, key: String) =
        e.state.fields.keys.filter { (it.startsWith("R/") || it.startsWith("EX/")) && it.split('/')[1] >= key }

    private fun saveFollowing(e: Event, occ: Occurrence, key: String, new: Draft): List<ItemState> {
        val m = e.master!!
        val oldRule = e.rule ?: return listOf(saveThis(e, occ, key, new))
        val later = laterKeys(e, key)
        val truncated = e.state.with(mapOf("RRULE" to "RRULE:${before(e, occ.slot)}") + later.associateWith { "" })

        val days = ChronoUnit.DAYS.between(occ.data.time.start.toLocalDate(), new.time.start.toLocalDate())
        val rule = if (new.rule != m.rule) new.rule else {
            val done = oldRule.count?.let { Recurrence.starts(m.time, oldRule, m.time.start, occ.slot.minusSeconds(1)).count() }
            val r = if (done != null) oldRule.with("COUNT", "${(oldRule.count!! - done).coerceAtLeast(1)}") else oldRule
            r.shifted(occ.slot.toLocalDate(), occ.slot.toLocalDate().plusDays(days))
        }
        val base = e.state.fields.keys.filter { !it.startsWith("R/") && !it.startsWith("EX/") && it != ItemState.DEL }.associateWith { e.state[it] }
        val changes = diff(occ.data.copy(rule = null), new.copy(rule = null))
        val values = HashMap(base + changes)
        values["TIME"] = new.copy(rule = rule).toFields().getValue("TIME")
        values["RRULE"] = rule?.let { "RRULE:$it" } ?: ""
        values[ItemState.LM] = stamp()
        if (rule != null && new.rule == m.rule) later.filter { it != "EX/$key" && !it.startsWith("R/$key/") }.forEach { k ->
            values[shiftKey(k, days)] = e.state[k]
        }
        return listOf(truncated, ItemState.new(UUID.randomUUID().toString() + "@ortix", e.state.kind, nextDot(), values))
    }

    fun delete(occ: Occurrence, scope: Scope): ItemState {
        val e = occ.event
        val key = occ.key
        if (key == null || !e.recurring || scope == Scope.ALL || (scope == Scope.FOLLOWING && (e.rule == null || isFirst(e, occ))))
            return delete(e.state)
        val gone = if (scope == Scope.THIS) e.state.fields.keys.filter { it.startsWith("R/$key/") } else laterKeys(e, key)
        val changes = gone.associateWith { "" }.toMutableMap()
        if (scope == Scope.THIS) changes["EX/$key"] = "1" else changes["RRULE"] = "RRULE:${before(e, occ.slot)}"
        return e.state.with(changes)
    }

    fun delete(s: ItemState): ItemState = s.delete(nextDot(), stamp())
    fun restore(s: ItemState): ItemState = s.restore(nextDot(), stamp())

    /** Svuota il contenuto ma lascia la lapide, altrimenti una copia vecchia farebbe riapparire l'evento. */
    fun purge(s: ItemState): ItemState =
        delete(s.edit(nextDot(), s.fields.keys.filter { it != ItemState.DEL && it != ItemState.LM && it != ItemState.CAL }.associateWith { "" }, force = true))

    fun setDone(occ: Occurrence, done: Boolean): ItemState = save(occ, occ.data.copy(done = done), Scope.THIS).first()

    fun resolve(s: ItemState, field: String, value: String): ItemState =
        s.edit(nextDot(), mapOf(field to value, ItemState.LM to stamp()), force = true)

    fun resolveExcluded(s: ItemState, key: String, keep: Boolean): ItemState = s.edit(
        nextDot(),
        if (keep) mapOf("EX/$key" to "") else s.fields.keys.filter { it.startsWith("R/$key/") }.associateWith { "" },
        force = true,
    )

    fun calendar(id: String, name: String, color: String, old: ItemState? = null): ItemState {
        val f = mapOf("P/X-WR-CALNAME" to "X-WR-CALNAME:${Ics.escape(name)}", "P/X-APPLE-CALENDAR-COLOR" to "X-APPLE-CALENDAR-COLOR:$color")
        return old?.with(f) ?: ItemState.new("cal:$id", Kind.CALENDAR, nextDot(), f + (ItemState.LM to stamp()))
    }
}

data class CalendarInfo(val id: String, val name: String, val color: String, val state: ItemState?) {
    companion object {
        fun of(s: ItemState): CalendarInfo {
            val id = s.uid.removePrefix("cal:")
            fun v(k: String) = Codec.lines(s[k]).firstOrNull()?.let { Ics.unescape(it.value) }
            return CalendarInfo(id, v("P/X-WR-CALNAME") ?: id, v("P/X-APPLE-CALENDAR-COLOR") ?: "#039BE5", s)
        }

        /** Presenti ovunque con lo stesso identificativo: due telefoni configurati separatamente non creano doppioni. */
        val defaults: List<ItemState> = listOf(
            Triple("personale", "Personale", "#039BE5"),
            Triple("attivita", "Attività", "#3F51B5"),
            Triple("compleanni", "Compleanni", "#33B679"),
        ).map { (id, name, color) ->
            ItemState.new("cal:$id", Kind.CALENDAR, Dot("base", 1), mapOf(
                "P/X-WR-CALNAME" to "X-WR-CALNAME:$name",
                "P/X-APPLE-CALENDAR-COLOR" to "X-APPLE-CALENDAR-COLOR:$color",
                ItemState.LM to "19700101T000000Z",
            ))
        }

        fun slug(name: String): String {
            val s = java.text.Normalizer.normalize(name.lowercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("[^a-z0-9]+"), "-").trim('-').take(24)
            return s.ifEmpty { "calendario" }
        }
    }
}
