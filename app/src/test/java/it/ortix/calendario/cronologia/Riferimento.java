package it.ortix.calendario.cronologia;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Riassume date e feste di ogni giorno, un anno per riga. Lo stesso codice gira sulle classi di Nuova Cronologia
 * (tools/riferimento-nc.sh ne cambia il package) e su quelle portate qui: le righe devono coincidere.
 */
public final class Riferimento {
    private Riferimento() { }

    public static List<String> righe() throws Exception {
        List<String> out = new ArrayList<>();
        for (int y = 1850; y <= 2249; y++) {
            StringBuilder b = new StringBuilder();
            for (LocalDate d = LocalDate.of(y, 1, 1); d.getYear() == y; d = d.plusDays(1)) b.append(giorno(Dates.jdnGreg(d))).append('\n');
            out.add(y + " " + impronta(b.toString()));
        }
        // Le date delicate per esteso, per capire subito che cosa differisce.
        for (int y : new int[]{1900, 2000, 2025, 2026, 2027, 2028, 2100}) {
            for (int k = 1; k <= 8; k++) out.add(giorno(Dates.jdnGreg(LocalDate.of(y, 1, k))));
            for (int m : new int[]{2, 3}) for (int k = m == 2 ? 28 : 1; k <= (m == 2 ? 28 : 14); k++) out.add(giorno(Dates.jdnGreg(LocalDate.of(y, m, k))));
            out.add(giorno(Dates.jdnGreg(LocalDate.of(y, 12, 31))));
        }
        return out;
    }

    static String giorno(long J) {
        Dates.FDate f = new Dates.FDate(J);
        int[] j = Dates.julianOf(J);
        StringBuilder b = new StringBuilder();
        b.append(Dates.gregOf(J)).append(" g").append(j[0]).append('-').append(j[1]).append('-').append(j[2])
                .append(" a").append(f.year).append(' ').append(f.month).append('/').append(f.day).append(' ').append(f.doy).append('/').append(f.length)
                .append(' ').append(Dates.fixedLong(J)).append(' ').append(Dates.gregLong(J))
                .append(" s").append(Dates.weekStart(J)).append('+').append(Dates.weekDays(Dates.weekStart(J)))
                .append(" p").append(Dates.pageStart(f)).append('+').append(Dates.pageDays(f))
                .append(" m").append(Dates.addMonths(J, -1)).append(',').append(Dates.addMonths(J, 1)).append(',').append(Dates.addMonths(J, 14));
        Map<Integer, List<Dates.Ev>> anno = Dates.yearEvents(f, Collections.singleton(Feasts.PAGAN));
        for (Dates.Ev e : anno.getOrDefault(f.doy, Collections.emptyList()))
            b.append(" | ").append(e.name()).append(" ~ ").append(e.why).append(" ~ ").append(e.how).append(" ~ ").append(e.trad).append(" ~ ").append(e.src).append(' ').append(e.cal);
        return b.toString();
    }

    private static String impronta(String s) throws Exception {
        StringBuilder b = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))) b.append(String.format("%02x", x));
        return b.toString();
    }
}
