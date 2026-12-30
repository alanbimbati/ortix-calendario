package it.ortix.calendario.ui

import android.os.Environment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.SyncStatus
import it.ortix.centro.CentroOrtix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * La cartella predefinita è `Ortix/Calendario`. All'apertura, senza una cartella scelta: se Ortix ne ha già assegnata una
 * si usa quella, altrimenti la si propone una volta. [quiet] è vero quando non c'è altro davanti.
 */
@Composable
fun OrtixStart(m: Model, status: SyncStatus, quiet: Boolean) {
    val context = LocalContext.current
    val centro = remember { CentroOrtix(context) }
    val ortix = rememberOrtix(centro)
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    val ask = rememberAsk { failed = it }
    // Vero da «Usa la cartella di Ortix» fino al ritorno da Ortix.
    var wanted by rememberSaveable { mutableStateOf(false) }
    var later by rememberSaveable { mutableStateOf(false) }
    var share by rememberSaveable { mutableStateOf(false) }
    // Null: niente da proporre; vero: c'è già una cartella condivisa da un altro dispositivo.
    var propose by remember { mutableStateOf<Boolean?>(null) }
    @Suppress("DEPRECATION")
    val own = File(Environment.getExternalStorageDirectory(), "Ortix/Calendario").path

    LaunchedEffect(failed) { if (failed) { wanted = false; m.message(NOT_OPENED) } }
    LaunchedEffect(ortix, quiet, status.folder) {
        propose = null
        val state = ortix?.answer ?: return@LaunchedEffect
        if (!quiet || status.folder != null) return@LaunchedEffect
        val asked = wanted
        wanted = false
        if (state.assegnata) {
            if (!asked && Repo.settings.ortix == "mai") return@LaunchedEffect
            val uri = withContext(Dispatchers.IO) { centro.accesso(state)?.uri } ?: return@LaunchedEffect
            if (Repo.checkFolder(uri) != null) { m.message("La cartella di Ortix contiene già altro: decidi in Sincronizzazione"); return@LaunchedEffect }
            // In un lavoro a parte: scegliere la cartella cambia la chiave di questo effetto.
            scope.launch {
                Repo.chooseFolder(uri)
                Repo.checkSyncthing()
                share = state.codice == CentroOrtix.Codici.NON_COLLEGATA
            }
        } else if (!later && !asked) {
            val shared = withContext(Dispatchers.IO) { centro.cartella(own)?.condivisa == true }
            val before = Repo.settings.ortix
            if (before == "" || before == "no" && shared) propose = shared
        }
    }

    propose?.let { shared ->
        AlertDialog(
            onDismissRequest = { later = true; propose = null },
            title = { Text(if (shared) "C'è un calendario condiviso" else "Tenere il calendario in Ortix?") },
            text = {
                Text(
                    if (shared) "In Ortix/Calendario è arrivata una cartella condivisa. Usandola qui compaiono i suoi eventi insieme ai tuoi."
                    else "Gli eventi andranno anche nella cartella Ortix/Calendario, come file leggibili: da lì puoi condividerli con un altro dispositivo o un'altra persona. Quelli che hai già restano."
                )
            },
            confirmButton = { TextButton({ propose = null; wanted = true; ask { centro.richiediCartella(it, own) } }) { Text("Usa la cartella di Ortix") } },
            dismissButton = { TextButton({ Repo.settings.ortix = if (shared) "mai" else "no"; propose = null }) { Text("No, grazie") } },
        )
    }
    if (share && quiet) Confirm(
        "Il calendario è in Ortix", "Vuoi condividerlo con un altro dispositivo o un'altra persona? Si sceglie in Ortix.",
        "Condividi", { share = false }, cancel = "Più tardi",
    ) { ask { centro.richiediCondivisione(it) } }
}
