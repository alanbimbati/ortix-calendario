package it.ortix.calendario.cronologia;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * I colori dei due widget calendario: quelli comuni delle app Ortix (stile-ortix/colori.json), chiari o scuri.
 * I disegni vengono da Nuova Cronologia, dove ogni colore era scritto per esteso: qui ognuno di quei colori
 * diventa un ruolo del tema. Orologio, astrolabio e mappa tengono invece i loro colori storici.
 */
final class Tinte {
    private Tinte() { }

    private static final Map<String, String[]> ROLE = new HashMap<>();

    private static void role(String light, String dark, String... nc) { for (String h : nc) ROLE.put(h, new String[]{light, dark}); }

    static {
        role("#FFFFFF", "#18181B", "#2b2217", "#1c1710", "#120e09");                         // fondo
        role("#F2F6EE", "#212223", "#30281e", "#1f1a13", "#26201a");                         // un giorno, un mese della striscia
        role("#EFF4EB", "#252728", "#3a3022", "#221c15", "#1d1812", "#181410");              // un pulsante
        role("#2E7D23", "#8FD86E", "#fff1b0", "#d4a72c", "#c0392b", "#ff6a50");              // oggi, e ciò che segna una ricorrenza
        role("#FFFFFF", "#0B2A06", "#0b0b0b", "#3a2a08", "#7a1f12");                         // scritto sopra oggi
        role("#C9EDB2", "#1C5216", "#3b5190", "#1f2b4d");                                    // la fascia del mese
        role("#DDEBD5", "#364B2F", "#5a261b", "#2e1510");                                    // un giorno con una ricorrenza
        role("#132010", "#DDEBD5", "#ffd0c0");
        role("#18181B", "#ECEFEA", "#e8c547", "#f0e6c8", "#f0dfa0");                         // testo
        role("#43493F", "#C3C9BD", "#b8913c", "#a08a5a", "#8a7a5a", "#cdb98a", "#6a5a3a");   // testo secondario (4,5:1 sui fondi)
        role("#D5DBD0", "#3A3D3A", "#5a4a2a", "#3a3228");                                    // bordi
    }

    static int of(String nc, boolean dark) {
        if (nc.equals("#ffffff") || nc.equals("#000000")) return Color.TRANSPARENT;          // lucidi e ombre: qui non servono
        String[] r = ROLE.get(nc);
        if (r == null) throw new IllegalArgumentException("colore senza ruolo: " + nc);
        return Color.parseColor(r[dark ? 1 : 0]);
    }

    static int of(String nc, double alpha, boolean dark) {
        int c = of(nc, dark);
        if (c == Color.TRANSPARENT) return c;
        return Color.argb((int) Math.round(alpha * 255), Color.red(c), Color.green(c), Color.blue(c));
    }

    /** I colori del widget con gli eventi. */
    static final class Ui {
        final int BG, CARD, LINE, ACCENT, INK, TEXT, DIM, FAINT, VIOLET;

        Ui(boolean dark) {
            BG = c(dark, "#FFFFFF", "#18181B"); CARD = c(dark, "#F2F6EE", "#212223"); LINE = c(dark, "#D5DBD0", "#3A3D3A");
            ACCENT = c(dark, "#2E7D23", "#8FD86E"); INK = c(dark, "#FFFFFF", "#0B2A06"); TEXT = c(dark, "#18181B", "#ECEFEA");
            DIM = c(dark, "#43493F", "#C3C9BD"); FAINT = c(dark, "#72796E", "#8C9388"); VIOLET = c(dark, "#4B6344", "#B4CCA8");
        }

        private static int c(boolean dark, String light, String night) { return Color.parseColor(dark ? night : light); }
    }

    private static final Ui LIGHT = new Ui(false), DARK = new Ui(true);

    static Ui ui(boolean dark) { return dark ? DARK : LIGHT; }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("cronologia_widget", Context.MODE_PRIVATE); }

    private static SharedPreferences settings(Context c) { return c.getSharedPreferences("impostazioni", Context.MODE_PRIVATE); }

    /** Il tema scelto nelle impostazioni di Ortix, o quello del telefono. */
    static boolean dark(Context c) {
        String t = settings(c).getString("tema", "sistema");
        if (t.equals("chiaro")) return false;
        if (t.equals("scuro")) return true;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static Set<String> feasts(Context c) {
        return settings(c).getBoolean("feste_pagane", true) ? Collections.singleton(Feasts.PAGAN) : Collections.<String>emptySet();
    }

    static boolean anniversaries(Context c) { return settings(c).getBoolean("ricorrenze", true); }

    /** nero o bianco, quello che si legge meglio sul colore di un calendario */
    static int on(int color) {
        double l = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color);
        return l > 140 ? 0xFF1F1F1F : Color.WHITE;
    }
}
