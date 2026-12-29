package applet

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Look(val label: String) { MOKSHA("Moksha theme"), LIGHT("Classic Light"), DARK("Classic Dark") }

/** A stored setting, or [other] when what is stored under its name is of another kind. That is left as it is until the reader chooses again. */
internal inline fun <T> kept(other: T, read: () -> T): T = try { read() } catch (_: ClassCastException) { other }

/** The chosen theme. It belongs to this phone, not to an account, so it is known before anyone signs in. */
class Appearance(private val store: SharedPreferences, night: Boolean) {
    private val saved = kept(null) { store.getString("look", null) }
    var look by mutableStateOf(restoredLook(saved, night))
        private set

    init { if (saved == "SYSTEM") choose(look) }

    fun choose(next: Look) {
        look = next
        store.edit().putString("look", next.name).apply()
    }

    fun palette(): Palette = when (look) {
        Look.LIGHT -> Light
        Look.DARK -> Dark
        Look.MOKSHA -> MokshaLight
    }
}

// Migrate the old automatic setting once, keeping its current appearance.
internal fun restoredLook(saved: String?, night: Boolean) = when (saved) {
    "SYSTEM" -> if (night) Look.DARK else Look.LIGHT
    else -> Look.entries.find { it.name == saved } ?: Look.MOKSHA
}
