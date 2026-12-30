package it.ortix.calendario.cronologia;

import it.ortix.calendario.MainActivity;
import it.ortix.calendario.R;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextPaint;
import android.text.TextUtils;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Your calendar on the home screen: the month, the week or the agenda of what is coming; a tap opens the app. */
public class EventsWidget extends AppWidgetProvider {
    static final String MODE = "it.ortix.calendario.cronologia.WIDGET_MODE";
    static final int MONTH = 0, WEEK = 1, AGENDA = 2;
    private static Tinte.Ui T = Tinte.ui(false);
    private static final int[] TABS = {R.id.w_month, R.id.w_week, R.id.w_agenda};
    private static final String[] LABELS = {"M", "S", "A"};

    @Override public void onReceive(Context c, Intent i) {
        if (MODE.equals(i.getAction())) {                       // one of the three buttons of the header
            int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1);
            if (id < 0) return;
            Tinte.prefs(c).edit().putInt(key(id), i.getIntExtra("mode", MONTH)).apply();
            draw(c, AppWidgetManager.getInstance(c), id);
            return;
        }
        super.onReceive(c, i);
        Widgets.schedule(c);
    }

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { for (int id : ids) draw(c, m, id); }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) { draw(c, m, id); }

    @Override public void onDeleted(Context c, int[] ids) { for (int id : ids) Tinte.prefs(c).edit().remove(key(id)).apply(); }

    /** Dal ticchettio di ogni minuto: si ridisegna solo quando cambia il giorno. */
    static void tick(Context c) {
        long today = Dates.today();
        if (Tinte.prefs(c).getLong("widget_day", -1) == today) return;
        refresh(c);
    }

    public static void refresh(Context c) {
        Tinte.prefs(c).edit().putLong("widget_day", Dates.today()).apply();
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (int id : m.getAppWidgetIds(new ComponentName(c, EventsWidget.class))) draw(c, m, id);
    }

    private static String key(int id) { return "widget_mode_" + id; }

    /** L'anteprima nell'app: il mese di oggi, largo w e alto h pixel. */
    public static Bitmap preview(Context c, int w, int h) { return render(c, w, h, w / 300f, MONTH, Dates.today()); }

    /** Il disegno: w x h pixel, con u pixel per ogni dp. */
    static synchronized Bitmap render(Context c, int w, int h, float u, int mode, long now) {
        T = Tinte.ui(Tinte.dark(c));
        Dates.FDate f = new Dates.FDate(now);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(T.BG); k.drawRoundRect(0, 0, w, h, 18 * u, 18 * u, p);
        header(k, p, t, w, u, mode, now, f);

        float top = 42 * u, bw = w - 14 * u, bh = h - top - 7 * u;
        k.save(); k.translate(7 * u, top);
        if (mode == MONTH) {
            long m0 = Dates.pageStart(f);
            paint(k, bw, bh, u, now, now, false, Eventi.days(m0, m0 + Dates.pageDays(f)), Tinte.feasts(c));
        } else if (mode == WEEK) week(c, k, p, t, bw, bh, u, now);
        else agenda(c, k, p, t, bw, bh, u, now);
        k.restore();

        return b;
    }

    private static void draw(Context c, AppWidgetManager m, int id) {
        Bundle o = m.getAppWidgetOptions(id);
        float dens = c.getResources().getDisplayMetrics().density;
        int dw = Math.max(140, o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320));
        int dh = Math.max(110, o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 320));
        // the bitmap keeps the widget's proportions and stays within the binder limit; drawing in the same scale
        // leaves the three buttons where res/layout/widget.xml puts their touch areas, whatever the size
        float u = dens * (float) Math.min(1.0, Math.sqrt(1_100_000.0 / ((double) dw * dh * dens * dens)));
        int w = Math.round(dw * u), h = Math.round(dh * u);

        int mode = Tinte.prefs(c).getInt(key(id), MONTH);
        long now = Dates.today();
        Bitmap b = render(c, w, h, u, mode, now);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_events);
        v.setImageViewBitmap(R.id.face, b);
        v.setContentDescription(R.id.face, Dates.fixedLong(now));
        v.setOnClickPendingIntent(R.id.face, PendingIntent.getActivity(c, 7100, MainActivity.Companion.section(c, 1), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        for (int i = 0; i < TABS.length; i++) {
            Intent x = new Intent(c, EventsWidget.class).setAction(MODE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra("mode", i);
            v.setOnClickPendingIntent(TABS[i], PendingIntent.getBroadcast(c, id * 8 + i, x,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        m.updateAppWidget(id, v);
    }

    // ------------------------------------------------------------ header: what is shown, and the three buttons
    private static void header(Canvas k, Paint p, TextPaint t, float w, float u, int mode, long now, Dates.FDate f) {
        String title, sub;
        if (mode == MONTH) {
            long m0 = Dates.pageStart(f);
            title = "MESE " + Dates.ROMAN[Dates.page(f)] + " · " + f.year;
            sub = Dates.fmtG(m0) + " – " + Dates.fmtG(m0 + Dates.pageDays(f) - 1);
        } else if (mode == WEEK) {
            long s = Dates.weekStart(now);
            title = "SETTIMANA · MESE " + Dates.ROMAN[Dates.page(f)];
            sub = Dates.fmtG(s) + " – " + Dates.fmtG(s + Dates.weekDays(s) - 1);
        } else {
            title = "AGENDA";
            sub = Dates.gregLong(now);
        }
        float room = Math.max(24 * u, w - 24 * u - 3 * 30 * u);   // what the three buttons leave to the title
        t.setTextAlign(Paint.Align.LEFT);
        t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(15 * u); t.setColor(T.TEXT);
        k.drawText(TextUtils.ellipsize(title, t, room, TextUtils.TruncateAt.END).toString(), 12 * u, 21 * u, t);
        t.setTypeface(Typeface.DEFAULT); t.setTextSize(10 * u); t.setColor(T.DIM);
        k.drawText(TextUtils.ellipsize(sub, t, w - 24 * u, TextUtils.TruncateAt.END).toString(), 12 * u, 35 * u, t);

        t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(11 * u); t.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 3; i++) {                             // the touch areas are in res/layout/widget.xml
            RectF r = new RectF(w - 6 * u - (3 - i) * 30 * u + 2 * u, 6 * u, w - 6 * u - (2 - i) * 30 * u - 2 * u, 28 * u);
            p.setStyle(Paint.Style.FILL); p.setColor(i == mode ? T.ACCENT : T.CARD);
            k.drawRoundRect(r, 6 * u, 6 * u, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u); p.setColor(i == mode ? T.ACCENT : T.LINE);
            k.drawRoundRect(r, 6 * u, 6 * u, p);
            p.setStyle(Paint.Style.FILL);
            t.setColor(i == mode ? T.INK : T.DIM);
            k.drawText(LABELS[i], r.centerX(), r.centerY() + 4 * u, t);
        }
    }

    // ------------------------------------------------------------ the week: its days one under the other
    private static void week(Context c, Canvas k, Paint p, TextPaint t, float w, float h, float u, long now) {
        long s = Dates.weekStart(now);
        int n = Dates.weekDays(s);
        Map<Long, List<Eventi.Occ>> days = Eventi.days(s, s + n);
        Map<Long, List<Dates.Ev>> feasts = feasts(c, s, s + n, false);
        float rh = h / n, lh = 14 * u;
        for (int i = 0; i < n; i++) {
            long J = s + i;
            boolean today = J == now;
            RectF r = new RectF(0, i * rh + 1.5f * u, w, (i + 1) * rh - 1.5f * u);
            p.setStyle(Paint.Style.FILL); p.setColor(today ? T.ACCENT : T.CARD);
            k.drawRoundRect(r, 7 * u, 7 * u, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u); p.setColor(today ? T.ACCENT : T.LINE);
            k.drawRoundRect(r, 7 * u, 7 * u, p);
            p.setStyle(Paint.Style.FILL);

            Dates.FDate f = new Dates.FDate(J);
            LocalDate g = Dates.gregOf(J);
            t.setTextAlign(Paint.Align.CENTER);
            t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(Math.min(17 * u, rh * .4f));
            t.setColor(today ? T.INK : T.TEXT);
            k.drawText(f.month == 0 ? "+" + f.day : String.valueOf(f.day), r.left + 26 * u, r.top + rh * .45f, t);
            t.setTypeface(Typeface.DEFAULT); t.setTextSize(9 * u); t.setColor(today ? T.INK : T.DIM);
            k.drawText(Dates.WEEKDAYS[g.getDayOfWeek().getValue() - 1].substring(0, 3) + " " + g.getDayOfMonth() + "/" + g.getMonthValue(),
                    r.left + 26 * u, Math.min(r.bottom - 5 * u, r.top + rh * .78f), t);

            float x = r.left + 54 * u;
            List<Object> items = new ArrayList<>(days.getOrDefault(J, Collections.emptyList()));
            if (J >= now) items.addAll(feasts.getOrDefault(J, Collections.<Dates.Ev>emptyList()));   // feasts gone by are not listed
            int fit = Math.max(1, (int) ((rh - 6 * u) / lh));
            float y = r.top + Math.max(4 * u, (rh - Math.min(fit, Math.max(1, items.size())) * lh) / 2);
            if (items.isEmpty()) {
                t.setTextAlign(Paint.Align.LEFT); t.setTypeface(Typeface.DEFAULT); t.setTextSize(10 * u);
                t.setColor(today ? T.INK : T.FAINT);
                k.drawText("libero", x, y + 11 * u, t);
                continue;
            }
            int shown = items.size() <= fit ? items.size() : Math.max(1, fit - 1);
            for (int q = 0; q < shown; q++) { line(k, p, t, items.get(q), J, x, y, w - x, u, today); y += lh; }
            if (items.size() > shown) {
                t.setTextAlign(Paint.Align.LEFT); t.setTypeface(Typeface.DEFAULT); t.setTextSize(10 * u); t.setColor(today ? T.INK : T.DIM);
                k.drawText("+" + (items.size() - shown), x + 7 * u, y + 11 * u, t);
            }
        }
    }

    // ------------------------------------------------------------ the agenda: the days to come that have something on them
    private static void agenda(Context c, Canvas k, Paint p, TextPaint t, float w, float h, float u, long now) {
        long end = now + 90;
        Map<Long, List<Eventi.Occ>> days = Eventi.days(now, end);
        Map<Long, List<Dates.Ev>> feasts = feasts(c, now, end, true);
        float y = 0, lh = 14 * u;
        for (long J = now; J < end && y < h - lh; J++) {
            List<Object> items = new ArrayList<>(days.getOrDefault(J, Collections.emptyList()));
            items.addAll(feasts.getOrDefault(J, Collections.<Dates.Ev>emptyList()));
            if (items.isEmpty()) continue;
            t.setTextAlign(Paint.Align.LEFT); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(12 * u);
            t.setColor(J == now ? T.ACCENT : T.DIM);
            k.drawText((J == now ? "Oggi · " : "") + Dates.fixed(J), 0, y + 11 * u, t);
            t.setTypeface(Typeface.DEFAULT); t.setTextSize(9.5f * u); t.setColor(T.DIM); t.setTextAlign(Paint.Align.RIGHT);
            LocalDate g = Dates.gregOf(J);
            k.drawText(Dates.WEEKDAYS[g.getDayOfWeek().getValue() - 1].substring(0, 3) + " " + Dates.fmtG(J), w, y + 11 * u, t);
            y += 17 * u;
            for (Object o : items) {
                if (y > h - lh + 2 * u) break;
                line(k, p, t, o, J, 2 * u, y, w - 2 * u, u, false);
                y += lh;
            }
            y += 6 * u;
        }
        if (y == 0) {
            t.setTextAlign(Paint.Align.LEFT); t.setTypeface(Typeface.DEFAULT); t.setTextSize(11 * u); t.setColor(T.DIM);
            k.drawText("Niente in programma", 0, 16 * u, t);
        }
    }

    /** one line of the week or of the agenda: a coloured bar, the hour (or ✶ for a feast) and the title */
    private static void line(Canvas k, Paint p, TextPaint t, Object o, long J, float x, float y, float w, float u, boolean onGold) {
        boolean feast = o instanceof Dates.Ev;
        Eventi.Occ e = feast ? null : (Eventi.Occ) o;
        int bar = feast ? T.VIOLET : e.declined ? T.LINE : e.color;
        p.setStyle(Paint.Style.FILL); p.setColor(bar);
        k.drawRoundRect(new RectF(x, y + 2 * u, x + 3 * u, y + 12 * u), 1.5f * u, 1.5f * u, p);
        t.setTextAlign(Paint.Align.LEFT); t.setTypeface(Typeface.DEFAULT); t.setTextSize(10 * u);
        String when = feast ? "✶" : e.hours(J);
        float tx = x + 7 * u;
        t.setColor(onGold ? T.INK : feast ? T.VIOLET : T.DIM);
        k.drawText(when, tx, y + 11 * u, t);
        tx += t.measureText(when) + 5 * u;
        t.setColor(onGold ? T.INK : feast ? T.VIOLET : e.declined ? T.DIM : T.TEXT);
        t.setStrikeThruText(!feast && e.declined);
        String title = feast ? ((Dates.Ev) o).title : e.title;
        k.drawText(TextUtils.ellipsize(title, t, Math.max(12 * u, x + w - tx), TextUtils.TruncateAt.END).toString(), tx, y + 11 * u, t);
        t.setStrikeThruText(false);
    }

    /** the feasts of the calendars chosen, day by day; first only skips the later days of a feast of several */
    private static Map<Long, List<Dates.Ev>> feasts(Context c, long lo, long hi, boolean first) {
        Map<Long, List<Dates.Ev>> out = new TreeMap<>();
        Set<String> cals = Tinte.feasts(c);
        for (Dates.FDate f = new Dates.FDate(lo); f.start < hi; f = new Dates.FDate(f.start + f.length))
            for (Map.Entry<Integer, List<Dates.Ev>> e : Dates.yearEvents(f, cals).entrySet()) {
                long J = f.start + e.getKey();
                if (J < lo || J >= hi) continue;
                for (Dates.Ev x : e.getValue()) if (!first || x.part == 1) out.computeIfAbsent(J, q -> new ArrayList<>()).add(x);
            }
        return out;
    }

    // ------------------------------------------------------------ il mese (da MonthView di Nuova Cronologia)
    static RectF cell(int i, int n, float w, float h, float u) {
        float top = 20 * u, ch = (h - top) / (n > 28 ? 5 : 4);
        if (i < 28) { float cw = w / 7; return new RectF(i % 7 * cw, top + i / 7 * ch, (i % 7 + 1) * cw, top + (i / 7 + 1) * ch); }
        float cw = w / (n - 28);
        return new RectF((i - 28) * cw, top + 4 * ch, (i - 27) * cw, top + 5 * ch);
    }

    static void paint(Canvas c, float w, float h, float u, long sel, long today, boolean showSel, Map<Long, List<Eventi.Occ>> events, Set<String> feasts) {
        Dates.FDate f = new Dates.FDate(sel);
        long m0 = Dates.pageStart(f);
        int n = Dates.pageDays(f);
        Map<Integer, List<Dates.Ev>> ann = Dates.yearEvents(f, feasts);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        t.setTextAlign(Paint.Align.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(11 * u); t.setColor(T.DIM);
        for (int k = 0; k < 7; k++) c.drawText(Dates.ROMAN[k + 1], (k + .5f) * w / 7, 14 * u, t);
        for (int i = 0; i < n; i++) {
            long J = m0 + i;
            RectF r = cell(i, n, w, h, u);
            r.inset(1.5f * u, 1.5f * u);
            List<Dates.Ev> here = ann.getOrDefault((int) (J - f.start), Collections.emptyList());
            boolean now = J == today, feast = !here.isEmpty() && J >= today;      // a feast gone by is not marked any more
            p.setStyle(Paint.Style.FILL); p.setColor(now ? T.ACCENT : T.CARD);    // today is the only day filled in
            c.drawRoundRect(r, 7 * u, 7 * u, p);
            boolean chosen = showSel && J == sel;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth((chosen ? 2.4f : 1) * u);
            p.setColor(chosen ? T.TEXT : now ? T.ACCENT : feast ? T.VIOLET : T.LINE);
            c.drawRoundRect(r, 7 * u, 7 * u, p);
            p.setStyle(Paint.Style.FILL);
            LocalDate g = Dates.gregOf(J);
            t.setTypeface(Typeface.DEFAULT_BOLD); t.setColor(now ? T.INK : T.TEXT); t.setTextSize(16 * u);
            String greg = g.getDayOfMonth() + "/" + g.getMonthValue();
            float y = r.top + 17 * u;
            if (i < 28) { t.setTextAlign(Paint.Align.LEFT); c.drawText(String.valueOf(i + 1), r.left + 5 * u, y, t); }
            else { t.setTextAlign(Paint.Align.LEFT); t.setTextSize(13 * u); c.drawText(Dates.fixed(J) + " · fuori dal tempo", r.left + 6 * u, y, t); }
            t.setTypeface(Typeface.DEFAULT); t.setTextSize(9.5f * u); t.setTextAlign(Paint.Align.RIGHT); t.setColor(now ? T.INK : T.DIM);
            boolean narrow = i < 28 && r.width() < 52 * u;          // no room for both dates on one line
            c.drawText(greg, r.right - 4 * u, narrow ? y + 11 * u : y - 1 * u, t);
            // the events: a labelled strip each while they fit, then how many more
            List<Eventi.Occ> l = events.getOrDefault(J, Collections.emptyList());
            float sh = 13 * u, y0 = r.top + (narrow ? 32 : 22) * u;
            int fit = Math.max(0, (int) ((r.bottom - 2 * u - y0) / (sh + 1.5f * u)));
            int shown = l.size() <= fit ? l.size() : Math.max(0, fit - 1);
            t.setTextAlign(Paint.Align.LEFT); t.setTextSize(9.5f * u);
            for (int k = 0; k < shown; k++) {
                Eventi.Occ o = l.get(k);
                float top = y0 + k * (sh + 1.5f * u);
                p.setColor(o.declined ? T.LINE : o.color);
                c.drawRoundRect(r.left + 2 * u, top, r.right - 2 * u, top + sh, 3 * u, 3 * u, p);
                t.setColor(o.declined ? T.DIM : Tinte.on(o.color)); t.setStrikeThruText(o.declined);
                c.save(); c.clipRect(r.left + 4 * u, top, r.right - 3 * u, top + sh);
                c.drawText(TextUtils.substring(o.title, 0, Math.min(60, o.title.length())), r.left + 4.5f * u, top + 10 * u, t);
                c.restore(); t.setStrikeThruText(false);
            }
            for (int k = 0; feast && i < 28 && k < here.size() && shown == l.size() && shown + k < fit; k++) {       // the feasts to come, where there is room left
                float top = y0 + (shown + k) * (sh + 1.5f * u);
                t.setColor(now ? T.INK : T.VIOLET);
                c.save(); c.clipRect(r.left + 3 * u, top, r.right - 2 * u, top + sh);
                c.drawText(here.get(k).title, r.left + 4 * u, top + 10 * u, t);
                c.restore();
            }
            if (l.size() > shown) {
                t.setColor(now ? T.INK : T.TEXT); t.setTextAlign(Paint.Align.CENTER);
                c.drawText("+" + (l.size() - shown), r.centerX(), Math.min(y0 + shown * (sh + 1.5f * u) + 10 * u, r.bottom - 3 * u), t);
            }
        }
    }
}
