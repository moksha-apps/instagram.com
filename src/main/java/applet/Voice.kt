package applet

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*

/** One film or recording in one player, from when it is loaded until it is replaced, stopped or tried again. Sound is given to this and never to a player. */
class Run internal constructor(internal val player: ExoPlayer)

/**
 * The only place where sound begins. One [Run] at a time has it, because the reader pressed a button for that one.
 * The next one stays silent until the player before it has confirmed its silence and the phone has its sound back.
 */
@Stable
@OptIn(UnstableApi::class)
internal class Voice(context: Context, private val scope: CoroutineScope) {
    private val audio = context.getSystemService(AudioManager::class.java)
    /** What can be heard now. */
    var heard by mutableStateOf<Run?>(null)
        private set
    /** What the reader asked to hear, also while that is being arranged. */
    private var asked: Run? = null
    private var asking: Job? = null
    private var ended: (Boolean) -> Unit = {}
    private var focus: AudioFocusRequest? = null
    /** Players that had sound and have not confirmed yet that they are silent. */
    private val loud = ArrayList<ExoPlayer>()
    /** Tells the reader that what they pressed can't be heard now. */
    var refused: () -> Unit = {}

    private val ear = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) end(taken = true)
        }
    }

    /**
     * Lets [run] be heard once everything else is silent. [granted] is called when it is. [ended] is called when the sound goes again,
     * with true when the phone took it, for another app or because the headphones were pulled out.
     */
    fun give(run: Run, granted: () -> Unit = {}, ended: (Boolean) -> Unit) {
        end()
        asked = run
        this.ended = ended
        asking = scope.launch {
            if (!hushed() || !take(run)) {
                end()
                return@launch refused()
            }
            loud += run.player
            run.player.addListener(ear)
            run.player.setHandleAudioBecomingNoisy(true)
            run.player.volume = 1f
            heard = run
            granted()
        }
    }

    /** Takes the sound away at once, from [run] only when it is given. */
    fun end(run: Run? = null, taken: Boolean = false) {
        val last = asked ?: return
        if (run != null && run !== last) return
        asking?.cancel()
        asking = null
        asked = null
        heard = null
        last.player.removeListener(ear)
        last.player.setHandleAudioBecomingNoisy(false)
        last.player.volume = 0f
        back()
        val tell = ended
        ended = {}
        tell(taken)
    }

    /** Releases [player]. One that doesn't answer may still be heard, so then nothing else gets sound any more. */
    fun release(player: ExoPlayer) {
        asked?.takeIf { it.player === player }?.let(::end)
        var stuck = false
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { if (error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT) stuck = true }
        })
        player.release()
        if (!stuck) loud -= player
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
        val wanted = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener({ change -> if (change < 0 && asked === run) end(taken = true) }, Handler(Looper.getMainLooper())).build()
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
}
