package it.ortix.calendario

import it.ortix.calendario.core.*
import it.ortix.centro.Trasloco
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId

private val ROME = ZoneId.of("Europe/Rome")
private fun at(start: String, end: String) = When(LocalDateTime.parse(start), LocalDateTime.parse(end), ROME, false)

private class Cartella(private val root: File) : Folder {
    override fun list(): List<Entry> = root.walkTopDown().maxDepth(2).filter { it.isFile && !it.path.contains("/.st") }
        .map { Entry(it.relativeTo(root).path, it.length(), it.lastModified()) }.toList()
    override fun read(path: String) = File(root, path).takeIf { it.isFile }?.readBytes()
    override fun write(path: String, bytes: ByteArray) { File(root, path).apply { parentFile!!.mkdirs() }.writeBytes(bytes) }
    override fun delete(path: String) { File(root, path).delete() }
}

/** File su disco, come li vede il trasferimento. */
private class Disco(private val root: File) : Trasloco.Albero {
    override fun elenco(): Map<String, Long> = root.walkTopDown().filter { it.isFile }.associate { it.relativeTo(root).path to it.length() }
    override fun leggi(percorso: String) = File(root, percorso).inputStream()
    override fun crea(percorso: String) = File(root, percorso).also { check(!it.exists()); it.parentFile!!.mkdirs() }.outputStream()
    override fun rinomina(percorso: String, nome: String) { val f = File(root, percorso); val t = File(f.parentFile, nome); check(!t.exists() && f.renameTo(t)) }
    override fun elimina(percorso: String) { File(root, percorso).delete() }
}

private fun sposta(da: File, a: File, scelte: Map<String, Trasloco.Scelta> = emptyMap()) {
    a.mkdirs()
    Trasloco.copia(Disco(da), Disco(a), Trasloco.piano(Disco(da), Disco(a)), scelte)
    assertEquals(emptyList<String>(), Trasloco.mancanti(Disco(da), Disco(a), scelte))
}

/** Spostamento della cartella del calendario (ORTIX-102), solo con eventi finti. */
class TraslocoCalendarioTest {
    private fun temp(name: String) = Files.createTempDirectory("ortix-102-$name").toFile().apply { deleteOnExit() }
    private fun all(root: File) = root.walkTopDown().filter { it.isFile && !it.path.contains("/.st") }.associate { it.relativeTo(root).path to it.readText() }.toSortedMap()
    private fun merged(path: String) = path.endsWith(".ics") && SyncEngine.relevant(path)

    private inner class Node(val name: String, val gui: Int, val port: Int) {
        val home: File = Files.createTempDirectory("ortix-st-$name").toFile()
        var dir = File(home, "Calendario").apply { mkdirs() }
        val store = MemoryStore(name)
        val edits = Edits(store::nextDot)
        var engine = SyncEngine(store, Cartella(dir))
        lateinit var process: Process
        lateinit var id: String

        fun start() {
            val conf = File(home, "conf").path
            ProcessBuilder("syncthing", "generate", "--home=$conf", "--no-port-probing").redirectErrorStream(true).redirectOutput(File(home, "gen.log")).start().waitFor()
            File(conf, "config.xml").apply {
                var x = readText()
                x = Regex("<folder .*?</folder>", RegexOption.DOT_MATCHES_ALL).replace(x, "")
                x = x.replace(Regex("<listenAddress>.*?</listenAddress>"), "<listenAddress>tcp://127.0.0.1:$port</listenAddress>")
                for (o in listOf("globalAnnounceEnabled", "localAnnounceEnabled", "relaysEnabled", "natEnabled", "crashReportingEnabled", "startBrowser"))
                    x = x.replace(Regex("<$o>.*?</$o>"), "<$o>false</$o>")
                x = x.replace(Regex("<urAccepted>.*?</urAccepted>"), "<urAccepted>-1</urAccepted>").replace(Regex("<autoUpgradeIntervalH>.*?</autoUpgradeIntervalH>"), "<autoUpgradeIntervalH>0</autoUpgradeIntervalH>")
                writeText(x)
            }
            process = ProcessBuilder("syncthing", "serve", "--home=$conf", "--no-browser", "--no-restart", "--no-upgrade", "--gui-address=127.0.0.1:$gui", "--gui-apikey=prova")
                .redirectErrorStream(true).redirectOutput(File(home, "st.log")).start()
            waitFor("avvio $name") { rest("GET", "system/ping") != null }
            id = Regex("\"myID\"\\s*:\\s*\"([^\"]+)").find(rest("GET", "system/status")!!)!!.groupValues[1]
        }

        fun rest(method: String, path: String, body: String? = null): String? = runCatching {
            val c = URI("http://127.0.0.1:$gui/rest/$path").toURL().openConnection() as HttpURLConnection
            c.requestMethod = method; c.setRequestProperty("X-API-Key", "prova"); c.connectTimeout = 1000; c.readTimeout = 5000
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
            if (c.responseCode >= 300) error("${c.responseCode} ${c.errorStream?.reader()?.readText()}")
            c.inputStream.reader().readText()
        }.getOrNull()

        fun share(folder: String, o: Node) {
            checkNotNull(rest("PUT", "config/folders/$folder", """{"id":"$folder","path":"${dir.path}","type":"sendreceive","devices":[{"deviceID":"$id"},{"deviceID":"${o.id}"}],"fsWatcherEnabled":true,"fsWatcherDelayS":1,"rescanIntervalS":3}"""))
        }
        fun move(to: File, choices: Map<String, Trasloco.Scelta> = emptyMap()) {
            sposta(dir, to, choices); dir = to
            // Come fa l'app: cartella nuova, tutto da riscrivere o unire.
            store.forgetFolder(); engine = SyncEngine(store, Cartella(to)); settle()
        }
        fun settle() { var r = engine.sync(true); var i = 0; while (r.again && i++ < 5) r = engine.sync() }
        fun titles() = store.rows().values.filter { it.state.kind != Kind.CALENDAR && !it.state.deleted }.map { Event(it.state).master!!.title }.sorted()
        fun add(title: String, uid: String) { store.merge(edits.create(Draft(title = title, calendar = "personale", time = at("2026-01-05T20:00", "2026-01-05T22:00")), uid)); settle() }
        fun pair(o: Node) {
            checkNotNull(rest("PUT", "config/devices/${o.id}", """{"deviceID":"${o.id}","name":"${o.name}","addresses":["tcp://127.0.0.1:${o.port}"]}"""))
            checkNotNull(rest("PUT", "config/folders/cal", """{"id":"cal","path":"${dir.path}","type":"sendreceive","devices":[{"deviceID":"$id"},{"deviceID":"${o.id}"}],"fsWatcherEnabled":true,"fsWatcherDelayS":1,"rescanIntervalS":3}"""))
        }
        fun online(on: Boolean, o: Node) { rest("POST", "system/${if (on) "resume" else "pause"}?device=${o.id}") }
        fun files() = dir.walkTopDown().filter { it.isFile && !it.path.contains("/.st") }.associate { it.relativeTo(dir).path to it.readText() }.toSortedMap()
    }


    private fun waitFor(what: String, seconds: Int = 60, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) { check(System.currentTimeMillis() < end) { "Tempo scaduto: $what" }; Thread.sleep(250) }
    }

    @Test fun `la versione diversa dello stesso evento si unisce e gli allegati arrivano`() {
        val a = Node("a", 0, 0); val other = Node("b", 0, 0)
        a.add("Cena", "cena"); a.add("Solo vecchia", "vecchia")
        File(a.dir, "_allegati").mkdirs()
        File(a.dir, "_allegati/abc-scontrino.txt").writeText("finto")
        other.add("Pranzo", "cena"); other.add("Già lì", "lì")
        val old = a.dir
        val before = all(old)
        val plan = Trasloco.piano(Disco(old), Disco(other.dir))
        assertEquals(listOf("personale/cena.ics"), plan.diversi.filter(::merged))
        assertEquals(1, plan.soloLa)
        a.move(other.dir, plan.diversi.associateWith { Trasloco.Scelta.DESTINAZIONE })
        assertEquals(3, a.titles().size)
        // Nessuna delle due versioni è persa: l'utente sceglie.
        assertEquals(setOf("SUMMARY:Cena", "SUMMARY:Pranzo"), a.store.row("cena")!!.state.fields["SUMMARY"]!!.values.toSet())
        assertTrue(File(a.dir, "_allegati/abc-scontrino.txt").isFile)
        assertEquals(before, all(old))
        // Un cambio successivo.
        val third = temp("terza")
        val last = all(a.dir)
        a.move(third)
        assertEquals(last, all(third))
        assertEquals(3, a.titles().size)
    }

    @Test fun `due dispositivi spostano la stessa cartella senza doppioni`() {
        assumeTrue(System.getenv("ORTIX_SYNCTHING") == "1")
        val a = Node("telefono", 28684, 28300)
        val b = Node("tablet", 28685, 28301)
        try {
            a.start(); b.start(); a.pair(b); b.pair(a)
            for (t in listOf("cena", "treno", "medico")) a.add(t, t)
            waitFor("prima copia") { a.settle(); b.settle(); a.files() == b.files() && b.titles().size == 3 }
            val old = listOf(a.dir, b.dir)
            val before = all(a.dir)
            for (n in listOf(a, b)) n.move(File(n.home, "Nuova"))
            a.share("cal2", b); b.share("cal2", a)
            fun idle(n: Node) = n.rest("GET", "db/completion?folder=cal2&device=${(if (n === a) b else a).id}")?.contains(Regex("\"completion\"\\s*:\\s*100")) == true
            waitFor("nuova cartella allineata") { a.settle(); b.settle(); idle(a) && idle(b) && a.files() == b.files() }
            Thread.sleep(4000)
            a.settle(); b.settle()
            for (n in listOf(a, b)) assertEquals(listOf("cena", "medico", "treno"), n.titles())
            assertEquals(emptyList<String>(), a.files().keys.filter { "sync-conflict" in it })
            assertEquals(a.files(), b.files())
            for (dir in old) assertEquals(before, all(dir))
            println("Nuova cartella sui due dispositivi: ${a.files().keys}")
        } finally {
            for (n in listOf(a, b)) runCatching { n.process.destroy(); n.process.waitFor(); n.home.deleteRecursively() }
        }
    }
}
