package it.ortix.calendario

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import it.ortix.calendario.core.*
import it.ortix.calendario.data.Repo
import it.ortix.calendario.ui.ViewMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule as JUnitRule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** L'interfaccia vera, senza emulatore: naviga nelle viste, crea, modifica, elimina, risolve un conflitto. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
class ScreensTest {
    @get:JUnitRule val rule = createAndroidComposeRule<MainActivity>()
    private val today = LocalDate.now()

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = File("build/schermate").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { (if (rule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) rule.onNode(isDialog()) else rule.onAllNodes(isRoot()).onLast()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun waitText(t: String, substring: Boolean = true) = rule.waitUntil(10_000) { rule.onAllNodesWithText(t, substring).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(t: String) { waitText(t); rule.onAllNodesWithText(t, substring = true).onFirst().performClick(); rule.waitForIdle() }
    private fun exact(t: String) { waitText(t, false); rule.onAllNodesWithText(t).onLast().performClick(); rule.waitForIdle() }
    private fun view(name: String) { rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle(); rule.onNode(hasText(name) and hasClickAction() and isSelectable()).performClick(); rule.waitForIdle() }

    private val model get() = androidx.lifecycle.ViewModelProvider(rule.activity)[it.ortix.calendario.ui.Model::class.java]

    private fun fill(greet: Boolean = false) = runBlocking {
        Repo.settings.welcomed = true
        Repo.loaded()
        waitText("Porta qui il tuo Google Calendar")
        if (!greet) { Repo.settings.google = "no"; rule.runOnIdle { model.stack.clear() } }
        Repo.edit {
            val z = ZoneId.systemDefault()
            fun e(title: String, day: Long, h: Int, m: Int, len: Long, rule: Rule? = null, color: String = "", place: String = "") =
                create(Draft(title = title, calendar = "personale", time = today.plusDays(day).atTime(h, m).let { When(it, it.plusMinutes(len), z, false) }, rule = rule, color = color, location = place, alarms = listOf(Alarm(-30))))
            listOf(
                e("Pranzo con Anna", 0, 12, 30, 90, place = "Trattoria Esempio"), e("Palestra", 0, 18, 30, 60, Rule.of("WEEKLY"), "green"), e("Regali", 0, 18, 0, 90, color = "gold"),
                e("Dentista", -1, 15, 0, 60, color = "red"), e("Riunione", 1, 9, 30, 60, Rule.of("DAILY"), "royalblue"),
                create(Draft(title = "Vacanza in montagna", calendar = "personale", time = When.allDay(today.plusDays(2), 5), color = "orangered")),
                create(Draft(Kind.TASK, title = "Annaffiare", calendar = "attivita", time = When.allDay(today))),
                create(Draft(birthday = true, title = "Mario", calendar = "compleanni", time = When.allDay(today.plusDays(1).withYear(1986)), rule = Rule.birthday(today.plusDays(1)))),
            )
        }
    }

    @Test fun `viste, creazione, ricerca, cestino e conflitto`() {
        fill()
        waitText("Pranzo con Anna"); shot("mese")
        view("Agenda"); waitText("Trattoria Esempio"); shot("agenda")
        view("Giorno"); waitText("Pranzo con Anna"); shot("giorno")
        view("3 giorni"); waitText("Pranzo"); shot("tre-giorni")
        view("Settimana"); shot("settimana")
        view("Anno"); shot("anno")
        rule.onNodeWithContentDescription("Menu").performClick(); shot("menu")
        rule.onNode(hasText("Agenda") and isSelectable()).performClick()

        rule.onNodeWithContentDescription("Crea").performClick(); shot("piu")
        rule.onNodeWithText("Evento").performClick()
        rule.onNodeWithText("Aggiungi titolo").performTextInput("Cinema")
        tap("Non si ripete"); shot("ripetizione"); tap("Ogni giorno")
        shot("editor"); tap("Salva")
        rule.waitUntil(10_000) { Repo.snapshot.value.events.any { it.master?.title == "Cinema" && it.rule != null } }

        rule.onNodeWithContentDescription("Cerca").performClick()
        rule.onNodeWithText("Titolo, luogo", substring = true).performTextInput("cine")
        waitText("si ripete"); shot("ricerca"); rule.onAllNodesWithText("Cinema").onLast().performClick(); shot("dettaglio")
        rule.onNodeWithContentDescription("Elimina").performClick(); shot("elimina")
        tap("Tutti gli eventi"); tap("OK")
        rule.waitUntil(10_000) { Repo.snapshot.value.trash.any { it.master?.title == "Cinema" } }

        // Conflitto: due versioni dello stesso titolo.
        runBlocking {
            val s = Repo.snapshot.value.events.first { it.master?.title == "Pranzo con Anna" }.state
            Repo.edit { listOf(s.edit(Dot("altro", 1), mapOf("SUMMARY" to "SUMMARY:Pranzo con Bruno"))) }
            Repo.edit { listOf(s.edit(Dot("terzo", 1), mapOf("SUMMARY" to "SUMMARY:Pranzo di lavoro"))) }
        }
        assertEquals(1, Repo.snapshot.value.needChoice.size)
        rule.onNodeWithContentDescription("Indietro").performClick()
        tap("due versioni"); shot("conflitto"); tap("Pranzo con Bruno")
        rule.waitUntil(10_000) { Repo.snapshot.value.needChoice.isEmpty() }
        assertTrue(Repo.snapshot.value.events.any { it.master?.title == "Pranzo con Bruno" })
    }

    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-night-xhdpi") fun `tema scuro e schermate secondarie`() {
        fill()
        waitText("Pranzo con Anna"); shot("scuro-mese")
        view("Settimana"); shot("scuro-settimana")
        view("Agenda"); waitText("Trattoria Esempio"); shot("scuro-agenda")
        for ((name, file) in listOf("Calendari" to "calendari", "Sincronizzazione" to "sincronizzazione", "Cestino" to "cestino", "Impostazioni" to "impostazioni")) {
            rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle()
            rule.onNode(hasText(name) and hasClickAction() and isSelectable()).performClick(); shot("scuro-$file")
            rule.onNodeWithContentDescription("Indietro").performClick(); rule.waitForIdle()
        }
        provider()
        rule.runOnIdle { model.open(it.ortix.calendario.ui.Screen.Welcome) }
        waitText("Porta qui"); shot("scuro-benvenuto"); exact("Importa"); waitText("1 da aggiungere"); shot("scuro-google-calendari")
        tap("Importa 1 evento"); waitText("Importazione finita"); shot("scuro-google-fine")
        rule.runOnIdle { model.stack.clear(); model.open(it.ortix.calendario.ui.Screen.FileGuide) }; shot("scuro-google-file")
    }

    private val radio = androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)
    private fun back() { rule.onAllNodesWithContentDescription("Indietro").onLast().performClick(); rule.waitForIdle() }
    private fun settings() { rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle(); rule.onNode(hasText("Impostazioni") and hasClickAction() and isSelectable()).performClick(); rule.waitForIdle() }

    @Test fun `tredici mesi e anni di Fomenko`() {
        fill()
        waitText("Pranzo con Anna")
        val files = Repo.snapshot.value.events.associate { it.uid to it.state }
        val m = model
        settings()
        rule.onNodeWithText("Cronologia").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Sezione Cronologia").performClick(); rule.waitForIdle()
        rule.onNodeWithText("13 mesi da 28 giorni").performScrollTo().performClick()
        rule.onNodeWithText("Anni di Fomenko").performScrollTo().performClick()
        waitText("(13 mesi, anni di Fomenko)"); shot("tredici-impostazioni"); back(); back()
        // Il 1° Sol 2026 è il 18 giugno; il giorno dell'anno è il 31 dicembre.
        rule.runOnIdle { m.show(ViewMode.MONTH, LocalDate.of(2026, 6, 18)) }
        waitText("Sol 874"); rule.onAllNodesWithText("18/6").onFirst().assertExists(); shot("tredici-mese")
        rule.runOnIdle { m.show(ViewMode.MONTH, LocalDate.of(2026, 12, 31)) }
        waitText("Dicembre 874"); rule.onAllNodesWithText("31/12").onFirst().assertExists(); shot("tredici-dicembre")
        rule.onNodeWithContentDescription("Scegli una data").performClick(); shot("tredici-striscia"); rule.onNodeWithContentDescription("Scegli una data").performClick()
        rule.runOnIdle { m.show(ViewMode.YEAR, LocalDate.of(2026, 6, 18)) }
        waitText("874 (2026)"); for (n in listOf("Gennaio", "Giugno", "Sol", "Luglio", "Dicembre")) rule.onAllNodesWithText(n).onFirst().assertExists()
        shot("tredici-anno")
        rule.onNodeWithText("Sol").performClick(); waitText("Sol 874")
        assertEquals(LocalDate.of(2026, 6, 18).let { if (today in Months.THIRTEEN.of(it)) today else it }, m.date)
        rule.runOnIdle { m.show(ViewMode.WEEK, today) }; shot("tredici-settimana")
        rule.runOnIdle { m.show(ViewMode.AGENDA, today) }; waitText("Trattoria Esempio"); shot("tredici-agenda")
        tap("Pranzo con Anna"); waitText("(13 mesi, anni di Fomenko)"); shot("tredici-dettaglio"); rule.runOnIdle { m.back() }
        // Gli eventi non sono stati toccati, e spegnendo tutto torna come prima.
        assertEquals(files, Repo.snapshot.value.events.associate { it.uid to it.state })
        Repo.settings.thirteen = false; Repo.settings.fomenko = false
        rule.runOnIdle { m.show(ViewMode.YEAR, LocalDate.of(2026, 6, 18)) }
        waitText("2026"); rule.onAllNodesWithText("Sol").assertCountEquals(0)
    }

    @Test fun `la sezione Cronologia si accende, mostra il mese XIII e si spegne`() {
        fill()
        waitText("Pranzo con Anna")
        rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("Cronologia").assertCountEquals(0)
        rule.onNode(hasText("Mese") and isSelectable()).performClick(); rule.waitForIdle()
        rule.runOnIdle { model.open(it.ortix.calendario.ui.Screen.Cronologia) }; rule.waitForIdle()
        shot("cronologia-impostazioni-spenta")
        rule.onNodeWithText("Sezione Cronologia").performClick(); rule.waitForIdle(); shot("cronologia-impostazioni"); back()
        rule.runOnIdle { model.section = true }; rule.waitForIdle(); shot("cronologia-oggi")
        rule.onNodeWithText("13 mesi").performClick(); rule.waitForIdle()
        rule.runOnIdle { model.sectionDay = LocalDate.of(2026, 12, 29) }
        waitText("Mese XIII · 874"); rule.onAllNodesWithText("21 del mese XIII").onFirst().assertExists(); shot("cronologia-mese")
        rule.onNode(hasText("Settimana") and radio).performClick(); rule.waitForIdle(); shot("cronologia-settimana")
        rule.onNode(hasText("Agenda") and radio).performClick(); rule.waitForIdle(); shot("cronologia-agenda")
        rule.runOnIdle { model.sectionView = 0; model.sectionDay = LocalDate.of(2027, 1, 6) }
        waitText("Vigilia"); shot("cronologia-vigilia")
        rule.onNodeWithText("Orologio").performClick(); waitText("L'astrolabio"); Thread.sleep(2500); shot("cronologia-orologio")
        rule.runOnIdle { model.sectionTab = 0 }; rule.waitForIdle(); Thread.sleep(2500); shot("cronologia-oggi-orologio")
        rule.onNodeWithText("Widget").performClick(); waitText("13 mesi con i tuoi eventi"); Thread.sleep(1500); shot("cronologia-widget")
        val day = it.ortix.calendario.cronologia.Prove.day(today.year, today.monthValue, today.dayOfMonth)
        for ((w, h) in listOf(640 to 640, 1000 to 500, 500 to 500)) for (mode in 0..2) File("build/schermate/widget-eventi-${w}x$h-$mode.png").outputStream().use { out ->
            it.ortix.calendario.cronologia.Prove.events(rule.activity, w, h, 2f, mode, day).compress(Bitmap.CompressFormat.PNG, 90, out)
        }
        rule.runOnIdle { model.sectionTab = 0 }; rule.waitForIdle()
        rule.runOnIdle { model.open(it.ortix.calendario.ui.Screen.Cronologia) }; rule.waitForIdle()
        rule.onNodeWithText("Luogo").performScrollTo().performClick(); tap("Roma"); waitText("Roma"); shot("cronologia-impostazioni-luogo")
        rule.onNodeWithText("Sezione Cronologia").performScrollTo().performClick(); rule.waitForIdle(); back()
        rule.onNodeWithContentDescription("Cerca").assertExists(); shot("cronologia-spenta")
        assertTrue(!Repo.settings.thirteen && !Repo.settings.fomenko)
    }

    @Test fun `chi aveva i 13 mesi ritrova la scelta e la sezione accesa`() {
        val c = rule.activity
        val p = c.getSharedPreferences("impostazioni", 0)
        p.edit().clear().putBoolean("tredici", true).commit()
        val s = it.ortix.calendario.data.Settings(c)
        assertTrue(s.cronologia && s.thirteen && !s.fomenko)
        p.edit().clear().commit()
        assertTrue(!it.ortix.calendario.data.Settings(c).cronologia)
    }

    /** L'archivio calendari di Android, con un account finto. */
    class FakeCalendars : ContentProvider() {
        companion object { var empty = false }
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, sort: String?): Cursor {
            val now = LocalDate.now().atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val z = ZoneId.systemDefault().id
            val rows: List<Map<String, Any?>> = when (uri.lastPathSegment) {
                "calendars" -> if (empty) emptyList() else listOf(
                    mapOf("_id" to 1L, "calendar_displayName" to "Lavoro", "account_name" to "prova@example.com", "account_type" to "com.google", "ownerAccount" to "prova@example.com", "sync_events" to 1, "calendar_color" to 0xFF0B8043.toInt()),
                    mapOf("_id" to 2L, "calendar_displayName" to "Festività in Italia", "account_name" to "prova@example.com", "account_type" to "com.google", "ownerAccount" to "it.italian#holiday@group.v.calendar.google.com", "sync_events" to 1, "calendar_color" to 0xFF616161.toInt()),
                    mapOf("_id" to 3L, "calendar_displayName" to "Palestra", "account_name" to "prova@example.com", "account_type" to "com.google", "ownerAccount" to "abc@group.calendar.google.com", "sync_events" to 0, "calendar_color" to 0xFF8E24AA.toInt()))
                "reminders" -> listOf(mapOf("event_id" to 10L, "minutes" to 15, "method" to 1), mapOf("event_id" to 10L, "minutes" to 60, "method" to 2))
                "attendees" -> listOf(mapOf("event_id" to 10L), mapOf("event_id" to 10L))
                else -> listOf(
                    mapOf("_id" to 10L, "calendar_id" to 1L, "_sync_id" to "abc", "title" to "Riunione importata", "dtstart" to now, "duration" to "P3600S", "eventTimezone" to z, "rrule" to "FREQ=WEEKLY", "eventColor" to 0xFFD60001.toInt()),
                    mapOf("_id" to 11L, "calendar_id" to 1L, "_sync_id" to "abc_1", "eventStatus" to 2, "dtstart" to now + 604_800_000, "originalInstanceTime" to now + 604_800_000, "original_id" to 10L, "original_sync_id" to "abc", "eventTimezone" to z),
                    mapOf("_id" to 13L, "calendar_id" to 1L, "_sync_id" to "boh", "title" to "Senza quando"),
                    mapOf("_id" to 12L, "calendar_id" to 2L, "_sync_id" to "fes", "title" to "Festa finta", "dtstart" to now, "dtend" to now, "allDay" to 0))
            }.filter { r ->
                val id = Regex("calendar_id=(\\d+)").find(where.orEmpty())?.groupValues?.get(1)?.toLong()
                id == null || r["calendar_id"] == id
            }
            return MatrixCursor(columns!!).apply { rows.forEach { r -> addRow(columns.map { r[it] }) } }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, v: ContentValues?): Uri = error("l'app non deve scrivere")
        override fun delete(uri: Uri, w: String?, a: Array<String>?): Int = error("l'app non deve scrivere")
        override fun update(uri: Uri, v: ContentValues?, w: String?, a: Array<String>?): Int = error("l'app non deve scrivere")
    }

    private fun provider(empty: Boolean = false) {
        FakeCalendars.empty = empty
        Robolectric.buildContentProvider(FakeCalendars::class.java).create(ProviderInfo().apply { authority = "com.android.calendar" })
        shadowOf(rule.activity.application).grantPermissions(android.Manifest.permission.READ_CALENDAR)
    }
    private fun menu() { rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle(); rule.onNode(hasText("Importa da Google Calendar") and hasClickAction()).performClick(); rule.waitForIdle() }

    @Test fun `primo avvio, importa dal telefono, ripeti, annulla`() {
        fill(greet = true)
        shot("google-benvenuto")
        provider()
        exact("Importa"); waitText("1 da aggiungere"); waitText("Non sincronizzato"); shot("google-calendari")
        tap("Importa 1 evento")
        waitText("Importazione finita"); shot("google-fine")
        for (t in listOf("Senza quando", "Festività in Italia", "Palestra", "Promemoria via email", "Android non li mostra")) rule.onAllNodesWithText(t, substring = true).onFirst().assertExists()
        assertEquals("fatta", Repo.settings.google); assertTrue(!Repo.settings.offerGoogle(today.plusDays(400)))
        val s = Repo.snapshot.value
        val e = s.events.single { it.uid == "abc@google.com" }
        assertEquals("Riunione importata", e.master!!.title)
        assertEquals("red", e.master!!.color)
        assertEquals(listOf(Alarm(-15)), e.master!!.alarms)
        assertEquals("Lavoro" to "#0B8043", s.calendar(e.calendar).let { it.name to it.color })
        // Le festività non sono scelte in partenza; la settimana dopo la riunione è annullata.
        assertTrue(s.events.none { it.master?.title == "Festa finta" })
        assertEquals(listOf(today, today.plusDays(14)), s.between(today, today.plusDays(15), emptySet()).filter { it.event.uid == e.uid }.map { it.firstDay })
        tap("Vai al calendario"); waitText("Pranzo con Anna")

        menu(); waitText("Sono già tutti qui"); shot("google-ripetuta"); exact("Fine"); waitText("Era già tutto qui"); back()
        assertEquals(s.events.map { it.state }, Repo.snapshot.value.events.map { it.state })
        menu(); waitText("Ultima importazione"); tap("Annulla importazione"); shot("google-annulla")
        rule.onAllNodesWithText("Annulla importazione").onLast().performClick()
        rule.waitUntil(10_000) { Repo.snapshot.value.events.none { it.uid == "abc@google.com" } }
        assertTrue(Repo.snapshot.value.calendars.none { it.name == "Lavoro" })
        assertEquals(s.events.size - 1, Repo.snapshot.value.events.size)
        waitText("1 da aggiungere"); tap("Importa 1 evento"); waitText("Importazione finita")
        assertEquals(s.events.map { it.uid }.toSet(), Repo.snapshot.value.events.map { it.uid }.toSet())
        assertTrue(Repo.snapshot.value.calendars.any { it.name == "Lavoro" })
    }

    @Test fun `più tardi, no grazie, telefono senza Google, file zip`() {
        fill(greet = true)
        tap("Più tardi")
        assertTrue(!Repo.settings.offerGoogle(today)); assertTrue(!Repo.settings.offerGoogle(today.plusDays(2))); assertTrue(Repo.settings.offerGoogle(today.plusDays(3)))
        rule.runOnIdle { model.open(it.ortix.calendario.ui.Screen.Welcome) }; tap("No grazie")
        assertTrue(!Repo.settings.offerGoogle(today.plusDays(400)))
        rule.runOnIdle { model.open(it.ortix.calendario.ui.Screen.Google()) }; waitText("Mostra i calendari"); shot("google-permesso"); back()
        provider(empty = true)
        rule.runOnIdle { model.open(it.ortix.calendario.ui.Screen.Google()) }
        waitText("non c'è nessun calendario di Google"); shot("google-senza-calendari")

        fun ics(name: String, vararg e: String) = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nX-WR-CALNAME:$name\r\n" + e.joinToString("") { "BEGIN:VEVENT\r\n$it\r\nEND:VEVENT\r\n" } + "END:VCALENDAR\r\n"
        val zip = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z ->
            for ((n, t) in listOf("prova@example.com.ics" to ics("Lavoro", "UID:1@google.com\r\nDTSTART:20190301T090000Z\r\nDTEND:20190301T100000Z\r\nSUMMARY:Vecchio", "UID:2@google.com\r\nDTSTART;VALUE=DATE:20270101\r\nDTEND;VALUE=DATE:20270103\r\nSUMMARY:Ferie"),
                "casa@group.calendar.google.com.ics" to ics("Lavoro", "UID:3@google.com\r\nDTSTART:20260301T090000Z\r\nDTEND:20260301T100000Z\r\nSUMMARY:Altro"), "rotto@example.com.ics" to "BEGIN:VCALENDAR\r\nBEGIN:VEVENT")) {
                z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry()
            }
        } }.toByteArray()
        val uri = Uri.parse("content://prova/calendari.zip")
        shadowOf(rule.activity.contentResolver).registerInputStreamSupplier(uri) { zip.inputStream() }
        rule.runOnIdle { model.open(it.ortix.calendario.ui.Screen.FromFile(uri)) }
        waitText("3 da aggiungere"); waitText("1 mar 2019"); shot("google-zip")
        tap("Importa 3 eventi"); waitText("Importazione finita"); waitText("rotto@example.com"); shot("google-zip-fine")
        // Due calendari con lo stesso nome restano due.
        assertEquals(2, Repo.snapshot.value.events.filter { it.uid.endsWith("@google.com") }.map { it.calendar }.distinct().size)
        rule.runOnIdle { model.stack.clear(); model.open(it.ortix.calendario.ui.Screen.Import(uri)) }
        waitText("3 eventi"); shot("google-finestra")
        rule.onNodeWithText("Annulla").performClick()
    }
}
