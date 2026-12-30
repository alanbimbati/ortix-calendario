package it.ortix.calendario.cronologia;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The calendars of feasts, from shared/feasts.json: the pagan ones. The date rules are explained
 * in feasts.py, which this follows line by line.
 */
public final class Feasts {
    static final String PAGAN = "pagan";
    /** the days of the fixed calendar itself (New Year, leap day, day out of time): always shown, never a calendar to switch off */
    static final String FIXED = "fixed";

    static final class Cal {
        final String id, name;
        Cal(String id, String name) { this.id = id; this.name = name; }
        String pref() { return "feasts_" + id; }
    }

    private static final class Feast { String when, title, why, how, trad, src, cal; int year, days; }

    static final List<Cal> CALS = new ArrayList<>();
    private static final List<Feast> ALL = new ArrayList<>();

    static {
        try (InputStream in = Feasts.class.getResourceAsStream("/feasts.json")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            JSONObject o = new JSONObject(new String(b.toByteArray(), StandardCharsets.UTF_8));
            JSONArray c = o.getJSONArray("calendars"), f = o.getJSONArray("feasts");
            for (int i = 0; i < c.length(); i++) {
                JSONObject k = c.getJSONObject(i);
                CALS.add(new Cal(k.getString("id"), tr(k, "name")));
            }
            for (Cal k : CALS) for (int i = 0; i < f.length(); i++) {       // in the order of the calendars
                JSONObject j = f.getJSONObject(i);
                if (!k.id.equals(j.getString("cal"))) continue;
                Feast e = new Feast();
                e.cal = k.id; e.when = j.getString("when"); e.title = tr(j, "title"); e.why = tr(j, "why"); e.how = tr(j, "how"); e.trad = tr(j, "trad");
                e.src = j.optString("src"); e.year = j.optInt("year"); e.days = j.optInt("days", 1);
                ALL.add(e);
            }
        } catch (Exception e) { throw new IllegalStateException("feasts.json", e); }
    }

    private static String tr(JSONObject o, String key) {
        JSONObject v = o.optJSONObject(key);
        return v == null ? "" : v.optString("it");
    }

    interface Out { void add(long J, Dates.Ev e); }

    /** every day lo <= J < hi of the feasts */
    static void between(long lo, long hi, Out out) {
        int y0 = Dates.gregOf(lo).getYear() - 1, y1 = Dates.gregOf(hi).getYear();
        for (Feast f : ALL) for (int y = y0; y <= y1; y++) for (long J : starts(f.when, y)) for (int k = 0; k < f.days; k++)
            if (J + k >= lo && J + k < hi) out.add(J + k, new Dates.Ev(f.title, f.why, f.year, f.cal, f.how, f.trad, f.src, k + 1, f.days));
    }

    private static List<Long> starts(String when, int y) {
        List<Long> out = new ArrayList<>();
        String arg = when.substring(2);
        switch (when.charAt(0)) {
            case 'G': case 'J':
                for (String md : arg.split(",")) {
                    String[] p = md.split("-");
                    int m = Integer.parseInt(p[0]), d = Integer.parseInt(p[1]);
                    out.add(when.charAt(0) == 'G' ? Dates.jdnGreg(LocalDate.of(y, m, d)) : Dates.jdnJulian(y, m, d));
                }
                break;
            case 'E': { int[] e = Dates.julianEaster(y); out.add(Dates.jdnJulian(y, e[0], e[1]) + Integer.parseInt(arg)); break; }
            case 'P': out.add(passover(y) + Integer.parseInt(arg)); break;
            case 'S': out.add((long) Math.floor(season(y, Integer.parseInt(arg)) + 0.5)); break;
            default: throw new IllegalArgumentException(when);
        }
        return out;
    }

    private static long tishri(long h) {
        long m = (235 * h - 234) / 19, n = 29 * m + (12084 + 13753 * m) / 25920;
        return 3 * (n + 1) % 7 < 3 ? n + 1 : n;
    }

    static long passover(int y) {
        long h = y + 3761, day = tishri(h), next = tishri(h + 1) - day, last = day - tishri(h - 1);
        return 347835 + day + (next == 356 ? 2 : last == 382 ? 1 : 0);
    }

    private static final double[][] YEAR = {{2451623.80984, 365242.37404, 0.05169, -0.00411, -0.00057}, {2451716.56767, 365241.62603, 0.00325, 0.00888, -0.00030},
            {2451810.21715, 365242.01767, -0.11575, 0.00337, 0.00078}, {2451900.05952, 365242.74049, -0.06223, -0.00823, 0.00032}};
    private static final double[] TERMS = {485, 324.96, 1934.136, 203, 337.23, 32964.467, 199, 342.08, 20.186, 182, 27.85, 445267.112,
            156, 73.14, 45036.886, 136, 171.52, 22518.443, 77, 222.54, 65928.934, 74, 296.72, 3034.906, 70, 243.58, 9037.513, 58, 119.81, 33718.147,
            52, 297.17, 150.678, 50, 21.02, 2281.226, 45, 247.54, 29929.562, 44, 325.15, 31555.956, 29, 60.93, 4443.417, 18, 155.12, 67555.328,
            17, 288.79, 4562.452, 16, 198.04, 62894.029, 14, 199.76, 31436.921, 12, 95.39, 14577.848, 12, 287.11, 31931.756, 12, 320.81, 34777.259,
            9, 227.73, 1222.114, 8, 15.45, 16859.074};

    static double season(int y, int k) {
        double m = (y - 2000) / 1000.0, j0 = 0, s = 0;
        for (int i = 4; i >= 0; i--) j0 = j0 * m + YEAR[k][i];
        double t = (j0 - 2451545) / 36525, w = Math.toRadians(35999.373 * t - 2.47);
        for (int i = 0; i < TERMS.length; i += 3) s += TERMS[i] * Math.cos(Math.toRadians(TERMS[i + 1] + TERMS[i + 2] * t));
        return j0 + 0.00001 * s / (1 + 0.0334 * Math.cos(w) + 0.0007 * Math.cos(2 * w)) - 70 / 86400.0;
    }
}
