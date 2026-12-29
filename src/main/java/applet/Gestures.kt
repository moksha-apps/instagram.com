package applet

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration

/**
 * What the fingers of the reader have begun. All of it ends when the pages are hidden. What answers only later, such as a tap that
 * waits for a second one, compares [count] and then does nothing, also when the same person was proven again meanwhile.
 */
@Stable
class Gestures {
    /** Grows each time the pages are hidden. */
    var count = 0
        private set
    /** Takes the touch that is on the screen now away from everything drawn there. */
    internal var cancel: () -> Unit = {}

    fun end() {
        count++
        cancel()
    }
}

val LocalGestures = staticCompositionLocalOf { Gestures() }

/**
 * For something that waits for a second tap. Each press keeps the count it began with until it is answered or the next one begins, however
 * it goes on in between, and one without a count is never answered.
 */
class Taps(private val gestures: Gestures) {
    private var before: Int? = null
    private var last: Int? = null
    private var up = Long.MIN_VALUE

    /** Whether the press answered now is of now, with the one before it when both may belong together. */
    fun once() = (last == gestures.count && (before == null || before == last)).also { last = null; before = null }
    fun twice() = once()

    /** A press begins at [at]. The one before may still wait for its answer when it was let go [within] this time. */
    internal fun began(at: Long, within: Long) { before = last?.takeIf { at - up <= within }; last = gestures.count }
    internal fun ended(at: Long) { up = at }
}

/** Notes for [taps] when each touch here begins. */
fun Modifier.noted(taps: Taps) = pointerInput(taps) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // What waits goes by its own clock, which can be late in a slow moment.
        taps.began(down.uptimeMillis, viewConfiguration.doubleTapTimeoutMillis * 2)
        do {
            val event = awaitPointerEvent(PointerEventPass.Final)
            taps.ended(event.changes.maxOf { it.uptimeMillis })
        } while (event.changes.any { it.pressed })
    }
}

/** The keys that press a button. */
private val PRESSING = setOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar)

/** One key that is held on a button, with what the press meant when it went down. */
private class KeyPress(val key: Key, val since: Long, val meant: Int)

/**
 * Answers the keys that press the button this is put around, apart from any touch. A press means what [note] says when the key goes down
 * and tells that to [act] once, when the same key is let go. While the key repeats nothing is pressed again. Held for long it asks for [long] instead,
 * also only when let go, so that what opens never gets the rest of the same press.
 * A press that was called off, or that lost the button, does nothing. Other keys, and those for a button further in, are left alone.
 */
internal fun Modifier.keyed(note: () -> Int, long: ((Int) -> Unit)? = null, act: (Int) -> Unit) = composed {
    val noted by rememberUpdatedState(note)
    val slow by rememberUpdatedState(long)
    val done by rememberUpdatedState(act)
    val patience = LocalViewConfiguration.current.longPressTimeoutMillis
    val held = remember { arrayOfNulls<KeyPress>(1) }
    val own = remember { booleanArrayOf(false) }
    onFocusChanged { own[0] = it.isFocused; if (!it.isFocused) held[0] = null }.onPreviewKeyEvent { event ->
        if (!own[0] || event.key !in PRESSING) return@onPreviewKeyEvent false
        val raw = event.nativeKeyEvent
        val now = held[0]
        when (event.type) {
            KeyEventType.KeyDown -> if (raw.repeatCount == 0 && (now == null || now.key == event.key)) held[0] = KeyPress(event.key, raw.downTime, noted())
            KeyEventType.KeyUp -> if (now?.key == event.key) {
                held[0] = null
                if (!raw.isCanceled && raw.downTime == now.since) (slow?.takeIf { raw.eventTime - now.since >= patience } ?: done)(now.meant)
            }
        }
        true
    }
}

/** Holds everything the applet draws. A touch that is [cut] is over for all of it, and the rest of it is not taken for a new one. */
class Touches(context: Context) : FrameLayout(context) {
    private var down = false
    private var dead = false
    private var inside = false

    fun cut() {
        if (!down || dead) return
        dead = true
        // From within a touch, it is taken away as soon as that has been answered.
        if (!inside) cancel()
    }

    private fun cancel() {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        super.dispatchTouchEvent(event)
        event.recycle()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = true; dead = false }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> down = false
        }
        if (dead) return true
        inside = true
        val taken = try { super.dispatchTouchEvent(event) } finally { inside = false }
        if (dead) cancel()
        return taken
    }
}
