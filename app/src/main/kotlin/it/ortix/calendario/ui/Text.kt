package it.ortix.calendario.ui

import it.ortix.calendario.core.*
import it.ortix.calendario.data.Palette
import it.ortix.calendario.data.Repo
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Testi in italiano, usati da interfaccia, notifiche e widget. */
object Text {
    val it: Locale = Locale.ITALY
    private fun f(p: String) = DateTimeFormatter.ofPattern(p, it)
    private val hm = f("HH:mm")
    private val dayLong = f("EEEE d MMMM")
    private val dayYear = f("EEE d MMM yyyy")
    private val dayPlain = f("d MMM yyyy")
    private val dayShort = f("EEE d MMM")

    fun number(n: Int): String = java.text.NumberFormat.getIntegerInstance(it).format(n)
    fun events(n: Int): String = if (n == 1) "1 evento" else "${number(n)} eventi"
    fun dayPlain(d: LocalDate): String = dayPlain.format(d)
    fun time(t: LocalTime): String = hm.format(t)
    fun date(d: LocalDate): String = (if (d.year == LocalDate.now().year) dayShort else dayYear).format(d)
    fun dateFull(d: LocalDate): String = dayYear.format(d)
    fun dateLong(d: LocalDate): String = dayLong.format(d).replaceFirstChar { c -> c.uppercase() }
    fun weekday(d: DayOfWeek, style: TextStyle = TextStyle.SHORT): String = d.getDisplayName(style, it)
    fun initial(d: DayOfWeek): String = weekday(d).take(1).uppercase()

    // --- mesi e anni mostrati: dipendono dalle impostazioni, gli eventi no ---

    val months: Months get() = if (Repo.settings.thirteen) Months.THIRTEEN else Months.TWELVE
    fun span(d: LocalDate): MonthSpan = months.of(d)
    fun day(d: LocalDate): String = "${months.day(d)}"
    fun year(y: Int): String = if (Repo.settings.fomenko) "${Fomenko.year(y)}" else "$y"
    /** L'anno da solo, con quello normale accanto se è diverso. */
    fun yearTitle(y: Int): String = if (Repo.settings.fomenko) "${Fomenko.year(y)} ($y)" else "$y"
    fun monthName(m: MonthSpan): String {
        val n = if (m.months == Months.THIRTEEN && m.number > 6) m.number - 1 else m.number
        if (m.months == Months.THIRTEEN && m.number == 7) return "Sol"
        return java.time.Month.of(n).getDisplayName(TextStyle.FULL_STANDALONE, it).replaceFirstChar { c -> c.uppercase() }
    }
    fun month(m: MonthSpan): String = monthName(m) + if (m.year == LocalDate.now().year && !Repo.settings.fomenko) "" else " ${year(m.year)}"
    fun monthShort(d: LocalDate): String = monthName(span(d)).take(3).lowercase()
    /** Con i 13 mesi, la data normale da scrivere in piccolo: "18/6". */
    fun real(d: LocalDate): String? = if (Repo.settings.thirteen) "${d.dayOfMonth}/${d.monthValue}" else null
    /** La data secondo le impostazioni alternative; null se sono spente. */
    fun other(d: LocalDate): String? {
        val s = Repo.settings
        if (!s.thirteen && !s.fomenko) return null
        val m = span(d)
        val extra = if (!s.thirteen || months.day(d) != 29) "" else if (m.number == 13) ", giorno dell'anno" else ", giorno bisestile"
        return "${day(d)} ${monthName(m).lowercase()} ${year(d.year)}$extra (" + listOfNotNull(if (s.thirteen) "13 mesi" else null, if (s.fomenko) "anni di Fomenko" else null).joinToString(", ") + ")"
    }

    fun title(d: Draft, day: LocalDate? = null): String = when {
        d.birthday -> {
            val age = day?.let { it.year - d.time.start.year }
            val name = "Compleanno di " + d.title.ifEmpty { "…" }
            if (age != null && age in 1..150) "$name ($age)" else name
        }
        d.title.isBlank() -> "(Senza titolo)"
        else -> d.title
    }

    /** Per i compleanni l'età si conta dall'anno della serie, non da quello dell'occorrenza. */
    fun title(o: Occurrence): String {
        if (!o.data.birthday) return title(o.data)
        val birth = o.event.master?.time?.start?.year ?: return title(o.data)
        val age = o.start.year - birth
        return "Compleanno di ${o.data.title}" + if (age in 1..150) " ($age)" else ""
    }

    fun color(o: Occurrence): Int = Palette.argb(o.data.color, Repo.snapshot.value.calendar(o.event.calendar).color)

    fun whenLine(o: Occurrence): String = whenLine(o.data.time, o.start.toLocalDateTime(), o.end.toLocalDateTime(), o.data.kind)

    private fun whenLine(w: When, s: LocalDateTime, e: LocalDateTime, kind: Kind): String = when {
        w.allDay && w.days <= 1 -> dateLong(s.toLocalDate())
        w.allDay -> "${date(s.toLocalDate())} – ${date(e.toLocalDate().minusDays(1))}"
        kind == Kind.TASK || s == e -> "${dateLong(s.toLocalDate())} · ${time(s.toLocalTime())}"
        s.toLocalDate() == e.toLocalDate() -> "${dateLong(s.toLocalDate())} · ${time(s.toLocalTime())} – ${time(e.toLocalTime())}"
        else -> "${date(s.toLocalDate())}, ${time(s.toLocalTime())} – ${date(e.toLocalDate())}, ${time(e.toLocalTime())}"
    }

    /** L'orario nel fuso dell'evento, se diverso da quello del telefono. */
    fun zoneLine(o: Occurrence, device: ZoneId): String? {
        val z = o.data.time.zone ?: return null
        if (z.rules.getOffset(o.start.toInstant()) == device.rules.getOffset(o.start.toInstant())) return null
        val s = o.data.time.start
        return "${date(s.toLocalDate())}, ${time(s.toLocalTime())} – ${zone(z)}"
    }

    /** "Roma", non "Rome": il nome italiano della città del fuso. */
    fun city(z: ZoneId): String = android.icu.text.TimeZoneNames.getInstance(android.icu.util.ULocale.ITALIAN).getExemplarLocationName(z.id) ?: z.id.substringAfterLast('/').replace('_', ' ')

    fun zone(z: ZoneId): String {
        val off = z.rules.getOffset(java.time.Instant.now()).id.replace("Z", "+00:00")
        return "${city(z)} (GMT$off)"
    }

    fun rowTime(o: Occurrence, day: LocalDate): String {
        val s = o.start; val e = o.end
        val n = java.time.temporal.ChronoUnit.DAYS.between(o.firstDay, o.lastDay) + 1
        val part = if (n > 1) " (giorno ${java.time.temporal.ChronoUnit.DAYS.between(o.firstDay, day) + 1} di $n)" else ""
        return when {
            o.allDay -> part.trim()
            o.data.kind == Kind.TASK || s == e -> time(s.toLocalTime())
            n == 1L -> "${time(s.toLocalTime())} – ${time(e.toLocalTime())}"
            day == o.firstDay -> "Dalle ${time(s.toLocalTime())}$part"
            day == o.lastDay -> "Fino alle ${time(e.toLocalTime())}$part"
            else -> part.trim()
        }
    }

    fun minutes(m: Int): String = when {
        m == 0 -> "0 minuti"
        m % 10080 == 0 -> (m / 10080).let { n -> if (n == 1) "1 settimana" else "$n settimane" }
        m % 1440 == 0 -> (m / 1440).let { n -> if (n == 1) "1 giorno" else "$n giorni" }
        m % 60 == 0 -> (m / 60).let { n -> if (n == 1) "1 ora" else "$n ore" }
        else -> if (m == 1) "1 minuto" else "$m minuti"
    }

    fun alarm(a: Alarm, allDay: Boolean): String {
        a.at?.let { return "Il " + dateFull(it.atZone(ZoneId.systemDefault()).toLocalDate()) + " alle " + time(it.atZone(ZoneId.systemDefault()).toLocalTime()) }
        if (allDay) {
            val days = Math.floorDiv(a.offset, 1440)
            val t = time(LocalTime.MIDNIGHT.plusMinutes(Math.floorMod(a.offset, 1440).toLong()))
            return when {
                days == 0 -> "Il giorno stesso alle $t"
                days == -1 -> "Il giorno prima alle $t"
                days < 0 -> "${minutes(-days * 1440)} prima alle $t"
                else -> "${minutes(days * 1440)} dopo alle $t"
            }
        }
        val base = if (a.fromEnd) "la fine" else "l'inizio"
        return when {
            a.offset == 0 -> if (a.fromEnd) "Alla fine dell'evento" else "All'inizio dell'evento"
            a.offset < 0 -> minutes(-a.offset) + if (a.fromEnd) " prima della fine" else " prima"
            else -> minutes(a.offset) + " dopo $base"
        }
    }

    private val ordinals = mapOf("1" to "primo", "2" to "secondo", "3" to "terzo", "4" to "quarto", "5" to "quinto", "-1" to "ultimo")
    private fun ordinal(n: String, d: DayOfWeek): String {
        val o = ordinals[n] ?: "${n}°"
        return if (d == DayOfWeek.SUNDAY) o.dropLast(1) + "a" else o
    }

    fun nth(code: String): String {
        val d = DayOfWeek.of(DAY_CODES.indexOf(code.takeLast(2)) + 1)
        return "${ordinal(code.dropLast(2), d)} ${weekday(d, TextStyle.FULL)}"
    }

    fun rule(r: Rule?, w: When): String {
        if (r == null) return "Non si ripete"
        val n = r.interval
        val start = w.start.toLocalDate()
        val days = r.byDay.mapNotNull { c -> DAY_CODES.indexOf(c.takeLast(2)).takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) } }
        val head = when (r.freq) {
            "DAILY" -> if (n == 1) "Ogni giorno" else "Ogni $n giorni"
            "WEEKLY" -> {
                val base = if (n == 1) "Ogni settimana" else "Ogni $n settimane"
                val list = days.ifEmpty { listOf(start.dayOfWeek) }
                when {
                    list.size == 7 -> if (n == 1) "Ogni giorno" else base
                    n == 1 && list.toSet() == DayOfWeek.entries.take(5).toSet() -> "Ogni giorno feriale (da lunedì a venerdì)"
                    else -> "$base: " + list.sorted().joinToString(", ") { weekday(it, if (list.size > 2) TextStyle.SHORT else TextStyle.FULL) }
                }
            }
            "MONTHLY", "YEARLY" -> {
                val monthly = r.freq == "MONTHLY"
                val base = if (monthly) (if (n == 1) "Ogni mese" else "Ogni $n mesi") else (if (n == 1) "Ogni anno" else "Ogni $n anni")
                val pos = r.parts["BYSETPOS"]
                val day = when {
                    r.byDay.size == 1 && r.byDay[0].length > 2 -> "il ${nth(r.byDay[0])}"
                    pos != null && days.toSet() == DayOfWeek.entries.take(5).toSet() -> "il ${ordinals[pos] ?: "$pos°"} giorno feriale"
                    pos != null && days.size == 1 -> "il ${ordinal(pos, days[0])} ${weekday(days[0], TextStyle.FULL)}"
                    r.parts["BYMONTHDAY"] == "-1" -> "l'ultimo giorno"
                    r.parts["BYMONTHDAY"] != null -> "il giorno ${r.parts["BYMONTHDAY"]}"
                    monthly -> "il giorno ${start.dayOfMonth}"
                    else -> "il ${f("d MMMM").format(start)}"
                }
                "$base, " + day.replace("il ultim", "l'ultim").replace("il prima", "la prima").replace("il seconda", "la seconda")
                    .replace("il terza", "la terza").replace("il quarta", "la quarta").replace("il quinta", "la quinta")
            }
            else -> "Regola: $r"
        }
        val end = r.count?.let { if (it == 1) ", una volta" else ", $it volte" } ?: r.until(w.zone)?.let { ", fino al ${f("d MMM yyyy").format(it)}" } ?: ""
        return head + end
    }
}
