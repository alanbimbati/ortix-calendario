package it.ortix.calendario.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.StClient
import it.ortix.calendario.data.StState
import it.ortix.calendario.data.StTrouble
import it.ortix.calendario.data.SyncStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Syncthing-Fork, il suo vecchio identificativo e l'app originale non più aggiornata. */
private val packages = listOf("com.github.catfriend1.syncthingfork", "com.github.catfriend1.syncthingandroid", "com.nutomic.syncthingandroid")

private fun syncthingApp(c: Context): Intent? = packages.firstNotNullOfOrNull { c.packageManager.getLaunchIntentForPackage(it) }

/** Lo stato del collegamento, che cosa significa davvero e come arrivarci. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SyncthingSection(m: Model, status: SyncStatus) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view by Repo.syncthing.collectAsState()
    val signals by Repo.signals.collectAsState()
    var app by remember { mutableStateOf(syncthingApp(context)) }
    var ortix by remember { mutableStateOf(context.packageManager.getLaunchIntentForPackage("it.ortix.file")) }
    var hasKey by remember { mutableStateOf(Repo.key.saved) }
    var busy by remember { mutableStateOf(false) }
    var enter by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf(false) }

    // Al ritorno da Syncthing si riguarda subito; con la chiave, lo stato si segue finché la schermata è aperta.
    LifecycleResumeEffect(status.folder, hasKey) {
        app = syncthingApp(context)
        ortix = context.packageManager.getLaunchIntentForPackage("it.ortix.file")
        val job = scope.launch { do { Repo.checkSyncthing(); delay(10_000) } while (isActive && hasKey) }
        onPauseOrDispose { job.cancel() }
    }

    Section("Syncthing")
    val v = view
    val state = v?.state ?: StState.NONE
    Line(
        when (state) {
            StState.NONE -> Icons.Outlined.LinkOff
            StState.LINKED -> Icons.Outlined.Link
            StState.SYNCING -> Icons.Outlined.Sync
            StState.UPDATED -> Icons.Outlined.CheckCircle
            StState.OFF -> Icons.Outlined.CloudOff
        },
        tint = when (state) {
            StState.UPDATED -> MaterialTheme.colorScheme.tertiary
            StState.OFF -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Column {
            Text(if (v == null) "Controllo in corso…" else v.title, fontWeight = FontWeight.Medium)
            v?.details?.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = if (v.trouble != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
            v?.warning?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    if (v != null && status.folder != null) {
        if (v.marker && !v.confirmed) Note(
            (if (signals.marker?.above == true) "Una cartella superiore contiene" else "La cartella contiene") +
                " il segnale di Syncthing" + (signals.marker?.folderId?.let { " («$it»)" } ?: "") + ". Vuol dire che è stata aggiunta a Syncthing su questo telefono, " +
                "non che Syncthing sia acceso né che i dati siano arrivati altrove." + if (!hasKey) " Per saperlo serve la chiave." else "")
        val extra = listOfNotNull(
            "Syncthing conserva qui le versioni precedenti dei file.".takeIf { signals.versions },
            "File in arrivo: ${signals.incoming}.".takeIf { signals.incoming > 0 },
            "Copie in conflitto: ${signals.conflicts}. L'app le unisce da sola.".takeIf { signals.conflicts > 0 },
        )
        if (extra.isNotEmpty()) Note(extra.joinToString("\n"))
        val guide = when {
            state == StState.OFF -> "Apri Ortix, o il Syncthing che usi, e controlla che la sincronizzazione sia accesa: può essersi fermata per le sue condizioni di funzionamento, per esempio la batteria o il Wi-Fi. Il calendario funziona lo stesso."
            v.marker || state != StState.NONE -> null
            // La strada è Ortix, che ha Syncthing dentro; un Syncthing esterno resta l'alternativa.
            else -> "Syncthing è dentro l'app Ortix, e in questa cartella non c'è ancora il suo segnale.\n" +
                (if (ortix != null) "1. Apri l'app Ortix.\n" else "1. Installa l'app Ortix e aprila.\n") +
                "2. In Ortix apri «Sincronizzazione». La prima volta tocca «Avvia Syncthing in Ortix», poi «Aggiungi dispositivo».\n" +
                "3. Tocca «Cartelle delle app Ortix». Alla voce Ortix Calendario tocca «Cambia cartella» e scegli la cartella del calendario. Se Ortix Calendario è già sotto «Pronte», tocca prima «Togli».\n" +
                "4. Lascia la spunta solo sulle app che vuoi, scegli il dispositivo e tocca «Prepara».\n" +
                "5. Accetta la cartella sull'altro dispositivo. Lo stato si vede in Ortix.\n\n" +
                "In alternativa, con un Syncthing esterno: tocca «Copia percorso» e aggiungi lì una cartella con quel percorso. Non usare due Syncthing sulla stessa cartella." +
                if (app != null && !v.confirmed) "\n\nSe hai condiviso una cartella superiore, Android può non lasciarla vedere: in quel caso serve la chiave." else ""
        }
        guide?.let { Note(it) }
    }
    FlowRow(Modifier.padding(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ortix?.let { open -> OutlinedButton({ runCatching { context.startActivity(open) }.onFailure { m.message("Ortix non si apre") } }) { Text("Apri Ortix") } }
        if (app != null) OutlinedButton({ runCatching { context.startActivity(app!!) }.onFailure { m.message("Syncthing non si apre") } }) { Text("Apri Syncthing-Fork") }
        if (status.folder != null) {
            Repo.folderPath?.let { path ->
                OutlinedButton({ context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Percorso", path)); m.message("Percorso copiato: $path") }) { Text("Copia percorso") }
            }
            OutlinedButton({ busy = true; scope.launch { Repo.checkSyncthing(); busy = false } }, enabled = !busy) { Text("Ricontrolla") }
            if (!hasKey || v?.trouble != null) Button({ enter = true }) { Text("Inserisci la chiave") }
        }
        if (hasKey) TextButton({ forget = true }) { Text("Dimentica la chiave") }
    }
    if (enter) KeyDialog(app, { enter = false }) { enter = false; hasKey = true; m.message("Chiave accettata e salvata cifrata su questo telefono") }
    if (forget) Confirm("Dimenticare la chiave?", "L'app non chiederà più conferme a Syncthing. Cartella ed eventi restano come sono.", "Dimentica", { forget = false }) {
        scope.launch { Repo.forgetSyncthing(); hasKey = false }
    }
}

@Composable
private fun KeyDialog(app: Intent?, close: () -> Unit, saved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Non in rememberSaveable: la chiave non deve finire nello stato salvato dal sistema.
    var key by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(StClient.PORT.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val k = Repo.keyFromExport(uri)
            if (k == null) error = "Nessuna chiave leggibile in questo file. Se l'esportazione ha una password, copia la chiave da Syncthing." else { key = k; error = null }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("Chiave di Syncthing") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Ogni Syncthing ha una chiave sua. In Syncthing-Fork, con Syncthing in esecuzione:\nImpostazioni → Opzioni di Syncthing → Chiave API. Un tocco la copia.", style = MaterialTheme.typography.bodyMedium)
                if (app != null) TextButton({ runCatching { context.startActivity(app) } }) { Text("Apri Syncthing-Fork") }
                OutlinedTextField(key, { key = it; error = null }, Modifier.fillMaxWidth(), label = { Text("Chiave API") }, singleLine = true, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton({ context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.let { key = it.toString().trim(); error = null } }) { Icon(Icons.Outlined.ContentPaste, "Incolla") }
                    })
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.padding(top = 8.dp).width(140.dp), label = { Text("Porta") }, singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Text("Resta cifrata su questo telefono e viene usata solo per leggere lo stato da Syncthing, qui sul telefono.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                TextButton({ export = true }, enabled = !busy) { Text("Leggila da un'esportazione") }
            }
        },
        confirmButton = {
            TextButton({ busy = true; error = null; scope.launch { error = Repo.linkSyncthing(key, port.toIntOrNull()?.takeIf { it in 1..65535 } ?: StClient.PORT); busy = false; if (error == null) saved() } }, enabled = !busy && key.isNotBlank()) { Text(if (busy) "Provo…" else "Collega") }
        },
        dismissButton = { TextButton(close, enabled = !busy) { Text("Annulla") } },
    )
    if (export) Confirm("Leggere la chiave da un'esportazione?",
        "Scegli il file esportato da Syncthing-Fork (config.zip, senza password). L'app ne legge solo la chiave API. Il file contiene anche le chiavi private di Syncthing: dopo ti conviene eliminarlo.",
        "Scegli file", { export = false }) { open.launch(arrayOf("*/*")) }
}
