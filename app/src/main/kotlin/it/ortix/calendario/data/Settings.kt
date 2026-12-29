package it.ortix.calendario.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.time.DayOfWeek

/** Preferenze di questo dispositivo: non vengono sincronizzate. */
class Settings(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("impostazioni", Context.MODE_PRIVATE)
    private var version by mutableIntStateOf(0)

    private fun <T> read(f: SharedPreferences.() -> T): T { version; return prefs.f() }
    private fun write(f: SharedPreferences.Editor.() -> Unit) { prefs.edit { f() }; version++ }

    var theme: String
        get() = read { getString("tema", "sistema")!! }
        set(v) = write { putString("tema", v) }
    var view: String
        get() = read { getString("vista", "MONTH")!! }
        set(v) = write { putString("vista", v) }
    var firstDay: DayOfWeek
        get() = DayOfWeek.of(read { getInt("primo", 1) })
        set(v) = write { putInt("primo", v.value) }
    var weekNumbers: Boolean
        get() = read { getBoolean("settimane", false) }
        set(v) = write { putBoolean("settimane", v) }
    /** Mostra 13 mesi da 28 giorni. */
    var thirteen: Boolean
        get() = read { getBoolean("tredici", false) }
        set(v) = write { putBoolean("tredici", v) }
    /** Mostra gli anni contati dal 1152. */
    var fomenko: Boolean
        get() = read { getBoolean("fomenko", false) }
        set(v) = write { putBoolean("fomenko", v) }
    var duration: Int
        get() = read { getInt("durata", 60) }
        set(v) = write { putInt("durata", v) }
    var alarms: List<Int>
        get() = ints("promemoria", "-30")
        set(v) = write { putString("promemoria", v.joinToString(",")) }
    var alarmsAllDay: List<Int>
        get() = ints("promemoria_giorno", "-420")
        set(v) = write { putString("promemoria_giorno", v.joinToString(",")) }
    var hidden: Set<String>
        get() = read { getStringSet("nascosti", emptySet())!!.toSet() }
        set(v) = write { putStringSet("nascosti", v) }
    var folder: String?
        get() = read { getString("cartella", null) }
        set(v) = write { putString("cartella", v) }
    var welcomed: Boolean
        get() = read { getBoolean("benvenuto", false) }
        set(v) = write { putBoolean("benvenuto", v) }
    /** "" mai proposta, "fatta", "no", oppure il giorno da cui riproporre l'importazione da Google Calendar. */
    var google: String
        get() = read { getString("google", "")!! }
        set(v) = write { putString("google", v) }
    fun offerGoogle(today: java.time.LocalDate) = google.isEmpty() || google.toLongOrNull()?.let { today.toEpochDay() >= it } == true
    var lastCalendar: String
        get() = read { getString("ultimo", "personale")!! }
        set(v) = write { putString("ultimo", v) }

    private fun ints(k: String, d: String) = read { getString(k, d)!! }.split(',').mapNotNull { it.toIntOrNull() }
}
