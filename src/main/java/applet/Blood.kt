package applet

import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.*

/** Optional ARM64 Dev experiment. Only integer facts cross JNI. */
internal object Blood {
    private external fun route(editing: Int, words: Int, recent: Int, requested: Int): Int
    private external fun budget(scrolling: Int, visible: Int, kind: Int): Int

    private external fun admit(draining: Int, same: Int, wanted: Int, proven: Int): Int
    private external fun drain(write: Int, view: Int, pressing: Int, stop: Int): Int
    private external fun step(state: Int, event: Int): Int
    private external fun receipt(status: Int, quiet: Int, legacy: Int): Int

    val available = Build.VERSION.SDK_INT >= 28 && try {
        System.loadLibrary("igpolicy")
        System.loadLibrary("igbridge")
        route(1, 0, 0, 0) == 2 && budget(1, 1, 1) == 0 &&
            admit(1, 1, 1, 1) == 0 && drain(0, 0, 0, 0) == 0 && receipt(2, 0, 0) == 2 && step(2, 2) == -1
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

    fun accepts(draining: Boolean, same: Boolean, wanted: Boolean, proven: Boolean): Boolean =
        if (enabled) admit(draining.bit(), same.bit(), wanted.bit(), proven.bit()) == 1
        else !draining && same && wanted && proven

    enum class Phase { REGISTERED, RECORDED, DISPATCHED, RECONCILING, RELEASED }
    class Operation(val view: Boolean) {
        private val native = enabled
        private var phase = Phase.REGISTERED
        val since = SystemClock.elapsedRealtime()
        private val trace = ++next

        init { mark(if (view) "view id=$trace" else "write id=$trace") }

        fun advance(event: Phase): Boolean {
            if (native && step(phase.ordinal, event.ordinal) != event.ordinal) {
                mark("rejected id=$trace", since)
                return false
            }
            phase = event
            mark("$event id=$trace", since)
            return true
        }

        companion object { private var next = 0L }
    }

    enum class Gate { CLEAR, WRITE, VIEW, BROWSER, STAY }

    fun gate(write: Boolean, view: Boolean, pressing: Boolean, stop: Boolean): Gate =
        Gate.entries.getOrNull(drain(write.bit(), view.bit(), pressing.bit(), stop.bit())) ?: Gate.STAY

    fun lookup(status: String?, quiet: Boolean, legacy: Boolean): ReceiptStep {
        val fact = when (status) {
            null -> 0
            "cancelled", "rejected" -> 1
            "uncertain" -> 2
            "confirmed" -> 4
            else -> 3
        }
        return when (receipt(fact, quiet.bit(), legacy.bit())) {
            1 -> ReceiptStep.REMOVE
            2 -> ReceiptStep.ASK
            3 -> ReceiptStep.REVIEW
            else -> ReceiptStep.WAIT
        }
    }

    fun mark(event: String, start: Long = 0L) {
        if (!available) return
        val time = if (start > 0) " ms=${SystemClock.elapsedRealtime() - start}" else ""
        Log.i("IgSpike", (if (enabled) "blood " else "control ") + event + time)
    }
}
