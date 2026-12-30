package it.ortix.calendario.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import androidx.core.net.toUri
import it.ortix.calendario.MainActivity
import it.ortix.calendario.R
import it.ortix.calendario.core.Kind
import it.ortix.calendario.core.Occurrence
import it.ortix.calendario.core.Reminder
import it.ortix.calendario.core.Reminders
import it.ortix.calendario.data.Repo
import it.ortix.calendario.data.Snapshot
import it.ortix.calendario.ui.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/**
 * Promemoria. C'è sempre una sola sveglia, per il prossimo: quando suona (o dopo riavvio, cambio ora, sincronizzazione)
 * si ricalcola tutto dagli eventi. Un registro delle ultime 24 ore evita doppioni e recupera quelli persi a telefono spento.
 */
object Notifier {
    const val CHANNEL = "promemoria"
    private const val PREFS = "promemoria"
    private val HORIZON: Duration = Duration.ofDays(7)

    fun createChannels(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return   // Android 7 non ha canali: suono e priorità stanno nella notifica
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Promemoria", NotificationManager.IMPORTANCE_HIGH).apply { description = "Eventi, attività e compleanni" })
    }

    fun allowed(c: Context) = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    fun exact(c: Context) = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun id(r: Reminder) = "${r.at.epochSecond}|${r.occurrence.start.toEpochSecond()}|${r.occurrence.event.uid}"

    @Synchronized
    fun update(c: Context, s: Snapshot) {
        if (!s.loaded) return
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = Instant.now()
        val since = Instant.ofEpochMilli(prefs.getLong("installato", 0).takeIf { it > 0 } ?: now.toEpochMilli().also { t -> prefs.edit { putLong("installato", t) } })
        val dayAgo = now.minus(Duration.ofHours(24))
        val all = Reminders.between(s.events, maxOf(since, dayAgo), now.plus(HORIZON), s.zone)
        val (due, next) = all.partition { it.at <= now }

        val shown = prefs.getStringSet("mostrati", emptySet())!!.filter { it.substringBefore('|').toLong() > dayAgo.epochSecond - 3600 }.toMutableSet()
        val manager = c.getSystemService(NotificationManager::class.java)
        for (r in due) {
            if (id(r) in shown) continue
            val useful = r.occurrence.end.toInstant() > now || r.at > now.minus(Duration.ofHours(1)) || r.occurrence.data.kind == Kind.TASK
            if (useful && !post(c, manager, r.occurrence, id(r))) continue
            shown += id(r)
        }

        val snoozed = prefs.getStringSet("rinviati", emptySet())!!.toMutableSet()
        for (z in snoozed.toList()) {
            val (at, start, uid) = z.split('|', limit = 3)
            if (at.toLong() > now.epochSecond) continue
            snoozed -= z
            s.byUid[uid]?.between(Instant.ofEpochSecond(start.toLong()), Instant.ofEpochSecond(start.toLong() + 1), s.zone)
                ?.firstOrNull { it.start.toEpochSecond() == start.toLong() }?.let { post(c, manager, it, z) }
        }
        prefs.edit { putStringSet("mostrati", shown); putStringSet("rinviati", snoozed) }

        // Un evento spostato, eliminato o completato (anche altrove) non deve lasciare la vecchia notifica.
        val valid = s.events
        for (n in manager.activeNotifications) {
            val tag = n.tag ?: continue
            val (_, start, uid) = tag.split('|', limit = 3).takeIf { it.size == 3 } ?: continue
            val from = Instant.ofEpochSecond(start.toLong())
            val alive = valid.firstOrNull { it.uid == uid }?.between(from, from.plusSeconds(1), s.zone)
                ?.any { it.start.toInstant() == from && !it.data.done } == true
            if (!alive) manager.cancel(tag, 0)
        }

        val times = listOfNotNull(next.firstOrNull()?.at, snoozed.minOfOrNull { it.substringBefore('|').toLong() }?.let(Instant::ofEpochSecond))
        schedule(c, times.minOrNull() ?: now.plus(HORIZON.minusDays(1)))
    }

    private fun schedule(c: Context, at: Instant) {
        val alarms = c.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(c, 1, Intent(c, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (exact(c)) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pending)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pending)
    }

    /** Falso se le notifiche sono bloccate: il promemoria resta da mostrare se l'utente le riattiva in tempo. */
    private fun post(c: Context, manager: NotificationManager, o: Occurrence, tag: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val open = PendingIntent.getActivity(c, 0, MainActivity.show(c, o), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(name: String) = PendingIntent.getBroadcast(c, 2, Intent(c, ReminderReceiver::class.java).setAction(name)
            .setData("ortix:$tag".toUri()).putExtra("tag", tag).putExtra("uid", o.event.uid).putExtra("key", o.key),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val b = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL)
            else Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL))
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(Text.color(o))
            .setContentTitle(Text.title(o))
            .setContentText(listOf(Text.whenLine(o), o.data.location).filter { it.isNotEmpty() }.joinToString(" · "))
            .setWhen(o.start.toInstant().toEpochMilli()).setShowWhen(!o.allDay)
            .setCategory(if (o.data.kind == Kind.TASK) Notification.CATEGORY_REMINDER else Notification.CATEGORY_EVENT)
            .setContentIntent(open).setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "Posticipa 10 min", action("rinvia")).build())
        if (o.data.kind == Kind.TASK) b.addAction(Notification.Action.Builder(null, "Completata", action("fatto")).build())
        manager.notify(tag, 0, b.build())
        return true
    }

    fun snooze(c: Context, tag: String) {
        val (_, start, uid) = tag.split('|', limit = 3)
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = Instant.now().epochSecond + 600
        prefs.edit { putStringSet("rinviati", prefs.getStringSet("rinviati", emptySet())!! + "$at|$start|$uid") }
        c.getSystemService(NotificationManager::class.java).cancel(tag, 0)
    }
}

private fun BroadcastReceiver.async(block: suspend () -> Unit) {
    val result = goAsync()
    CoroutineScope(Dispatchers.IO).launch { try { block() } finally { result.finish() } }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = async {
        val s = Repo.loaded()
        val tag = i.getStringExtra("tag")
        when (i.action) {
            "rinvia" -> Notifier.snooze(c, tag!!)
            "fatto" -> {
                c.getSystemService(NotificationManager::class.java).cancel(tag, 0)
                s.byUid[i.getStringExtra("uid")]?.occurrence(i.getStringExtra("key"), s.zone)?.let { o -> Repo.edit { listOf(setDone(o, true)) } }
            }
        }
        Notifier.update(c, Repo.snapshot.value)
    }
}

/** Riavvio, aggiornamento dell'app, cambio di ora o di fuso. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = async {
        Repo.loaded()
        Repo.refresh()
    }
}
