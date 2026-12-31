package applet

import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.*

/** Optional ARM64 Dev experiment. Only integer facts cross JNI. */
internal object Blood {
    private external fun route(editing: Int, words: Int, recent: Int, requested: Int): Int
    private external fun budget(scrolling: Int, visible: Int, kind: Int): Int

    val available = Build.VERSION.SDK_INT >= 28 && try {
        System.loadLibrary("igpolicy")
        System.loadLibrary("igbridge")
        route(1, 0, 0, 0) == 2 && budget(1, 1, 1) == 0
    } catch (_: LinkageError) { false }

    var enabled by mutableStateOf(available)
    private fun Boolean.bit() = if (this) 1 else 0

    fun search(editing: Boolean, seeded: Boolean, recent: Boolean, requested: Boolean): Place? {
        if (!enabled) return if (editing) Site.typing else Site.explore
        return when (route(editing.bit(), seeded.bit(), recent.bit(), requested.bit())) {
            1 -> Site.explore
            2 -> null // This screen only needs the local editor.
            else -> Site.typing
        }
    }

    fun allowance(scrolling: Boolean, visible: Boolean, images: Boolean): Int =
        if (enabled) budget(scrolling.bit(), visible.bit(), images.bit())
        else if (!visible) 0 else if (images) 2 else 1

    fun mark(event: String, start: Long = 0L) {
        if (!available) return
        val time = if (start > 0) " ms=${SystemClock.elapsedRealtime() - start}" else ""
        Log.i("IgSpike", (if (enabled) "blood " else "control ") + event + time)
    }
}
