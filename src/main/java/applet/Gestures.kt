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

/** For something that waits for a second tap. It says whether the first and the second began since the pages were last hidden. */
class Taps(private val gestures: Gestures) {
    private var before: Int? = null
    private var last: Int? = null

    /** A screen reader or a keyboard presses without a touch, and that is always of now. */
    fun once() = last.now().also { last = null }
    fun twice() = (last.now() && before.now()).also { last = null }
    private fun Int?.now() = this == null || this == gestures.count

    internal fun began() { before = last; last = gestures.count }
    /** It became a drag or a long press, or it was taken away. No tap follows. */
    internal fun over() { last = null }
    internal val spent get() = last != gestures.count
}

/** Notes for [taps] when each touch here begins. */
fun Modifier.noted(taps: Taps) = pointerInput(taps) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        taps.began()
        var far = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Final)
            if (event.changes.any { (it.position - down.position).getDistance() > viewConfiguration.touchSlop } || event.changes.any { it.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis }) far = true
        } while (event.changes.any { it.pressed })
        if (far || taps.spent) taps.over()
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
