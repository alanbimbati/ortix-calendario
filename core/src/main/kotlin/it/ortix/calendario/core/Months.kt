package it.ortix.calendario.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Come dividere l'anno in mesi. Serve solo a mostrare le date: gli eventi restano nel calendario normale.
 * [THIRTEEN] è il calendario fisso internazionale: 13 mesi da 28 giorni, più il giorno dell'anno (29 dicembre)
 * e nei bisestili il giorno bisestile (29 giugno).
 */
enum class Months(val count: Int) {
    TWELVE(12), THIRTEEN(13);

    fun of(d: LocalDate): MonthSpan = if (this == TWELVE) MonthSpan(this, d.year, d.monthValue) else {
        val n = d.dayOfYear - if (d.isLeapYear && d.dayOfYear > LEAP_DAY) 1 else 0
        when {
            d.isLeapYear && d.dayOfYear == LEAP_DAY -> MonthSpan(this, d.year, 6)
            else -> MonthSpan(this, d.year, minOf((n - 1) / 28 + 1, 13))
        }
    }

    /** Il numero del giorno nel suo mese: con i 13 mesi, 29 solo nei due giorni in più. */
    fun day(d: LocalDate): Int = if (this == TWELVE) d.dayOfMonth else ChronoUnit.DAYS.between(of(d).first, d).toInt() + 1

    fun at(index: Int): MonthSpan = MonthSpan(this, FIRST_YEAR + Math.floorDiv(index, count), Math.floorMod(index, count) + 1)

    companion object {
        const val FIRST_YEAR = 1900
        /** Il 169° giorno di un anno bisestile, 17 giugno. */
        private const val LEAP_DAY = 169
    }
}

data class MonthSpan(val months: Months, val year: Int, val number: Int) {
    val first: LocalDate get() = when {
        months == Months.TWELVE -> LocalDate.of(year, number, 1)
        else -> LocalDate.ofYearDay(year, (number - 1) * 28 + 1 + if (number > 6 && LocalDate.of(year, 1, 1).isLeapYear) 1 else 0)
    }
    val last: LocalDate get() = next.first.minusDays(1)
    val next: MonthSpan get() = months.at(index + 1)
    val index: Int get() = (year - Months.FIRST_YEAR) * months.count + number - 1
    operator fun contains(d: LocalDate) = d in first..last
}

/** Fomenko e Nosovskij datano la nascita di Cristo al 25 dicembre 1152: l'anno 1 è il 1153. */
object Fomenko {
    const val NATIVITY = 1152
    fun year(year: Int): Int = year - NATIVITY
}
