package applet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** One film or recording in one player, from when it is loaded until it is replaced, stopped or tried again. Sound is given to this and never to a player. */
class Run internal constructor(internal val player: ExoPlayer) {
    /** Where the button is that turns its sound off. */
    internal var button: () -> Rect by mutableStateOf({ Rect.Zero })
}

/**
 * The only place where sound begins. One [Run] at a time has it, because the reader pressed a button for that one.
 * The next one stays silent until the player before it has confirmed its silence and the phone has its sound back.
 */
@Stable
@OptIn(UnstableApi::class)
internal class Voice(private val context: Context, private val scope: CoroutineScope) {
    private val audio = context.getSystemService(AudioManager::class.java)
    /** What can be heard now. */
    var heard by mutableStateOf<Run?>(null)
        private set
    /** What the reader asked to hear, also while that is being arranged. */
    var asked by mutableStateOf<Run?>(null)
        private set
    /** Which press [asked] came from. Each has its own number, also when it is for the same film again. */
    private var request = 0
    /** Where a message lies over the page, or null without one. Nothing under it can be pressed. */
    var over by mutableStateOf<Rect?>(null)
    private var asking: Job? = null
    private var ended: (Boolean) -> Unit = {}
    private var focus: AudioFocusRequest? = null
    /** Players that had sound and have not confirmed yet that they are silent. */
    private val loud = ArrayList<ExoPlayer>()
    /** A player didn't answer when it was put away. It may still be heard, so nothing else gets sound until the applet starts again. */
    private var stuck = false
    /** Tells the reader that what they pressed can't be heard now, with true when that is because of a player that is [stuck]. */
    var refused: (Boolean) -> Unit = {}

    /** The headphones were pulled out. What is heard then is taken away, and what is still on its way comes without sound. */
    private val ear = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end(taken = heard != null)
    }

    /** What the phone can play on now: its speaker, headphones and the like, by number. */
    fun outputs(): Set<Int> = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().mapTo(HashSet()) { it.id }

    /**
     * Lets [run] be heard once everything else is silent, it is loaded, and [ready] says that the reader can stop it again. [start] lets
     * it play when it doesn't yet. All of that has [LIMIT] from the press. What isn't heard by then is given up, so sound never comes when
     * the press is long forgotten, and so is one that began on headphones that are gone by then. [ended] is called when the sound goes again, with true when the phone took it, for another app or
     * because the headphones were pulled out.
     */
    fun give(run: Run, ready: () -> Boolean, start: () -> Unit = {}, ended: (Boolean) -> Unit) {
        val due = SystemClock.elapsedRealtime() + LIMIT
        end()
        asked = run
        request++
        this.ended = ended
        val on = outputs()
        context.registerReceiver(ear, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        asking = scope.launch {
            // The clock of a timeout stands still while the phone sleeps, so the time is asked for as well.
            val may = { ready() && SystemClock.elapsedRealtime() < due && outputs().containsAll(on) }
            val player = run.player
            val done = withTimeoutOrNull(LIMIT) {
                if (!hushed()) return@withTimeoutOrNull false
                // Nothing is asked of other apps before there is something to hear, and its button stands still where it can be pressed.
                player.until { playbackState == Player.STATE_READY }
                snapshotFlow(ready).first { it }
                if (!may() || !take(run)) return@withTimeoutOrNull false
                start()
                player.until { isPlaying }
                true
            }
            if (done != true || !may()) {
                end()
                return@launch refused(stuck)
            }
            loud += player
            player.volume = 1f
            heard = run
        }
    }

    /** Waits until [test] holds. */
    private suspend fun ExoPlayer.until(test: ExoPlayer.() -> Boolean) {
        if (test()) return
        val done = CompletableDeferred<Unit>()
        val listener = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { if (test()) done.complete(Unit) } }
        addListener(listener)
        try { done.await() } finally { removeListener(listener) }
    }

    /** Whether a message at [place] would cover the button of what is heard or on its way. */
    fun needs(place: Rect) = asked?.button?.invoke()?.overlaps(place) == true

    /** The request that [run] is heard by or waits with, or 0 when it has none. */
    fun request(run: Run?) = if (run != null && run === asked) request else 0

    /** Takes the sound away at once, from [run] only when it is given. */
    fun end(run: Run? = null, taken: Boolean = false) {
        val last = asked ?: return
        if (run != null && run !== last) return
        asking?.cancel()
        asking = null
        asked = null
        heard = null
        context.unregisterReceiver(ear)
        last.player.volume = 0f
        back()
        val tell = ended
        ended = {}
        tell(taken)
    }

    /** Releases [player]. One that doesn't answer may still be heard, so then nothing else gets sound any more. */
    fun release(player: ExoPlayer) {
        asked?.takeIf { it.player === player }?.let(::end)
        var silent = true
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { if (error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT) silent = false }
        })
        player.release()
        if (silent) loud -= player else if (player in loud) stuck = true
    }

    /** Waits until every player that had sound says that it is silent. The answer comes from the thread that plays, after the change before it. */
    private suspend fun hushed(): Boolean {
        for (player in loud.toList()) {
            val done = CompletableDeferred<Unit>()
            player.createMessage { _, _ -> done.complete(Unit) }.send()
            withTimeoutOrNull(1_000) { done.await() } ?: return false
            loud -= player
        }
        return back()
    }

    private fun take(run: Run): Boolean {
        // The answer to an earlier press on the same film must not end this one, so it goes by the request and not by the film.
        var mine: AudioFocusRequest? = null
        val wanted = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener({ change -> if (change < 0 && focus === mine) end(run, taken = true) }, Handler(Looper.getMainLooper())).build()
        mine = wanted
        if (audio.requestAudioFocus(wanted) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = wanted
        return true
    }

    /** Gives the phone its sound back. False when the phone didn't take it. */
    private fun back(): Boolean {
        val held = focus ?: return true
        if (audio.abandonAudioFocusRequest(held) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = null
        return true
    }

    private companion object {
        /** From the press to the first sound. */
        const val LIMIT = 5_000L
    }
}

/**
 * What a touch on a sound button is for: to end the request that was there when the finger went down, or to ask for sound. The sound can
 * come, go or be given up before the finger leaves, and a press never turns into the other one. [going] is the request there is now, or 0.
 */
@Stable
internal class Meant {
    var going: () -> Int = { 0 }
    private var at: Int? = null

    /** The request to end, or 0 to ask for sound. */
    fun take() = at ?: going()
    fun down() { at = going() }
    fun up() { at = null }
}

/** Put on a sound button, outside of what answers the press. */
@Composable
internal fun rememberMeant(going: () -> Int) = remember { Meant() }.also { it.going = going }

/** Notes for [meant] when a finger goes down. What answers that calls [Meant.take]. Keys and a screen reader give [act] the request of their own press, whatever a finger does meanwhile. */
internal fun Modifier.meant(meant: Meant, on: Boolean = true, act: (Int) -> Unit) = pointerInput(meant) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        meant.down()
        // The press has been answered when the last pass comes.
        try { do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.any { it.pressed }) } finally { meant.up() }
    }
}.then(if (on) Modifier.semantics { onClick { act(meant.going()); true } }.keyed({ meant.going() }, act = act) else Modifier)
