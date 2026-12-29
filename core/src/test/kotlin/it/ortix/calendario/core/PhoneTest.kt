package it.ortix.calendario.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class PhoneTest {
    private fun ms(s: String) = t(s).atZone(ROME).toInstant().toEpochMilli()
    private fun utc(s: String) = t(s).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun parse(vararg e: PhoneEvent, google: Boolean = true) = Exchange.parse(Phone.toIcs("Lavoro, casa", e.toList(), google, ROME)).single()
    private fun one(vararg e: PhoneEvent) = Event(parse(*e).items.single())

    @Test fun `evento semplice`() {
        val p = parse(PhoneEvent(1, "abc", title = "Pranzo; con Anna", description = "riga 1\nriga 2", location = "Via Prova, 1", start = ms("2026-07-01T12:30"), end = ms("2026-07-01T14:00"),
            zone = "Europe/Rome", color = "green", reminders = listOf(30, 10)))
        assertEquals("Lavoro, casa", p.name)
        val e = Event(p.items.single())
        assertEquals("abc@google.com", e.uid)
        val d = e.master!!
        assertEquals(listOf("Pranzo; con Anna", "riga 1\nriga 2", "Via Prova, 1", "green"), listOf(d.title, d.description, d.location, d.color))
        assertEquals(at("2026-07-01T12:30", "2026-07-01T14:00"), d.time)
        assertEquals(setOf(-30, -10), d.alarms.map { it.offset }.toSet())
    }

    @Test fun `serie con eccezione spostata, annullata e data esclusa`() {
        val series = PhoneEvent(7, "ser", title = "Riunione", start = ms("2026-03-23T09:00"), duration = "P3600S", zone = "Europe/Rome", rrule = "FREQ=WEEKLY;BYDAY=MO", exdate = "20260413T070000Z")
        val moved = PhoneEvent(8, "ser_x", title = "Riunione spostata", start = ms("2026-03-30T11:00"), end = ms("2026-03-30T12:00"), zone = "Europe/Rome", originalId = 7, originalTime = ms("2026-03-30T09:00"))
        val gone = PhoneEvent(9, "ser_y", start = ms("2026-04-06T09:00"), cancelled = true, zone = "Europe/Rome", originalSyncId = "ser", originalTime = ms("2026-04-06T09:00"))
        val e = one(moved, series, gone)
        // Le nove restano le nove dopo il cambio dell'ora.
        assertEquals(listOf("2026-03-23T09:00", "2026-03-30T11:00", "2026-04-20T09:00"), e.starts("2026-03-01T00:00", "2026-04-27T00:00"))
        assertEquals("Riunione spostata", e.occurrence("20260330", ROME)!!.data.title)
    }

    @Test fun `tutto il giorno, anche ripetuto`() {
        val e = one(PhoneEvent(1, "a", title = "Ferie", start = utc("2026-08-10T00:00"), end = utc("2026-08-13T00:00"), allDay = true, zone = "UTC"))
        assertEquals(When.allDay(t("2026-08-10T00:00").toLocalDate(), 3), e.master!!.time)
        val y = one(PhoneEvent(2, "b", start = utc("2026-01-06T00:00"), duration = "P1D", allDay = true, zone = "UTC", rrule = "FREQ=YEARLY", exdate = "20270106T000000Z"))
        assertEquals(listOf("2026-01-06T00:00", "2028-01-06T00:00"), y.starts("2026-01-01T00:00", "2028-12-31T00:00"))
    }

    @Test fun `eccezione senza la sua serie, evento annullato, date aggiunte, fuso UTC`() {
        val p = parse(PhoneEvent(3, "z_1", title = "Sola", start = ms("2026-05-05T10:00"), end = ms("2026-05-05T11:00"), originalSyncId = "z", originalTime = ms("2026-05-05T09:00")),
            PhoneEvent(4, "k", start = ms("2026-05-05T10:00"), cancelled = true))
        assertEquals("Sola" to "z@google.com", Event(p.items.single()).let { it.overrides.getValue("20260505").title to it.uid })
        val r = one(PhoneEvent(5, "r", start = ms("2026-05-05T10:00"), end = ms("2026-05-05T11:00"), zone = "Europe/Rome", rdate = "Europe/Rome;20260507T100000,20260509T100000"))
        assertEquals(listOf("2026-05-05T10:00", "2026-05-07T10:00", "2026-05-09T10:00"), r.starts("2026-05-01T00:00", "2026-06-01T00:00"))
        assertTrue("DTSTART:20260505T080000Z" in Phone.toIcs("x", listOf(PhoneEvent(6, start = ms("2026-05-05T10:00"), zone = "UTC")), false, ROME))
    }

    @Test fun `due importazioni e il file del sito non creano doppioni`() {
        val e = PhoneEvent(1, "abc", title = "Pranzo", start = ms("2026-07-01T12:30"), end = ms("2026-07-01T14:00"), zone = "Europe/Rome")
        val store = MemoryStore("a")
        assertEquals(1, Exchange.import(parse(e).items, "c", store).added)
        assertEquals(Exchange.ImportResult(0, 0, 1), Exchange.import(parse(e).items, "c", store))
        assertEquals(Exchange.ImportResult(0, 1, 0), Exchange.import(parse(e.copy(title = "Cena")).items, "c", store))
        val site = "BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:abc@google.com\nDTSTART:20260701T103000Z\nDTEND:20260701T120000Z\nSUMMARY:Cena\nEND:VEVENT\nEND:VCALENDAR"
        assertEquals(0, Exchange.import(Exchange.parse(site).single().items, "c", store).added)
        assertEquals(1, store.rows().size)
    }

    @Test fun `l'ora che si ripete a fine ottobre resta quella giusta`() {
        val at = java.time.Instant.parse("2026-10-25T01:00:00Z").toEpochMilli()
        val ics = Phone.toIcs("x", listOf(PhoneEvent(1, "o", start = at, end = at + 3_600_000, zone = "Europe/Rome")), true, ROME)
        assertTrue("DTSTART:20261025T010000Z" in ics && "DTEND:20261025T020000Z" in ics)
        // Un'ora prima è la prima delle due 02:00, e una serie resta nel suo fuso.
        assertTrue("DTSTART;TZID=Europe/Rome:20261025T020000" in Phone.toIcs("x", listOf(PhoneEvent(1, "o", start = at - 3_600_000, end = at - 1_800_000, zone = "Europe/Rome")), true, ROME))
        assertTrue("DTSTART;TZID=Europe/Rome:20261025T020000" in Phone.toIcs("x", listOf(PhoneEvent(1, "o", start = at, duration = "P3600S", zone = "Europe/Rome", rrule = "FREQ=DAILY")), true, ROME))
    }

    @Test fun `durate di Android`() {
        assertEquals(listOf(3600L, 5400L, 86400L, 604800L, null), listOf("P3600S", "PT1H30M", "P1D", "P1W", "boh").map(Phone::seconds))
    }
}
