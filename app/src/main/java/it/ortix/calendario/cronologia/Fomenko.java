package it.ortix.calendario.cronologia;


import android.graphics.LinearGradient;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fixed calendar of 13 months of 4 weeks, years from the Nativity of 1152 (Fomenko-Nosovsky New Chronology),
 * New Year at Christmas of the Julian calendar. Ported from fomenko-calendar.py. Dates are Julian Day Numbers.
 */
final class Fomenko {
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

    // ------------------------------------------------------------ anniversaries
    static final class Ev {
        final String title, note;
        final int year;      // 0 = none

        Ev(String title, String note, int year) { this.title = title; this.note = note; this.year = year; }
    }

    /** {year, month, day, Julian?} title, note: claims of the New Chronology, not of mainstream history */
    static final Object[][] EVENTS = {
            {1152, 12, 25, true, "Natività di Cristo",
                    "Per Nosovskij e Fomenko Cristo nasce nel 1152: da qui si contano gli anni."},
            {1185, 9, 12, true, "Crocifissione: Andronico I Comneno",
                    "L'imperatore ucciso a Zar-Grad nel 1185 sarebbe il Cristo dei Vangeli."},
            {1204, 4, 13, true, "Caduta di Zar-Grad = guerra di Troia",
                    "Il sacco crociato di Costantinopoli sarebbe l'originale della guerra di Troia."},
            {1380, 9, 8, true, "Kulikovo = Ponte Milvio",
                    "Dmitrij Donskoj sarebbe Costantino il Grande; il campo di battaglia, Mosca (Kuliški)."},
            {1453, 5, 29, true, "Presa di Costantinopoli",
                    "Per F.-N. gli Ottomani sono gli \"Atamani\", alleati dell'Orda russa."},
            {1540, 8, 5, true, "Nasce Giuseppe Giusto Scaligero",
                    "Con Petavio, autore della cronologia che la Nuova Cronologia contesta."},
            {1547, 1, 16, true, "Incoronazione di Ivan IV",
                    "Per F.-N. \"Ivan il Terribile\" fonde quattro sovrani diversi."},
            {1613, 2, 21, true, "Elezione di Michele Romanov",
                    "Inizia la dinastia che, per F.-N., riscrisse la storia dell'Orda."},
            {1775, 1, 10, true, "Esecuzione di Pugačëv",
                    "La \"rivolta\" sarebbe stata l'ultima guerra contro la Tartaria moscovita."},
            {1945, 3, 13, false, "Nasce Anatolij Fomenko",
                    "Matematico, accademico russo, padre della Nuova Cronologia."},
            {1958, 1, 26, false, "Nasce Gleb Nosovskij",
                    "Matematico, coautore della Nuova Cronologia."},
    };

    static int[] julianEaster(int y) {
        int a = y % 4, b = y % 7, c = y % 19, d = (19 * c + 15) % 30, e = (2 * a + 4 * b - d + 34) % 7;
        return new int[]{(d + e + 114) / 31, (d + e + 114) % 31 + 1};
    }

    /** day index in the year (0-based) -> anniversaries, for the fixed year of fd */
    static Map<Integer, List<Ev>> yearEvents(FDate fd) {
        TreeMap<Integer, List<Ev>> out = new TreeMap<>();
        if (anniversaries) for (Object[] e : EVENTS) {
            int y = (Integer) e[0], m = (Integer) e[1], d = (Integer) e[2];
            long J0 = (Boolean) e[3] ? jdnJulian(y, m, d) : jdnGreg(LocalDate.of(y, m, d));
            int[] j = julianOf(J0);                       // the anniversary falls on the Julian day and month
            int cy = (j[1] == 12 && j[2] >= 25) ? fd.cy - 1 : fd.cy;
            long J = jdnJulian(cy, j[1], j[2]);
            int[] back = julianOf(J);
            if (back[1] != j[1] || back[2] != j[2]) continue;       // 29 February in a common year
            out.computeIfAbsent((int) (J - fd.start), k -> new ArrayList<>()).add(new Ev((String) e[4], (String) e[5], y));
        }
        int[] em = julianEaster(fd.cy);
        if (anniversaries) out.computeIfAbsent((int) (jdnJulian(fd.cy, em[0], em[1]) - fd.start), k -> new ArrayList<>()).add(new Ev(
                "Pasqua (computo giuliano)",
                "La Pasqualia giuliana è la base dell'analisi astronomica di Nosovskij.", 0));
        out.computeIfAbsent(0, k -> new ArrayList<>()).add(0, new Ev("Capodanno: Natale",
                "Inizia l'anno " + fd.year + " dalla Natività.", 0));
        if (fd.leap)
            out.computeIfAbsent(364, k -> new ArrayList<>()).add(new Ev("Giorno bisestile", "Fuori dalle settimane.", 0));
        out.computeIfAbsent(fd.length - 1, k -> new ArrayList<>()).add(new Ev("Vigilia: giorno fuori dal tempo",
                "Fuori dalle settimane e dai mesi.", 0));
        return out;
    }

    /** the fixed year and month shown, `shown` months away from today's */
    static Object[] shownMonth(long Jtoday, int shown) {
        FDate fd = new FDate(Jtoday);
        int idx = (fd.month == 0 ? 13 : fd.month) - 1 + shown;
        while (idx > 12) { fd = new FDate(fd.start + fd.length); idx -= 13; }
        while (idx < 0) { fd = new FDate(fd.start - 1); idx += 13; }
        return new Object[]{fd, idx + 1};
    }

    // ------------------------------------------------------------ drawing (a design in units, stretched to W x H)
    /** I colori di Nuova Cronologia fanno da nomi: Tinte li traduce in quelli di Ortix, chiari o scuri. */
    static boolean dark;
    /** Le ricorrenze della Nuova Cronologia: si possono spegnere nelle impostazioni della sezione. */
    static boolean anniversaries = true;

    static int rgb(String h) { return Tinte.of(h, dark); }

    static int rgb(String h, double a) { return Tinte.of(h, a, dark); }

    /** what the widget shows: the month, the week, or the anniversaries to come */
    static final int MONTH = 0, WEEK = 1, AGENDA = 2;
    static final String[] MODES = {"M", "S", "A"};

    /**
     * The two arrangements of the calendar, in design units: TALL (400 x 464, one column) and WIDE (560 x 340,
     * the month beside its anniversaries). The widget's clickable overlay is generated from these numbers by
     * tools/gen_calendar_layout.py: keep the two in step.
     */
    static final class Geom {
        final boolean wide;
        final double DW, DH, gx, openH, titleY, titleSize, subY, subSize,
                bannerY, bannerH, colW, wkY, gridY, cellH, nx, nw, ny, nb;

        Geom(boolean wide, double DW, double DH, double openH, double titleY, double titleSize, double subY, double subSize,
             double bannerY, double bannerH, double colW, double wkY, double gridY, double cellH,
             double nx, double nw, double ny, double nb) {
            this.wide = wide; this.DW = DW; this.DH = DH; this.gx = 20;
            this.openH = openH; this.titleY = titleY; this.titleSize = titleSize; this.subY = subY; this.subSize = subSize;
            this.bannerY = bannerY; this.bannerH = bannerH; this.colW = colW; this.wkY = wkY;
            this.gridY = gridY; this.cellH = cellH; this.nx = nx; this.nw = nw; this.ny = ny; this.nb = nb;
        }

        double cw() { return colW / 7; }                 // one day of the week, in the month

        double barY() { return DH - 70; }                // the strip of the 13 months

        double todayY() { return DH - 38; }              // the Today button and the three mode buttons

        double bottom() { return DH - 84; }              // where the body ends and the strip begins

        /** the month keeps one column of a wide widget; the week and the agenda take the whole width */
        double bodyW(int mode) { return wide && mode != MONTH ? DW - 2 * gx : colW; }

        double weekRow() { return (bottom() - gridY) / 7; }        // a day of the week, stacked

        double weekCol() { return bodyW(WEEK) / 7; }               // a day of the week, side by side
    }

    static final Geom TALL = new Geom(false, 400, 464, 66, 32, 19, 52, 9.5, 66, 30, 360, 108, 118, 42, 20, 360, 300, 384);
    static final Geom WIDE = new Geom(true, 560, 340, 58, 26, 17, 45, 8.5, 58, 28, 300, 96, 104, 38, 336, 204, 72, 256);
    static final double DW = TALL.DW, DH = TALL.DH;      // the calendar drawn inside the app is always the tall one

    /** the wide arrangement as soon as the widget is clearly broader than tall */
    static Geom geom(double W, double H) { return W >= H * 1.25 ? WIDE : TALL; }

    static String fmtG(long J) { LocalDate g = gregOf(J); return g.getDayOfMonth() + " " + MONTHS_G[g.getMonthValue() - 1]; }

    static String fullDate(long J) {
        LocalDate g = gregOf(J); int[] j = julianOf(J);
        return WEEKDAYS[g.getDayOfWeek().getValue() - 1] + " " + g.getDayOfMonth() + " " + MONTHS_G[g.getMonthValue() - 1] + " " + g.getYear()
                + " · " + "giul. " + j[2] + " " + MONTHS_G[j[1] - 1];
    }

    // ------------------------------------------------------------ the week of the fixed calendar
    /** the Monday (day I) of the week of J; the days out of time make a short week of their own */
    static long weekStart(long J) { FDate f = new FDate(J); return f.month == 0 ? f.start + 364 : J - f.doy % 7; }

    static int weekDays(long start) { FDate f = new FDate(start); return f.month == 0 ? f.length - 364 : 7; }

    /** the week `shown` weeks away from today's */
    static long shownWeek(long Jtoday, int shown) {
        long s = weekStart(Jtoday);
        for (int i = 0; i < Math.min(2000, Math.abs(shown)); i++) s = shown > 0 ? weekStart(s + weekDays(s)) : weekStart(s - 1);
        return s;
    }

    /** the anniversaries from J0 on, at most n of them: {Julian Day Number, Ev} */
    static List<Object[]> coming(long J0, int n) {
        List<Object[]> out = new ArrayList<>();
        FDate f = new FDate(J0);
        for (int y = 0; y < 3 && out.size() < n; y++, f = new FDate(f.start + f.length))
            for (Map.Entry<Integer, List<Ev>> e : yearEvents(f).entrySet()) {
                long J = f.start + e.getKey();
                if (J < J0 || out.size() >= n) continue;
                for (Ev x : e.getValue()) out.add(new Object[]{J, x});
            }
        return out;
    }

    /** clickable areas in design units: prev, next, today, mode 0..2, months 1..14 (14 = days out of time), cells */
    static double[] hitRect(Geom g, int mode, String name, int k) {
        double xs = (g.DW - 2 * g.gx - 4) / (13 * 28 + 28);
        switch (name) {
            case "prev": return new double[]{g.gx, g.bannerY, 30, g.bannerH};
            case "next": return new double[]{g.gx + g.bodyW(mode) - 30, g.bannerY, 30, g.bannerH};
            case "today": return new double[]{g.gx, g.todayY(), 62, 22};
            case "mode": return new double[]{g.DW - g.gx - (3 - k) * 26, g.todayY(), 26, 22};
            case "month": return k <= 13 ? new double[]{g.gx + (k - 1) * 28 * xs, g.barY(), 28 * xs, 20}
                    : new double[]{g.gx + 13 * 28 * xs + 4, g.barY(), 28 * xs, 20};
            default:
                if (mode == WEEK) return g.wide
                        ? new double[]{g.gx + k * g.weekCol(), g.gridY, g.weekCol(), g.bottom() - g.gridY}
                        : new double[]{g.gx, g.gridY + k * g.weekRow(), g.bodyW(WEEK), g.weekRow()};
                return new double[]{g.gx + (k % 7) * g.cw(), g.gridY + (k / 7) * g.cellH, g.cw(), g.cellH};
        }
    }

    /** {name, k} under a point in design units, or null */
    static Object[] hitAt(Geom g, int mode, double x, double y) {
        for (int k = 0; k < 3; k++) if (in(hitRect(g, mode, "mode", k), x, y)) return new Object[]{"mode", k};
        if (in(hitRect(g, mode, "today", 0), x, y)) return new Object[]{"today", 0};
        for (int m = 1; m <= 14; m++) if (in(hitRect(g, mode, "month", m), x, y)) return new Object[]{"month", m};
        if (mode == AGENDA) return null;
        for (String n : new String[]{"prev", "next"}) if (in(hitRect(g, mode, n, 0), x, y)) return new Object[]{n, 0};
        for (int c = 0; c < (mode == WEEK ? 7 : 28); c++) if (in(hitRect(g, mode, "cell", c), x, y)) return new Object[]{"cell", c};
        return null;
    }

    private static boolean in(double[] r, double x, double y) { return x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3]; }

    private static Shader vgrad(double y0, double y1, int... cols) {
        return new LinearGradient(0, (float) y0, 0, (float) y1, cols, null, Shader.TileMode.CLAMP);
    }

    /** sel: Julian Day Number of the day clicked, or -1 */
    static void draw(Pen p, double W, double H, long Jtoday, int shown, long sel, int mode) {
        final Geom g = geom(W, H);
        final double ux = W / g.DW, uy = H / g.DH, um = Math.min(ux, uy);
        FDate today = new FDate(Jtoday);
        FDate fd;                                           // the fixed year on show
        int month;                                          // the month the strip lights up
        long m0;                                            // the first day on show
        if (mode == MONTH) {
            Object[] sm = shownMonth(Jtoday, shown);
            fd = (FDate) sm[0]; month = (Integer) sm[1]; m0 = monthStart(fd, month);
            if (sel >= 0 && !(m0 <= sel && sel < m0 + 28)) sel = -1;
        } else if (mode == WEEK) {
            m0 = shownWeek(Jtoday, shown);
            fd = new FDate(m0); month = fd.month == 0 ? 13 : fd.month;
            if (sel >= 0 && !(m0 <= sel && sel < m0 + weekDays(m0))) sel = -1;
        } else {
            fd = today; month = today.month == 0 ? 13 : today.month; m0 = Jtoday; sel = -1;
        }
        Map<Integer, List<Ev>> ev = yearEvents(fd);
        double gx = g.gx * ux;

        // frame
        p.rrect(1 * ux, 1 * uy, W - 2 * ux, H - 2 * uy, 24 * um);
        p.fill(new LinearGradient(0, 0, 0, (float) H, new int[]{rgb("#2b2217"), rgb("#1c1710"), rgb("#120e09")}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
        p.rrect(1 * ux, 1 * uy, W - 2 * ux, H - 2 * uy, 24 * um); p.stroke(rgb("#5a4a2a"), 1 * um);

        // header
        String t = "Anno " + fd.year + " dalla Natività";
        p.text(t, W / 2, g.titleY * uy, g.titleSize * um, rgb("#e8c547"), true, false, 0, 'c', W - 40 * ux);
        String sub = "Nuova Cronologia · Fomenko–Nosovskij";
        p.text(sub, W / 2, g.subY * uy, g.subSize * um, rgb("#b8913c"), false, false, 0, 'c', 0);
        double half = p.measure(sub, g.subSize * um, false, false) / 2 + 8 * ux;
        for (int sg = -1; sg <= 1; sg += 2) {
            p.moveTo(W / 2 + sg * half, g.subY * uy); p.lineTo(W / 2 + sg * (half + 36 * ux), g.subY * uy); p.stroke(rgb("#b8913c", 0.7), 0.8 * um);
            p.text("◆", W / 2 + sg * (half + 40 * ux), g.subY * uy, 5 * um, rgb("#b8913c"), true, true, 0, 'c', 0);
        }

        // the body
        if (mode == MONTH) month(p, g, ux, uy, um, W, H, Jtoday, fd, month, m0, sel, ev);
        else if (mode == WEEK) week(p, g, ux, uy, um, Jtoday, fd, m0, sel, ev);
        else agenda(p, g, ux, uy, um, Jtoday);

        // the year: 13 months and the days out of time
        double sep = (g.barY() - 14) * uy;
        p.moveTo(gx, sep); p.lineTo(W - gx, sep); p.stroke(rgb("#b8913c", 0.35), 0.8 * um);
        for (int mo = 1; mo <= 14; mo++) {
            double[] r = hitRect(g, mode, "month", mo);
            double x = r[0] * ux, by = r[1] * uy, w = r[2] * ux, bh = r[3] * uy;
            boolean cur = mo == month, tod = today.start == fd.start && (today.month == 0 ? 14 : today.month) == mo;
            p.rrect(x + 0.8 * ux, by, w - 1.6 * ux, bh, 3.5 * um);
            if (tod) p.fill(vgrad(by, by + bh, rgb("#fff1b0"), rgb("#d4a72c")));
            else if (cur) p.fill(vgrad(by, by + bh, rgb("#3b5190"), rgb("#1f2b4d")));
            else p.fill(rgb("#26201a"));
            p.rrect(x + 0.8 * ux, by, w - 1.6 * ux, bh, 3.5 * um); p.stroke(cur ? rgb("#e8c547") : rgb("#5a4a2a"), (cur ? 1.2 : 0.8) * um);
            int lo = mo <= 13 ? (mo - 1) * 28 : 364, hi = mo <= 13 ? mo * 28 : fd.length;
            boolean dot = false;
            for (int d : ev.keySet()) if (d >= lo && d < hi && d != 0 && d < 364) { dot = true; break; }
            if (dot) { p.circle(x + w / 2, by + bh + 4.5 * uy, 1.7 * um); p.fill(rgb("#c0392b")); }
            p.text(mo <= 13 ? ROMAN[mo] : "✶", x + w / 2, by + bh / 2, (mo >= 10 ? 6.5 : 7.5) * um, tod ? rgb("#0b0b0b") : rgb("#e8c547"), true, true, 0, 'c', 0);
            if (tod && today.month != 0) {
                double px = x + 0.8 * ux + (w - 1.6 * ux) * (today.day - 0.5) / 28;
                p.moveTo(px, by - 2 * uy); p.lineTo(px - 3 * um, by - 7 * uy); p.lineTo(px + 3 * um, by - 7 * uy); p.close();
                p.fill(rgb("#e8c547"));
            }
        }

        // footer: Today, today's date and the three buttons
        double[] tr = hitRect(g, mode, "today", 0);
        button(p, tr, "Oggi", ux, uy, um, shown != 0 || sel >= 0 || mode != MONTH, 9.5);
        for (int k = 0; k < 3; k++) {
            double[] mr = hitRect(g, mode, "mode", k);
            button(p, new double[]{mr[0] + 1.5, mr[1], mr[2] - 3, mr[3]}, MODES[k], ux, uy, um, k == mode, 9.5);
        }
        double x0 = (tr[0] + tr[2]) * ux, x1 = (g.DW - g.gx - 3 * 26 - 6) * ux;
        p.text(fullDate(Jtoday), (x0 + x1) / 2, (tr[1] + tr[3] / 2) * uy, 9 * um, rgb("#b8913c"), false, true, 0, 'c', x1 - x0 - 6 * ux);
    }

    // ------------------------------------------------------------ the month: 4 weeks and what falls in them
    private static void month(Pen p, Geom g, double ux, double uy, double um, double W, double H,
                              long Jtoday, FDate fd, int month, long m0, long sel, Map<Integer, List<Ev>> ev) {
        double gx = g.gx * ux, gy = g.gridY * uy, cw = g.cw() * ux, ch = g.cellH * uy;
        banner(p, g, MONTH, ux, uy, um, "MESE " + ROMAN[month], fmtG(m0) + " – " + fmtG(m0 + 27));
        for (int k = 0; k < 7; k++) p.text(ROMAN[k + 1], gx + (k + 0.5) * cw, g.wkY * uy, 9 * um, rgb("#b8913c"));

        for (int wk = 0; wk < 4; wk++) for (int k = 0; k < 7; k++) {
            int d = wk * 7 + k; long J = m0 + d;
            double x = gx + k * cw + 1.6 * um, y = gy + wk * ch + 1.6 * um, w = cw - 3.2 * um, h = ch - 3.2 * um;
            boolean isToday = J == Jtoday, isSel = J == sel;
            boolean has = J >= Jtoday && ev.containsKey((int) (m0 - fd.start + d));     // an anniversary gone by is not marked any more
            box(p, x, y, w, h, um, isToday, has, isSel);
            p.text(String.valueOf(d + 1), x + w / 2, y + h * 0.40, 16 * um, isToday ? rgb("#0b0b0b") : rgb("#e8c547"));
            LocalDate gd = gregOf(J);
            p.text(gd.getDayOfMonth() + "/" + gd.getMonthValue(), x + w / 2, y + h * 0.77, 7.5 * um,
                    isToday ? rgb("#3a2a08") : rgb("#a08a5a"), false, true, 0, 'c', 0);
            if (has) p.text("✶", x + w - 6.5 * um, y + 7 * um, 8 * um, isToday ? rgb("#7a1f12") : rgb("#ff6a50"), false, true, 0, 'c', 0);
        }

        // beside the grid when wide, under it when tall: the day clicked, or the month's anniversaries
        double nx = g.nx * ux, nw = g.nw * ux, y = g.ny * uy, bottom = g.nb * uy, maxw = nw - 24 * ux;
        if (sel >= 0) {
            FDate f = new FDate(sel);
            String head = f.day + " del mese " + ROMAN[f.month];
            if (g.wide) {
                p.text(head, nx + 4 * ux, y, 11 * um, rgb("#e8c547"), true, false, 0, 'l', maxw);
                p.text(fullDate(sel), nx + 4 * ux, y + 14 * uy, 8.5 * um, rgb("#b8913c"), false, true, 0, 'l', maxw);
                y += 31 * uy;
            } else {
                p.text(head, nx + 4 * ux, y, 11 * um, rgb("#e8c547"), true, false, 0, 'l', maxw * 0.5);
                p.text(fullDate(sel), nx + nw - 4 * ux, y, 8.5 * um, rgb("#b8913c"), false, true, 0, 'r', maxw * 0.5);
                y += 17 * uy;
            }
            List<Ev> items = ev.get(f.doy);
            if (items == null)
                p.text("Nessuna ricorrenza", nx + 4 * ux, y, 9.5 * um, rgb("#8a7a5a"), false, true, 0, 'l', 0);
            else for (Ev e : items) {
                if (y > bottom) break;
                p.text("✶", nx + 8 * ux, y, 9 * um, rgb("#c0392b"), false, true, 0, 'c', 0);
                p.text(e.title + (e.year != 0 ? " (" + e.year + ")" : ""), nx + 20 * ux, y, 10 * um, rgb("#e8c547"), true, true, 0, 'l', maxw);
                y += 14 * uy;
                for (String ln : wrap(p, e.note, 9 * um, maxw)) {
                    if (y > bottom) break;
                    p.text(ln, nx + 20 * ux, y, 9 * um, rgb("#cdb98a"), false, true, 0, 'l', 0);
                    y += 12.5 * uy;
                }
                y += 3 * uy;
            }
        } else {
            List<Object[]> items = new ArrayList<>();
            for (int d = 0; d < 28; d++) {
                List<Ev> l = ev.get((int) (m0 - fd.start + d));
                if (l != null) for (Ev e : l) items.add(new Object[]{(long) (m0 + d), e});
            }
            if (month == 13) for (int d = 364; d < fd.length; d++) {
                List<Ev> l = ev.get(d);
                if (l != null) for (Ev e : l) items.add(new Object[]{fd.start + (long) d, e});
            }
            int lines = (int) ((bottom - y) / (15 * uy)) + 1;
            if (items.size() > lines) lines -= 1;
            if (items.isEmpty())
                p.text("Nessuna ricorrenza in questo mese", nx + nw / 2, y + 20 * uy, 9.5 * um, rgb("#8a7a5a"), false, true, 0, 'c', maxw);
            for (int i = 0; i < Math.min(lines, items.size()); i++) {
                long J = (Long) items.get(i)[0]; Ev e = (Ev) items.get(i)[1];
                int d = (int) (J - fd.start);
                item(p, nx, y, maxw, ux, uy, um, d < 364 ? String.valueOf(d % 28 + 1) : "+" + (d - 363), e, nw);
                y += 15 * uy;
            }
            if (items.size() > lines)
                p.text("… e altre " + (items.size() - lines), nx + 30 * ux, y, 9 * um, rgb("#b8913c"), false, false, 0, 'l', maxw);
        }
    }

    // ------------------------------------------------------------ the week: its days, with what falls on each
    private static void week(Pen p, Geom g, double ux, double uy, double um, long Jtoday, FDate fd, long s, long sel, Map<Integer, List<Ev>> ev) {
        int n = weekDays(s);
        banner(p, g, WEEK, ux, uy, um, "SETTIMANA" + (n < 7 ? "" : " " + (1 + (int) (s - fd.start) / 7)),
                fmtG(s) + " – " + fmtG(s + n - 1));
        for (int i = 0; i < 7; i++) {
            double[] r = hitRect(g, WEEK, "cell", i);
            double x = r[0] * ux + 1.6 * um, y = r[1] * uy + 1.6 * um, w = r[2] * ux - 3.2 * um, h = r[3] * uy - 3.2 * um;
            if (i >= n) {                                             // the short week of the days out of time
                p.rrect(x, y, w, h, 6 * um); p.stroke(rgb("#3a3228"), 0.8 * um);
                continue;
            }
            long J = s + i;
            List<Ev> here = ev.get((int) (J - fd.start));
            boolean isToday = J == Jtoday, isSel = J == sel, has = J >= Jtoday && here != null;
            box(p, x, y, w, h, um, isToday, has, isSel);
            FDate f = new FDate(J);
            LocalDate gd = gregOf(J);
            String day = f.month == 0 ? "fuori dal tempo" : String.valueOf(f.day);
            String when = WEEKDAYS[gd.getDayOfWeek().getValue() - 1].substring(0, 3) + " " + gd.getDayOfMonth() + "/" + gd.getMonthValue();
            if (g.wide) {                                             // seven columns
                p.text(day, x + w / 2, y + 15 * uy, (f.month == 0 ? 8 : 17) * um, isToday ? rgb("#0b0b0b") : rgb("#e8c547"), true, false, 0, 'c', w - 6 * ux);
                p.text(when, x + w / 2, y + 28 * uy, 7.5 * um, isToday ? rgb("#3a2a08") : rgb("#a08a5a"), false, true, 0, 'c', w - 4 * ux);
                double ty = y + 42 * uy;
                if (here == null) p.text("—", x + w / 2, ty, 9 * um, isToday ? rgb("#3a2a08") : rgb("#6a5a3a"), false, true, 0, 'c', 0);
                else for (Ev e : here) {
                    if (ty > y + h - 8 * uy) break;
                    for (String ln : wrap(p, e.title, 7.5 * um, w - 8 * ux)) {
                        if (ty > y + h - 8 * uy) break;
                        p.text(ln, x + w / 2, ty, 7.5 * um, isToday ? rgb("#0b0b0b") : rgb("#f0dfa0"), false, true, 0, 'c', w - 8 * ux);
                        ty += 10 * uy;
                    }
                    ty += 3 * uy;
                }
            } else {                                                  // seven rows
                double dx = x + 26 * ux;
                p.text(day, dx, y + h * 0.40, (f.month == 0 ? 8 : 17) * um, isToday ? rgb("#0b0b0b") : rgb("#e8c547"), true, false, 0, 'c', 48 * ux);
                p.text(when, dx, y + h * 0.76, 7.5 * um, isToday ? rgb("#3a2a08") : rgb("#a08a5a"), false, true, 0, 'c', 50 * ux);
                double tx = x + 54 * ux, tw = w - 60 * ux, ty = y + 14 * uy;
                if (here == null) p.text("nessuna ricorrenza", tx, ty, 9 * um, isToday ? rgb("#3a2a08") : rgb("#6a5a3a"), false, true, 0, 'l', tw);
                else for (Ev e : here) {
                    if (ty > y + h - 6 * uy) break;
                    p.text("✶", tx + 4 * ux, ty, 8 * um, isToday ? rgb("#7a1f12") : rgb("#c0392b"), false, true, 0, 'c', 0);
                    p.text(e.title + (e.year != 0 ? " (" + e.year + ")" : ""), tx + 14 * ux, ty, 9.5 * um,
                            isToday ? rgb("#0b0b0b") : rgb("#e8c547"), false, true, 0, 'l', tw - 14 * ux);
                    ty += 13 * uy;
                }
            }
        }
    }

    // ------------------------------------------------------------ the agenda: the anniversaries to come
    private static void agenda(Pen p, Geom g, double ux, double uy, double um, long Jtoday) {
        double nx = g.gx * ux, nw = (g.DW - 2 * g.gx) * ux, y = (g.openH + 16) * uy, bottom = g.bottom() * uy, maxw = nw - 24 * ux;
        p.text("Prossime ricorrenze", nx + 4 * ux, (g.openH + 2) * uy, 10 * um, rgb("#b8913c"), true, false, 0, 'l', maxw);
        int lines = (int) ((bottom - y) / (15 * uy));
        List<Object[]> items = coming(Jtoday, Math.max(1, lines));
        if (items.isEmpty())
            p.text("Nessuna ricorrenza in vista", nx + nw / 2, y + 20 * uy, 9.5 * um, rgb("#8a7a5a"), false, true, 0, 'c', maxw);
        for (int i = 0; i < Math.min(lines, items.size()); i++) {
            long J = (Long) items.get(i)[0]; Ev e = (Ev) items.get(i)[1];
            item(p, nx, y, maxw, ux, uy, um, fmtG(J), e, nw);
            if (J == Jtoday) {
                p.rrect(nx, y - 7.5 * uy, nw, 15 * uy, 4 * um); p.stroke(rgb("#e8c547", 0.5), 0.8 * um);
            }
            y += 15 * uy;
        }
    }

    /** one line of a list of anniversaries: its day in a box, the title, the year */
    private static void item(Pen p, double nx, double y, double maxw, double ux, double uy, double um, String lab, Ev e, double nw) {
        double bw = Math.max(26 * ux, p.measure(lab.indexOf(' ') > 0 ? "30 mag" : lab, 8.5 * um, true, true) + 7 * um);
        p.rrect(nx + 2 * ux, y - 6.5 * uy, bw, 13 * uy, 4 * um); p.fill(rgb("#5a261b"));
        p.text(lab, nx + 2 * ux + bw / 2, y, 8.5 * um, rgb("#ffd0c0"), true, true, 0, 'c', 0);
        double yw = e.year != 0 ? p.measure(String.valueOf(e.year), 9 * um, false, true) + 6 * um : 0;
        p.text(e.title, nx + 8 * ux + bw, y, 10 * um, rgb("#e8c547"), false, true, 0, 'l', nw - bw - 14 * ux - yw);
        if (e.year != 0) p.text(String.valueOf(e.year), nx + nw - 4 * ux, y, 9 * um, rgb("#b8913c"), false, true, 0, 'r', 0);
    }

    /** the blue banner with the arrows: what is on show and the Gregorian days it covers */
    private static void banner(Pen p, Geom g, int mode, double ux, double uy, double um, String left, String right) {
        double bx = (g.gx + 34) * ux, bw = (g.bodyW(mode) - 68) * ux, by0 = g.bannerY * uy, bh0 = g.bannerH * uy;
        p.rrect(bx, by0, bw, bh0, 7 * um); p.fill(vgrad(by0, by0 + bh0, rgb("#3b5190"), rgb("#1f2b4d")));
        p.rrect(bx, by0, bw, bh0, 7 * um); p.stroke(rgb("#e8c547"), 1.1 * um);
        p.text(left, bx + 10 * ux, by0 + bh0 / 2, 14.5 * um, rgb("#e8c547"), true, false, 0, 'l', bw * 0.52);
        p.text(right, bx + bw - 10 * ux, by0 + bh0 / 2, 10 * um, rgb("#f0dfa0"), false, false, 0, 'r', bw * 0.44);
        button(p, hitRect(g, mode, "prev", 0), "◀", ux, uy, um, true, 12);
        button(p, hitRect(g, mode, "next", 0), "▶", ux, uy, um, true, 12);
    }

    /** a day of the grid: only today is filled in gold; an anniversary to come has a red rim */
    private static void box(Pen p, double x, double y, double w, double h, double um, boolean isToday, boolean has, boolean isSel) {
        p.rrect(x, y, w, h, 6 * um);
        if (isToday) p.fill(new RadialGradient((float) (x + w / 2), (float) (y + h * 0.4), (float) Math.max(w, h) * 0.8f,
                rgb("#fff1b0"), rgb("#d4a72c"), Shader.TileMode.CLAMP));
        else if (has) p.fill(vgrad(y, y + h, rgb("#5a261b"), rgb("#2e1510")));
        else p.fill(vgrad(y, y + h, rgb("#30281e"), rgb("#1f1a13")));
        p.moveTo(x + 6 * um, y + 0.8 * um); p.lineTo(x + w - 6 * um, y + 0.8 * um);
        p.stroke(rgb("#ffffff", isToday ? 0.4 : 0.10), 0.8 * um);
        p.rrect(x, y, w, h, 6 * um);
        p.stroke(isSel ? rgb("#f0e6c8") : has ? rgb("#c0392b") : rgb("#5a4a2a"), (isSel ? 2.2 : has ? 1.4 : 0.8) * um);
    }

    private static void button(Pen p, double[] r, String label, double ux, double uy, double um, boolean active, double size) {
        double x = r[0] * ux, y = r[1] * uy, w = r[2] * ux, h = r[3] * uy;
        p.rrect(x, y, w, h, 6 * um);
        p.fill(vgrad(y, y + h, rgb(active ? "#3a3022" : "#221c15"), rgb(active ? "#1d1812" : "#181410")));
        p.rrect(x, y, w, h, 6 * um); p.stroke(active ? rgb("#e8c547") : rgb("#5a4a2a"), 1 * um);
        p.text(label, x + w / 2, y + h / 2, size * um, active ? rgb("#e8c547") : rgb("#6a5a3a"), true, true, 0, 'c', 0);
    }

    private static List<String> wrap(Pen p, String s, double size, double maxw) {
        List<String> lines = new ArrayList<>();
        String cur = "";
        for (String w : s.split(" ")) {
            String t = cur.isEmpty() ? w : cur + " " + w;
            if (p.measure(t, size, false, true) > maxw && !cur.isEmpty()) { lines.add(cur); cur = w; } else cur = t;
        }
        if (!cur.isEmpty()) lines.add(cur);
        return lines;
    }

    static String info(long Jtoday) {
        FDate t = new FDate(Jtoday);
        String head = t.month != 0
                ? "Oggi: " + t.day + " del mese " + ROMAN[t.month] + ", anno " + t.year + " dalla Natività"
                : "Oggi: giorno fuori dal tempo, anno " + t.year;
        int left = t.length - t.doy - 1;
        return head + "\n" + String.format(Locale.getDefault(),
                "Giorno %d di %d · mancano %d giorni al Natale", t.doy + 1, t.length, left)
                + "\n" + "13 mesi di 4 settimane; l'anno inizia al Natale giuliano (7 gen).";
    }
}
