package it.ortix.calendario.core

/** Una riga iCalendar già "srotolata": NOME;PARAMETRI:VALORE. I parametri restano come testo per non perdere nulla. */
data class Line(val name: String, val params: String, val value: String) {
    override fun toString() = if (params.isEmpty()) "$name:$value" else "$name;$params:$value"

    fun param(key: String): String? = splitOutsideQuotes(params, ';')
        .firstOrNull { it.substringBefore('=').equals(key, true) }
        ?.substringAfter('=', "")?.trim('"')

    fun withParam(key: String, value: String?): Line {
        val rest = splitOutsideQuotes(params, ';').filter { it.isNotEmpty() && !it.substringBefore('=').equals(key, true) }
        val quoted = value?.let { if (it.any { c -> c in ":;," }) "\"$it\"" else it }
        return copy(params = (rest + listOfNotNull(quoted?.let { "$key=$it" })).joinToString(";"))
    }

    companion object {
        fun parse(text: String): Line? {
            var quoted = false
            var colon = -1
            var semi = -1
            for (i in text.indices) {
                when (text[i]) {
                    '"' -> quoted = !quoted
                    ';' -> if (!quoted && semi < 0) semi = i
                    ':' -> if (!quoted) { colon = i; break }
                }
            }
            if (colon <= 0) return null
            val nameEnd = if (semi in 1 until colon) semi else colon
            val params = if (nameEnd == colon) "" else text.substring(nameEnd + 1, colon)
            return Line(text.substring(0, nameEnd).uppercase(), params, text.substring(colon + 1))
        }

        private fun splitOutsideQuotes(s: String, sep: Char): List<String> {
            if (s.isEmpty()) return emptyList()
            val out = ArrayList<String>()
            var quoted = false
            var from = 0
            for (i in s.indices) {
                if (s[i] == '"') quoted = !quoted
                else if (s[i] == sep && !quoted) { out += s.substring(from, i); from = i + 1 }
            }
            out += s.substring(from)
            return out
        }
    }
}

class Component(val name: String) {
    val lines = ArrayList<Line>()
    val children = ArrayList<Component>()

    fun first(name: String) = lines.firstOrNull { it.name == name }

    fun flatten(): List<Line> = buildList {
        add(Line("BEGIN", "", name))
        addAll(lines)
        children.forEach { addAll(it.flatten()) }
        add(Line("END", "", name))
    }
}

/** Il file non è (ancora) un iCalendar completo: tipicamente una copia a metà. */
class IncompleteIcs(message: String) : Exception(message)

object Ics {
    /** Restituisce i VCALENDAR contenuti nel testo. Lancia [IncompleteIcs] se il testo è vuoto o troncato. */
    fun parse(text: String): List<Component> {
        val result = ArrayList<Component>()
        val stack = ArrayList<Component>()
        for (raw in unfold(text.removePrefix("\uFEFF"))) {
            if (raw.isBlank()) continue
            val line = Line.parse(raw) ?: continue
            when (line.name) {
                "BEGIN" -> stack += Component(line.value.trim().uppercase())
                "END" -> {
                    val done = stack.removeLastOrNull() ?: throw IncompleteIcs("END senza BEGIN")
                    if (!done.name.equals(line.value.trim(), true)) throw IncompleteIcs("END:${line.value} inatteso")
                    if (stack.isEmpty()) result += done else stack.last().children += done
                }
                else -> stack.lastOrNull()?.lines?.add(line)
            }
        }
        if (stack.isNotEmpty()) throw IncompleteIcs("manca END:${stack.last().name}")
        val calendars = result.filter { it.name == "VCALENDAR" }
        if (calendars.isEmpty()) throw IncompleteIcs("nessun VCALENDAR")
        return calendars
    }

    private fun unfold(text: String): List<String> {
        val out = ArrayList<StringBuilder>()
        for (l in text.split("\r\n", "\n", "\r")) {
            if (l.isNotEmpty() && (l[0] == ' ' || l[0] == '\t') && out.isNotEmpty()) out.last().append(l, 1, l.length)
            else out += StringBuilder(l)
        }
        return out.map { it.toString() }
    }

    /** Righe da 75 ottetti al massimo, senza spezzare i caratteri UTF-8. */
    fun write(lines: List<Line>): String = buildString {
        for (l in lines) {
            val s = l.toString()
            var octets = 0
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                val size = when { cp < 0x80 -> 1; cp < 0x800 -> 2; cp < 0x10000 -> 3; else -> 4 }
                if (octets + size > 75) { append("\r\n "); octets = 1 }
                appendCodePoint(cp)
                octets += size
                i += Character.charCount(cp)
            }
            append("\r\n")
        }
    }

    fun escape(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
        .replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")

    fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                i++
                out.append(if (s[i] == 'n' || s[i] == 'N') '\n' else s[i])
            } else out.append(c)
            i++
        }
        return out.toString()
    }
}
