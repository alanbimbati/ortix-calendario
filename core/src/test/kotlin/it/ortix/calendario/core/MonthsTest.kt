package it.ortix.calendario.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MonthsTest {
    private fun show(s: String): String { val d = LocalDate.parse(s); val m = Months.THIRTEEN.of(d); return "${m.number}/${Months.THIRTEEN.day(d)}" }

    @Test fun `date note del calendario fisso`() {
        assertEquals(listOf("1/1", "1/28", "2/1", "6/28", "7/1", "7/28", "8/1", "13/1", "13/28", "13/29"),
            listOf("2026-01-01", "2026-01-28", "2026-01-29", "2026-06-17", "2026-06-18", "2026-07-15", "2026-07-16", "2026-12-03", "2026-12-30", "2026-12-31").map(::show))
        // Bisestile: il 29 giugno in più, poi le stesse date.
        assertEquals(listOf("3/4", "6/28", "6/29", "7/1", "13/28", "13/29"),
            listOf("2028-02-29", "2028-06-16", "2028-06-17", "2028-06-18", "2028-12-30", "2028-12-31").map(::show))
    }

    @Test fun `ogni giorno ha un solo posto, per quattrocento anni`() {
        for (months in Months.entries) {
            var d = LocalDate.of(1850, 1, 1)
            var m = months.of(d)
            var day = 0
            while (d.year < 2250) {
                if (d !in m) { assertEquals(m.last, d.minusDays(1)); m = m.next; day = 0 }
                day++
                assertEquals(m, months.of(d))
                assertEquals(day, months.day(d))
                assertEquals(d, m.first.plusDays(day - 1L))
                assertEquals(m, months.at(m.index))
                if (months == Months.THIRTEEN) assertTrue(day <= 28 || day == 29 && (m.number == 13 || m.number == 6 && d.isLeapYear))
                else assertEquals(d.dayOfMonth, day)
                d = d.plusDays(1)
            }
        }
    }

    @Test fun `anno contato dalla Natività del 1152`() {
        assertEquals(874, Fomenko.year(2026))
        assertEquals(1, Fomenko.year(1153))
    }
}
