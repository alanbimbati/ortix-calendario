package it.ortix.calendario

import it.ortix.calendario.cronologia.Riferimento
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CronologiaTest {
    /** Il riferimento viene dalle classi originali: tools/riferimento-nc.sh. */
    @Test fun `date e feste uguali a Nuova Cronologia dal 1850 al 2249`() {
        val expected = javaClass.getResource("/riferimento-nc.txt")!!.readText().trimEnd('\n').split('\n')
        val actual = Riferimento.righe()
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (a, b) -> assertEquals(a, b) }
    }

    private val pages = java.io.File("src/main/assets/cronologia").walkTopDown().filter { it.extension in setOf("html", "js", "css", "json", "svg") && "vendor" !in it.path }.toList()

    /** Criterio 8: niente di ciò che la 1.2 di Nuova Cronologia aveva tolto, nemmeno come codice spento. */
    @Test fun `le pagine non hanno riferimenti alla Terra piana`() {
        assertTrue(pages.size >= 12)
        val banned = Regex("terra piatta|flat.?earth|cupola|firmament|\\bdome\\b|\\bDOME\\b|\\bFIRM\\b|faro|S\\.flat|id=\"piatto\"", RegexOption.IGNORE_CASE)
        pages.forEach { f -> banned.find(f.readText())?.let { throw AssertionError("${f.name}: «${it.value}»") } }
    }

    /** Criterio 6: le pagine caricano solo file dell'APK; gli indirizzi esterni sono collegamenti da toccare. */
    @Test fun `le pagine non caricano nulla dalla rete`() {
        val loads = Regex("(?:src|srcset|data|poster)\\s*=\\s*[\"']?(?:https?:)?//|url\\(\\s*[\"']?(?:https?:)?//|@import|<link[^>]+href\\s*=\\s*[\"']?(?:https?:)?//|(?:fetch|import|open)\\(\\s*[\"'`](?:https?:)?//|from\\s+[\"']https?:", RegexOption.IGNORE_CASE)
        pages.forEach { f -> loads.find(f.readText())?.let { throw AssertionError("${f.name}: «${it.value}»") } }
        assertTrue(java.io.File("src/main/assets/cronologia/www/vendor/three/build/three.module.js").length() > 1_000_000)
    }

    /** Ogni file che il codice apre dalle risorse c'è davvero: tools/pulisci-pagine.py ne toglie alcuni. */
    @Test fun `i file aperti dal codice esistono`() {
        val used = java.io.File("src/main").walkTopDown().filter { it.extension in setOf("kt", "java") }
            .flatMap { Regex("\"(cronologia/[\\w./-]+\\.\\w+)\"").findAll(it.readText()).map { m -> m.groupValues[1] } }.toSet()
        assertTrue(used.size >= 3)
        used.forEach { assertTrue(it, java.io.File("src/main/assets/$it").isFile) }
    }
}
