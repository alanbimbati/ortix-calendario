package it.ortix.calendario.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class RecurrenceTest {
    private var n = 0L
    private val edits = Edits({ Dot("a", ++n) }, { Instant.parse("2026-01-01T00:00:00Z") })
    private fun ev(time: When, rule: String? = null, f: (Draft) -> Draft = { it }) =
        Event(edits.create(f(Draft(title = "Prova", calendar = "personale", time = time, rule = rule?.let(Rule::parse))), "e1"))
    private fun Event.at(day: String) = occurrence(day, ROME)!!
    private fun days(e: Event, from: String, to: String) = e.starts("${from}T00:00", "${to}T00:00").map { it.take(10).drop(5) }

    @Test fun `le nove restano le nove attraverso l'ora legale`() {
        val e = ev(at("2026-03-28T09:00", "2026-03-28T10:00"), "FREQ=DAILY")
        val o = e.between(Instant.parse("2026-03-28T00:00:00Z"), Instant.parse("2026-03-30T23:00:00Z"), ROME)
        assertEquals(listOf("08:00", "07:00", "07:00"), o.map { it.start.toInstant().toString().substring(11, 16) })
        assertTrue(o.all { it.start.hour == 9 })
    }

    @Test fun `orario inesistente e durata reale nella notte del cambio`() {
        val gap = ev(at("2026-03-27T02:30", "2026-03-27T03:30"), "FREQ=DAILY")
        assertEquals(listOf("2026-03-29T03:30"), gap.starts("2026-03-29T00:00", "2026-03-30T00:00"))
        val night = ev(at("2026-03-27T22:00", "2026-03-28T06:00"), "FREQ=DAILY").at("20260328")
        assertEquals(8, java.time.Duration.between(night.start, night.end).toHours())
        assertEquals(7, night.end.hour)
        val autumn = ev(at("2026-10-24T22:00", "2026-10-25T06:00"))
        assertEquals(9, autumn.occurrence(null, ROME)!!.let { java.time.Duration.between(it.start, it.end).toHours() })
    }

    @Test fun `fuso dell'evento diverso da quello del telefono`() {
        val ny = ZoneId.of("America/New_York")
        val e = ev(at("2026-03-02T20:00", "2026-03-02T21:00", ny), "FREQ=WEEKLY;BYDAY=MO")
        // Gli USA cambiano ora l'8 marzo, l'Italia il 29.
        assertEquals(listOf("2026-03-03T02:00", "2026-03-10T01:00", "2026-03-17T01:00", "2026-03-24T01:00", "2026-03-31T02:00"),
            e.starts("2026-03-01T00:00", "2026-04-01T00:00"))
        val e2 = Event(edits.delete(e.occurrence("20260309", ROME)!!, Scope.THIS))
        assertEquals(4, e2.starts("2026-03-01T00:00", "2026-04-01T00:00").size)
    }

    @Test fun `partenza e arrivo in fusi diversi`() {
        val w = When(t("2026-06-01T10:00"), t("2026-06-01T13:00"), ROME, false, ZoneId.of("America/New_York"))
        val o = ev(w).occurrence(null, ROME)!!
        assertEquals(9, java.time.Duration.between(o.start, o.end).toHours())
        assertEquals(w, Event(Codec.decode(Codec.encode(ev(w).state))!!).master!!.time)
    }

    @Test fun `regole mensili e annuali`() {
        assertEquals(listOf("01-31", "03-31", "05-31"), days(ev(at("2026-01-31T09:00", "2026-01-31T10:00"), "FREQ=MONTHLY"), "2026-01-01", "2026-06-01"))
        assertEquals(listOf("01-31", "02-28", "03-31"), days(ev(at("2026-01-31T09:00", "2026-01-31T10:00"), "FREQ=MONTHLY;BYMONTHDAY=-1"), "2026-01-01", "2026-04-01"))
        assertEquals(listOf("01-13", "02-10", "03-10"), days(ev(at("2026-01-13T09:00", "2026-01-13T10:00"), "FREQ=MONTHLY;BYDAY=2TU"), "2026-01-01", "2026-04-01"))
        assertEquals(listOf("01-30", "02-27", "03-31"), days(ev(at("2026-01-30T09:00", "2026-01-30T10:00"), "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1"), "2026-01-01", "2026-04-01"))
        assertEquals(listOf("01-05", "01-07", "01-19", "01-21"), days(ev(at("2026-01-05T09:00", "2026-01-05T10:00"), "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE"), "2026-01-01", "2026-02-01"))
        val leap = ev(When.allDay(LocalDate.of(2024, 2, 29)), Rule.birthday(LocalDate.of(2024, 2, 29)).toString())
        assertEquals(listOf("2025-02-28T00:00", "2028-02-29T00:00"), leap.starts("2025-01-01T00:00", "2025-12-31T00:00") + leap.starts("2028-01-01T00:00", "2028-12-31T00:00"))
    }

    @Test fun `fine con data e con conteggio`() {
        assertEquals(3, ev(at("2026-01-01T09:00", "2026-01-01T10:00"), "FREQ=DAILY;COUNT=3").starts("2026-01-01T00:00", "2027-01-01T00:00").size)
        assertEquals(1, ev(at("2026-01-01T09:00", "2026-01-01T10:00"), "FREQ=DAILY;COUNT=3").starts("2026-01-03T00:00", "2027-01-01T00:00").size)
        // 22:30 UTC del 3 gennaio sono le 23:30 a Roma: il 3 è compreso, il 4 no.
        assertEquals(3, ev(at("2026-01-01T23:30", "2026-01-01T23:45"), "FREQ=DAILY;UNTIL=20260103T223000Z").starts("2026-01-01T00:00", "2027-01-01T00:00").size)
        assertEquals(3, ev(When.allDay(LocalDate.of(2026, 1, 1)), "FREQ=DAILY;UNTIL=20260103").starts("2026-01-01T00:00", "2027-01-01T00:00").size)
    }

    @Test fun `una serie vecchia si apre subito e un evento lungo si vede da metà`() {
        val old = ev(at("1990-01-01T09:00", "1990-01-01T10:00"), "FREQ=DAILY")
        val before = System.nanoTime()
        assertEquals(7, old.starts("2026-01-01T00:00", "2026-01-08T00:00").size)
        assertTrue((System.nanoTime() - before) / 1e6 < 500)
        assertEquals(1, ev(When.allDay(LocalDate.of(2026, 1, 1), 10)).starts("2026-01-05T00:00", "2026-01-06T00:00").size)
        assertEquals(0, ev(When.allDay(LocalDate.of(2026, 1, 1), 1)).starts("2026-01-02T00:00", "2026-01-03T00:00").size)
    }

    @Test fun `solo questo`() {
        val e = ev(at("2026-01-05T09:00", "2026-01-05T10:00"), "FREQ=WEEKLY;BYDAY=MO") { it.copy(alarms = listOf(Alarm(-10))) }
        val o = e.at("20260112")
        val s = edits.save(o, o.data.copy(title = "Spostata", time = at("2026-01-13T15:00", "2026-01-13T16:00")), Scope.THIS).single()
        val r = Event(Codec.decode(Codec.encode(s))!!)
        assertEquals(listOf("2026-01-05T09:00", "2026-01-13T15:00", "2026-01-19T09:00"), r.starts("2026-01-01T00:00", "2026-01-20T00:00"))
        assertEquals("Spostata", r.at("20260112").data.title)
        assertEquals(listOf(Alarm(-10)), r.at("20260112").data.alarms)
        assertEquals("Prova", r.at("20260119").data.title)
        val gone = Event(edits.delete(r.at("20260112"), Scope.THIS))
        assertEquals(listOf("2026-01-05T09:00", "2026-01-19T09:00"), gone.starts("2026-01-01T00:00", "2026-01-20T00:00"))
    }

    @Test fun `questo e i successivi`() {
        val e = ev(at("2026-01-05T09:00", "2026-01-05T10:00"), "FREQ=WEEKLY;COUNT=6")
        val withGap = Event(edits.delete(e.at("20260202"), Scope.THIS))
        val o = withGap.at("20260119")
        val (a, b) = edits.save(o, o.data.copy(title = "Nuova", time = at("2026-01-20T11:00", "2026-01-20T12:00")), Scope.FOLLOWING).map(::Event)
        assertEquals(listOf("01-05", "01-12"), days(a, "2026-01-01", "2026-12-31"))
        assertEquals(listOf("01-20", "01-27", "02-10"), days(b, "2026-01-01", "2026-12-31"))
        assertEquals("Prova" to "Nuova", a.master!!.title to b.master!!.title)
        // Anticipare l'orario della prima parte non deve far tornare l'occorrenza ceduta alla seconda.
        val first = a.at("20260105")
        val early = Event(edits.save(first, first.data.copy(time = at("2026-01-05T07:00", "2026-01-05T08:00")), Scope.ALL).single())
        assertEquals(listOf("01-05", "01-12"), days(early, "2026-01-01", "2026-12-31"))
        val cut = Event(edits.delete(e.at("20260119"), Scope.FOLLOWING))
        assertEquals(2, cut.starts("2026-01-01T00:00", "2027-01-01T00:00").size)
    }

    @Test fun `tutti, con eccezioni che seguono la serie`() {
        var e = ev(at("2026-01-05T09:00", "2026-01-05T10:00"), "FREQ=WEEKLY;BYDAY=MO")
        e = Event(edits.delete(e.at("20260112"), Scope.THIS))
        val s = e.at("20260119")
        e = Event(edits.save(s, s.data.copy(title = "Speciale"), Scope.THIS).single())
        val o = e.at("20260126")
        val all = Event(edits.save(o, o.data.copy(rule = e.rule, location = "Roma", time = at("2026-01-27T10:00", "2026-01-27T11:00")), Scope.ALL).single())
        assertEquals("FREQ=WEEKLY;BYDAY=TU", all.rule.toString())
        assertEquals(listOf("2026-01-06T10:00", "2026-01-20T10:00", "2026-01-27T10:00"), all.starts("2026-01-01T00:00", "2026-01-31T00:00"))
        val special = all.at("20260120").data
        assertEquals("Speciale" to "Roma", special.title to special.location)
        val single = Event(edits.save(all.at("20260106"), all.at("20260106").data.copy(rule = null), Scope.ALL).single())
        assertEquals(1, single.starts("2026-01-01T00:00", "2027-01-01T00:00").size)
    }

    @Test fun `attività ricorrente completata una volta sola`() {
        val e = Event(edits.create(Draft(Kind.TASK, title = "Piante", time = When.allDay(LocalDate.of(2026, 1, 1)), rule = Rule.of("DAILY"), alarms = listOf(Alarm(540)))))
        val r = Event(edits.setDone(e.at("20260102"), true))
        assertEquals(listOf(false, true, false), r.between(Instant.parse("2025-12-31T23:00:00Z"), Instant.parse("2026-01-03T12:00:00Z"), ROME).sortedBy { it.start }.map { it.data.done })
        val rem = Reminders.between(listOf(r), Instant.parse("2025-12-31T23:00:00Z"), Instant.parse("2026-01-03T12:00:00Z"), ROME)
        assertEquals(listOf("2026-01-01T08:00:00Z", "2026-01-03T08:00:00Z"), rem.map { it.at.toString() })
    }

    @Test fun `promemoria multipli e molto anticipati`() {
        val e = ev(at("2026-03-29T12:00", "2026-03-29T13:00")) { it.copy(alarms = listOf(Alarm(-10), Alarm(-7 * 1440), Alarm(0))) }
        assertEquals(listOf("2026-03-22T10:00:00Z", "2026-03-29T09:50:00Z", "2026-03-29T10:00:00Z"),
            Reminders.between(listOf(e), Instant.parse("2026-03-01T00:00:00Z"), Instant.parse("2026-04-01T00:00:00Z"), ROME).map { it.at.toString() })
        // "Il giorno prima alle 17" resta alle 17 anche se di notte cambia l'ora.
        val day = ev(When.allDay(LocalDate.of(2026, 3, 30))) { it.copy(alarms = listOf(Alarm(-7 * 60))) }
        assertEquals("2026-03-29T15:00:00Z", Reminders.between(listOf(day), Instant.parse("2026-03-01T00:00:00Z"), Instant.parse("2026-04-01T00:00:00Z"), ROME).single().at.toString())
    }

    @Test fun `festività italiane`() {
        assertEquals(LocalDate.of(2026, 4, 5), Holidays.easter(2026))
        assertEquals(LocalDate.of(2027, 3, 28), Holidays.easter(2027))
        assertEquals(LocalDate.of(2038, 4, 25), Holidays.easter(2038))
        assertEquals(12, Holidays.of(2025).size)
        assertTrue(Holidays.of(2026).any { it.second.startsWith("San Francesco") && it.first == LocalDate.of(2026, 10, 4) })
    }

    @Test fun `importa un file in stile Google`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            X-WR-CALNAME:Lavoro
            BEGIN:VTIMEZONE
            TZID:Ora di Roma
            X-LIC-LOCATION:Europe/Rome
            BEGIN:STANDARD
            DTSTART:19701025T030000
            TZOFFSETFROM:+0200
            TZOFFSETTO:+0100
            END:STANDARD
            END:VTIMEZONE
            BEGIN:VEVENT
            DTSTART;TZID=Ora di Roma:20260105T090000
            DTEND;TZID=Ora di Roma:20260105T093000
            RRULE:FREQ=WEEKLY;BYDAY=MO
            EXDATE;TZID=Ora di Roma:20260112T090000
            UID:Abc_DEF@google.com
            ATTENDEE;CN="Rossi, Anna";PARTSTAT=ACCEPTED:mailto:anna@example.com
            SUMMARY:Riunione\, con virgola
            DESCRIPTION:Prima riga\nseconda molto lunga che va a capo nel file perch
             é supera i settantacinque ottetti
            BEGIN:VALARM
            ACTION:DISPLAY
            TRIGGER:-P0DT0H30M0S
            END:VALARM
            END:VEVENT
            BEGIN:VEVENT
            DTSTART:20260119T100000Z
            DTEND:20260119T103000Z
            RECURRENCE-ID;TZID=Ora di Roma:20260119T090000
            UID:Abc_DEF@google.com
            SUMMARY:Spostata
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260201
            DTEND;VALUE=DATE:20260203
            UID:due@google.com
            SUMMARY:Gita
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val p = Exchange.parse(ics).single()
        assertEquals("Lavoro", p.name)
        val store = MemoryStore("a")
        assertEquals(Exchange.ImportResult(2, 0, 0), Exchange.import(p.items, "lavoro", store))
        assertEquals(Exchange.ImportResult(0, 0, 2), Exchange.import(p.items, "lavoro", store))
        val e = Event(store.row("Abc_DEF@google.com")!!.state)
        assertEquals(listOf("2026-01-05T09:00", "2026-01-19T11:00", "2026-01-26T09:00"), e.starts("2026-01-01T00:00", "2026-02-01T00:00"))
        assertEquals("Riunione, con virgola", e.master!!.title)
        assertTrue(e.master!!.description.contains("seconda") && e.master!!.description.contains("perché supera"))
        assertEquals(listOf(Alarm(-30)), e.master!!.alarms)
        assertEquals(listOf("Rossi, Anna"), e.master!!.attendees)
        assertEquals("lavoro", e.calendar)

        val out = Exchange.export(store.rows().values.map { it.state }, "Lavoro", ROME)
        assertTrue(out.lines().all { it.toByteArray().size <= 75 })
        assertTrue("BEGIN:VTIMEZONE" in out && "X-ORTIX" !in out && "PARTSTAT=ACCEPTED" in out)
        val back = Exchange.parse(out).single().items.map(::Event).first { it.uid == e.uid }
        assertEquals(e.starts("2026-01-01T00:00", "2026-06-01T00:00"), back.starts("2026-01-01T00:00", "2026-06-01T00:00"))
        assertNull(Codec.decode(ics)) // più eventi in un file: non si sincronizza da solo
        // Eliminato qui: un'importazione ripetuta non lo riporta.
        store.merge(Edits(store::nextDot).delete(e.state))
        assertEquals(0, Exchange.import(p.items, "lavoro", store).updated)
        assertTrue(store.row(e.uid)!!.state.deleted)
    }
}
