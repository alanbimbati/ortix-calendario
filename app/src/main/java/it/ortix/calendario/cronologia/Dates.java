package it.ortix.calendario.cronologia;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Fixed calendar of 13 months of 4 weeks, years from the Nativity of 1152 (Fomenko-Nosovsky New Chronology),
 * New Year at Christmas of the Julian calendar. Ported from fomenko-calendar.py. Dates are Julian Day Numbers.
 */
public final class Dates {
    static final int NATIVITY = 1152;
    static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII", "XIII"};
    static final String[] WEEKDAYS = new String[]{"lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato", "domenica"};
    static final String[] MONTHS_G = new String[]{"gen", "feb", "mar", "apr", "mag", "giu", "lug", "ago", "set", "ott", "nov", "dic"};

    // ------------------------------------------------------------ dates
    static long jdnJulian(long y, int m, int d) {
        long a = (14 - m) / 12, y2 = y + 4800 - a, m2 = m + 12 * a - 3;
        return d + (153 * m2 + 2) / 5 + 365 * y2 + Math.floorDiv(y2, 4) - 32083;
    }

    static int[] julianOf(long J) {
        long c = J + 32082, d = (4 * c + 3) / 1461, e = c - 1461 * d / 4, m = (5 * e + 2) / 153;
        return new int[]{(int) (d - 4800 + m / 10), (int) (m + 3 - 12 * (m / 10)), (int) (e - (153 * m + 2) / 5 + 1)};
    }

    static long jdnGreg(LocalDate d) { return d.toEpochDay() + 2440588; }

    static LocalDate gregOf(long J) { return LocalDate.ofEpochDay(J - 2440588); }

    static long today() { return jdnGreg(LocalDate.now()); }

    static final class FDate {
        final long J, start;
        final int cy, length, year, doy, month, day;
        final boolean leap;

        FDate(long J) {
            this.J = J;
            int[] j = julianOf(J);
            cy = (j[1] == 12 && j[2] >= 25) ? j[0] + 1 : j[0];
            start = jdnJulian(cy - 1, 12, 25);
            length = (int) (jdnJulian(cy, 12, 25) - start);
            year = cy - NATIVITY;
            doy = (int) (J - start);
            if (doy < 364) { month = doy / 28 + 1; day = doy % 28 + 1; } else { month = 0; day = doy - 363; }
            leap = length == 366;
        }
    }

    static long monthStart(FDate fd, int month) { return fd.start + (month - 1) * 28L; }

    // ------------------------------------------------------------ feasts and anniversaries
    /** a day of a feast; what the New Chronology says of it is its claim, not mainstream history */
    static final class Ev {
        final String title, why, cal, how, trad, src;
        final int year, part, parts;      // year 0 = none; part of parts: which day of a feast of several

        Ev(String title, String why, int year, String cal, String how, String trad, String src, int part, int parts) {
            this.title = title; this.why = why; this.year = year; this.cal = cal; this.how = how; this.trad = trad; this.src = src; this.part = part; this.parts = parts;
        }

        Ev(String title, String why) { this(title, why, 0, Feasts.FIXED, "", "", "", 1, 1); }

        String name() {
            return title + (year != 0 ? " (" + year + ")" : "") + (parts > 1 ? ", giorno " + part + " di " + parts : "");
        }
    }

    static int[] julianEaster(int y) {
        int a = y % 4, b = y % 7, c = y % 19, d = (19 * c + 15) % 30, e = (2 * a + 4 * b - d + 34) % 7;
        return new int[]{(d + e + 114) / 31, (d + e + 114) % 31 + 1};
    }

    /** day index in the year (0-based) -> the days of the calendar itself and the feasts of the calendars chosen */
    static Map<Integer, List<Ev>> yearEvents(FDate fd, Set<String> cals) {
        TreeMap<Integer, List<Ev>> out = new TreeMap<>();
        put(out, 0, new Ev("Capodanno", "Inizia l'anno " + fd.year + " dalla Natività."));
        if (fd.leap) put(out, 364, new Ev("Giorno bisestile", "Fuori dalle settimane."));
        put(out, fd.length - 1, new Ev("Vigilia: giorno fuori dal tempo", "Fuori dalle settimane e dai mesi."));
        if (cals.isEmpty()) return out;
        Feasts.between(fd.start, fd.start + fd.length, (J, e) -> { if (cals.contains(e.cal)) put(out, (int) (J - fd.start), e); });
        return out;
    }

    private static void put(Map<Integer, List<Ev>> m, int doy, Ev e) { m.computeIfAbsent(doy, k -> new ArrayList<>()).add(e); }

    /** month 1..13 a day is shown in: the days out of time go with month XIII */
    static int page(FDate f) { return f.month == 0 ? 13 : f.month; }

    /** days shown with a month: 28, plus the days out of time after month XIII */
    static int pageDays(FDate f) { return page(f) == 13 ? 28 + f.length - 364 : 28; }

    static long pageStart(FDate f) { return monthStart(f, page(f)); }

    /** the same day, `n` months away */
    static long addMonths(long J, int n) {
        FDate f = new FDate(J);
        int idx = page(f) - 1 + n, day = f.month == 0 ? 28 : f.day;
        while (idx > 12) { f = new FDate(f.start + f.length); idx -= 13; }
        while (idx < 0) { f = new FDate(f.start - 1); idx += 13; }
        return monthStart(f, idx + 1) + day - 1;
    }

    /** first day of the fixed week of J; the days out of time are a short week of their own */
    static long weekStart(long J) { FDate f = new FDate(J); return f.month == 0 ? f.start + 364 : J - f.doy % 7; }

    static int weekDays(long start) { FDate f = new FDate(start); return f.month == 0 ? f.length - 364 : 7; }

    static String fmtG(long J) { LocalDate g = gregOf(J); return g.getDayOfMonth() + " " + MONTHS_G[g.getMonthValue() - 1]; }

    static String gregLong(long J) {
        LocalDate g = gregOf(J);
        return WEEKDAYS[g.getDayOfWeek().getValue() - 1] + " " + fmtG(J) + " " + g.getYear();
    }

    /** "8 del mese XIII" */
    static String fixed(long J) {
        FDate f = new FDate(J);
        if (f.month == 0) return f.leap && f.day == 1 ? "Giorno bisestile" : "Vigilia";
        return f.day + " del mese " + ROMAN[f.month];
    }

    static String fixedLong(long J) { return fixed(J) + ", anno " + new FDate(J).year; }
}
