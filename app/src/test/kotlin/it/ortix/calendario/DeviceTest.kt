package it.ortix.calendario

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import it.ortix.calendario.core.*
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.StState
import it.ortix.calendario.data.StView
import it.ortix.calendario.notify.Notifier
import it.ortix.calendario.notify.ReminderReceiver
import it.ortix.calendario.notify.SystemReceiver
import it.ortix.calendario.ui.ViewMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.appwidget.AppWidgetHostView
import android.widget.ListView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose
import it.ortix.calendario.widget.AgendaWidget
import it.ortix.calendario.widget.MonthWidget
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Rule as JUnitRule

/** Una cartella vera su disco, esposta come farebbe il gestore file di Android. */
class DiskProvider : DocumentsProvider() {
    companion object { lateinit var root: File; var revoked = false }
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)
    private fun file(id: String): File { if (revoked) throw SecurityException("revocato"); return if (id == "root:") root else File(root, id.removePrefix("root:").removePrefix("/")) }
    private fun id(f: File) = "root:" + f.relativeTo(root).path.let { if (it.isEmpty()) "" else "/$it" }
    private fun MatrixCursor.add(f: File) = addRow(arrayOf<Any?>(id(f), f.name, if (f.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream", f.length(), f.lastModified(), Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_DIR_SUPPORTS_CREATE))
    override fun onCreate() = true
    override fun queryRoots(p: Array<out String>?): Cursor = MatrixCursor(arrayOf("root_id"))
    override fun queryDocument(id: String, p: Array<out String>?): Cursor = MatrixCursor(columns).apply { file(id).let { if (!it.exists()) throw FileNotFoundException(id); add(it) } }
    override fun queryChildDocuments(id: String, p: Array<out String>?, order: String?): Cursor = MatrixCursor(columns).apply { file(id).listFiles()!!.forEach { add(it) } }
    override fun openDocument(id: String, mode: String, s: CancellationSignal?): ParcelFileDescriptor = ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode))
    override fun createDocument(parent: String, mime: String, name: String): String = File(file(parent), name).also { if (mime == Document.MIME_TYPE_DIR) it.mkdir() else it.createNewFile() }.let(::id)
    override fun deleteDocument(id: String) { if (!file(id).delete()) throw FileNotFoundException(id) }
    override fun isChildDocument(parent: String, child: String) = child.startsWith(parent)
}

/** Robolectric chiama solo la vecchia forma di query, che DocumentsProvider rifiuta: qui si traduce in quella nuova. */
class Front : ContentProvider() {
    private val disk = DiskProvider()
    override fun attachInfo(c: Context, i: ProviderInfo) { super.attachInfo(c, i); disk.attachInfo(c, i) }
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = disk.query(u, p, null as Bundle?, null)
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = disk.call(method, arg, extras)
    override fun openFile(u: Uri, mode: String) = disk.openFile(u, mode)
    override fun getType(u: Uri) = disk.getType(u)
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
class DeviceTest {
    @get:JUnitRule val rule = createAndroidComposeRule<MainActivity>()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now()

    @Before fun start() {
        Repo.settings.welcomed = true; Repo.settings.google = "no"; runBlocking { Repo.loaded() }
        rule.waitForIdle()
        rule.runOnIdle { androidx.lifecycle.ViewModelProvider(rule.activity)[it.ortix.calendario.ui.Model::class.java].stack.clear() }
    }

    private fun add(title: String, at: LocalDateTime, minutes: Long = 60, alarms: List<Alarm> = emptyList(), kind: Kind = Kind.EVENT) =
        runBlocking { Repo.edit { listOf(create(Draft(kind, title = title, calendar = if (kind == Kind.TASK) "attivita" else "personale", time = When(at, at.plusMinutes(minutes), zone, false), alarms = alarms))) } }
    private fun event(title: String) = Repo.snapshot.value.events.firstOrNull { it.master?.title == title }
    private fun until(what: String, test: () -> Boolean) = try { rule.waitUntil(10_000, test) } catch (e: ComposeTimeoutException) { throw AssertionError("Mai successo: $what", e) }
    private fun day() { rule.onNodeWithContentDescription("Menu").performClick(); rule.onNode(hasText(ViewMode.DAY.label) and isSelectable()).performClick(); rule.waitForIdle() }

    @Test fun `trascina, allunga e crea toccando la griglia`() {
        val noon = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0).withHour(LocalDateTime.now().hour.coerceIn(3, 19))
        add("Spostami", noon)
        day()
        until("evento visibile") { rule.onAllNodesWithText("Spostami").fetchSemanticsNodes().isNotEmpty() }
        val hour = 60 * rule.density.density
        val node = rule.onAllNodesWithText("Spostami").onFirst()
        node.performTouchInput { down(center); advanceEventTime(800); repeat(10) { moveBy(Offset(0f, hour / 20)) }; up() }
        until("spostato") { event("Spostami")!!.master!!.time.start != noon }
        val moved = event("Spostami")!!.master!!.time
        assertEquals("la durata resta", moved.start.plusHours(1), moved.end)
        assertTrue("spostato in avanti: ${moved.start}", moved.start > noon && moved.start.minute % 15 == 0)

        rule.onNodeWithContentDescription("Cambia fine").performTouchInput { down(center); repeat(20) { moveBy(Offset(0f, hour / 20)) }; up() }
        until("allungato") { event("Spostami")!!.master!!.time.end > moved.end }
        assertEquals(moved.start, event("Spostami")!!.master!!.time.start)
        assertEquals("un'ora di dito è un'ora", moved.end.plusHours(1), event("Spostami")!!.master!!.time.end)
    }

    @Test fun `promemoria, rinvio, attivita completata e riavvio`() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        val soon = LocalDateTime.now().withNano(0).plusMinutes(90)
        app.getSharedPreferences("promemoria", 0).edit().putLong("installato", System.currentTimeMillis() - 3_600_000).commit()
        add("Futuro", soon, alarms = listOf(Alarm(-30)))
        add("Adesso", LocalDateTime.now().withNano(0).plusMinutes(29), alarms = listOf(Alarm(-30)))
        add("Comprare pane", LocalDateTime.now().withNano(0).minusMinutes(1), 0, listOf(Alarm(0)), Kind.TASK)
        Notifier.update(app, Repo.snapshot.value)
        fun titles() = manager.activeNotifications.map { it.notification.extras.getString("android.title") }.toSet()
        assertEquals(setOf("Adesso", "Comprare pane"), titles())
        val expected = soon.minusMinutes(30).atZone(zone).toInstant().toEpochMilli()
        assertEquals("sveglia per il prossimo", expected, alarms.scheduledAlarms.minOf { it.triggerAtMs })
        Notifier.update(app, Repo.snapshot.value)
        assertEquals("nessun doppione", 2, manager.activeNotifications.size)

        // Riavvio: Android cancella le sveglie e avvisa l'app.
        alarms.scheduledAlarms.toList().forEach { app.getSystemService(AlarmManager::class.java).cancel(it.operation!!) }
        assertTrue(alarms.scheduledAlarms.isEmpty())
        app.sendBroadcast(Intent(Intent.ACTION_BOOT_COMPLETED).setClass(app, SystemReceiver::class.java))
        until("sveglia rimessa dopo il riavvio") { shadowOf(android.os.Looper.getMainLooper()).idle(); alarms.scheduledAlarms.any { it.triggerAtMs == expected } }

        fun press(title: String, action: String) { val n = manager.activeNotifications.first { it.notification.extras.getString("android.title") == title }.notification
            n.actions.first { it.title == action }.actionIntent.send(); shadowOf(android.os.Looper.getMainLooper()).idle() }
        press("Comprare pane", "Completata")
        until("attività completata") { event("Comprare pane")!!.master!!.done && "Comprare pane" !in titles() }
        press("Adesso", "Posticipa 10 min")
        until("rinviato") { "Adesso" !in titles() && alarms.scheduledAlarms.any { it.triggerAtMs in System.currentTimeMillis() + 500_000..System.currentTimeMillis() + 600_000 } }
        runBlocking { Repo.edit { listOf(delete(event("Futuro")!!.state)) } }
        Notifier.update(app, Repo.snapshot.value)
        assertTrue("niente sveglia per un evento eliminato", alarms.scheduledAlarms.none { it.triggerAtMs == expected })
    }

    @Test fun `cartella condivisa, modifica da fuori e permesso revocato`() {
        DiskProvider.root = Files.createTempDirectory("cartella").toFile(); DiskProvider.revoked = false
        val authority = "prova.documenti"
        Robolectric.buildContentProvider(Front::class.java).create(ProviderInfo().apply {
            this.authority = authority; exported = true; grantUriPermissions = true; name = "DiskProvider"
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS; writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        })
        val tree: Uri = DocumentsContract.buildTreeDocumentUri(authority, "root:")
        app.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, "root:"), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)!!.use { assertTrue(it.moveToFirst()) }
        add("Cena", today.atTime(20, 0))
        runBlocking { assertNull(Repo.checkFolder(tree)); Repo.chooseFolder(tree); Repo.sync(full = true) }
        assertNull(Repo.status.value.error)
        val f = DiskProvider.root.walk().single { it.isFile && it.readText().contains("SUMMARY:Cena") }
        assertEquals("personale", f.parentFile!!.name)

        f.writeText(f.readText().replace("SUMMARY:Cena", "SUMMARY:Cena al mare")); f.setLastModified(System.currentTimeMillis() + 5000)
        runBlocking { Repo.sync(full = true) }
        assertNotNull("modifica da fuori letta", event("Cena al mare"))

        DiskProvider.revoked = true
        add("Scritto senza permesso", today.atTime(10, 0))
        runBlocking { Repo.sync(full = true) }
        assertNotNull("errore mostrato", Repo.status.value.error)
        assertNotNull("eventi intatti", event("Cena al mare")); assertNotNull(event("Scritto senza permesso"))

        DiskProvider.revoked = false
        runBlocking { Repo.sync(full = true) }
        assertNull(Repo.status.value.error)
        assertTrue("scritto appena torna il permesso", DiskProvider.root.walk().any { it.isFile && it.readText().contains("Scritto senza permesso") })
        assertEquals("nessun file di troppo", 2, DiskProvider.root.resolve("personale").listFiles()!!.size)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun `schermata con e senza segnale di Syncthing`() {
        DiskProvider.root = Files.createTempDirectory("cartella").toFile(); DiskProvider.revoked = false
        Robolectric.buildContentProvider(Front::class.java).create(ProviderInfo().apply {
            authority = "prova.documenti"; exported = true; grantUriPermissions = true; name = "DiskProvider"
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS; writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        })
        fun shot(name: String) { rule.waitForIdle(); File("build/schermate").mkdirs(); File("build/schermate/$name.png").outputStream().use { rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) } }
        fun seen(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
        runBlocking { Repo.chooseFolder(DocumentsContract.buildTreeDocumentUri("prova.documenti", "root:")); Repo.checkSyncthing() }
        rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle()
        assertTrue("stato nel menu", seen("Non collegata"))
        rule.onNode(hasText("Sincronizzazione") and isSelectable()).performClick()
        until("guida") { seen("Installa Syncthing-Fork") }; shot("syncthing-guida")

        DiskProvider.root.resolve(".stfolder").mkdir()
        DiskProvider.root.resolve(".stfolder/syncthing-folder-abc123.txt").writeText("# Do not delete.\n\nfolderID: calendario\n")
        DiskProvider.root.resolve("personale").mkdirs(); DiskProvider.root.resolve("personale/.syncthing.a.ics.tmp").writeText("BEG")
        rule.onNodeWithText("Ricontrolla").performScrollTo().performClick()
        until("collegata") { seen("Collegata a Syncthing") }
        assertTrue(seen("«calendario»") && seen("File in arrivo: 1") && seen("non che Syncthing sia acceso"))
        assertFalse("mai promesso", seen("Aggiornata su") || seen("sincronizzato"))
        shot("syncthing-collegata")
        // Ogni stato positivo ha accanto l'avviso, nella schermata e nel menu.
        fun positive(v: StView, text: String) = until("mostrato $text") { Repo.syncthing.value = v; seen(text) }
        positive(StView(StState.SYNCING, details = listOf("Tablet: ha tutto, ora non è connesso", "PC: mancano 2 elementi"), someHasAll = true), "ha tutto")
        assertTrue("avviso accanto a «ha tutto»", seen("lì il file potrebbe non esserci"))
        positive(StView(StState.UPDATED, listOf("Tablet di prova")), "Aggiornata su Tablet di prova")
        assertTrue("avviso nella schermata", seen("Se l'altro dispositivo ignora un file, Syncthing non lo segnala")); shot("syncthing-avviso")
        rule.onNodeWithContentDescription("Indietro").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle()
        positive(StView(StState.UPDATED, listOf("Tablet di prova con un nome molto lungo che non sta in una riga")), "Aggiornata su Tablet di prova con")
        rule.onNodeWithText("Qualche file può mancare: apri per i dettagli", substring = true, useUnmergedTree = true).performScrollTo().assertIsDisplayed(); shot("syncthing-avviso-menu")
        // La finestra della chiave non è qui: con i suoi campi di testo Robolectric non risulta mai fermo. È provata sull'emulatore.
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun `widget agenda e mese`() = widgets("")
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers = "+night") fun `widget con il tema scuro`() = widgets("scuro-")

    private fun widgets(prefix: String) {
        add("Cena", today.atTime(23, 0), 30)
        for ((name, w) in listOf("widget-agenda" to AgendaWidget(), "widget-mese" to MonthWidget())) {
            val views = runBlocking { w.compose(app, size = DpSize(320.dp, 320.dp)) }
            rule.runOnUiThread {
                val px = (320 * app.resources.displayMetrics.density).toInt()
                val v = views.apply(app, AppWidgetHostView(app))
                val spec = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
                v.measure(spec, spec); v.layout(0, 0, px, px)
                shadowOf(android.os.Looper.getMainLooper()).idle()
                v.measure(spec, spec); v.layout(0, 0, px, px)
                fun lists(x: View): List<ListView> = if (x is ListView) listOf(x) else if (x is ViewGroup) (0 until x.childCount).flatMap { lists(x.getChildAt(it)) } else emptyList()
                if (w is AgendaWidget) assertTrue("righe nel widget", lists(v).single().adapter.count >= 3)
                val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
                File("build/schermate").mkdirs(); File("build/schermate/$prefix$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
        }
    }
}
