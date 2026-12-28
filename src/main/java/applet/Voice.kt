package applet

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.sqrt
import kotlinx.coroutines.delay

/**
 * Records one voice message with the phone's microphone, which listens only between [begin] and [end].
 * The recording stays on the phone until it is sent, and [drop] deletes it.
 */
@Stable
class Recorder(private val context: Context) {
    private var machine: MediaRecorder? = null
    private var room: File? = null
    private var from = 0L
    var on by mutableStateOf(false)
        private set
    var ms by mutableLongStateOf(0L)
        private set
    /** One level for every tenth of a second, up to 100. */
    val levels = mutableStateListOf<Int>()
    /** What was recorded, once it ended. */
    var spoken by mutableStateOf<Spoken?>(null)
        private set
    val active get() = on || spoken != null

    fun begin(): Boolean {
        drop()
        val place = Export(context).room()
        val next = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioChannels(1)
            next.setAudioSamplingRate(44_100)
            next.setAudioEncodingBitRate(64_000)
            next.setMaxDuration(LONGEST.toInt())
            next.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) end() }
            next.setOutputFile(File(place, "voice.m4a").path)
            next.prepare()
            next.start()
            machine = next
            room = place
            from = SystemClock.elapsedRealtime()
            on = true
            true
        } catch (_: Exception) { next.release(); place.deleteRecursively(); false }
    }

    /** Follows the microphone until the recording ends, by itself after a minute. */
    suspend fun listen() {
        while (on) {
            delay(100)
            val now = machine ?: return
            ms = SystemClock.elapsedRealtime() - from
            levels += (sqrt(now.maxAmplitude / 32_767f) * 100).toInt().coerceIn(4, 100)
            if (ms >= LONGEST) end()
        }
    }

    fun end() {
        val now = machine ?: return
        machine = null
        on = false
        ms = SystemClock.elapsedRealtime() - from
        // A recording that is stopped at once holds nothing, and the phone then throws.
        val whole = runCatching { now.stop() }.isSuccess && ms >= SHORTEST
        now.release()
        val file = room?.let { File(it, "voice.m4a") }
        if (!whole || file == null) return drop()
        val step = maxOf(1f, levels.size / 40f)
        spoken = Spoken(Uri.fromFile(file).toString(), ms, List(minOf(40, levels.size)) { at -> levels.subList((at * step).toInt(), ((at + 1) * step).toInt().coerceIn((at * step).toInt() + 1, levels.size)).maxOrNull() ?: 4 })
    }

    fun drop() {
        machine?.let { runCatching { it.stop() }; it.release() }
        room?.deleteRecursively()
        clear()
    }

    /** Hands the recording over, for whoever sends it to delete. */
    fun take(): Pair<Spoken, File>? {
        val what = spoken ?: return null
        val where = room ?: return null
        clear()
        return what to where
    }

    private fun clear() { machine = null; room = null; on = false; ms = 0; levels.clear(); spoken = null }

    private companion object {
        const val LONGEST = 60_000L
        const val SHORTEST = 700L
    }
}

/** Takes the place of the message box while something is recorded, and until it is sent or thrown away. */
@Composable
fun VoiceBar(speaker: Speaker, recorder: Recorder, send: () -> Unit) = Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Tap(Icons.Trash, "Throw the recording away", tint = colors.danger) { speaker.stop(); recorder.drop() }
    Box(Modifier.weight(1f).clip(Control).background(colors.action).height(44.dp), Alignment.CenterStart) {
        val spoken = recorder.spoken
        if (spoken != null) SpokenRow(speaker, spoken.url, spoken, colors.onAction)
        else Row(Modifier.padding(start = 14.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Spacer(Modifier.size(9.dp).background(colors.toastAction, CircleShape))
            Label(length(recorder.ms / 1_000.0), size = 14, color = colors.onAction, weight = FontWeight.Bold)
            Label("Recording", size = 14, color = colors.onAction, lines = 1)
            val ink = colors.onAction
            Canvas(Modifier.weight(1f).height(26.dp)) {
                val step = 5.dp.toPx()
                val seen = recorder.levels.takeLast((size.width / step).toInt())
                seen.forEachIndexed { at, level ->
                    val high = (size.height * level / 100f).coerceAtLeast(3.dp.toPx())
                    drawRoundRect(ink.copy(.7f), Offset(at * step, (size.height - high) / 2), Size(step * .5f, high), CornerRadius(step))
                }
            }
        }
    }
    if (recorder.on) Tap(Icons.Pause, "Stop recording", tint = colors.action) { recorder.end() }
    Tap(Icons.Plane, "Send voice message", tint = colors.action) { recorder.end(); if (recorder.spoken != null) send() }
}
