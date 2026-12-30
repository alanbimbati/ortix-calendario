package it.ortix.calendario.cronologia

import android.content.Context
import androidx.core.content.edit

/**
 * Per dove si disegnano astrolabio e mappa: la città del fuso orario del telefono o una città scelta.
 * La posizione del dispositivo non si usa: sarebbe un permesso in più anche per chi tiene la sezione spenta.
 */
object Luoghi {
    val all: List<Pair<String, String>> get() = listOf("here" to "Città del fuso orario") + Place.CITIES.map { it[0] to it[1] }
    fun key(c: Context): String = Place.prefs(c).getString("city", "here")!!
    fun name(c: Context): String = if (key(c) == "here") "Città del fuso orario: " + Place.get(c).name else Place.get(c).name
    fun choose(c: Context, key: String) = Place.prefs(c).edit { putString("city", key) }
    fun roman(c: Context, v: String) = Place.prefs(c).edit { putString("roman", v) }
}
