package it.ortix.calendario.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import it.ortix.calendario.core.*
import java.time.LocalDate
import java.time.ZoneId

/** Un calendario pronto da importare, con ciò che serve all'anteprima. */
class Incoming(
    /** Identificativo del calendario su Google, uguale su ogni telefono e nel nome del file esportato. */
    val key: String,
    val source: Source,
    val account: String = "",
    val google: Boolean = true,
    /** Le festività: Ortix ha già quelle italiane, quindi non è scelto in partenza. */
    val holidays: Boolean = false,
    /** Falso se Android non tiene i suoi eventi su questo telefono. */
    val synced: Boolean = true,
) {
    val name get() = source.name
    val count = source.items.size
    private val days = source.items.mapNotNull { When.parse(it["TIME"]) }
    val first: LocalDate? = days.minOfOrNull { it.start }?.toLocalDate()
    val last: LocalDate? = days.maxOfOrNull { it.start }?.toLocalDate()
}

/** Legge, senza mai scrivere, l'archivio calendari di Android. Nessuna rete e nessun servizio Google. */
object PhoneCalendars {
    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private class Info(val id: Long, val name: String, val account: String, val google: Boolean, val color: String, val synced: Boolean, val key: String)

    /** [timed] e [allDay]: minuti prima, per gli eventi che usano l'avviso predefinito. */
    fun read(c: Context, timed: Int?, allDay: Int?): List<Incoming> {
        val calendars = c.rows(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.OWNER_ACCOUNT, Calendars.CALENDAR_COLOR, Calendars.SYNC_EVENTS)) {
            Info(it.getLong(0), it.text(1).ifBlank { "Calendario" }, it.text(2), it.text(3) == "com.google", "#%06X".format(it.getInt(5) and 0xFFFFFF), it.getInt(6) != 0, it.text(4).ifBlank { it.text(1) })
        }.sortedWith(compareBy({ !it.google }, { it.account }, { it.name.lowercase() }, { it.key }))

        val reminders = HashMap<Long, MutableList<Int>>()
        val mails = HashSet<Long>()
        c.rows(Reminders.CONTENT_URI, arrayOf(Reminders.EVENT_ID, Reminders.MINUTES, Reminders.METHOD)) {
            // Email e SMS li manda Google: qui non esistono.
            if (it.getInt(2) in listOf(Reminders.METHOD_DEFAULT, Reminders.METHOD_ALERT)) reminders.getOrPut(it.getLong(0)) { ArrayList() }.add(it.getInt(1)) else mails.add(it.getLong(0))
        }
        val guests = HashMap<Long, Int>()
        c.rows(Attendees.CONTENT_URI, arrayOf(Attendees.EVENT_ID)) { guests.merge(it.getLong(0), 1, Int::plus) }

        val columns = arrayOf(Events._ID, Events._SYNC_ID, Events.UID_2445, Events.TITLE, Events.DESCRIPTION, Events.EVENT_LOCATION, Events.DTSTART, Events.DTEND, Events.DURATION,
            Events.ALL_DAY, Events.EVENT_TIMEZONE, Events.RRULE, Events.EXRULE, Events.RDATE, Events.EXDATE, Events.EVENT_COLOR, Events.STATUS,
            Events.ORIGINAL_ID, Events.ORIGINAL_SYNC_ID, Events.ORIGINAL_INSTANCE_TIME, Events.ORIGINAL_ALL_DAY)
        val targets = Importer.targets(calendars.map { it.key to it.name }, setOf(HOLIDAYS))
        return calendars.mapIndexed { i, cal ->
            val problems = ArrayList<Problem>()
            val events = c.rows(Events.CONTENT_URI, columns, "${Events.CALENDAR_ID}=${cal.id} AND ${Events.DELETED}=0") {
                val id = it.getLong(0)
                val title = it.text(3).ifBlank { "(Senza titolo)" }
                val cancelled = it.number(16) == Events.STATUS_CANCELED.toLong()
                if (it.isNull(6)) { if (!cancelled) problems += Problem(title, "senza data"); return@rows null }
                val day = it.getInt(9) != 0
                if (!cancelled && (guests[id] ?: 0) > 1) problems += Problem(title, "elenco degli invitati e risposte: li ha solo il file")
                if (id in mails) problems += Problem(title, "promemoria via email")
                PhoneEvent(
                    id = id, syncId = it.orNull(1), uid = it.orNull(2), title = it.text(3), description = it.text(4), location = it.text(5),
                    start = it.getLong(6), end = it.number(7), duration = it.orNull(8), allDay = day, zone = it.orNull(10),
                    rrule = it.orNull(11), exrule = it.orNull(12), rdate = it.orNull(13), exdate = it.orNull(14),
                    color = it.number(15)?.let { v -> Palette.nearest(v.toInt()) }, cancelled = cancelled,
                    originalId = it.number(17), originalSyncId = it.orNull(18), originalTime = it.number(19), originalAllDay = it.number(20) == 1L,
                    reminders = reminders[id].orEmpty().mapNotNull { m -> if (m == Reminders.MINUTES_DEFAULT) (if (day) allDay else timed) else m },
                )
            }.filterNotNull()
            val parsed = Exchange.parse(Phone.toIcs(cal.name, events, cal.google, ZoneId.systemDefault())).single()
            Incoming(cal.key, Source(cal.name, parsed.items, targets[i], cal.color, complete = false, problems + parsed.problems), cal.account, cal.google, "#holiday@" in cal.key, cal.synced)
        }
    }

    private fun <T> Context.rows(uri: Uri, columns: Array<String>, where: String? = null, f: (Cursor) -> T): List<T> =
        (contentResolver.query(uri, columns, where, null, null) ?: error("Calendari del telefono non leggibili")).use { q -> buildList { while (q.moveToNext()) add(f(q)) } }

    private fun Cursor.orNull(i: Int): String? = if (isNull(i)) null else getString(i)
    private fun Cursor.text(i: Int): String = orNull(i).orEmpty()
    private fun Cursor.number(i: Int): Long? = if (isNull(i)) null else getLong(i)
}
