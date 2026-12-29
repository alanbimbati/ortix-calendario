package it.ortix.calendario.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files

/** Una cartella vera su disco. */
class DiskFolder(private val root: File) : Folder {
    override fun list(): List<Entry> {
        if (!root.isDirectory) throw FolderUnavailable("manca $root")
        return root.walkTopDown().maxDepth(2).filter { it.isFile && !it.path.contains("/.st") }
            .map { Entry(it.relativeTo(root).path, it.length(), it.lastModified()) }.toList()
    }
    override fun read(path: String) = File(root, path).takeIf { it.isFile }?.readBytes()
    override fun write(path: String, bytes: ByteArray) { File(root, path).apply { parentFile.mkdirs() }.writeBytes(bytes) }
    override fun delete(path: String) { File(root, path).delete() }
}

/**
 * Due dispositivi con due istanze vere di Syncthing, isolate: configurazione temporanea, solo 127.0.0.1, nessun annuncio.
 * Si attiva con `ORTIX_SYNCTHING=1 ./gradlew :core:test --tests '*RealSyncthing*'`.
 */
class RealSyncthingTest {
    private inner class Node(val name: String, val gui: Int, val port: Int) {
        val home: File = Files.createTempDirectory("ortix-st-$name").toFile()
        val dir = File(home, "Calendario").apply { mkdirs() }
        val store = MemoryStore(name)
        val edits = Edits(store::nextDot)
        val engine = SyncEngine(store, DiskFolder(dir))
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

        fun pair(o: Node) {
            checkNotNull(rest("PUT", "config/devices/${o.id}", """{"deviceID":"${o.id}","name":"${o.name}","addresses":["tcp://127.0.0.1:${o.port}"]}"""))
            checkNotNull(rest("PUT", "config/folders/cal", """{"id":"cal","path":"${dir.path}","type":"sendreceive","devices":[{"deviceID":"$id"},{"deviceID":"${o.id}"}],"fsWatcherEnabled":true,"fsWatcherDelayS":1,"rescanIntervalS":3}"""))
        }
        fun online(on: Boolean, o: Node) { rest("POST", "system/${if (on) "resume" else "pause"}?device=${o.id}") }
        fun files() = dir.walkTopDown().filter { it.isFile && !it.path.contains("/.st") }.associate { it.relativeTo(dir).path to it.readText() }.toSortedMap()
    }

    private fun waitFor(what: String, seconds: Int = 40, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) { check(System.currentTimeMillis() < end) { "Tempo scaduto: $what" }; Thread.sleep(250) }
    }

    @Test fun `due dispositivi con Syncthing vero`() {
        assumeTrue(System.getenv("ORTIX_SYNCTHING") == "1")
        val a = Node("telefono", 28384, 28000)
        val b = Node("tablet", 28385, 28001)
        var conflicts = 0
        try {
            a.start(); b.start(); a.pair(b); b.pair(a)
            fun ev(title: String, uid: String) = a.store.merge(a.edits.create(Draft(title = title, calendar = "personale", time = at("2026-01-05T20:00", "2026-01-05T22:00")), uid))
            listOf("diversi", "uguali", "cancellato", "conteso").forEach { ev(it, it) }
            CalendarInfo.defaults.forEach { a.store.merge(it); b.store.merge(it) }
            fun settled() = run {
                conflicts = maxOf(conflicts, (a.files().keys + b.files().keys).count { "sync-conflict" in it })
                a.engine.sync(); b.engine.sync()
                a.files() == b.files() && a.files().keys.none { "sync-conflict" in it } && a.store.rows().mapValues { it.value.state } == b.store.rows().mapValues { it.value.state }
            }
            waitFor("prima copia") { settled() && b.store.rows().size == 7 }

            // Offline: tutti e due modificano.
            a.online(false, b); b.online(false, a)
            fun Node.set(uid: String, f: (Draft) -> Draft) { val o = Event(store.row(uid)!!.state).occurrence(null, ROME)!!; edits.save(o, f(o.data), Scope.ALL).forEach(store::merge); engine.sync() }
            a.set("diversi") { it.copy(title = "Titolo da A") }; Thread.sleep(1100)
            b.set("diversi") { it.copy(location = "Luogo da B") }
            a.set("uguali") { it.copy(title = "Pizza") }; b.set("uguali") { it.copy(title = "Sushi") }
            a.store.merge(a.edits.delete(a.store.row("cancellato")!!.state)); a.engine.sync()
            b.store.merge(b.edits.delete(b.store.row("conteso")!!.state)); b.engine.sync()
            a.set("conteso") { it.copy(description = "scritto mentre B cancellava") }
            Thread.sleep(4000)
            a.online(true, b); b.online(true, a)
            waitFor("unione") { settled() && b.store.row("diversi")!!.state["SUMMARY"] == "SUMMARY:Titolo da A" && b.store.row("cancellato")!!.state.deleted && a.store.row("conteso")!!.state.deleteConflict }

            for (n in listOf(a, b)) {
                val d = Event(n.store.row("diversi")!!.state)
                assertEquals("Titolo da A" to "Luogo da B", d.master!!.title to d.master!!.location)
                assertFalse(d.needsChoice)
                assertEquals(setOf("SUMMARY:Pizza", "SUMMARY:Sushi"), n.store.row("uguali")!!.state.fields["SUMMARY"]!!.values.toSet())
                assertFalse(n.store.row("conteso")!!.state.deleted)
            }
            assertTrue("Syncthing doveva creare almeno un conflitto", conflicts > 0)
            println("Conflitti creati da Syncthing: $conflicts\nFile finali:\n" + a.files().keys.joinToString("\n"))
        } finally {
            for (n in listOf(a, b)) runCatching { n.process.destroy(); n.process.waitFor(); n.home.deleteRecursively() }
        }
    }
}
