package it.ortix.calendario.ui

import android.app.Activity
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.ortix.calendario.data.Syncthing
import it.ortix.centro.CentroOrtix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ciò che si è letto da Ortix in un giro. */
class Ortix(
    val installed: Boolean, val contract: Int, val state: CentroOrtix.Stato?,
    val devices: List<CentroOrtix.Dispositivo> = emptyList(), val conflicts: List<CentroOrtix.Conflitto> = emptyList(),
) {
    /** Lo stato, solo se Ortix risponde e riconosce l'app. */
    val answer get() = state?.takeIf { contract > 0 && it.disponibile }

    /** Vero se la cartella assegnata in Ortix è quella usata qui. */
    fun covers(folder: String?, path: String?): Boolean {
        val s = answer ?: return false
        val there = s.percorso ?: return false
        return folder != null && (folder == s.uri?.toString() || path != null && Syncthing.normal(path).equals(Syncthing.normal(there), true))
    }
}

const val NOT_OPENED = "Non sono riuscito ad aprire Ortix. Aprilo e riprova."

/** Il percorso come lo si legge: senza la radice della memoria interna. */
fun shortPath(path: String?): String {
    @Suppress("DEPRECATION")
    val base = Environment.getExternalStorageDirectory().path
    return path?.removePrefix("$base/") ?: "cartella data da Ortix"
}

/** Il nome della cartella usata. Quella data da Ortix non porta il percorso nell'indirizzo: lo dice Ortix. */
fun folderName(folder: Uri, ortix: Ortix?): String = when {
    folder.authority == "com.android.externalstorage.documents" ->
        Uri.decode(folder.lastPathSegment ?: "").substringAfter(':').ifEmpty { "Memoria del telefono" }
    ortix?.covers(folder.toString(), null) == true -> shortPath(ortix.answer?.percorso)
    else -> "Cartella data da Ortix"
}

private class Watch { var done = false; var observer: Any? = null }

/** Riletto a ogni ritorno e a ogni avviso di Ortix, fuori dal thread principale. Null finché non si è letto. */
@Composable
fun rememberOrtix(centro: CentroOrtix): Ortix? {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var read by remember { mutableStateOf<Ortix?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(centro) {
        turn++
        val watch = Watch()
        scope.launch(Dispatchers.IO) {
            val observer = centro.osserva { turn++ }
            synchronized(watch) { if (watch.done) centro.smetti(observer) else watch.observer = observer }
        }
        onPauseOrDispose { synchronized(watch) { watch.done = true; centro.smetti(watch.observer) } }
    }
    LaunchedEffect(turn) {
        read = withContext(Dispatchers.IO) {
            val installed = CentroOrtix.impronta(context, CentroOrtix.PACCHETTO) != null
            val contract = if (installed) centro.contratto() else 0
            if (contract == 0) Ortix(installed, 0, null)
            else {
                val state = centro.stato()
                if (!state.disponibile || !state.assegnata) Ortix(installed, contract, state)
                else Ortix(installed, contract, state, centro.dispositivi(), centro.conflitti())
            }
        }
    }
    return read
}

/** Una richiesta a Ortix, fuori dal thread principale; [failed] se non si è potuta aprire. */
@Composable
fun rememberAsk(failed: (Boolean) -> Unit): ((Activity) -> Boolean) -> Unit {
    val activity = LocalContext.current as Activity
    val scope = rememberCoroutineScope()
    return { call -> failed(false); scope.launch { if (!withContext(Dispatchers.IO) { call(activity) }) failed(true) } }
}

@Composable
fun OpenOrtix(m: Model) {
    val context = LocalContext.current
    OutlinedButton({
        runCatching { context.startActivity(context.packageManager.getLaunchIntentForPackage(CentroOrtix.PACCHETTO)!!) }.onFailure { m.message(NOT_OPENED) }
    }) { Text("Apri Ortix") }
}

private fun title(code: String) = when (code) {
    CentroOrtix.Codici.NON_ASSEGNATA -> "Nessuna cartella"
    CentroOrtix.Codici.NON_COLLEGATA -> "Non collegata"
    CentroOrtix.Codici.COLLEGATA -> "Condivisa · in attesa"
    CentroOrtix.Codici.IN_CORSO -> "Sincronizzazione in corso"
    CentroOrtix.Codici.AGGIORNATA -> "✓ Sincronizzata"
    CentroOrtix.Codici.SPENTO -> "Sincronizzazione spenta"
    CentroOrtix.Codici.ATTESA -> "Sincronizzazione in attesa"
    CentroOrtix.Codici.ERRORE -> "Problema con la sincronizzazione"
    CentroOrtix.Codici.IGNORATA -> "Esclusa dalla sincronizzazione"
    else -> "Stato non disponibile"
}

/**
 * Il riquadro di Ortix in Sincronizzazione (contratto 2). [folder] e [path] sono la cartella usata qui;
 * [use] adotta quella che Ortix ha già assegnato, [move] apre lo spostamento.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrtixBox(
    m: Model, centro: CentroOrtix, ortix: Ortix, folder: String?, path: String?,
    asked: () -> Unit, use: (CentroOrtix.Stato) -> Unit, move: () -> Unit,
) {
    var failed by remember { mutableStateOf(false) }
    val ask = rememberAsk { failed = it }
    val state = ortix.answer
    val here = ortix.covers(folder, path)
    Card(Modifier.padding(16.dp, 8.dp).fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val small = MaterialTheme.typography.bodyMedium
            when {
                !ortix.installed -> Text("Per tenere questi dati uguali sui tuoi dispositivi serve l'app Ortix.", style = small)
                state == null -> Text("Ortix non risponde. Aprilo una volta e torna qui; se non basta, aggiornalo.", style = small)
                !state.assegnata -> {
                    Text(title(state.codice), fontWeight = FontWeight.Medium)
                    Text(state.spiegazione, style = small)
                }
                here -> {
                    Text(title(state.codice), fontWeight = FontWeight.Medium)
                    Text(state.spiegazione, style = small)
                    ortix.devices.forEach {
                        Text("${it.nome}: " + if (it.aggiornato) "allineato adesso" else if (it.collegato) "collegato, non ancora allineato" else "non collegato", style = small)
                    }
                    if (state.conflitti > 0) Text(if (state.conflitti == 1) "1 conflitto" else "${state.conflitti} conflitti", fontWeight = FontWeight.Medium)
                    ortix.conflicts.forEach { Text("${it.copia} – ${it.originale}", style = small) }
                    Text("Non è una copia di sicurezza: quello che elimini qui sparisce anche di là.", style = MaterialTheme.typography.bodySmall)
                }
                folder == null -> Text("In Ortix la cartella di quest'app è «${shortPath(state.percorso)}».", style = small)
                else -> Text("In Ortix la cartella di quest'app è «${shortPath(state.percorso)}», ma qui ne usi un'altra: il suo stato non riguarda questo calendario.", style = small)
            }
            if (failed) Text(NOT_OPENED, style = small, color = MaterialTheme.colorScheme.error)
            if (ortix.installed) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state != null) when {
                    !state.assegnata -> Button({ asked(); ask { centro.richiediCartella(it, path) } }) { Text("Usa la cartella di Ortix") }
                    here -> {
                        Button({ ask { centro.richiediCondivisione(it) } }) { Text("Condividi") }
                        if (state.codice != CentroOrtix.Codici.NON_COLLEGATA) OutlinedButton({ ask { centro.richiediRevoca(it) } }) { Text("Smetti di condividere") }
                    }
                    folder == null -> Button({ use(state) }) { Text("Usa la cartella di Ortix") }
                    else -> {
                        Button(move) { Text("Sposta lì") }
                        if (path != null) OutlinedButton({ ask { centro.richiediCartella(it, path) } }) { Text("Proponi a Ortix quella usata qui") }
                    }
                }
                OpenOrtix(m)
            }
        }
    }
}
