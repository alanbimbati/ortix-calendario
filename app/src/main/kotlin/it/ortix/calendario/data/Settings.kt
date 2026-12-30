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
    /** La sezione Cronologia, spenta in partenza. Le scelte che stanno al suo interno valgono solo se è accesa. */
    var cronologia: Boolean
        get() = read { getBoolean("cronologia", false) }
        set(v) = write { putBoolean("cronologia", v) }
    /** Mostra 13 mesi da 28 giorni. */
    var thirteen: Boolean
        get() = read { getBoolean("cronologia", false) && getBoolean("tredici", false) }
        set(v) = write { putBoolean("tredici", v); if (v) putBoolean("cronologia", true) }
    /** Mostra gli anni contati dal 1152. */
    var fomenko: Boolean
        get() = read { getBoolean("cronologia", false) && getBoolean("fomenko", false) }
        set(v) = write { putBoolean("fomenko", v); if (v) putBoolean("cronologia", true) }
    /** Le feste pagane nella sezione Cronologia. */
    var paganFeasts: Boolean
        get() = read { getBoolean("feste_pagane", true) }
        set(v) = write { putBoolean("feste_pagane", v) }
    /** Le ricorrenze della Nuova Cronologia nel widget «Calendario di Fomenko». */
    var anniversaries: Boolean
        get() = read { getBoolean("ricorrenze", true) }
        set(v) = write { putBoolean("ricorrenze", v) }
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
    /** La proposta di `Ortix/Calendario`: "" mai rifiutata, "no", oppure "mai" (non richiamare più). */
    var ortix: String
        get() = read { getString("ortix", "")!! }
        set(v) = write { putString("ortix", v) }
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

    init {
        // Chi aveva già i 13 mesi o gli anni di Fomenko li ritrova, dentro la sezione accesa.
        if (!prefs.contains("cronologia") && (prefs.getBoolean("tredici", false) || prefs.getBoolean("fomenko", false))) prefs.edit { putBoolean("cronologia", true) }
    }

    private fun ints(k: String, d: String) = read { getString(k, d)!! }.split(',').mapNotNull { it.toIntOrNull() }
}
