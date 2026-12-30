package it.ortix.calendario.cronologia

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import it.ortix.calendario.ui.Choose
import it.ortix.calendario.ui.Confirm
import it.ortix.calendario.ui.Model
import it.ortix.calendario.ui.Note
import it.ortix.calendario.ui.Page
import it.ortix.calendario.ui.Screen
import it.ortix.calendario.ui.Section
import it.ortix.calendario.ui.Text as Texts
import it.ortix.calendario.widget.Widgets
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun CronologiaSettings(m: Model) {
    val p = m.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    @Composable fun switch(title: String, value: String, on: Boolean, set: (Boolean) -> Unit) =
        Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { set(it); scope.launch { Widgets.update(context); Componenti.refresh(context) } }.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title); Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Switch(on, null)
        }
    var ask by remember { mutableStateOf("") }
    var off by remember { mutableStateOf(false) }
    if (off) Confirm("Spegnere la sezione?", "I widget della Cronologia che hai sulla schermata Home smettono di funzionare: toglili da lì. I tuoi eventi restano.", "Spegni", { off = false }) {
        off = false; p.cronologia = false; Componenti.apply(context, false); m.section = false
    }
    var changed by remember { mutableIntStateOf(0) }
    @Composable fun row(title: String, value: String, click: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp, 12.dp)) {
        Text(title); Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    changed
    when (ask) {
        "luogo" -> Choose("Luogo", Luoghi.all, Luoghi.key(context), { ask = "" }) { Luoghi.choose(context, it); changed++; Componenti.refresh(context) }
        "ora" -> Choose("Ora sui numeri romani", listOf("cet" to "Europa centrale, come l'originale", "local" to "Quella del telefono"), Place.roman(context), { ask = "" }) { Luoghi.roman(context, it); changed++; Componenti.refresh(context) }
    }
    Page("Impostazioni Cronologia", { m.back() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            switch("Sezione Cronologia", if (p.cronologia) "Accesa: la trovi nel menu" else "Spenta, il calendario resta com'è", p.cronologia) {
                if (!it && runCatching { Componenti.placed(context) }.getOrDefault(false)) off = true
                else { p.cronologia = it; Componenti.apply(context, it); if (!it) m.section = false }
            }
            if (p.cronologia) {
                Section("Nel calendario normale")
                switch("13 mesi da 28 giorni", "Calendario fisso, con il mese Sol fra giugno e luglio. In piccolo resta la data normale", p.thirteen) { p.thirteen = it }
                switch("Anni di Fomenko", "Contati dal 1152, sua data per la nascita di Cristo: il 2026 è l'874. Gli storici la respingono", p.fomenko) { p.fomenko = it }
                Texts.other(LocalDate.now())?.let { Note("Oggi: $it") }
                Section("Nella sezione")
                switch("Feste pagane", "Con come si festeggiano e perché", p.paganFeasts) { p.paganFeasts = it }
                Section("Nei widget")
                switch("Ricorrenze della Nuova Cronologia", "Nel widget «Calendario di Fomenko»: le date della storia secondo Fomenko", p.anniversaries) { p.anniversaries = it }
                Section("Orologio, astrolabio e mappa")
                row("Luogo", Luoghi.name(context)) { ask = "luogo" }
                row("Ora sui numeri romani", if (Place.roman(context) == "local") "Quella del telefono" else "Europa centrale, come l'originale") { ask = "ora" }
                Note("La sezione conta i 13 mesi come Nuova Cronologia: l'anno comincia il 7 gennaio (Natale giuliano) e i giorni si numerano da I a VII, non con i giorni veri della settimana.")
                Section("Vieni da Nuova Cronologia?")
                row("Porta qui i tuoi eventi", "Dai calendari «Fomenko» che Nuova Cronologia tiene sul telefono: tocca «Importa questi». È una copia, l'altra app resta com'è") { m.open(Screen.Google()) }
                Section("Crediti")
                Note("Calcoli, feste, disegni e pagine vengono dall'app Nuova Cronologia (licenza MIT). I modelli 3D usano three.js (MIT), le coste sono di Natural Earth e le città del tz database, entrambi di pubblico dominio. I testi delle licenze sono dentro l'app, nel file cronologia/LICENZE.txt.")
            }
        }
    }
}
