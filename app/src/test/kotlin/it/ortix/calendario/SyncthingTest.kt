package it.ortix.calendario

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.ortix.calendario.data.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.spec.SecretKeySpec

/** Riconoscimento di Syncthing: segnale, chiave, stati onesti. Il server finto risponde come Syncthing 2.1.7. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncthingTest {
    private val key = "chiave-finta-di-prova"
    private lateinit var server: HttpServer
    private val port get() = server.address.port
    private val requests = ArrayList<Triple<String, String, String?>>()

    private var folders = JSONArray("""[{"id":"cal","path":"/sdcard/Sync","type":"sendreceive","paused":false,"devices":[{"deviceID":"IO"},{"deviceID":"TABLET"}]}]""")
    private var connected = true
    private var missing = 0
    private var needHere = 0
    private val missingFor = HashMap<String, Int>()
    private val online = HashSet<String>()
    private var remote = "valid"
    private val known = HashMap<String, ByteArray>()

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.createContext("/") { x -> synchronized(this) { answer(x) } }
        server.start()
    }
    @After fun stop() = server.stop(0)

    private fun answer(x: HttpExchange) {
        val path = x.requestURI.path.removePrefix("/rest/")
        val sent = x.requestHeaders.getFirst("X-API-Key")
        requests += Triple(x.requestMethod, x.requestURI.toString(), sent)
        val q = (x.requestURI.query ?: "").split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
        val body: String? = when {
            path == "noauth/health" -> """{"status":"OK"}"""
            sent != key -> { x.sendResponseHeaders(403, -1); x.close(); return }
            path == "system/status" -> """{"myID":"IO"}"""
            path == "config/folders" -> folders.toString()
            path == "config/devices" -> """[{"deviceID":"IO","name":"Telefono"},{"deviceID":"TABLET","name":"Tablet di prova"}]"""
            path == "system/connections" -> """{"connections":{"TABLET":{"connected":$connected},"PC":{"connected":${"PC" in online}}}}"""
            path == "db/status" -> """{"state":"idle","error":"","needTotalItems":$needHere}"""
            path == "db/completion" -> (missingFor[q["device"]] ?: missing).let { n -> """{"completion":100,"needItems":$n,"needDeletes":0,"needBytes":${n * 9},"globalItems":3,"remoteState":"$remote"}""" }
            path == "db/file" -> known[q["file"]]?.let { b -> JSONObject().put("local", JSONObject().put("size", b.size).put("deleted", false).put("modified", OffsetDateTime.now().toString())
                .put("blocksHash", sha(sha(b)).let { Base64.getEncoder().encodeToString(it) })).toString() }
            else -> null
        }
        val out = (body ?: "No such object in the index").toByteArray()
        x.sendResponseHeaders(if (body == null) 404 else 200, out.size.toLong()); x.responseBody.use { it.write(out) }
    }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)

    private val link get() = StLink(false, port, null, key)
    private val marked = Signals(Marker("cal"))
    private fun recent(text: String = "uno", age: Long = 5_000) = listOf(Recent("personale/a.ics", text.length.toLong(), System.currentTimeMillis() - age) { text.toByteArray() })
    private fun check(s: Signals = marked, path: String? = "/storage/emulated/0/Sync/Calendario", r: List<Recent> = recent(), l: StLink? = link) = Syncthing.check(s, path, r, l).also { v ->
        // Vale per ogni prova: mai uno stato positivo senza avviso sui file ignorati, e mai l'avviso a vuoto.
        val positive = v.title.startsWith("Aggiornata su") || v.details.any { "ha tutto" in it }
        assertEquals("avviso in $v", positive, v.warning != null)
        assertEquals("avviso nel menu in $v", v.title.startsWith("Aggiornata su"), v.shortWarning != null)
    }
    private fun know(text: String) { known["Calendario/personale/a.ics"] = text.toByteArray() }

    @Test fun `senza chiave conta solo il segnale e non si usa la rete`() {
        val v = check(l = null)
        assertEquals("Collegata a Syncthing", v.title); assertFalse(v.confirmed)
        assertEquals("Non collegata", check(Signals(), l = null).title)
        assertTrue(requests.isEmpty())
    }

    @Test fun `aggiornata solo se il dispositivo ha tutto e i file recenti sono noti`() {
        know("uno")
        val v = check()
        assertEquals("Aggiornata su Tablet di prova", v.title); assertTrue(v.confirmed)
        // Syncthing risponde ancora 100% ma non ha visto l'ultima modifica, della stessa lunghezza.
        assertEquals("In sincronizzazione", check(r = recent("due")).title)
        known.clear()
        assertEquals("In sincronizzazione", check().title)
        assertEquals("file ignorato da tempo", "Collegata a Syncthing", check(r = recent(age = 600_000)).title)
        assertTrue("solo letture", requests.all { it.first == "GET" })
    }

    @Test fun `sincronizzazione incompleta, in un verso e nell'altro`() {
        know("uno")
        missing = 2
        check().let { assertEquals("In sincronizzazione", it.title); assertEquals(listOf("Tablet di prova: mancano 2 elementi"), it.details) }
        connected = false; remote = "unknown"
        check().let { assertEquals("nulla si muove", "Collegata a Syncthing", it.title); assertTrue(it.details.single().contains("non connesso, mancano 2")) }
        missing = 0
        assertEquals("aveva già tutto", "Aggiornata su Tablet di prova", check().title)
        connected = true; remote = "valid"; needHere = 1
        assertEquals("In sincronizzazione", check().title)
    }

    @Test fun `un dispositivo ha tutto e a un altro manca qualcosa`() {
        know("uno")
        folders.getJSONObject(0).getJSONArray("devices").put(JSONObject().put("deviceID", "PC"))
        missingFor["PC"] = 2; online += "PC"; connected = false
        check().let { assertEquals("In sincronizzazione", it.title); assertTrue(it.details.any { d -> "ha tutto" in d }); assertEquals(StView.IGNORED, it.warning) }
    }

    @Test fun `in pausa, non accettata, non condivisa, sconosciuta`() {
        know("uno")
        remote = "notSharing"; check().let { assertEquals("Collegata a Syncthing", it.title); assertTrue(it.details.single().contains("accettato")) }
        folders.getJSONObject(0).put("paused", true); assertEquals("Collegata a Syncthing", check().title)
        folders.getJSONObject(0).put("paused", false).put("devices", JSONArray("""[{"deviceID":"IO"}]""")); assertEquals("Collegata a Syncthing", check().title)
        // Un segnale rimasto da un vecchio collegamento non basta se Syncthing dice di non conoscere la cartella.
        assertEquals("Non collegata", check(path = "/storage/emulated/0/Altra").title)
        assertEquals("nome simile", "Non collegata", check(path = "/storage/emulated/0/Sync2").title)
    }

    @Test fun `spento e chiave errata`() {
        val wrong = check(l = StLink(false, port, null, "un'altra-chiave"))
        assertEquals("Collegata a Syncthing", wrong.title); assertEquals(StTrouble.WRONG_KEY, wrong.trouble); assertFalse(wrong.confirmed)
        assertThrows(WrongKey::class.java) { StClient.link(port, "un'altra-chiave") }
        val l = link
        server.stop(0)
        assertEquals("Syncthing spento o non raggiungibile", check(l = l).title)
        assertThrows(java.io.IOException::class.java) { StClient.link(l.port, key) }
    }

    @Test fun `il primo contatto non manda la chiave`() {
        StClient.link(port, key)
        assertEquals("noauth/health" to null, requests.first().let { it.second.removePrefix("/rest/") to it.third })
        assertFalse(link.toString().contains(key))
    }

    @Test fun `segnale nella cartella superiore e identificativo`() {
        val top = Files.createTempDirectory("memoria").toFile(); val leaf = File(top, "Sync/Dentro/Calendario").apply { mkdirs() }
        assertFalse(Signals.above(leaf, top))
        File(top, "Sync/.stfolder").mkdir(); assertTrue(Signals.above(leaf, top))
        assertFalse("il segnale nella cartella stessa non è sopra", Signals.above(File(top, "Sync"), top))
        assertEquals("calendario", Signals.folderId("# This directory is a Syncthing folder marker.\n# Do not delete.\n\nfolderID: calendario\ncreated: 2026-12-25T09:40:00+01:00\n"))
        assertNull(Signals.folderId(""))
        assertTrue(Signals.incoming(".syncthing.a.ics.tmp")); assertTrue(Signals.conflict("a.sync-conflict-20261225-101010-ABCDEFG.ics"))
        top.deleteRecursively()
    }

    @Test fun `chiave da un'esportazione, solo quella`() {
        val xml = """<configuration><folder id="cal"><apikey>non-questa-qui</apikey></folder><gui enabled="true" tls="true"><address>127.0.0.1:8384</address><apikey>$key</apikey></gui></configuration>"""
        val zip = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, t) in listOf("key.pem" to "segreto", "config.xml" to xml)) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()) } } }.toByteArray()
        assertEquals(key, Syncthing.keyFromExport(zip.inputStream())); assertEquals(key, Syncthing.keyFromExport(xml.byteInputStream()))
        assertNull(Syncthing.keyFromExport("altro".byteInputStream()))
        assertNull(Syncthing.cleanKey("due parole qui")); assertEquals(key, Syncthing.cleanKey(" $key\n"))
    }

    @Test fun `la chiave salvata è cifrata`() {
        val app = RuntimeEnvironment.getApplication()
        val vault = SyncthingKey(app) { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        vault.save(StLink(true, 8384, "aa", key))
        assertEquals(key, vault.load()!!.key); assertEquals("aa", vault.load()!!.certificate)
        assertFalse(app.getSharedPreferences("syncthing", 0).all.toString().contains(key))
        assertNull("altra chiave del telefono", SyncthingKey(app) { SecretKeySpec(ByteArray(32) { 8 }, "AES") }.load())
        vault.forget(); assertFalse(vault.saved)
    }

    /** Con due Syncthing veri e isolati: ORTIX_ST_PORTA, ORTIX_ST_CHIAVE, ORTIX_ST_CARTELLA. */
    @Test fun `Syncthing vero`() {
        val dir = System.getenv("ORTIX_ST_CARTELLA"); assumeTrue(dir != null)
        val p = System.getenv("ORTIX_ST_PORTA")!!.toInt(); val k = System.getenv("ORTIX_ST_CHIAVE")!!
        val l = StClient.link(p, k)
        assertTrue("HTTPS con certificato fissato", l.https && l.certificate != null)
        val marker = File(dir, ".stfolder").listFiles()!!.single()
        val s = Signals(Marker(Signals.folderId(marker.readText())))
        val f = File(dir!!, "eventi/prova.ics").apply { parentFile!!.mkdirs(); writeText("prova ${System.nanoTime()}") }
        fun now() = Syncthing.check(s, dir, listOf(Recent("eventi/prova.ics", f.length(), f.lastModified()) { f.readBytes() }), l)
        assertEquals("appena scritto", StState.SYNCING, now().state)
        val end = System.currentTimeMillis() + 40_000
        while (now().state != StState.UPDATED && System.currentTimeMillis() < end) Thread.sleep(1000)
        assertEquals(now().toString(), StState.UPDATED, now().state)
        assertEquals(StTrouble.WRONG_KEY, Syncthing.check(s, dir, emptyList(), StLink(true, p, l.certificate, "chiave-errata")).trouble)
        assertEquals(StTrouble.NEW_CERTIFICATE, Syncthing.check(s, dir, emptyList(), StLink(true, p, "00", k)).trouble)
    }
}
