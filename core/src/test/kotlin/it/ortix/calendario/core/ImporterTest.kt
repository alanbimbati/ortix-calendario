package it.ortix.calendario.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ImporterTest {
    private fun ms(s: String) = t(s).atZone(ROME).toInstant().toEpochMilli()
    private val series = PhoneEvent(7, "ser", title = "Riunione", start = ms("2026-03-23T09:00"), duration = "P3600S", zone = "Europe/Rome", rrule = "FREQ=WEEKLY;BYDAY=MO", reminders = listOf(10))
    private val moved = PhoneEvent(8, "ser_x", title = "Riunione spostata", start = ms("2026-03-30T11:00"), end = ms("2026-03-30T12:00"), zone = "Europe/Rome", originalId = 7, originalTime = ms("2026-03-30T09:00"))
    private val gone = PhoneEvent(9, "ser_y", start = ms("2026-04-06T09:00"), cancelled = true, zone = "Europe/Rome", originalId = 7, originalTime = ms("2026-04-06T09:00"))
    private val lunch = PhoneEvent(1, "abc", title = "Pranzo", start = ms("2026-07-01T12:30"), end = ms("2026-07-01T14:00"), zone = "Europe/Rome", color = "green", reminders = listOf(30))
    private val all = listOf(series, moved, gone, lunch)

    private fun phone(vararg e: PhoneEvent, cal: String = "lavoro") = Source("Lavoro", Exchange.parse(Phone.toIcs("Lavoro", e.toList(), true, ROME)).single().items, cal, complete = false)
    private fun file(vararg body: String, cal: String = "lavoro") = Exchange.parse("BEGIN:VCALENDAR\nVERSION:2.0\n${body.joinToString("\n") { "BEGIN:VEVENT\nDTSTAMP:20261226T100000Z\n$it\nEND:VEVENT" }}\nEND:VCALENDAR").single().let { Source("Lavoro", it.items, cal, problems = it.problems) }
    /** Come li scrive il sito: gli eventi singoli in UTC, le serie nel loro fuso. */
    private val site = file(
        "UID:abc@google.com\nLAST-MODIFIED:20260601T080000Z\nDTSTART:20260701T103000Z\nDTEND:20260701T120000Z\nSUMMARY:Pranzo\nATTENDEE;CN=Anna:mailto:anna@example.com\nBEGIN:VALARM\nACTION:DISPLAY\nDESCRIPTION:x\nTRIGGER:-P0DT0H30M0S\nEND:VALARM",
        "UID:ser@google.com\nLAST-MODIFIED:20260601T080000Z\nDTSTART;TZID=Europe/Rome:20260323T090000\nDTEND;TZID=Europe/Rome:20260323T100000\nRRULE:FREQ=WEEKLY;BYDAY=MO\nEXDATE;TZID=Europe/Rome:20260406T090000\nSUMMARY:Riunione",
        "UID:ser@google.com\nLAST-MODIFIED:20260601T080000Z\nDTSTART:20260330T090000Z\nDTEND:20260330T100000Z\nRECURRENCE-ID;TZID=Europe/Rome:20260330T090000\nSUMMARY:Riunione spostata")

    private fun Device.import(vararg s: Source): Plan = Importer.plan(s.toList(), store.rows()).also { p -> p.changes.forEach { store.merge(it.after) } }
    private fun Device.undo(p: Plan) = Importer.undo(p.changes.associate { it.after.uid to it.before }, store.rows(), "20261226T120000Z", store::nextDot).also { save(it.states) }
    private fun counts(p: Plan) = listOf(p.added, p.updated, p.same, p.mine, p.deleted)

    @Test fun `ripetere non cambia niente, in ogni ordine fra telefono e file`() {
        val a = Device("a")
        assertEquals(listOf(2, 0, 0, 0, 0), counts(a.import(phone(*all.toTypedArray()))))
        assertEquals(listOf(0, 0, 2, 0, 0), counts(a.import(phone(*all.toTypedArray()))))
        // Il file aggiunge solo gli invitati: orari, avvisi ed eccezioni sono gli stessi scritti in altro modo.
        assertEquals(listOf(0, 1, 1, 0, 0), counts(a.import(site)))
        assertEquals("green", a.event("abc@google.com").master!!.color)
        assertEquals(listOf("Anna"), a.event("abc@google.com").master!!.attendees)
        assertEquals(listOf(0, 0, 2, 0, 0), counts(a.import(phone(*all.toTypedArray()))))
        assertEquals(listOf(0, 0, 2, 0, 0), counts(a.import(site)))
        assertEquals(listOf("2026-03-23T09:00", "2026-03-30T11:00", "2026-04-13T09:00"), a.event("ser@google.com").starts("2026-03-01T00:00", "2026-04-15T00:00"))
        val b = Device("b")
        b.import(site); b.import(phone(*all.toTypedArray()))
        assertEquals(2, b.visible().size)
        assertEquals(listOf("Anna"), b.event("abc@google.com").master!!.attendees)
    }

    @Test fun `ciò che è stato cambiato in Ortix resta, il resto si aggiorna`() {
        val a = Device("a")
        a.import(phone(*all.toTypedArray()))
        a.change("abc@google.com") { it.copy(title = "Pranzo mio") }
        assertEquals(listOf(0, 0, 1, 1, 0), counts(a.import(phone(*all.toTypedArray()))))
        a.import(site)
        assertEquals("Pranzo mio", a.event("abc@google.com").master!!.title)
        assertEquals(listOf(0, 1, 1, 0, 0), counts(a.import(phone(series, moved, gone, lunch.copy(title = "Cena", location = "Casa")))))
        a.event("abc@google.com").master!!.let { assertEquals("Pranzo mio" to "Casa", it.title to it.location) }
        // Eliminato qui: reimportare non lo riporta.
        a.save(a.edits.delete(a.store.row("abc@google.com")!!.state))
        assertEquals(1, a.import(site).deleted)
        assertEquals(1, a.visible().size)
    }

    @Test fun `una data della serie spostata o eliminata qui resta così`() {
        val a = Device("a")
        a.import(phone(*all.toTypedArray()))
        fun occ(day: String) = a.event("ser@google.com").let { e -> e.occurrence(day, ROME)!! }
        a.save(a.edits.delete(occ("20260420"), Scope.THIS))
        occ("20260330").let { o -> a.save(a.edits.save(o, o.data.copy(title = "La mia"), Scope.THIS)) }
        val changed = PhoneEvent(10, "ser_z", title = "Spostata su Google", start = ms("2026-04-20T15:00"), end = ms("2026-04-20T16:00"), zone = "Europe/Rome", originalId = 7, originalTime = ms("2026-04-20T09:00"))
        val cancelled = moved.copy(title = "", cancelled = true)
        val later = PhoneEvent(11, "ser_w", start = ms("2026-04-27T09:00"), cancelled = true, zone = "Europe/Rome", originalId = 7, originalTime = ms("2026-04-27T09:00"))
        a.import(phone(series, cancelled, gone, changed, later))
        val e = a.event("ser@google.com")
        assertEquals("La mia", e.overrides["20260330"]!!.title)
        assertEquals(listOf("2026-03-23T09:00", "2026-03-30T11:00", "2026-04-13T09:00", "2026-05-04T09:00"), e.starts("2026-03-01T00:00", "2026-05-06T00:00"))
        assertTrue(!e.needsChoice)
        // Il file dice che il 27 aprile c'è, e qui nessuno l'ha toccato: torna. I giorni cambiati a mano no.
        a.import(site)
        a.event("ser@google.com").let {
            assertEquals("La mia", it.overrides["20260330"]!!.title)
            assertEquals(listOf("2026-04-13T09:00", "2026-04-27T09:00"), it.starts("2026-04-01T00:00", "2026-05-01T00:00"))
        }
        // Serie intera spostata qui: le eccezioni di Google non si riattaccano ai giorni sbagliati.
        a.change("ser@google.com") { it.copy(time = it.time.movedTo(t("2026-03-24T18:00"))) }
        val before = a.event("ser@google.com").starts("2026-03-01T00:00", "2026-06-01T00:00")
        a.import(phone(*all.toTypedArray())); a.import(site)
        assertEquals(before, a.event("ser@google.com").starts("2026-03-01T00:00", "2026-06-01T00:00"))
    }

    @Test fun `Google annulla una data che aveva spostato`() {
        val a = Device("a")
        a.import(phone(*all.toTypedArray()))
        assertEquals(1, a.import(phone(series, moved.copy(cancelled = true), gone, lunch)).updated)
        val e = a.event("ser@google.com")
        assertTrue(!e.needsChoice)
        assertEquals(listOf("2026-03-23T09:00", "2026-04-13T09:00"), e.starts("2026-03-01T00:00", "2026-04-15T00:00"))
        // Il telefono può non avere le eccezioni vecchie: non per questo si perdono. Il file invece è completo.
        assertEquals(0, a.import(phone(series, lunch)).updated)
    }

    @Test fun `inviti con un altro identificativo, eventi gemelli, calendari diversi`() {
        val a = Device("a")
        val invite = PhoneEvent(3, "xyz", title = "Invito", start = ms("2026-07-02T10:00"), end = ms("2026-07-02T11:00"), zone = "Europe/Rome")
        val f = "DTSTART:20260702T080000Z\nDTEND:20260702T090000Z\nSUMMARY:Invito"
        a.import(phone(invite))
        assertEquals(listOf(0, 0, 1, 0, 0), counts(a.import(file("UID:040000008200E00074C5@outlook.example\n$f"))))
        // Due eventi davvero uguali nella stessa importazione restano due; in un altro calendario è un altro evento.
        assertEquals(listOf(1, 0, 1, 0, 0), counts(a.import(file("UID:u1@outlook.example\n$f", "UID:u2@outlook.example\n$f"))))
        assertEquals(1, a.import(file("UID:u3@outlook.example\n$f", cal = "casa")).added)
        assertEquals(listOf("Invito"), a.import(phone(invite), phone(invite, cal = "casa")).twins)
        assertEquals(listOf("lavoro", "lavoro-" + sha("b", 4), "casa"), Importer.targets(listOf("a" to "Lavoro", "b" to "Lavoro", "c" to "Casa"), emptySet()))
        assertTrue(Importer.targets(listOf("a" to "Festività"), setOf("festivita")).single().startsWith("festivita-"))
    }

    @Test fun `eccezione senza la serie sul telefono, poi il file completo`() {
        val a = Device("a")
        a.import(phone(moved.copy(originalId = null, originalSyncId = "ser")))
        assertEquals(listOf("2026-03-30T11:00"), a.event("ser@google.com").starts("2026-03-01T00:00", "2026-04-15T00:00"))
        a.import(site)
        assertEquals(listOf("2026-03-23T09:00", "2026-03-30T11:00", "2026-04-13T09:00"), a.event("ser@google.com").starts("2026-03-01T00:00", "2026-04-15T00:00"))
    }

    @Test fun `annullare toglie solo l'importazione, e poi si può rifare`() {
        val a = Device("a")
        val own = a.edits.create(Draft(title = "Mio", calendar = "personale", time = at("2026-07-03T10:00", "2026-07-03T11:00"))); a.save(own)
        val p = a.import(phone(*all.toTypedArray()))
        val q = a.import(site)
        a.undo(q)
        assertTrue(a.event("abc@google.com").master!!.attendees.isEmpty())
        assertEquals(2, a.undo(p).removed)
        assertEquals(listOf("Mio"), a.visible().map { it.master!!.title })
        assertEquals(2, a.import(phone(*all.toTypedArray())).added)
        assertEquals(3, a.visible().size)
        assertEquals("Pranzo", a.event("abc@google.com").master!!.title)
        a.change("abc@google.com") { it.copy(title = "Pranzo mio") }
        a.undo(Importer.plan(listOf(phone(*all.toTypedArray())), emptyMap())).let { assertEquals(1 to 1, it.removed to it.kept) }
        assertEquals(setOf("Mio", "Pranzo mio"), a.visible().map { it.master!!.title }.toSet())
    }

    @Test fun `due telefoni importano ognuno per conto suo, poi si parlano`() {
        val a = Device("a"); val b = Device("b"); val net = FakeSyncthing(a.folder, b.folder, "T")
        a.import(phone(*all.toTypedArray())); b.import(phone(*all.toTypedArray()))
        a.sync(); b.sync()
        assertEquals(a.folder.files.keys, b.folder.files.keys)
        a.folder.files.forEach { (k, f) -> assertArrayEquals(f.bytes, b.folder.files.getValue(k).bytes) }
        // Contenuti diversi (il secondo usa il file, e intanto un titolo è cambiato), più una modifica e un'eliminazione a mano.
        val c = Device("c"); val d = Device("d"); val net2 = FakeSyncthing(c.folder, d.folder, "U")
        c.import(phone(*all.toTypedArray())); d.import(phone(series.copy(title = "Riunione nuova"), moved, gone, lunch.copy(title = "Cena"))); d.import(site)
        c.change("ser@google.com") { it.copy(title = "Titolo mio") }
        c.save(c.edits.delete(c.store.row("abc@google.com")!!.state))
        for ((n, x, y) in listOf(Triple(net, a, b), Triple(net2, c, d))) repeat(4) { x.sync(); y.sync(); n.run() }
        for (x in listOf(a, b)) { assertEquals(2, x.visible().size); assertTrue(x.visible().none { it.needsChoice }) }
        assertEquals(c.store.rows().mapValues { it.value.state }, d.store.rows().mapValues { it.value.state })
        for (x in listOf(c, d)) { assertEquals(listOf("Titolo mio"), x.visible().map { it.master!!.title }); assertTrue(x.visible().none { it.needsChoice }) }
        assertEquals(0, b.import(phone(*all.toTypedArray())).let { it.added + it.updated })
    }

    @Test fun `importati con la versione 0_3_0`() {
        val a = Device("a")
        phone(*all.toTypedArray()).items.forEach { s -> a.save(s.edit(s.fields.values.first().writes.keys.first(), mapOf(ItemState.CAL to "lavoro"))) }
        a.change("ser@google.com") { it.copy(title = "Titolo mio") }
        assertEquals(0, a.import(phone(*all.toTypedArray())).let { it.added + it.updated })
        assertEquals(listOf(0, 1, 0, 0, 0), counts(a.import(phone(lunch.copy(title = "Cena")))))
        assertEquals(1, a.import(phone(lunch.copy(title = "Cena", location = "Casa"))).updated)
        assertEquals(1, a.import(site).mine)
        assertEquals(setOf("Titolo mio", "Pranzo"), a.visible().map { it.master!!.title }.toSet())
    }

    @Test fun `ciò che non arriva è elencato`() {
        val s = file("UID:1\nSUMMARY:Senza quando", "UID:2\nDTSTART:boh\nSUMMARY:Data rotta", "UID:3\nDTSTART:20260701T100000Z\nRRULE:FREQ=MAI\nSUMMARY:Regola rotta", "UID:4\nDTSTART:20260701T100000Z\nSUMMARY:Buono")
        assertEquals(setOf("Senza quando" to true, "Data rotta" to true, "Regola rotta" to false), s.problems.map { it.title to it.lost }.toSet())
        assertEquals(2, s.items.size)
        assertEquals(LocalDate.of(2026, 7, 1), Event(s.items.first { it.uid == "4" }).master!!.time.start.atZone(ZoneOffset.UTC).toLocalDate())
    }

    @Test fun `cinquemila eventi`() {
        val many = (1L..5000).map { PhoneEvent(it, "e$it", title = "Evento $it", start = ms("2020-01-01T09:00") + it * 36_000_000, duration = "PT1H", zone = "Europe/Rome", reminders = listOf(10)) }.toTypedArray()
        val a = Device("a")
        val at = System.nanoTime()
        val p = a.import(phone(*many)); assertEquals(5000, p.added); assertEquals(5000, a.import(phone(*many)).same)
        assertEquals(5000, a.undo(p).removed); assertEquals(0, a.visible().size)
        assertTrue((System.nanoTime() - at) / 1_000_000 < 20_000)
    }
}
