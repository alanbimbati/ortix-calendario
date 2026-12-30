package it.ortix.calendario.cronologia;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;

import java.util.List;

/** Per le prove: i disegni dei widget, che nel codice sono visibili solo dentro il pacchetto. */
public final class Prove {
    private Prove() { }

    /** Il «Calendario di Fomenko» largo w e alto h; in cuts finiscono le scritte accorciate. */
    public static Bitmap calendar(Context c, int w, int h, int shown, long sel, int mode, long today, List<String> cuts) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Pen p = new Pen(new Canvas(b));
        p.allSans = true;
        Fomenko.dark = Tinte.dark(c);
        Fomenko.anniversaries = Tinte.anniversaries(c);
        Fomenko.draw(p, w, h, today, shown, sel, mode);
        cuts.addAll(p.cuts);
        return b;
    }

    public static boolean wide(int w, int h) { return Fomenko.geom(w, h).wide; }

    public static Bitmap events(Context c, int w, int h, float u, int mode, long today) { return EventsWidget.render(c, w, h, u, mode, today); }

    public static Bitmap face(Context c, String face, int s) { return Widgets.face(c, face, s); }

    public static long day(int y, int m, int d) { return Dates.jdnGreg(java.time.LocalDate.of(y, m, d)); }
}
