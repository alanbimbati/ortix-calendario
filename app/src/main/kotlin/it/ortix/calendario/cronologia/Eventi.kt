package it.ortix.calendario.cronologia

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.data.Repo
import it.ortix.calendario.ui.Text
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Gli eventi di Ortix per il widget da 13 mesi: lo stesso archivio dell'app, nessuna copia. */
object Eventi {
    class Occ(val o: Occurrence, @JvmField val title: String, @JvmField val color: Int) {
        @JvmField val declined = false
        fun hours(day: Long): String {
            if (o.allDay) return "tutto il giorno"
            val d = Dates.gregOf(day)
            val a = if (d == o.firstDay) Text.time(o.start.toLocalTime()) else "…"
            val b = if (d == o.lastDay) Text.time(o.end.toLocalTime()) else "…"
            return if (o.start == o.end) a else "$a–$b"
        }
    }

    /** Gli eventi dei giorni lo <= J < hi, per giorno. Vuoto se l'archivio non si apre in tempo. */
    @JvmStatic fun days(lo: Long, hi: Long): Map<Long, List<Occ>> {
        val s = runBlocking { withTimeoutOrNull(4000) { Repo.loaded() } } ?: return emptyMap()
        val out = java.util.TreeMap<Long, MutableList<Occ>>()
        s.between(Dates.gregOf(lo), Dates.gregOf(hi - 1), Repo.settings.hidden).forEach { o ->
            val occ = Occ(o, Text.title(o), Text.color(o))
            for (j in maxOf(Dates.jdnGreg(o.firstDay), lo)..minOf(Dates.jdnGreg(o.lastDay), hi - 1)) out.getOrPut(j) { ArrayList() } += occ
        }
        return out
    }
}

/** I cinque widget della sezione: esistono per il telefono solo quando la sezione è accesa. */
object Componenti {
    val widgets = listOf(CalendarWidget::class.java, EventsWidget::class.java, ClockWidget::class.java, AstroWidget::class.java, GleasonWidget::class.java)
    private val all = widgets + Widgets.Ticker::class.java

    fun placed(c: Context) = Widgets.any(c)

    fun apply(c: Context, on: Boolean) {
        val pm = c.packageManager
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        all.forEach { k ->
            val n = ComponentName(c, k)
            if (pm.getComponentEnabledSetting(n) != state) pm.setComponentEnabledSetting(n, state, PackageManager.DONT_KILL_APP)
        }
        if (on) Widgets.schedule(c)
    }

    /** Dopo una modifica agli eventi o alle impostazioni. */
    fun refresh(c: Context) {
        if (!Repo.settings.cronologia || !runCatching { placed(c) }.getOrDefault(false)) return
        kotlin.concurrent.thread(name = "widget-cronologia") { runCatching { EventsWidget.refresh(c); Widgets.updateAll(c) } }
    }
}
