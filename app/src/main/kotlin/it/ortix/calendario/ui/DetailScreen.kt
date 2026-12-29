package it.ortix.calendario.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.util.Linkify
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import it.ortix.calendario.core.Exchange
import it.ortix.calendario.core.ItemState
import it.ortix.calendario.core.Kind
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.Snapshot
import java.io.File

@Composable
fun DetailScreen(m: Model, s: Snapshot, screen: Screen.Detail) {
    val o = remember(s, screen) { s.byUid[screen.uid]?.let { e -> if (screen.key == null && e.rule != null) e.master?.let { e.occurrence(e.keyOf(it.time.start), s.zone) } else e.occurrence(screen.key, s.zone) } }
    if (o == null) { LaunchedEffect(Unit) { m.stack.remove(screen) }; return }
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val task = o.data.kind == Kind.TASK
    Scaffold(containerColor = MaterialTheme.colorScheme.surface, topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp)) {
            IconButton({ m.back() }) { Icon(Icons.Default.Close, "Chiudi") }
            Spacer(Modifier.weight(1f))
            IconButton({ m.editOccurrence(o) }) { Icon(Icons.Outlined.Edit, "Modifica") }
            IconButton({ m.delete(o) }) { Icon(Icons.Outlined.Delete, "Elimina") }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Altro") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Duplica") }, { menu = false; m.duplicate(o) })
                    DropdownMenuItem({ Text("Condividi come .ics") }, { menu = false; share(context, listOf(o.event.state), Text.title(o)) })
                }
            }
        }
    }, bottomBar = {
        if (task) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.End) {
                TextButton({ m.toggle(o); m.back() }) { Text(if (o.data.done) "Segna come da completare" else "Segna come completata") }
            }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Row(Modifier.padding(16.dp, 8.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.width(40.dp).padding(top = 8.dp)) { Box(Modifier.size(18.dp).background(Color(Text.color(o)), RoundedCornerShape(5.dp))) }
                Column {
                    Text(Text.title(o), fontSize = 24.sp, lineHeight = 30.sp, textDecoration = if (o.data.done) TextDecoration.LineThrough else null)
                    Text(Text.whenLine(o), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text.other(o.firstDay)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text.zoneLine(o, s.zone)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    o.event.rule?.let { Text(Text.rule(it, o.event.master!!.time), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (o.event.needsChoice) Card({ m.open(Screen.Conflicts) }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer)) {
                Text("Questo evento è stato cambiato in modo diverso su due dispositivi. Tocca per scegliere.", Modifier.padding(16.dp))
            }
            if (o.data.location.isNotEmpty()) Line(Icons.Outlined.LocationOn, onClick = {
                val link = o.data.location.trim()
                view(context, if (link.startsWith("http")) link.toUri() else "geo:0,0?q=${Uri.encode(link)}".toUri()) { m.message("Nessuna app per aprire il luogo") }
            }) { Text(o.data.location) }
            o.data.alarms.sortedByDescending { it.offset }.forEachIndexed { i, a -> Line(if (i == 0) Icons.Outlined.Notifications else null) { Text(Text.alarm(a, o.allDay)) } }
            if (o.data.description.isNotEmpty()) Line(Icons.AutoMirrored.Outlined.Notes) { Linked(o.data.description) }
            o.data.attachments.forEachIndexed { i, a ->
                Line(if (i == 0) Icons.Outlined.AttachFile else null, onClick = { openAttachment(context, a) { m.message(it) } }) { Text(a.name, color = MaterialTheme.colorScheme.primary) }
            }
            if (o.data.attendees.isNotEmpty()) Line(Icons.Outlined.People) {
                Column {
                    Text(o.data.attendees.joinToString("\n"))
                    Text("Elenco importato: qui non si inviano inviti né risposte.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Line(Icons.Outlined.CalendarToday) { Text(s.calendar(o.event.calendar).name) }
        }
    }
}

/** Testo con indirizzi web, email e numeri di telefono toccabili. */
@Composable
private fun Linked(text: String) {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val link = MaterialTheme.colorScheme.primary.toArgb()
    // Google esporta le descrizioni con un po' di HTML.
    val html = remember(text) { Regex("<(br|a |b>|i>|u>|p>|ul>|li>|html)", RegexOption.IGNORE_CASE).containsMatchIn(text) }
    AndroidView({ c -> TextView(c).apply { textSize = 16f; setTextIsSelectable(true); autoLinkMask = Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES or Linkify.PHONE_NUMBERS } }) {
        it.setTextColor(color); it.setLinkTextColor(link)
        it.text = if (html) android.text.Html.fromHtml(text.replace("\n", "<br>"), android.text.Html.FROM_HTML_MODE_COMPACT) else text
    }
}

fun view(c: Context, uri: Uri, type: String? = null, failed: () -> Unit) = try {
    c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
} catch (_: ActivityNotFoundException) { failed() } catch (_: SecurityException) { failed() }

private fun openAttachment(c: Context, a: it.ortix.calendario.core.Attachment, message: (String) -> Unit) {
    val uri = Repo.attachmentUri(a)
    val there = uri != null && (!a.local || runCatching { c.contentResolver.openInputStream(uri)?.close(); true }.getOrDefault(false))
    if (!there) { message("Allegato non ancora arrivato su questo dispositivo"); return }
    view(c, uri, if (a.local) c.contentResolver.getType(uri) else null) { message("Nessuna app per aprire ${a.name}") }
}

fun share(c: Context, items: List<ItemState>, name: String) {
    val dir = File(c.cacheDir, "condivisi").apply { mkdirs() }
    val file = File(dir, name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifEmpty { "evento" } + ".ics")
    file.writeText(Exchange.export(items))
    val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", file)
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/calendar").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, uri) }, "Condividi evento"))
}
