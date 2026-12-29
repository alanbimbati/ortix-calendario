package it.ortix.calendario.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.SyncStatus
import it.ortix.centro.AlberoDocumenti
import it.ortix.centro.CentroOrtix
import it.ortix.centro.Trasloco
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private class Preview(
    val from: AlberoDocumenti, val to: AlberoDocumenti, val plan: Trasloco.Piano, val free: Long?,
    /** Eventi presenti di qua e di là in versioni diverse: li unisce il motore dopo il cambio. */
    val merged: List<String>,
)

private sealed interface Step {
    data object Start : Step
    class Show(val p: Preview) : Step
    data object Busy : Step
    class Verified(val p: Preview, val choices: Map<String, Trasloco.Scelta>) : Step
    class Done(val from: String, val to: String?) : Step
}

private fun short(path: String?) = path?.removePrefix("/storage/emulated/0/") ?: "?"

/** La scelta di Android parte dalla cartella che Ortix propone, se c'è. */
fun initialFolder(centro: CentroOrtix, state: CentroOrtix.Stato?): Uri? = state?.takeIf { it.assegnata }?.let { centro.scelta(it) }?.let {
    @Suppress("DEPRECATION")
    it.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI)
}

/** Lo stato del centro, riletto a ogni ritorno (per esempio dalla conferma in Ortix). Null se Ortix non c'è. */
@Composable
fun rememberOrtix(centro: CentroOrtix): CentroOrtix.Stato? {
    var state by remember { mutableStateOf<CentroOrtix.Stato?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { turn++; onPauseOrDispose {} }
    LaunchedEffect(turn) { state = withContext(Dispatchers.IO) { centro.stato().takeIf { it.disponibile } } }
    return state
}

private suspend fun preview(context: Context, target: Uri): Preview = withContext(Dispatchers.IO) {
    runCatching { context.contentResolver.takePersistableUriPermission(target, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    val ready = Repo.prepareMove()
    val from = AlberoDocumenti(context, ready.folder)
    val to = AlberoDocumenti(context, target)
    if (ready.folder == target || Trasloco.sovrapposte(from.percorso, to.percorso) ||
        ((from.percorso == null || to.percorso == null) && Trasloco.stessaCartella(from, to))
    ) throw IOException("È la stessa cartella, o una sta dentro l'altra. Scegline un'altra.")
    val plan = Trasloco.piano(from, to)
    Preview(from, to, plan, to.liberi(), plan.diversi.filter(ready.mergeable))
}

/**
 * Sposta gli eventi in un'altra cartella: anteprima, copia verificata, poi il cambio solo se
 * confermato. La cartella di prima non viene toccata.
 */
@Composable
fun MoveScreen(m: Model, status: SyncStatus) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val centro = remember { CentroOrtix(context) }
    val ortix = rememberOrtix(centro)
    val prefs = remember { context.getSharedPreferences("trasloco", Context.MODE_PRIVATE) }
    var step by remember { mutableStateOf<Step>(Step.Start) }
    var message by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var pending by remember { mutableStateOf(prefs.getString("destinazione", null)) }
    var keep by remember { mutableStateOf(emptySet<String>()) }

    fun forget() { prefs.edit().remove("destinazione").commit(); pending = null }
    fun back(text: String?) { message = text; step = Step.Start }
    /** Esegue un passo; qualunque interruzione lascia la cartella com'era. */
    fun work(block: suspend () -> Unit) {
        step = Step.Busy
        message = null
        job = scope.launch {
            try {
                block()
            } catch (e: IOException) {
                back("Interrotto: ${e.message}. La cartella non è cambiata.")
            }
        }
    }
    fun look(target: Uri) = work {
        val p = preview(context, target)
        prefs.edit().putString("destinazione", target.toString()).commit()
        pending = target.toString()
        keep = (p.plan.diversi - p.merged.toSet()).toSet()
        step = Step.Show(p)
    }
    fun copy(p: Preview, choices: Map<String, Trasloco.Scelta>) = work {
        progress = "Copio…"
        val missing = withContext(Dispatchers.IO) {
            Trasloco.copia(p.from, p.to, Trasloco.piano(p.from, p.to), choices, { !isActive }) { done, total -> progress = "Copio $done di $total" }
            ensureActive()
            Trasloco.mancanti(p.from, p.to, choices)
        }
        if (missing.isEmpty()) step = Step.Verified(p, choices)
        else back("Qualcosa è cambiato durante la copia. La cartella non è cambiata: riprendi per copiare ciò che manca.")
    }
    fun switch(p: Preview, choices: Map<String, Trasloco.Scelta>) = work {
        val changed = withContext(Dispatchers.IO) { Repo.prepareMove(); Trasloco.mancanti(p.from, p.to, choices) }
        if (changed.isNotEmpty()) return@work back("Qualcosa è cambiato mentre decidevi. La cartella non è cambiata: riprendi per copiare ciò che manca.")
        Repo.chooseFolder(p.to.tree)
        Repo.status.value.error?.let { return@work back("La nuova cartella è scelta ma non risponde: $it") }
        Repo.checkSyncthing()
        forget()
        step = Step.Done(short(p.from.percorso), p.to.percorso)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) look(uri) }

    Page("Sposta la cartella", { job?.cancel(); m.back() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            message?.let { Note(it) }
            when (val s = step) {
                Step.Start -> {
                    Note("Gli eventi si copiano, si controllano e solo dopo l'app cambia cartella. Non si cancella niente.")
                    if (ortix != null) {
                        // Se Ortix indica la cartella già in uso non c'è niente da proporre.
                        val here = Repo.status.value.folder?.let { AlberoDocumenti(context, it).percorso }
                        if (ortix.assegnata) { if (!ortix.percorso.equals(here, true)) Note("Ortix propone «${short(ortix.percorso)}». Puoi sceglierne un'altra.") }
                        else TextButton({ centro.richiediCartella(context as Activity) }, Modifier.padding(horizontal = 8.dp)) { Text("Usa la cartella di Ortix") }
                    }
                    pending?.let { uri ->
                        Note("Uno spostamento in «${Uri.decode(uri).substringAfterLast(':')}» non è finito.")
                        Button({ look(Uri.parse(uri)) }, Modifier.padding(16.dp, 4.dp)) { Text("Riprendi") }
                    }
                    Button({ runCatching { picker.launch(initialFolder(centro, ortix)) }.onFailure { m.message("Manca il selettore di cartelle di Android") } }, Modifier.padding(16.dp, 4.dp), enabled = status.folder != null) { Text("Scegli la destinazione") }
                }
                Step.Busy -> {
                    Note(progress.ifEmpty { "Leggo le cartelle…" })
                    OutlinedButton({ job?.cancel(); back("Fermato. La cartella non è cambiata. Si può riprendere.") }, Modifier.padding(16.dp, 4.dp)) { Text("Ferma") }
                }
                is Step.Show -> {
                    val plan = s.p.plan
                    Note("Da: ${short(s.p.from.percorso)}\nA: ${short(s.p.to.percorso)}")
                    Note("Da copiare: ${plan.nuovi.size} file\nGià uguali lì: ${plan.uguali.size}\nStesso nome, contenuto diverso: ${plan.diversi.size}\nSpazio che serve: ${Formatter.formatFileSize(context, plan.byte)}\nLibero: ${s.p.free?.let { Formatter.formatFileSize(context, it) } ?: "non noto"}")
                    if (plan.soloLa > 0) Note("La destinazione è già in uso: altri file presenti: ${plan.soloLa}. Restano, e gli eventi che contiene compariranno nell'app.")
                    if (s.p.merged.isNotEmpty()) Note("${s.p.merged.size} voci ci sono in tutte e due in versioni diverse: saranno unite. Dove lo stesso dato differisce, sceglierai in «Versioni da scegliere».\n" + s.p.merged.joinToString("\n") { "• $it" })
                    val others = plan.diversi - s.p.merged.toSet()
                    if (others.isNotEmpty()) {
                        Note("Altri file diversi con lo stesso nome. Spuntati: tieni entrambi; senza spunta resta quello di destinazione.")
                        others.forEach { path ->
                            val on = path in keep
                            Row(Modifier.fillMaxWidth().toggleable(on) { keep = if (on) keep - path else keep + path }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(on, null)
                                Text(path, Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                    Note("I file della cartella di prima restano dove sono.")
                    if (!Trasloco.spazioSufficiente(plan, s.p.free)) Note("Non c'è abbastanza spazio.")
                    else Button({
                        copy(s.p, plan.diversi.associateWith { if (it in keep) Trasloco.Scelta.ENTRAMBE else Trasloco.Scelta.DESTINAZIONE })
                    }, Modifier.padding(16.dp, 4.dp)) { Text("Copia e verifica") }
                    TextButton({ forget(); back(null) }, Modifier.padding(horizontal = 8.dp)) { Text("Annulla") }
                }
                is Step.Verified -> {
                    Note("${s.p.plan.totale} file controllati.")
                    Note("Usare «${short(s.p.to.percorso)}» da adesso? «${short(s.p.from.percorso)}» resta com'è. Se è condivisa, ciò che gli altri dispositivi scrivono lì non arriverà più in quest'app.")
                    Button({ switch(s.p, s.choices) }, Modifier.padding(16.dp, 4.dp)) { Text("Usa la nuova cartella") }
                    TextButton({ forget(); back("La cartella non è cambiata. Le copie sono nella destinazione.") }, Modifier.padding(horizontal = 8.dp)) { Text("Annulla") }
                }
                is Step.Done -> {
                    Note("Ora uso «${short(s.to)}». Gli originali sono ancora in «${s.from}».")
                    if (ortix != null) {
                        if (s.to != null && !s.to.equals(ortix.percorso, true)) {
                            Note("Ortix ha ancora la cartella di prima per quest'app. Conferma lì quella nuova, poi condividila.")
                            Button({ centro.richiediCartella(context as Activity, s.to) }, Modifier.padding(16.dp, 4.dp)) { Text("Conferma la cartella in Ortix") }
                        } else Button({ centro.richiediCondivisione(context as Activity) }, Modifier.padding(16.dp, 4.dp)) { Text("Condividi da Ortix") }
                    }
                    Button({ m.back() }, Modifier.padding(16.dp, 4.dp)) { Text("Chiudi") }
                }
            }
        }
    }
}
