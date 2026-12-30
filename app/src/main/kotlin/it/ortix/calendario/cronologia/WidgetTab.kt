package it.ortix.calendario.cronologia

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import it.ortix.calendario.ui.Model
import it.ortix.calendario.ui.isDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private class Voce(val name: String, val about: String, val provider: Class<*>, val draw: (android.content.Context) -> Bitmap)

private val voci = listOf(
    Voce("Calendario di Fomenko", "13 mesi di 4 settimane e le ricorrenze. Mese, settimana o agenda; largo, mette il mese accanto alle ricorrenze", CalendarWidget::class.java) { Widgets.calendar(it, 560, 340, 0, -1, Fomenko.MONTH) },
    Voce("13 mesi con i tuoi eventi", "Il mese, la settimana o l'agenda con gli eventi di Ortix", EventsWidget::class.java) { EventsWidget.preview(it, 600, 560) },
    Voce("Orologio di Praga", "L'orologio astronomico, mosso dal cielo vero", ClockWidget::class.java) { Quadrante.OROLOGIO.disegna(it, 360) },
    Voce("Astrolabio", "Per il luogo scelto nelle impostazioni", AstroWidget::class.java) { Quadrante.ASTROLABIO.disegna(it, 360) },
    Voce("Mappa di Gleason", "Giorno, notte, Sole e Luna", GleasonWidget::class.java) { Quadrante.GLEASON.disegna(it, 360) },
)

/** La pagina «Widget»: che cosa sono e, dove il telefono lo permette, il pulsante per metterli sulla schermata Home. */
@Composable
fun WidgetTab(m: Model) {
    val c = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(c) }
    val pin = remember { android.os.Build.VERSION.SDK_INT >= 26 && runCatching { manager.isRequestPinAppWidgetSupported }.getOrDefault(false) }
    val dark = isDark()
    // Android registra i widget appena accesi con qualche secondo di ritardo: si guarda di nuovo prima di dire che mancano.
    var missing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        fun absent() = runCatching { manager.installedProviders.none { it.provider == ComponentName(c, ClockWidget::class.java) } }.getOrDefault(false)
        if (absent()) { delay(15_000); missing = absent() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (missing) Text("Questo telefono non mette in elenco i widget della Cronologia: qui sotto vedi come sono fatti.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        else Text(if (pin) "Tocca «Aggiungi», oppure tieni premuto su un punto vuoto della schermata Home e scegli Widget, poi Ortix Calendario."
            else "Tieni premuto su un punto vuoto della schermata Home e scegli Widget, poi Ortix Calendario.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        voci.forEach { v ->
            var image by remember(v, dark) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(v, dark) { image = withContext(Dispatchers.Default) { runCatching { v.draw(c) }.getOrNull() } }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(v.name, style = MaterialTheme.typography.titleMedium)
                        Text(v.about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (pin) FilledTonalButton({
                        if (android.os.Build.VERSION.SDK_INT >= 26 && !runCatching { manager.requestPinAppWidget(ComponentName(c, v.provider), null, null) }.getOrDefault(false)) m.message("Aggiungilo dalla schermata Home")
                    }) { Text("Aggiungi") }
                }
                image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 220.dp), contentScale = ContentScale.Fit) }
            }
        }
    }
}
