package it.ortix.calendario.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class SyncTest {
    private val a = Device("aaaa")
    private val b = Device("bbbb")
    private val net = FakeSyncthing(a.folder, b.folder, "NET")
    private val uid = "e1"
    private val path = "personale/e1.ics"

    private fun settle() = repeat(4) { net.run(); a.sync(); b.sync() }
    private fun shared(rule: String? = null) {
        a.save(a.edits.create(Draft(title = "Cena", calendar = "personale", time = at("2026-01-05T20:00", "2026-01-05T22:00"), rule = rule?.let(Rule::parse)), uid))
        a.sync(); settle()
        assertEquals("Cena", b.event(uid).master!!.title)
    }
    private fun same() {
        assertEquals(a.store.row(uid)!!.state, b.store.row(uid)!!.state)
        assertEquals(a.folder.files.mapValues { String(it.value.bytes) }, b.folder.files.mapValues { String(it.value.bytes) })
        assertTrue(a.folder.files.keys.none { "sync-conflict" in it })
    }

    @Test fun `campi diversi si uniscono da soli`() {
        shared()
        a.change(uid) { it.copy(title = "Cena da Anna") }
        b.change(uid) { it.copy(location = "Trastevere", alarms = listOf(Alarm(-30))) }
        a.sync(); b.sync(); settle(); same()
        val e = a.event(uid)
        assertEquals(Triple("Cena da Anna", "Trastevere", listOf(Alarm(-30))), e.master!!.let { Triple(it.title, it.location, it.alarms) })
        assertFalse(e.needsChoice)
    }

    @Test fun `stesso campo diverso, restano entrambi e la scelta arriva ovunque`() {
        shared()
        // L'orologio di b è indietro di anni: non deve contare.
        b.time -= 10L * 365 * 86400_000
        b.folder.clock = -1_000_000
        a.change(uid) { it.copy(title = "Pizza") }
        b.change(uid) { it.copy(title = "Sushi") }
        a.sync(); b.sync(); settle(); same()
        assertEquals(setOf("SUMMARY:Pizza", "SUMMARY:Sushi"), a.store.row(uid)!!.state.fields["SUMMARY"]!!.values.toSet())
        assertTrue(b.event(uid).needsChoice)
        // Una modifica ad altro non chiude il conflitto di nascosto.
        a.change(uid) { it.copy(location = "Casa") }
        assertTrue(a.event(uid).needsChoice)
        b.save(b.edits.resolve(b.store.row(uid)!!.state, "SUMMARY", "SUMMARY:Sushi"))
        a.sync(); b.sync(); settle(); same()
        assertFalse(a.event(uid).needsChoice)
        assertEquals("Sushi" to "Casa", a.event(uid).master!!.let { it.title to it.location })
    }

    @Test fun `stesso valore su entrambi non è un conflitto`() {
        shared()
        a.change(uid) { it.copy(title = "Pizza") }
        b.change(uid) { it.copy(title = "Pizza") }
        a.sync(); b.sync(); settle(); same()
        assertFalse(a.event(uid).needsChoice)
    }

    @Test fun `occorrenze diverse della stessa serie`() {
        shared("FREQ=WEEKLY")
        val oa = a.event(uid).occurrence("20260112", ROME)!!
        a.save(a.edits.delete(oa, Scope.THIS))
        val ob = b.event(uid).occurrence("20260119", ROME)!!
        b.save(b.edits.save(ob, ob.data.copy(title = "Speciale"), Scope.THIS))
        a.sync(); b.sync(); settle(); same()
        assertEquals(listOf("2026-01-05T20:00", "2026-01-19T20:00", "2026-01-26T20:00"), a.event(uid).starts("2026-01-01T00:00", "2026-01-31T00:00"))
        assertFalse(a.event(uid).needsChoice)
    }

    @Test fun `stessa occorrenza eliminata e modificata`() {
        shared("FREQ=WEEKLY")
        a.save(a.edits.delete(a.event(uid).occurrence("20260112", ROME)!!, Scope.THIS))
        val ob = b.event(uid).occurrence("20260112", ROME)!!
        b.save(b.edits.save(ob, ob.data.copy(title = "Importante"), Scope.THIS))
        a.sync(); b.sync(); settle(); same()
        assertTrue("20260112" in a.event(uid).excludedButEdited)
        assertEquals("Importante", a.event(uid).occurrence("20260112", ROME)!!.data.title)
        a.save(a.edits.resolveExcluded(a.store.row(uid)!!.state, "20260112", keep = false))
        a.sync(); settle(); same()
        assertFalse(b.event(uid).needsChoice)
        assertEquals(3, b.event(uid).starts("2026-01-01T00:00", "2026-01-31T00:00").size)
    }

    @Test fun `un evento eliminato non riappare da una copia vecchia`() {
        shared()
        val old = a.folder.text(path)
        a.save(a.edits.delete(a.store.row(uid)!!.state))
        a.sync(); settle(); same()
        assertNull(a.folder.files[path])
        assertNotNull(a.folder.files["_cestino/e1.ics"])
        // Un terzo dispositivo, spento da mesi, rimette in giro il file originale.
        b.folder.put(path, old)
        b.folder.put("personale/e1.sync-conflict-20260101-101010-ABCDEFG.ics", old)
        b.sync(); settle(); same()
        assertTrue(a.store.row(uid)!!.state.deleted && b.store.row(uid)!!.state.deleted)
        assertNull(b.folder.files[path])
        // Ripristino dal cestino.
        a.save(a.edits.restore(a.store.row(uid)!!.state))
        a.sync(); settle(); same()
        assertEquals("Cena", b.event(uid).master!!.title)
        assertNotNull(b.folder.files[path])
    }

    @Test fun `eliminato qui e modificato là`() {
        shared()
        a.save(a.edits.delete(a.store.row(uid)!!.state))
        b.change(uid) { it.copy(description = "porta il vino") }
        a.sync(); b.sync(); settle(); same()
        val s = a.store.row(uid)!!.state
        assertFalse(s.deleted)
        assertTrue(s.deleteConflict)
        assertEquals("porta il vino", a.event(uid).master!!.description)
        a.save(a.edits.delete(s)); a.sync(); settle(); same()
        assertTrue(b.store.row(uid)!!.state.deleted)
    }

    @Test fun `lapide svuotata continua a proteggere`() {
        shared()
        val old = a.folder.text(path)
        a.save(a.edits.purge(a.store.row(uid)!!.state)); a.sync(); settle(); same()
        assertFalse("Cena" in a.folder.text("_cestino/e1.ics"))
        b.folder.put(path, old); b.sync(); settle(); same()
        assertTrue(a.store.row(uid)!!.state.deleted)
    }

    @Test fun `file parziali e vuoti non toccano l'evento`() {
        shared()
        val good = a.folder.text(path)
        for (cut in listOf(0, 1, 40, good.length / 2, good.length - 3)) {
            a.folder.put(path, good.take(cut))
            val r = a.sync()
            assertEquals(listOf(path), r.broken)
            assertEquals("Cena", a.event(uid).master!!.title)
            assertEquals(good.take(cut), a.folder.text(path)) // non si sovrascrive ciò che può ancora arrivare
        }
        a.folder.put(path, good); assertTrue(a.sync().broken.isEmpty())
        // Rimasto rotto oltre l'attesa: si ripara e la copia rotta resta.
        a.folder.put(path, "BEGIN:VCALENDAR\r\nboh"); a.sync()
        a.time += SyncEngine.GRACE + 1; a.sync()
        assertEquals(good, a.folder.text(path))
        assertEquals(1, a.folder.files.keys.count { ".rotto-" in it })
    }

    @Test fun `app chiusa durante la scrittura`() {
        shared()
        a.change(uid) { it.copy(title = "Pizza") }
        a.folder.cutNextWrite = 120
        assertThrows(IllegalStateException::class.java) { a.sync() }
        assertEquals(120, a.folder.files[path]!!.bytes.size)
        net.run(); b.sync() // il pezzo arriva all'altro dispositivo, che lo ignora
        assertEquals("Cena", b.event(uid).master!!.title)
        a.sync(); settle(); same()
        assertEquals("Pizza", b.event(uid).master!!.title)
        assertTrue(a.folder.files.keys.none { "rotto" in it })
    }

    @Test fun `ordine di arrivo diverso e spostamento tra calendari`() {
        shared()
        a.change(uid) { it.copy(calendar = "lavoro") }
        b.change(uid) { it.copy(title = "Pizza") }
        a.sync(); b.sync()
        assertNotNull(a.folder.files["lavoro/e1.ics"])
        net.run { it.startsWith("personale/") }; a.sync(); b.sync()
        assertEquals("Pizza", b.event(uid).master!!.title)
        settle(); same()
        assertEquals("lavoro" to "Pizza", b.event(uid).let { it.calendar to it.master!!.title })
        assertEquals(1, b.folder.files.keys.count { it.endsWith("e1.ics") })
    }

    @Test fun `file sparito senza lapide`() {
        shared()
        a.folder.files.remove(path)
        a.sync()
        assertFalse(a.store.row(uid)!!.state.deleted)
        a.time += SyncEngine.GRACE + 1; a.sync()
        assertTrue(a.store.row(uid)!!.state.deleted)
        assertNotNull(a.folder.files["_cestino/e1.ics"])
    }

    @Test fun `cartella svuotata, si chiede`() {
        repeat(20) { i -> a.save(a.edits.create(Draft(title = "E$i", calendar = "personale", time = at("2026-01-05T20:00", "2026-01-05T22:00")), "m$i")) }
        a.sync(); a.sync()
        a.folder.files.clear()
        a.sync(); a.time += SyncEngine.GRACE * 10
        val r = a.sync()
        assertEquals(20, r.vanished.size)
        assertEquals(20, a.visible().size)
        assertTrue(a.folder.files.isEmpty())
        a.engine.settleVanished(r.vanished, restore = true); a.sync()
        assertEquals(20, a.folder.files.size)
    }

    @Test fun `permesso revocato e poi ridato`() {
        shared()
        a.folder.available = false
        a.change(uid) { it.copy(title = "Pizza") }
        assertThrows(FolderUnavailable::class.java) { a.sync() }
        a.time += SyncEngine.GRACE * 100
        assertThrows(FolderUnavailable::class.java) { a.sync() }
        assertEquals("Pizza", a.event(uid).master!!.title)
        a.folder.available = true
        a.sync(); settle(); same()
        assertEquals("Pizza", b.event(uid).master!!.title)
    }

    @Test fun `Syncthing sostituisce il file mentre lo stiamo scrivendo`() {
        shared()
        b.change(uid) { it.copy(location = "Trastevere") }; b.sync()
        val fromB = b.folder.text(path)
        a.change(uid) { it.copy(title = "Pizza") }
        a.folder.beforeWrite = { a.folder.put(path, fromB) } // la versione di b viene persa sul disco di a
        a.sync(); settle(); same()
        assertEquals("Pizza" to "Trastevere", a.event(uid).master!!.let { it.title to it.location })
    }

    @Test fun `modifica fatta da un altro programma`() {
        shared()
        a.folder.put(path, a.folder.text(path).replace("SUMMARY:Cena", "SUMMARY:Pranzo"))
        b.change(uid) { it.copy(location = "Trastevere") }; b.sync()
        a.sync(); settle(); same()
        assertEquals("Pranzo" to "Trastevere", b.event(uid).master!!.let { it.title to it.location })
        assertFalse(a.event(uid).needsChoice)
        // Un file esterno messo a mano nella cartella, letto da entrambi.
        val ics = "BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:Ext 1\nDTSTART:20260201T100000Z\nSUMMARY:Esterno\nEND:VEVENT\nEND:VCALENDAR\n"
        a.folder.put("lavoro/qualcosa.ics", ics); b.folder.put("lavoro/qualcosa.ics", ics)
        a.sync(); b.sync(); settle(); same()
        assertEquals("lavoro", b.event("Ext 1").calendar)
        assertFalse(b.event("Ext 1").needsChoice)
        assertNull(a.folder.files["lavoro/qualcosa.ics"])
    }

    @Test fun `indice ricostruibile dalla cartella`() {
        shared("FREQ=WEEKLY")
        a.save(a.edits.delete(a.event(uid).occurrence("20260112", ROME)!!, Scope.THIS)); a.sync()
        val c = Device("cccc", a.folder)
        c.sync()
        assertEquals(a.store.row(uid)!!.state, c.store.row(uid)!!.state)
    }

    @Test fun `i calendari predefiniti non si duplicano`() {
        listOf(a, b).forEach { d -> CalendarInfo.defaults.forEach { s -> d.save(s) } }
        val s = a.store.row("cal:personale")!!.state
        a.save(a.edits.calendar("personale", "Casa", "#FF0000", s))
        a.sync(); b.sync(); settle()
        assertEquals("Casa", CalendarInfo.of(b.store.row("cal:personale")!!.state).name)
        assertEquals(3, b.folder.files.size)
    }

    @Test fun `unione commutativa, associativa, idempotente e file stabile`() {
        val rnd = Random(7)
        repeat(300) {
            val base = Edits({ Dot("o", 1) }).create(Draft(title = "0", calendar = "c", time = When.allDay(LocalDate.of(2026, 1, 1))), "u")
            val counters = LongArray(3)
            val states = Array(3) { base }
            repeat(12) { step ->
                val i = rnd.nextInt(3)
                if (rnd.nextInt(3) == 0) states[i] = states[i].join(states[rnd.nextInt(3)])
                else {
                    val dot = Dot("d$i", ++counters[i])
                    val key = listOf("SUMMARY", "LOCATION", "EX/20260101", ItemState.DEL)[rnd.nextInt(4)]
                    states[i] = if (key == ItemState.DEL) (if (rnd.nextBoolean()) states[i].delete(dot, "2") else states[i].restore(dot, "3"))
                    else states[i].edit(dot, mapOf(key to if (rnd.nextInt(4) == 0) "" else if (key[0] == 'E') "1" else "$key:${rnd.nextInt(3)}"))
                }
            }
            val (x, y, z) = states
            assertEquals(x.join(y), y.join(x))
            assertEquals(x.join(y).join(z), x.join(y.join(z)))
            assertEquals(x.join(y), x.join(y).join(y))
            val all = x.join(y).join(z)
            val text = Codec.encode(all)
            assertEquals(all, Codec.decode(text))
            assertEquals(text, Codec.encode(Codec.decode(text)!!))
        }
    }

    /** Modifiche, eliminazioni, copie a metà e sincronizzazioni parziali a caso: alla fine tutti uguali e nessuna scrittura persa. */
    @Test fun `tre dispositivi a caso convergono`() {
        for (seed in 1..150) {
            val rnd = Random(seed)
            val d = listOf(Device("aaaa"), Device("bbbb"), Device("cccc"))
            val nets = listOf(FakeSyncthing(d[0].folder, d[1].folder, "AB"), FakeSyncthing(d[1].folder, d[2].folder, "BC"))
            val uids = listOf("u1", "u2", "u3")
            d[0].edits.let { e -> uids.forEach { u -> d[0].save(e.create(Draft(title = "0", calendar = "personale", time = at("2026-01-05T20:00", "2026-01-05T22:00")), u)) } }
            var word = 0
            repeat(40) {
                val x = d[rnd.nextInt(3)]
                x.folder.clock += rnd.nextInt(-50, 50)
                val u = uids[rnd.nextInt(3)]
                when (rnd.nextInt(8)) {
                    0, 1 -> if (x.store.row(u)?.state?.deleted == false) x.change(u) { it.copy(title = "t${++word}") }
                    2 -> if (x.store.row(u)?.state?.deleted == false) x.change(u) { it.copy(location = "l${++word}") }
                    3 -> if (x.store.row(u)?.state?.deleted == false && rnd.nextBoolean()) x.change(u) { it.copy(calendar = "c${rnd.nextInt(3)}") }
                    4 -> if (rnd.nextInt(3) == 0) x.store.row(u)?.let { r -> x.save(x.edits.delete(r.state)) }
                    5 -> nets[rnd.nextInt(2)].run { rnd.nextInt(3) > 0 }
                    6 -> { x.folder.cutNextWrite = rnd.nextInt(200); runCatching { x.engine.sync() }; x.folder.cutNextWrite = -1 }
                    else -> x.sync()
                }
            }
            // Il secondo giro è dopo l'attesa, quando si ripuliscono anche i pezzi di file rimasti in giro.
            repeat(2) {
                repeat(8) { d.forEach { it.sync() }; nets.forEach { it.run() } }
                d.forEach { it.time += SyncEngine.GRACE + 1 }
            }
            val expected = uids.associateWith { u -> d.mapNotNull { it.store.row(u)?.state }.reduce(ItemState::join) }
            for (x in d) {
                for (u in uids) assertEquals("seed $seed", expected[u], x.store.row(u)?.state)
                assertEquals("seed $seed", d[0].folder.files.mapValues { String(it.value.bytes) }, x.folder.files.mapValues { String(it.value.bytes) })
                assertEquals("seed $seed ${x.folder.files.keys}", 3, x.folder.files.keys.count { it.endsWith(".ics") })
            }
        }
    }
}
