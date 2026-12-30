package it.ortix.calendario

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import it.ortix.calendario.core.Alarm
import it.ortix.calendario.core.Draft
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.core.Rule
import it.ortix.calendario.core.Scope
import it.ortix.calendario.core.When
import it.ortix.calendario.cronologia.CronologiaSettings
import it.ortix.calendario.data.Repo
import it.ortix.calendario.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    private val model: Model by viewModels()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        if (state == null) handle(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                Repo.loaded()
                if (Repo.snapshot.value.zone != ZoneId.systemDefault()) Repo.refresh()
                while (true) { Repo.sync(); Repo.checkSyncthing(); delay(30_000) }
            }
        }
        setContent {
            val dark = isDark()
            LaunchedEffect(dark) { WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
            OrtixTheme { Root(model) }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(i: Intent) {
        when (i.action) {
            SHOW -> {
                val day = LocalDate.ofEpochDay(i.getLongExtra("day", LocalDate.now().toEpochDay()))
                model.stack.clear()
                val uid = i.getStringExtra("uid")
                if (uid != null) { model.section = false; model.go(day); model.open(Screen.Detail(uid, i.getStringExtra("key"))) } else model.show(ViewMode.DAY, day)
            }
            SECTION -> if (Repo.settings.cronologia) { model.stack.clear(); model.section = true; model.sectionTab = i.getIntExtra("tab", 0) }
            Intent.ACTION_VIEW -> i.data?.let { model.open(Screen.Import(it)) }
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.let { model.open(Screen.Import(it)) }
            Intent.ACTION_INSERT -> {
                val zone = ZoneId.systemDefault()
                val a = Instant.ofEpochMilli(i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, System.currentTimeMillis() + 3_600_000)).atZone(zone).toLocalDateTime().withSecond(0).withNano(0)
                val b = i.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0).takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() } ?: a.plusHours(1)
                model.open(Screen.Edit(Session(null, Draft(
                    title = i.getStringExtra(CalendarContract.Events.TITLE) ?: "", calendar = "personale",
                    location = i.getStringExtra(CalendarContract.Events.EVENT_LOCATION) ?: "", description = i.getStringExtra(CalendarContract.Events.DESCRIPTION) ?: "",
                    time = if (i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)) When.allDay(a.toLocalDate()) else When(a, maxOf(a, b), zone, false),
                    rule = i.getStringExtra(CalendarContract.Events.RRULE)?.let(Rule::parse), alarms = Repo.settings.alarms.map { Alarm(it) },
                ))))
            }
        }
    }

    companion object {
        const val SHOW = "it.ortix.calendario.MOSTRA"
        const val SECTION = "it.ortix.calendario.CRONOLOGIA"

        /** Apre la sezione Cronologia su una delle sue pagine; se la sezione è spenta apre il calendario. */
        fun section(c: Context, tab: Int): Intent = Intent(c, MainActivity::class.java).setAction(SECTION).setData("ortix:cronologia/$tab".toUri())
            .putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun show(c: Context, o: Occurrence): Intent = show(c, o.firstDay).setData("ortix:${o.event.uid}/${o.key}".toUri()).putExtra("uid", o.event.uid).putExtra("key", o.key)

        fun show(c: Context, day: LocalDate): Intent = Intent(c, MainActivity::class.java).setAction(SHOW).setData("ortix:giorno/$day".toUri())
            .putExtra("day", day.toEpochDay()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

@Composable
private fun Root(m: Model) {
    val s by Repo.snapshot.collectAsStateWithLifecycle()
    val status by Repo.status.collectAsStateWithLifecycle()
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); LocalDate.now().let { if (it != today) today = it } } }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Repo.settings.welcomed = true }
    var greeted by remember { mutableStateOf(false) }
    LaunchedEffect(s.loaded) {
        if (!s.loaded || greeted) return@LaunchedEffect
        if (m.stack.isEmpty() && m.settings.offerGoogle(today)) m.open(Screen.Welcome)
        greeted = true
    }
    // Una domanda alla volta: le notifiche dopo l'importazione.
    LaunchedEffect(greeted, m.stack.isEmpty()) {
        if (greeted && m.stack.isEmpty() && !Repo.settings.welcomed) { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else Repo.settings.welcomed = true }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        HomeScreen(m, s, status, today)
    }
    // Dopo il benvenuto: una domanda alla volta.
    OrtixStart(m, status, s.loaded && greeted && m.stack.isEmpty())
    Box(Modifier.fillMaxSize()) {
        BackHandler(m.stack.isNotEmpty()) { m.back() }
        for (screen in m.stack.toList()) key(screen) {
            if (screen is Screen.Import) { if (s.loaded) ImportDialog(m, s, screen.uri) }
            else Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                if (s.loaded) when (screen) {
                    is Screen.Detail -> DetailScreen(m, s, screen)
                    is Screen.Edit -> EditScreen(m, s, screen.session)
                    Screen.Search -> SearchScreen(m, s, today)
                    is Screen.Google -> GoogleScreen(m, screen.ask)
                    Screen.Welcome -> WelcomeScreen(m, s, today)
                    Screen.FileGuide -> FileGuideScreen(m)
                    is Screen.FromFile -> FromFileScreen(m, screen.uri)
                    is Screen.Done -> DoneScreen(m, screen.report)
                    Screen.Settings -> SettingsScreen(m, s)
                    Screen.Sync -> SyncScreen(m, s, status)
                    Screen.Move -> MoveScreen(m, status)
                    Screen.Trash -> TrashScreen(m, s)
                    Screen.Conflicts -> ConflictsScreen(m, s)
                    Screen.Calendars -> CalendarsScreen(m, s)
                    Screen.Cronologia -> CronologiaSettings(m)
                    is Screen.Pagine -> it.ortix.calendario.cronologia.PagineScreen(m, screen.page, screen.title)
                    is Screen.Import -> {}
                }
            }
        }
        // Sopra i pulsanti: accanto al "+" nella schermata principale, più in alto nelle pagine d'importazione.
        val over = m.stack.lastOrNull().let { it is Screen.Welcome || it is Screen.Google || it is Screen.FromFile || it is Screen.Done }
        SnackbarHost(m.snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(end = if (m.stack.isEmpty()) 72.dp else 0.dp, bottom = if (over) 144.dp else 0.dp))
    }

    m.ask?.let { a ->
        var scope by remember(a) { mutableStateOf(a.scopes.first()) }
        AlertDialog({ m.ask = null; a.cancel() }, title = { Text(a.title) }, text = {
            Column {
                a.scopes.forEach { sc ->
                    Row(Modifier.fillMaxWidth().clickable { scope = sc }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(scope == sc, null)
                        Text(when (sc) {
                            Scope.THIS -> if (a.task) "Solo questa attività" else "Solo questo evento"
                            Scope.FOLLOWING -> if (a.task) "Questa e le successive" else "Questo e i successivi"
                            Scope.ALL -> if (a.task) "Tutte le attività" else "Tutti gli eventi"
                        }, Modifier.padding(start = 12.dp))
                    }
                }
            }
        }, confirmButton = { TextButton({ m.ask = null; a.done(scope) }) { Text("OK") } }, dismissButton = { TextButton({ m.ask = null; a.cancel() }) { Text("Annulla") } })
    }
}
