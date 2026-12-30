package it.ortix.calendario

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import it.ortix.calendario.data.Repo
import it.ortix.calendario.ui.Model
import it.ortix.calendario.ui.Screen
import it.ortix.centro.CentroOrtix
import android.content.pm.ProviderInfo
import android.provider.DocumentsContract
import it.ortix.calendario.core.Draft
import it.ortix.calendario.core.When
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.junit.Rule as JUnitRule

/** Un Ortix finto: risponde come il centro della 0.9.0, con dati inventati. */
class OrtixFinto : ContentProvider() {
    companion object {
        var code = "non_assegnata"
        var path: String? = null
        var uri: String? = null
        /** La cartella in Ortix/Calendario arrivata da un altro dispositivo, non ancora assegnata. */
        var shared = false
        val calls = ArrayList<String>()
    }
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        calls += method
        return if (method == "versione") Bundle().apply { putInt("versione", 1); putInt("contratto", 2) } else null
    }
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? =
        when (uri.lastPathSegment) {
            "stato" -> MatrixCursor(arrayOf("codice", "spiegazione", "percorso", "uri", "ultimo_arrivo", "conflitti")).apply {
                addRow(arrayOf<Any?>(code, "Spiegazione di prova", path, OrtixFinto.uri, 0L, 0))
            }
            "cartella" -> MatrixCursor(arrayOf("percorso", "codice", "condivisa")).apply { if (shared) addRow(arrayOf<Any?>(uri.getQueryParameter("percorso"), "collegata", 1)) }
            else -> MatrixCursor(arrayOf("nome"))
        }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
class OrtixTest {
    @get:JUnitRule val rule = createAndroidComposeRule<MainActivity>()

    private fun install() {
        val pem = javaClass.getResource("/ortix-certificato.pem")!!.readText()
        val der = java.util.Base64.getMimeDecoder().decode(pem.lines().filterNot { it.startsWith("-----") }.joinToString(""))
        val info = SigningInfo()
        shadowOf(info).setSignatures(arrayOf(Signature(der)))
        shadowOf(RuntimeEnvironment.getApplication().packageManager).installPackage(PackageInfo().apply { packageName = CentroOrtix.PACCHETTO; signingInfo = info })
    }
    private fun serve(code: String, path: String? = null, uri: String? = null, shared: Boolean = false) {
        OrtixFinto.code = code; OrtixFinto.path = path; OrtixFinto.uri = uri; OrtixFinto.shared = shared; OrtixFinto.calls.clear()
        Robolectric.buildContentProvider(OrtixFinto::class.java).create(CentroOrtix.AUTORITA)
    }
    private fun open() {
        Repo.settings.welcomed = true
        Repo.settings.google = "no"
        Repo.settings.ortix = "mai"
        rule.runOnIdle { androidx.lifecycle.ViewModelProvider(rule.activity)[Model::class.java].apply { stack.clear(); open(Screen.Sync) } }
    }
    private fun see(t: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun absent(t: String) = rule.onAllNodesWithText(t, substring = true).assertCountEquals(0)

    @Test fun `senza Ortix si spiega e il resto resta com'era`() {
        open()
        see("Per tenere questi dati uguali sui tuoi dispositivi serve l'app Ortix.")
        see("Scegli cartella"); absent("Apri Ortix"); absent("Usa la cartella di Ortix")
    }

    @Test fun `installato ma non risponde`() {
        install()
        open()
        see("Ortix non risponde. Aprilo una volta e torna qui; se non basta, aggiornalo.")
        see("Apri Ortix"); absent("non riconosce")
    }

    @Test fun `nessuna cartella, e una richiesta che non si apre viene detta`() {
        install(); serve("non_assegnata")
        open()
        see("Nessuna cartella"); see("Spiegazione di prova")
        rule.onNodeWithText("Usa la cartella di Ortix").performScrollTo().performClick()
        see("Non sono riuscito ad aprire Ortix. Aprilo e riprova.")
        assert("richiedi_cartella" in OrtixFinto.calls)
    }

    @Test fun `la cartella di Ortix senza una cartella qui non si spaccia per sincronizzata`() {
        install(); serve("aggiornata", "/storage/emulated/0/Ortix/Calendario")
        open()
        see("In Ortix la cartella di quest'app è «"); see("Usa la cartella di Ortix")
        absent("✓ Sincronizzata"); absent("Condividi")
    }

    private fun home() {
        Repo.settings.welcomed = true
        Repo.settings.google = "no"
        runBlocking { Repo.loaded() }
        rule.runOnIdle { androidx.lifecycle.ViewModelProvider(rule.activity)[Model::class.java].stack.clear() }
    }
    /** La cartella che Ortix concede: un disco vero, visto come lo vede Android. Robolectric non ha una memoria esterna per Android 11 e oltre: le prove che la usano girano su Android 9. */
    private fun disk(): String {
        DiskProvider.root = java.nio.file.Files.createTempDirectory("ortix").toFile(); DiskProvider.revoked = false
        Robolectric.buildContentProvider(Front::class.java).create(ProviderInfo().apply {
            authority = "prova.ortix"; exported = true; grantUriPermissions = true; name = "DiskProvider"
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS; writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        })
        return DocumentsContract.buildTreeDocumentUri("prova.ortix", "root:").toString()
    }
    private fun add(title: String) = runBlocking {
        val at = java.time.LocalDate.now().atTime(20, 0)
        Repo.edit { listOf(create(Draft(title = title, calendar = "personale", time = When(at, at.plusHours(1), java.time.ZoneId.systemDefault(), false)))) }
    }
    /** Il ritorno nell'app rilegge Ortix. */
    private fun back() {
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
    }
    private fun files(text: String) = DiskProvider.root.walk().filter { it.isFile && it.readText().contains(text) }.toList()

    @Test fun `al primo avvio si propone la cartella, e il no si ricorda`() {
        install(); serve("non_assegnata")
        home()
        see("Tenere il calendario in Ortix?")
        rule.onNodeWithText("No, grazie").performClick()
        rule.waitForIdle()
        assertEquals("no", Repo.settings.ortix)
        absent("Tenere il calendario in Ortix?")
    }

    @Test fun `un calendario condiviso arrivato dopo il no si propone una volta`() {
        Repo.settings.ortix = "no"
        install(); serve("non_assegnata", shared = true)
        home()
        see("C'è un calendario condiviso")
        rule.onNodeWithText("No, grazie").performClick()
        rule.waitForIdle()
        assertEquals("mai", Repo.settings.ortix)
    }

    @Test fun `senza Ortix non si chiede niente`() {
        home()
        rule.waitForIdle()
        absent("Tenere il calendario in Ortix?")
    }

    @Test @Config(sdk = [28], qualifiers = "it-rIT-w411dp-h891dp-xhdpi") fun `aggiornamento sopra eventi nell'archivio privato, finiscono in Ortix senza doppioni`() {
        val tree = disk()
        home()
        add("PROVA ORTIX cena")
        install(); serve("non_collegata", "/storage/emulated/0/Ortix/Calendario", tree)
        back()
        see("Il calendario è in Ortix")
        assertEquals(tree, Repo.settings.folder)
        assertNull(Repo.status.value.error)
        assertEquals(1, files("SUMMARY:PROVA ORTIX cena").size)
        runBlocking { Repo.sync(full = true) }
        assertEquals(1, files("SUMMARY:PROVA ORTIX cena").size)
        assertEquals(1, Repo.snapshot.value.events.count { it.master?.title == "PROVA ORTIX cena" })
        runBlocking { Repo.leaveFolder() }
        assertEquals("mai", Repo.settings.folder ?: Repo.settings.ortix)
        assertEquals("l'archivio privato resta", 1, Repo.snapshot.value.events.count { it.master?.title == "PROVA ORTIX cena" })
    }

    @Test @Config(sdk = [28], qualifiers = "it-rIT-w411dp-h891dp-xhdpi") fun `sull'altro telefono gli eventi della cartella compaiono da soli`() {
        val tree = disk()
        // Ciò che ha scritto il primo telefono.
        DiskProvider.root.resolve("_calendari").mkdirs()
        DiskProvider.root.resolve("personale").apply { mkdirs() }.resolve("altro.ics").writeText(
            listOf("BEGIN:VCALENDAR", "VERSION:2.0", "BEGIN:VEVENT", "UID:altro", "DTSTAMP:20261230T100000Z", "DTSTART:20261231T200000Z",
                "DTEND:20261231T210000Z", "SUMMARY:PROVA ORTIX dal primo", "END:VEVENT", "END:VCALENDAR", "").joinToString("\r\n"))
        install(); serve("collegata", "/storage/emulated/0/Ortix/Calendario", tree)
        home()
        back()
        rule.waitUntil(10_000) { Repo.snapshot.value.events.any { it.master?.title == "PROVA ORTIX dal primo" } }
        assertEquals(tree, Repo.settings.folder)
        absent("Il calendario è in Ortix")
    }
}
