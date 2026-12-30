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
        val calls = ArrayList<String>()
    }
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        calls += method
        return if (method == "versione") Bundle().apply { putInt("versione", 1); putInt("contratto", 2) } else null
    }
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? =
        if (uri.lastPathSegment != "stato") MatrixCursor(arrayOf("nome")) else MatrixCursor(arrayOf("codice", "spiegazione", "percorso", "uri", "ultimo_arrivo", "conflitti")).apply {
            addRow(arrayOf<Any?>(code, "Spiegazione di prova", path, null, 0L, 0))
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
    private fun serve(code: String, path: String? = null) {
        OrtixFinto.code = code; OrtixFinto.path = path; OrtixFinto.calls.clear()
        Robolectric.buildContentProvider(OrtixFinto::class.java).create(CentroOrtix.AUTORITA)
    }
    private fun open() {
        Repo.settings.welcomed = true
        Repo.settings.google = "no"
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
}
