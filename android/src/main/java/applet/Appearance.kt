package applet

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Look(val label: String) { SYSTEM("Same as the phone"), LIGHT("Light"), DARK("Dark"), MOKSHA("moksha-light-theme") }

/** The chosen theme. It belongs to this phone, not to an account, so it is known before anyone signs in. */
class Appearance(private val store: SharedPreferences) {
    var look by mutableStateOf(Look.entries.find { it.name == store.getString("look", null) } ?: Look.SYSTEM)
        private set

    fun choose(next: Look) {
        look = next
        store.edit().putString("look", next.name).apply()
    }

    fun palette(night: Boolean): Palette = when (look) {
        Look.SYSTEM -> if (night) Dark else Light
        Look.LIGHT -> Light
        Look.DARK -> Dark
        Look.MOKSHA -> MokshaLight
    }
}
