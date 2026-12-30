package it.ortix.calendario

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import it.ortix.calendario.cronologia.Componenti
import it.ortix.calendario.cronologia.Prove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetCronologiaTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()

    private fun save(b: Bitmap, name: String) {
        val dir = File("build/schermate").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun theme(t: String) = c.getSharedPreferences("impostazioni", Context.MODE_PRIVATE).edit().putString("tema", t).commit()

    /** Una data non si accorcia mai con i puntini: solo il titolo di una ricorrenza può farlo. */
    private val date = Regex("^\\+?\\d{1,2}( (gen|feb|mar|apr|mag|giu|lug|ago|set|ott|nov|dic))?$|–|del mese|^Mese|^Anno|giul\\.|^Prossime|^Oggi$|^Nessuna")

    private val sizes = listOf(
        400 to 464, 800 to 928, 300 to 420, 250 to 250, 330 to 300, 640 to 1000,                    // alti
        560 to 340, 480 to 380, 700 to 340, 900 to 400, 1200 to 500, 1100 to 300, 420 to 200,       // larghi
    )
    private val days = listOf(Prove.day(2026, 12, 29), Prove.day(2027, 1, 6), Prove.day(2027, 1, 7), Prove.day(2026, 6, 20), Prove.day(2028, 5, 30))

    @Test fun `il calendario di Fomenko non taglia le date a nessuna larghezza`() {
        theme("chiaro")
        var wide = 0
        for ((w, h) in sizes) for (today in days) for (mode in 0..2) for (sel in listOf(-1L, today)) for (shown in listOf(0, -3, 5)) {
            val cuts = ArrayList<String>()
            Prove.calendar(c, w, h, shown, if (shown == 0) sel else -1, mode, today, cuts)
            cuts.firstOrNull { date.containsMatchIn(it) }?.let { throw AssertionError("${w}x$h, modo $mode, giorno $today, spostato di $shown: tagliata «$it»") }
            if (Prove.wide(w, h)) wide++
        }
        assertTrue(wide > 0)
    }

    @Test fun `caratteri ingranditi non cambiano il disegno dei widget`() {
        theme("chiaro")
        val today = Prove.day(2026, 12, 29)
        val a = Prove.calendar(c, 560, 340, 0, -1, 0, today, ArrayList())
        c.resources.configuration.fontScale = 2f
        @Suppress("DEPRECATION") c.resources.updateConfiguration(c.resources.configuration, c.resources.displayMetrics)
        assertEquals(2f, c.resources.configuration.fontScale)
        assertTrue(a.sameAs(Prove.calendar(c, 560, 340, 0, -1, 0, today, ArrayList())))
    }

    @Test fun `immagini dei widget, chiare e scure`() {
        val today = Prove.day(2026, 12, 29)
        for (t in listOf("chiaro", "scuro")) {
            theme(t)
            listOf(560 to 340, 1100 to 300, 420 to 200, 900 to 400, 400 to 464, 300 to 420).forEach { (w, h) ->
                for (mode in 0..2) save(Prove.calendar(c, w, h, 0, -1, mode, today, ArrayList()), "widget-fomenko-$t-${w}x$h-$mode")
            }
            save(Prove.calendar(c, 560, 340, 0, today, 0, today, ArrayList()), "widget-fomenko-$t-560x340-giorno")
            save(Prove.calendar(c, 560, 340, 0, -1, 0, Prove.day(2027, 1, 6), ArrayList()), "widget-fomenko-$t-560x340-fuori-dal-tempo")
        }
        theme("chiaro")
        save(Prove.calendar(c, 840, 510, 0, -1, 0, today, ArrayList()), "preview_calendar")
        listOf("clock", "astro", "gleason").forEach { save(Prove.face(c, it, 480), "widget-$it") }
    }

    @Test fun `i widget della sezione esistono solo a sezione accesa`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val receivers = Regex("<receiver android:name=\"\\.cronologia\\.[^\"]+\"[^>]*>").findAll(manifest).map { it.value }.toList()
        assertEquals(6, receivers.size)
        // Spenti nel manifest da Android 12, accesi prima (WidgetManifestTest): mai senza una delle due dichiarazioni.
        receivers.forEach { assertTrue(it, "android:enabled=\"false\"" in it || "android:enabled=\"@bool/cronologia_widget\"" in it) }
        val pm = c.packageManager
        fun states() = (Componenti.widgets + it.ortix.calendario.cronologia.Widgets.Ticker::class.java).map { pm.getComponentEnabledSetting(ComponentName(c, it)) }.toSet()
        assertEquals(setOf(PackageManager.COMPONENT_ENABLED_STATE_DISABLED), states())
        Componenti.apply(c, true)
        assertEquals(setOf(PackageManager.COMPONENT_ENABLED_STATE_ENABLED), states())
        Componenti.apply(c, false)
        assertEquals(setOf(PackageManager.COMPONENT_ENABLED_STATE_DISABLED), states())
    }
}
