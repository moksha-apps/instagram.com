package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import java.io.File

/** What the phone writes when a file of preferences holds nothing at all. */
internal val nothing = Regex("""\s*(<\?xml[^>]*\?>)?\s*<map\s*(/>|>\s*</map>)\s*""")

/** A stored setting, or [other] when what is stored under its name is of another kind. That is left as it is until the reader chooses again. */
internal inline fun <T> kept(other: T, read: () -> T): T = try { read() } catch (_: ClassCastException) { other }

/**
 * One file of preferences, shared by everything that keeps something in it. The phone reads a damaged file as an empty one, and
 * the first change to that would replace all of it. So an empty one is compared with what is in the file. While the two don't
 * agree, or the file can't be read at all, it is not [sound]: every value is the usual one and nothing is written.
 */
@Stable
internal class Store private constructor(private val file: File?, private val open: () -> SharedPreferences) {
    /** The file called [name]. The phone reads it again on each [look] when an earlier read found nothing in it. */
    @Suppress("DEPRECATION")
    constructor(context: Context, name: String) :
        this(File(context.dataDir, "shared_prefs/$name.xml"), { context.getSharedPreferences(name, Context.MODE_MULTI_PROCESS) })
    constructor(prefs: SharedPreferences) : this(null, { prefs })

    private lateinit var prefs: SharedPreferences
    var sound by mutableStateOf(false)
        private set
    /** Tells the reader that what they asked for was not kept. */
    var refused: () -> Unit = {}

    init { look() }

    /** Reads the file again. True when nothing stands in the way of using it. */
    fun look(): Boolean {
        sound = try {
            prefs = open()
            file == null || prefs.all.isNotEmpty() || !file.exists() || file.readText().let { it.isEmpty() || nothing.matches(it) }
        } catch (_: Exception) { false }
        return sound
    }

    fun <T> read(other: T, get: SharedPreferences.() -> T): T = if (sound) kept(other) { prefs.get() } else other

    /** Whether a change can be kept now. The reader hears of it when they [asked] for the change, and not when the applet notes something by itself. */
    fun free(asked: Boolean = true): Boolean {
        if (!sound && asked) refused()
        return sound
    }

    fun write(change: SharedPreferences.Editor.() -> Unit) { if (sound) prefs.edit().apply(change).apply() }

    /** Deletes everything whose name starts with [start], and says whether that reached the phone's storage. */
    fun erase(start: String): Boolean {
        if (!sound) return false
        val edit = prefs.edit()
        for (key in prefs.all.keys) if (key.startsWith(start)) edit.remove(key)
        return edit.commit()
    }
}

/** Says that what this phone keeps for the account can't be read, wherever that is shown or changed. */
@Composable
internal fun Unread(app: App) {
    if (!app.store.sound) Banner("Your settings and lists on this phone can’t be read, so the usual settings apply. Nothing was changed or deleted. Until they can be read, nothing new is kept.", Icons.Warn, action = AGAIN) { app.reread() }
}
