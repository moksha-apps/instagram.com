package applet

import applet.android.BuildConfig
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

    val fixed = BuildConfig.COMPARISON.isNotEmpty()
    private val kotlin = BuildConfig.COMPARISON == "001"
    val available = !kotlin && Build.VERSION.SDK_INT >= 28 && try {
        System.loadLibrary("igpolicy")
        System.loadLibrary("igbridge")
        route(1, 0, 0, 0) == 2 && budget(1, 1, 1) == 0 &&
            admit(1, 1, 1, 1) == 0 && drain(0, 0, 0, 0) == 0 && receipt(2, 0, 0) == 2 && step(2, 2) == -1
    } catch (_: LinkageError) { false }

    init {
        check(BuildConfig.COMPARISON != "002" || available) { "Instagram 002 requires the Blood ARM64 library" }
    }

    var enabled by mutableStateOf(available || kotlin)
    private fun Boolean.bit() = if (this) 1 else 0

    fun search(editing: Boolean, seeded: Boolean, recent: Boolean, requested: Boolean): Place? {
        if (!enabled) return if (editing) Site.typing else Site.explore
        if (kotlin) return when {
            !editing -> Site.explore
            !seeded && !recent && !requested -> null
            else -> Site.typing
        }
        return when (route(editing.bit(), seeded.bit(), recent.bit(), requested.bit())) {
            1 -> Site.explore
            2 -> null // This screen only needs the local editor.
            else -> Site.typing
        }
    }

    fun allowance(scrolling: Boolean, visible: Boolean, images: Boolean): Int =
        if (kotlin && scrolling) 0 else if (enabled && !kotlin) budget(scrolling.bit(), visible.bit(), images.bit())
        else if (!visible) 0 else if (images) 2 else 1

    fun accepts(draining: Boolean, same: Boolean, wanted: Boolean, proven: Boolean): Boolean =
        if (enabled && !kotlin) admit(draining.bit(), same.bit(), wanted.bit(), proven.bit()) == 1
        else !draining && same && wanted && proven

    enum class Phase { REGISTERED, RECORDED, DISPATCHED, RECONCILING, RELEASED }
    fun permitted(from: Phase, to: Phase): Boolean {
        if (!kotlin) return step(from.ordinal, to.ordinal) == to.ordinal
        return when (to) {
            Phase.REGISTERED -> false
            Phase.RECORDED -> from == Phase.REGISTERED
            Phase.DISPATCHED -> from == Phase.RECORDED
            Phase.RECONCILING -> from == Phase.RECORDED || from == Phase.DISPATCHED
            Phase.RELEASED -> from != Phase.RELEASED
        }
    }

    class Operation(val view: Boolean) {
        private val checked = enabled
        private var phase = Phase.REGISTERED
        val since = SystemClock.elapsedRealtime()
        private val trace = ++next

        init { mark(if (view) "view id=$trace" else "write id=$trace") }

        fun advance(event: Phase): Boolean {
            if (checked && !permitted(phase, event)) {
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
        if (kotlin) when {
            stop -> Gate.STAY
            write -> Gate.WRITE
            view -> Gate.VIEW
            pressing -> Gate.BROWSER
            else -> Gate.CLEAR
        } else Gate.entries.getOrNull(drain(write.bit(), view.bit(), pressing.bit(), stop.bit())) ?: Gate.STAY

    fun lookup(status: String?, quiet: Boolean, legacy: Boolean): ReceiptStep {
        if (kotlin) return when {
            quiet -> receiptStep(status, true)
            status == null || legacy && status == "confirmed" -> ReceiptStep.ASK
            else -> receiptStep(status, false)
        }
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
        if (!available && !fixed) return
        val time = if (start > 0) " ms=${SystemClock.elapsedRealtime() - start}" else ""
        Log.i("IgSpike", (if (kotlin) "kotlin " else if (enabled) "blood " else "control ") + event + time)
    }
}
