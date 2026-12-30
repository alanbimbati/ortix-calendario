package it.ortix.calendario

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import it.ortix.calendario.ui.Model
import it.ortix.calendario.ui.Ortix
import it.ortix.calendario.ui.OrtixBox
import it.ortix.calendario.ui.folderName
import it.ortix.centro.CentroOrtix
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.Rule as JUnitRule

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
class OrtixBoxTest {
    @get:JUnitRule val rule = createAndroidComposeRule<ComponentActivity>()
    private val folder = "content://com.android.externalstorage.documents/tree/primary%3AOrtix%2FCalendario"
    private val path = "/storage/emulated/0/Ortix/Calendario"

    private fun state(code: String, conflicts: Int = 0, where: String = path) = CentroOrtix.Stato(true, code, "Spiegazione di prova", where, null, 0, conflicts)

    private fun box(o: Ortix) {
        val centro = CentroOrtix(rule.activity)
        rule.setContent { OrtixBox(androidx.lifecycle.viewmodel.compose.viewModel<Model>(), centro, o, folder, path, {}, {}, {}) }
    }
    private fun see(t: String) = rule.onNodeWithText(t, substring = true).assertExists()

    @Test fun `aggiornata, con dispositivi e conflitti`() {
        box(Ortix(true, 2, state("aggiornata", 2),
            listOf(CentroOrtix.Dispositivo("Tablet di prova", true, true, 0), CentroOrtix.Dispositivo("PC di prova", false, false, 0)),
            listOf(CentroOrtix.Conflitto("copia.ics", "originale.ics", 1, 0))))
        see("✓ Sincronizzata"); see("Tablet di prova: allineato adesso"); see("PC di prova: non collegato")
        see("2 conflitti"); see("copia.ics – originale.ics"); see("Non è una copia di sicurezza")
        see("Condividi"); see("Smetti di condividere"); see("Apri Ortix")
    }

    @Test fun `non collegata non dice sincronizzata e non offre di smettere`() {
        box(Ortix(true, 1, state("non_collegata")))
        see("Non collegata"); see("Condividi")
        rule.onNodeWithText("✓ Sincronizzata").assertDoesNotExist()
        rule.onNodeWithText("Smetti di condividere").assertDoesNotExist()
    }

    @Test fun `un'altra cartella in Ortix non presta il suo stato`() {
        box(Ortix(true, 2, state("aggiornata", where = "/storage/emulated/0/Altrove")))
        see("qui ne usi un'altra"); see("Sposta lì"); see("Proponi a Ortix quella usata qui")
        rule.onNodeWithText("✓ Sincronizzata").assertDoesNotExist()
    }

    @Test fun `quando copre la cartella usata qui`() {
        val o = Ortix(true, 2, state("collegata"))
        assertTrue(o.covers(folder, path))
        assertFalse(o.covers(null, null))
        assertFalse(o.covers(folder, "/storage/emulated/0/Ortix"))
        assertTrue("memoria di un secondo utente", Ortix(true, 2, state("collegata", where = "/storage/emulated/10/Ortix/Calendario")).covers(folder, path))
        assertFalse(Ortix(true, 0, state("collegata")).covers(folder, path))
    }

    @Test fun `la cartella data da Ortix si chiama col suo percorso`() {
        val given = android.net.Uri.parse("content://it.ortix.file.cartelle/tree/it.ortix.calendario%3A")
        val s = CentroOrtix.Stato(true, "collegata", "", "/storage/emulated/0/Ortix/Calendario", given, 0, 0)
        assertEquals("Ortix/Calendario", folderName(given, Ortix(true, 2, s)).removePrefix("/storage/emulated/0/"))
        assertEquals("Cartella data da Ortix", folderName(given, null))
        assertEquals("Ortix/Calendario", folderName(android.net.Uri.parse(folder), null))
    }
}
