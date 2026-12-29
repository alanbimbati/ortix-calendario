package it.ortix.calendario.widget

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import it.ortix.calendario.MainActivity
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.core.startOfWeek
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.Snapshot
import it.ortix.calendario.ui.dark
import it.ortix.calendario.ui.lanes
import it.ortix.calendario.ui.light
import it.ortix.calendario.ui.onIt
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import it.ortix.calendario.ui.Text as Testi

private fun both(pick: ColorScheme.() -> Color) = ColorProvider(light.pick(), dark.pick())
private val surface = both { surface }
private val text = both { onSurface }
private val soft = both { onSurfaceVariant }
private val accent = both { primary }
private val onAccent = both { onPrimary }

object Widgets {
    suspend fun update(c: Context) { runCatching { AgendaWidget().updateAll(c); MonthWidget().updateAll(c) } }
}

class AgendaWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = AgendaWidget() }
class MonthWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = MonthWidget() }

@Composable
private fun Title(c: Context, label: String, today: LocalDate) = Row(GlanceModifier.fillMaxWidth().padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, GlanceModifier.defaultWeight().clickable(actionStartActivity(MainActivity.show(c, today))), TextStyle(text, 16.sp, FontWeight.Medium))
}

class AgendaWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Repo.loaded()
        provideContent {
            val s by Repo.snapshot.collectAsState()
            val today = LocalDate.now()
            Column(GlanceModifier.fillMaxSize().background(surface).cornerRadius(20.dp)) {
                Title(context, Testi.dateLong(today), today)
                val rows = rows(s, today)
                if (rows.isEmpty()) Text("Nessun impegno nei prossimi 30 giorni", GlanceModifier.padding(12.dp), TextStyle(soft, 14.sp))
                LazyColumn(GlanceModifier.fillMaxSize().padding(horizontal = 8.dp)) {
                    items(rows) { (day, first, o) ->
                        val c = Color(Testi.color(o))
                        Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Column(GlanceModifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (first) {
                                    Text(Testi.weekday(day.dayOfWeek), style = TextStyle(if (day == today) accent else soft, 11.sp))
                                    Text(Testi.day(day), style = TextStyle(if (day == today) accent else text, 16.sp, FontWeight.Medium))
                                }
                            }
                            Column(GlanceModifier.defaultWeight().background(c).cornerRadius(8.dp).padding(10.dp, 6.dp).clickable(actionStartActivity(MainActivity.show(context, o)))) {
                                Text(Testi.title(o), style = TextStyle(ColorProvider(c.onIt()), 13.sp, FontWeight.Medium), maxLines = 1)
                                val sub = listOf(Testi.rowTime(o, day), o.data.location).filter { it.isNotEmpty() }.joinToString(" · ")
                                if (sub.isNotEmpty()) Text(sub, style = TextStyle(ColorProvider(c.onIt()), 11.sp), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun rows(s: Snapshot, today: LocalDate): List<Triple<LocalDate, Boolean, Occurrence>> {
        val now = java.time.ZonedDateTime.now(s.zone)
        val list = s.between(today, today.plusDays(30), Repo.settings.hidden).filter { !it.data.done && (it.end > now || it.allDay) }
        return (0..30L).map(today::plusDays).flatMap { d -> list.filter { it.firstDay <= d && it.lastDay >= d }.mapIndexed { i, o -> Triple(d, i == 0, o) } }.take(60)
    }
}

class MonthWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Repo.loaded()
        provideContent {
            val s by Repo.snapshot.collectAsState()
            val today = LocalDate.now()
            val month = Testi.span(today)
            val first = Repo.settings.firstDay
            val start = month.first.startOfWeek(first)
            val weeks = (ChronoUnit.DAYS.between(start, month.last) / 7 + 1).toInt()
            val size: DpSize = LocalSize.current
            val fit = (((size.height.value - 60) / weeks - 18) / 13).toInt().coerceIn(0, 5)
            val items = s.between(start, start.plusDays(weeks * 7L - 1), Repo.settings.hidden)
            Column(GlanceModifier.fillMaxSize().background(surface).cornerRadius(20.dp).padding(4.dp)) {
                Title(context, Testi.month(month), today)
                Row(GlanceModifier.fillMaxWidth()) { repeat(7) { i -> Text(Testi.initial(first.plus(i.toLong())), GlanceModifier.defaultWeight(), TextStyle(soft, 10.sp, textAlign = TextAlign.Center)) } }
                repeat(weeks) { w ->
                    val bars = lanes(items, start.plusDays(w * 7L), 7)
                    Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                        repeat(7) { i ->
                            val d = start.plusDays(w * 7L + i)
                            Column(GlanceModifier.defaultWeight().fillMaxHeight().clickable(actionStartActivity(MainActivity.show(context, d))), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(GlanceModifier.size(18.dp).then(if (d == today) GlanceModifier.background(accent).cornerRadius(9.dp) else GlanceModifier), contentAlignment = Alignment.Center) {
                                    Text(Testi.day(d), style = TextStyle(if (d == today) onAccent else if (d in month) text else soft, 11.sp))
                                }
                                Cell(bars.filter { i in it.from..it.to }.sortedBy { it.lane }, fit)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Cell(bars: List<it.ortix.calendario.ui.Bar>, fit: Int) = Column(GlanceModifier.fillMaxWidth().padding(horizontal = 1.dp)) {
        bars.take(fit).forEach { b ->
            val c = Color(Testi.color(b.o))
            Text(Testi.title(b.o), GlanceModifier.fillMaxWidth().height(12.dp).background(c).padding(horizontal = 2.dp), TextStyle(ColorProvider(c.onIt()), 8.sp), maxLines = 1)
            Spacer(GlanceModifier.height(1.dp))
        }
    }
}
