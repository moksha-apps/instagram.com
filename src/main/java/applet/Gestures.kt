package applet

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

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
    /** A key was pressed. That is a press of its own, and no finger comes into it. */
    internal fun typed() { before = null; last = gestures.count }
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

/** Notes for [taps] when a key is pressed here. Put it outside of what answers the key. */
fun Modifier.typed(taps: Taps) = onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) taps.typed(); false }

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
