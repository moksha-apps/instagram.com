package applet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Look(val label: String) { MOKSHA("Moksha theme"), LIGHT("Classic Light"), DARK("Classic Dark") }

/**
 * The chosen theme. It belongs to this phone, not to an account, so it is known before anyone signs in. Nothing is written
 * until an account is chosen or the reader picks a theme.
 */
class Appearance internal constructor(internal val store: Store, private val night: Boolean) {
    var look by mutableStateOf(restoredLook(saved(), night))
        private set

    private fun saved() = store.read(null) { getString("look", null) }

    /** An account was chosen, so what is stored may be changed. */
    private var begun = false

    /** Replaces the old automatic setting by the theme it stood for. A setting that can't be read yet is replaced by [reread]. */
    internal fun settle() {
        begun = true
        if (saved() == "SYSTEM") keep(look)
    }

    /** Tries once more to read the stored theme, and says whether that worked. */
    internal fun reread(): Boolean = store.look().also {
        if (!it) return@also
        look = restoredLook(saved(), night)
        if (begun) settle()
    }

    fun choose(next: Look) {
        if (!store.free()) return
        look = next
        keep(next)
    }

    private fun keep(which: Look) = store.write { putString("look", which.name) }

    fun palette(): Palette = when (look) {
        Look.LIGHT -> Light
        Look.DARK -> Dark
        Look.MOKSHA -> MokshaLight
    }
}

// The old automatic setting stands for the theme the phone has now.
internal fun restoredLook(saved: String?, night: Boolean) = when (saved) {
    "SYSTEM" -> if (night) Look.DARK else Look.LIGHT
    else -> Look.entries.find { it.name == saved } ?: Look.MOKSHA
}
