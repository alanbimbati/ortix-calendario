package it.ortix.calendario.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    Scaffold(topBar = {
        TopAppBar({ Text(title) }, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } }, actions = actions)
    }, containerColor = MaterialTheme.colorScheme.surface) { p ->
        Column(Modifier.fillMaxSize().padding(p).imePadding(), content = content)
    }

/** Una riga con icona a sinistra, come nell'editor e nel dettaglio. */
@Composable
fun Line(icon: ImageVector?, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, content: @Composable RowScope.() -> Unit) = Row(
    modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 24.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.width(40.dp)) { if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = tint) }
    content()
}

@Composable
fun Section(text: String) = Text(text, Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

@Composable
fun Dot(c: Color, size: Int = 20) = Box(Modifier.size(size.dp).background(c, CircleShape))

@Composable
fun <T> Choose(title: String, options: List<Pair<T, String>>, selected: T?, close: () -> Unit, lead: (@Composable (T) -> Unit)? = null, pick: (T) -> Unit) = AlertDialog(
    onDismissRequest = close, confirmButton = {}, title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            options.forEach { (v, label) ->
                Row(Modifier.fillMaxWidth().selectable(v == selected, role = Role.RadioButton) { pick(v); close() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (lead != null) lead(v) else RadioButton(v == selected, null)
                    Text(label, Modifier.weight(1f).padding(start = 16.dp), color = MaterialTheme.colorScheme.onSurface)
                    if (lead != null && v == selected) Icon(Icons.Default.Check, null)
                }
            }
        }
    },
)

@Composable
fun Confirm(title: String, text: String, ok: String, close: () -> Unit, cancel: String = "Annulla", go: () -> Unit) = AlertDialog(
    onDismissRequest = close, title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton({ close(); go() }) { Text(ok) } }, dismissButton = { TextButton(close) { Text(cancel) } },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDate(date: LocalDate, close: () -> Unit, pick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(), yearRange = 1900..2200)
    DatePickerDialog(close, confirmButton = {
        TextButton({ state.selectedDateMillis?.let { pick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }; close() }) { Text("OK") }
    }, dismissButton = { TextButton(close) { Text("Annulla") } }) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickTime(time: LocalTime, close: () -> Unit, pick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute, true)
    AlertDialog(onDismissRequest = close, confirmButton = { TextButton({ pick(LocalTime.of(state.hour, state.minute)); close() }) { Text("OK") } },
        dismissButton = { TextButton(close) { Text("Annulla") } }, text = { TimePicker(state) })
}

@Composable
fun ColorRow(colors: List<Pair<String, Color>>, selected: String, pick: (String) -> Unit) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        colors.forEach { (id, c) ->
            Box(Modifier.size(40.dp).background(c, CircleShape).clickable { pick(id) }.semantics { contentDescription = id }, contentAlignment = Alignment.Center) {
                if (id.equals(selected, true)) Icon(Icons.Default.Check, null, tint = c.onIt())
            }
        }
    }
}
