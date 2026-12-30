#!/usr/bin/env python3
"""Porta i widget di Nuova Cronologia nel package di Ortix, in italiano e con i colori del tema. Uso una volta sola."""
import re, sys, pathlib
nc = pathlib.Path(sys.argv[1]) / "app/src/main/java"; out = pathlib.Path(sys.argv[2])

def italian(s):
    res = ''; i = 0; pat = re.compile(r'(?<![A-Za-z0-9_.])L\(')
    while True:
        m = pat.search(s, i)
        if not m: return res + s[i:]
        k = m.start(); depth = 0; q = False; j = m.end(); comma = None
        while True:
            c = s[j]
            if q:
                if c == '\\': j += 1
                elif c == '"': q = False
            elif c == '"': q = True
            elif c in '([{': depth += 1
            elif c in ')]}':
                if depth == 0: break
                depth -= 1
            elif c == ',' and depth == 0 and comma is None: comma = j
            j += 1
        res += s[i:k] + italian(s[m.end():comma]); i = j + 1

def sub(s, a, b, n=1):
    assert s.count(a) >= 1, a
    return s.replace(a, b) if n == 0 else s.replace(a, b, n)

# ---- il calendario disegnato
s = (nc / "it/orologiopraga/widgets/Fomenko.java").read_text()
s = sub(s, 'package it.orologiopraga.widgets;', 'package it.ortix.calendario.cronologia;')
s = sub(s, 'import static it.orologiopraga.widgets.Faces.L;\nimport static it.orologiopraga.widgets.Pen.rgb;\n', '')
s = re.sub(r'= Faces\.IT\s*\? (new String\[\]\{[^}]*\})\s*: new String\[\]\{[^}]*\};', r'= \1;', s)
s = italian(s)
s = sub(s, '    static final int GOLD = rgb("#e8c547"), DGOLD = rgb("#b8913c"), BLUE = rgb("#2c3c66"), RED = rgb("#c0392b"), INK = rgb("#0b0b0b");\n',
'''    /** I colori di Nuova Cronologia fanno da nomi: Tinte li traduce in quelli di Ortix, chiari o scuri. */
    static boolean dark;
    /** Le ricorrenze della Nuova Cronologia: si possono spegnere nelle impostazioni della sezione. */
    static boolean anniversaries = true;

    static int rgb(String h) { return Tinte.of(h, dark); }

    static int rgb(String h, double a) { return Tinte.of(h, a, dark); }
''')
for name, hexa in (('DGOLD', '#b8913c'), ('GOLD', '#e8c547'), ('RED', '#c0392b'), ('INK', '#0b0b0b')):
    s = re.sub(r'(?<![A-Za-z_"])' + name + r'(?![A-Za-z_"])', 'rgb("%s")' % hexa, s)
s = sub(s, '        for (Object[] e : EVENTS) {', '        if (anniversaries) for (Object[] e : EVENTS) {')
s = sub(s, '        int[] em = julianEaster(fd.cy);\n        out.computeIfAbsent(', '        int[] em = julianEaster(fd.cy);\n        if (anniversaries) out.computeIfAbsent(')
# cornice sobria: un bordo solo, niente stelle agli angoli né ombra del titolo
a = s.index('        p.rrect(2.4 * ux, 2.4 * uy'); b = s.index('        // header', a)
s = s[:a] + '        p.rrect(1 * ux, 1 * uy, W - 2 * ux, H - 2 * uy, 24 * um); p.stroke(rgb("#5a4a2a"), 1 * um);\n\n' + s[b:]
s = re.sub(r'\n        p\.text\(t, W / 2 \+ 1\.2 \* um, .*\n', '\n', s)
s = sub(s, '"ANNO " + fd.year + " DALLA NATIVITÀ"', '"Anno " + fd.year + " dalla Natività"')
s = sub(s, 'final class Fomenko {', 'final class Fomenko {', 1)
(out / "java/Fomenko.java").write_text(s)

# ---- i tre quadranti e l'aggiornamento
s = (nc / "it/orologiopraga/widgets/Widgets.java").read_text()
s = sub(s, 'package it.orologiopraga.widgets;\n\nimport it.orologiopraga.app.R;', 'package it.ortix.calendario.cronologia;\n\nimport it.ortix.calendario.MainActivity;\nimport it.ortix.calendario.R;')
s = sub(s, 'static final String TICK = "it.orologiopraga.widgets.TICK", CAL = "it.orologiopraga.widgets.CAL";', 'static final String TICK = "it.ortix.calendario.cronologia.TICK", CAL = "it.ortix.calendario.cronologia.CAL";')
s = sub(s, '''    static Bitmap calendar(int W, int H, int shown, long sel, int mode) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Fomenko.draw(new Pen(new Canvas(b)), W, H, Fomenko.today(), shown, sel, mode);
        return b;
    }''', '''    static synchronized Bitmap calendar(Context ctx, int W, int H, int shown, long sel, int mode) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Pen p = new Pen(new Canvas(b));
        p.allSans = true;
        Fomenko.dark = Tinte.dark(ctx);
        Fomenko.anniversaries = Tinte.anniversaries(ctx);
        Fomenko.draw(p, W, H, Fomenko.today(), shown, sel, mode);
        return b;
    }''')
s = sub(s, 'rv.setImageViewBitmap(R.id.img, calendar(W, H, shown, sel, mode));', 'rv.setImageViewBitmap(R.id.img, calendar(ctx, W, H, shown, sel, mode));\n        rv.setContentDescription(R.id.img, Fomenko.info(Fomenko.today()));')
s = sub(s, '''        Intent i = new Intent(ctx, MainActivity.class).putExtra("face", face).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(ctx, code, i,''', '''        Intent i = MainActivity.Companion.section(ctx, face.equals("calendar") ? 1 : 2);
        return PendingIntent.getActivity(ctx, 7000 + code, i,''')
s = sub(s, '''        for (int id : ids(ctx, CalendarWidget.class)) updateCalendar(ctx, m, id);
    }''', '''        for (int id : ids(ctx, CalendarWidget.class)) updateCalendar(ctx, m, id);
        EventsWidget.tick(ctx);
    }''')
s = sub(s, '''        return ids(ctx, CalendarWidget.class).length > 0;''', '''        return ids(ctx, CalendarWidget.class).length > 0 || ids(ctx, EventsWidget.class).length > 0;''')
s = sub(s, 'final class Widgets {', 'public final class Widgets {')
s = sub(s, '    static void updateAll(Context ctx) {', '    public static void updateAll(Context ctx) {')
s = sub(s, '    static void schedule(Context ctx) {', '    public static void schedule(Context ctx) {')
s = sub(s, '    static boolean any(Context ctx) {', '    public static boolean any(Context ctx) {')
(out / "java/Widgets.java").write_text(s)

s = (nc / "it/orologiopraga/widgets/CalendarWidget.java").read_text()
(out / "java/CalendarWidget.java").write_text(sub(s, 'package it.orologiopraga.widgets;', 'package it.ortix.calendario.cronologia;'))
for cls, face in (("ClockWidget", "clock"), ("AstroWidget", "astro"), ("GleasonWidget", "gleason")):
    s = (nc / f"it/orologiopraga/widgets/{cls}.java").read_text()
    (out / f"java/{cls}.java").write_text(sub(s, 'package it.orologiopraga.widgets;', 'package it.ortix.calendario.cronologia;'))

# ---- il calendario con gli eventi: MonthWidget + la parte statica di MonthView
w = (nc / "dev/ortix/fomenko/MonthWidget.java").read_text()
v = (nc / "dev/ortix/fomenko/MonthView.java").read_text()
a = v.index('    static RectF cell('); b = v.index('    @Override protected void onDraw'); c = v.index('    static void paint('); d = v.rindex('}')
paint = v[a:b] + v[c:d]
s = w[:w.rindex('}')] + '\n    // ------------------------------------------------------------ il mese (da MonthView di Nuova Cronologia)\n' + paint + '}\n'
s = sub(s, 'package dev.ortix.fomenko;\n\nimport it.orologiopraga.app.R;\n\nimport static dev.ortix.fomenko.Ui.L;\n', 'package it.ortix.calendario.cronologia;\n\nimport it.ortix.calendario.MainActivity;\nimport it.ortix.calendario.R;\n')
s = italian(s)
s = sub(s, 'public class MonthWidget extends AppWidgetProvider {', 'public class EventsWidget extends AppWidgetProvider {')
s = sub(s, 'MonthWidget.class', 'EventsWidget.class', 0)
s = sub(s, '"dev.ortix.fomenko.WIDGET_MODE"', '"it.ortix.calendario.cronologia.WIDGET_MODE"')
s = sub(s, 'MonthView.paint(', 'paint(')
s = sub(s, 'Store.Occ', 'Eventi.Occ', 0)
s = re.sub(r'Store\.days\(c, ([^;]*?), null\)', r'Eventi.days(\1)', s)
assert 'Store.' not in s
s = sub(s, 'Ui.feasts(c)', 'Tinte.feasts(c)', 0)
s = sub(s, 'Ui.prefs(c)', 'Tinte.prefs(c)', 0)
s = sub(s, 'Ui.on(', 'Tinte.on(', 0)
for a_, b_ in (('now ? Ui.GOLD', 'now ? T.ACCENT'), ('today ? Ui.GOLD', 'today ? T.ACCENT'), ('i == mode ? Ui.GOLD', 'i == mode ? T.ACCENT')):
    s = sub(s, a_, b_, 0)
for name in ('BG', 'CARD', 'LINE', 'DGOLD', 'GOLD', 'TEXT', 'DIM', 'VIOLET', 'INK'):
    s = re.sub(r'Ui\.' + name + r'\b', 'T.' + {'GOLD': 'TEXT', 'DGOLD': 'DIM'}.get(name, name), s)
assert 'Ui.' not in s, re.findall(r'Ui\.\w+', s)
for lit, name in (('0xFF443823', 'T.LINE'), ('0xFFD9C2FF', 'T.VIOLET'), ('0xFF7A6A4A', 'T.FAINT'), ('0xFF4A4238', 'T.LINE')):
    s = sub(s, lit, name, 0)
s = sub(s, 'Typeface.create(Typeface.SERIF, Typeface.BOLD)', 'Typeface.DEFAULT_BOLD', 0)
# i colori si scelgono a ogni disegno
s = sub(s, '    private static void draw(Context c, AppWidgetManager m, int id) {\n', '    private static synchronized void draw(Context c, AppWidgetManager m, int id) {\n        T = Tinte.ui(Tinte.dark(c));\n')
s = sub(s, '    private static final int[] TABS', '    private static Tinte.Ui T = Tinte.ui(false);\n    private static final int[] TABS')
s = sub(s, 'PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)', 'PendingIntent.getActivity(c, 7100, MainActivity.Companion.section(c, 1), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)')
s = sub(s, '    static void refresh(Context c) {', '''    /** Dal ticchettio di ogni minuto: si ridisegna solo quando cambia il giorno. */
    static void tick(Context c) {
        long today = Dates.today();
        if (Tinte.prefs(c).getLong("widget_day", -1) == today) return;
        refresh(c);
    }

    public static void refresh(Context c) {
        Tinte.prefs(c).edit().putLong("widget_day", Dates.today()).apply();''')
s = sub(s, '''        String a = i.getAction();
        if (!AppWidgetManager.ACTION_APPWIDGET_UPDATE.equals(a) && !AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED.equals(a)) refresh(c);''', '        Widgets.schedule(c);')
(out / "java/EventsWidget.java").write_text(s)

# ---- il disegno separato dal widget, per l'anteprima nell'app e per le prove
f = out / "java/EventsWidget.java"; s = f.read_text()
a = s.index('        Bundle o = m.getAppWidgetOptions(id);'); b = s.index('        RemoteViews v = new RemoteViews')
body = s[a:b]
head = body[:body.index('        Bitmap b = Bitmap.createBitmap')]
rest = body[body.index('        Bitmap b = Bitmap.createBitmap'):]
head = sub(head, '        int mode = Tinte.prefs(c).getInt(key(id), MONTH);\n        long now = Dates.today();\n        Dates.FDate f = new Dates.FDate(now);\n', '')
s = s[:a] + head + '        int mode = Tinte.prefs(c).getInt(key(id), MONTH);\n        long now = Dates.today();\n        Bitmap b = render(c, w, h, u, mode, now);\n' + s[b:]
s = sub(s, '    private static synchronized void draw(Context c, AppWidgetManager m, int id) {\n        T = Tinte.ui(Tinte.dark(c));\n',
'''    /** L'anteprima nell'app: il mese di oggi, largo w e alto h pixel. */
    public static Bitmap preview(Context c, int w, int h) { return render(c, w, h, w / 300f, MONTH, Dates.today()); }

    /** Il disegno: w x h pixel, con u pixel per ogni dp. */
    static synchronized Bitmap render(Context c, int w, int h, float u, int mode, long now) {
        T = Tinte.ui(Tinte.dark(c));
        Dates.FDate f = new Dates.FDate(now);
''' + rest + '''        return b;
    }

    private static void draw(Context c, AppWidgetManager m, int id) {
''')
s = sub(s, 'R.layout.widget)', 'R.layout.widget_events)')
f.write_text(s)

# ---- la data di una ricorrenza: la casella si allarga quanto serve, invece di tagliare «29 dic» in «29 d…»
f = out / "java/Fomenko.java"; s = f.read_text()
s = sub(s, '''        p.rrect(nx + 2 * ux, y - 6.5 * uy, 26 * ux, 13 * uy, 4 * um); p.fill(rgb("#5a261b"));
        p.text(lab, nx + 15 * ux, y, 8.5 * um, rgb("#ffd0c0"), true, true, 0, 'c', 24 * ux);
        p.text(e.title, nx + 34 * ux, y, 10 * um, rgb("#e8c547"), false, true, 0, 'l', maxw - 44 * ux);''',
'''        double bw = Math.max(26 * ux, p.measure(lab.indexOf(' ') > 0 ? "30 mag" : lab, 8.5 * um, true, true) + 7 * um);
        p.rrect(nx + 2 * ux, y - 6.5 * uy, bw, 13 * uy, 4 * um); p.fill(rgb("#5a261b"));
        p.text(lab, nx + 2 * ux + bw / 2, y, 8.5 * um, rgb("#ffd0c0"), true, true, 0, 'c', 0);
        double yw = e.year != 0 ? p.measure(String.valueOf(e.year), 9 * um, false, true) + 6 * um : 0;
        p.text(e.title, nx + 8 * ux + bw, y, 10 * um, rgb("#e8c547"), false, true, 0, 'l', nw - bw - 14 * ux - yw);''')
f.write_text(s)

# ---- nella settimana, il trattino e «nessuna ricorrenza» si leggono anche dentro oggi
f = out / "java/Fomenko.java"; s = f.read_text()
s = sub(s, 'p.text("—", x + w / 2, ty, 9 * um, rgb("#6a5a3a")', 'p.text("—", x + w / 2, ty, 9 * um, isToday ? rgb("#3a2a08") : rgb("#6a5a3a")')
s = sub(s, 'p.text("nessuna ricorrenza", tx, ty, 9 * um, rgb("#6a5a3a")', 'p.text("nessuna ricorrenza", tx, ty, 9 * um, isToday ? rgb("#3a2a08") : rgb("#6a5a3a")')
f.write_text(s)
