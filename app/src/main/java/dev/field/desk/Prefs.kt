package dev.field.desk

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How DESK looks. Every field has a quiet default. */
data class Look(
    val theme: ThemeMode = ThemeMode.System,
    val darkFrom: Int = 20 * 60,     // schedule: dark from 20:00
    val darkTo: Int = 7 * 60,        // until 07:00
    val barTop: Boolean = false,     // bottom by default
    val barIcons: Boolean = false,   // uppercase labels by default
    val deskClock: Boolean = false,  // empty desktop by default
    val grid: Boolean = true,        // the kit's dot grid on the body
)

/**
 * Settings and per-monitor layouts in plain SharedPreferences, exposed as flows.
 * Pins are saved per display key ("phone" for the phone's home screen), so the
 * home monitor and the work monitor each keep their own bar.
 */
class DeskPrefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("desk", Context.MODE_PRIVATE)

    private val _look = MutableStateFlow(readLook())
    val look: StateFlow<Look> = _look.asStateFlow()

    private val pinFlows = HashMap<String, MutableStateFlow<List<String>>>()

    private fun readLook() = Look(
        theme = runCatching { ThemeMode.valueOf(sp.getString("theme", null) ?: "") }.getOrDefault(ThemeMode.System),
        darkFrom = sp.getInt("darkFrom", 20 * 60),
        darkTo = sp.getInt("darkTo", 7 * 60),
        barTop = sp.getBoolean("barTop", false),
        barIcons = sp.getBoolean("barIcons", false),
        deskClock = sp.getBoolean("deskClock", false),
        grid = sp.getBoolean("grid", true),
    )

    fun updateLook(change: (Look) -> Look) {
        val next = change(_look.value)
        sp.edit()
            .putString("theme", next.theme.name)
            .putInt("darkFrom", next.darkFrom)
            .putInt("darkTo", next.darkTo)
            .putBoolean("barTop", next.barTop)
            .putBoolean("barIcons", next.barIcons)
            .putBoolean("deskClock", next.deskClock)
            .putBoolean("grid", next.grid)
            .apply()
        _look.value = next
    }

    fun pins(displayKey: String): StateFlow<List<String>> = synchronized(pinFlows) {
        pinFlows.getOrPut(displayKey) { MutableStateFlow(Pins.decode(sp.getString("pins:$displayKey", null))) }
    }

    fun updatePins(displayKey: String, change: (List<String>) -> List<String>) {
        val flow = pins(displayKey) as MutableStateFlow
        val next = change(flow.value).distinct()
        sp.edit().putString("pins:$displayKey", Pins.encode(next)).apply()
        flow.value = next
    }

    /**
     * A monitor seen for the first time starts with the phone's pins, so a new
     * monitor isn't an empty bar; after that the two lists are independent.
     */
    fun seedPinsFrom(fromKey: String, toKey: String) {
        if (!sp.contains("pins:$toKey")) updatePins(toKey) { pins(fromKey).value }
    }

    fun flag(name: String): Boolean = sp.getBoolean("flag:$name", false)

    fun setFlag(name: String, on: Boolean) = sp.edit().putBoolean("flag:$name", on).apply()

    fun clearPins(displayKey: String) {
        sp.edit().remove("pins:$displayKey").apply()
        (pins(displayKey) as MutableStateFlow).value = emptyList()
    }

    /** Monitors that have a saved layout, for the settings screen. */
    fun knownDisplays(): List<String> =
        sp.all.keys.filter { it.startsWith("pins:") }.map { it.removePrefix("pins:") }.sorted()

    companion object {
        const val PHONE = "phone"
    }
}
