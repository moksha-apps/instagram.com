package applet

import android.animation.ValueAnimator
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.nio.ByteBuffer
import org.json.JSONObject

/** Words that were spoken. [wave] is how loud each part is, up to 100, and empty when Instagram does not say. */
@Immutable
class Spoken(val url: String, val ms: Long, val wave: List<Int>) {
    constructor(json: JSONObject) : this(json.optString("u"), json.optLong("ms"), json.optJSONArray("wave")?.let { all -> List(all.length()) { all.optInt(it) } }.orEmpty())
}

/** A sticker or a GIF. */
@Immutable
class Moving(json: JSONObject) {
    val url: String = json.optString("u")
    val alt: String = json.optString("alt")
    val sticker = json.optBoolean("sticker")
    val ratio = json.optInt("w").toFloat().let { w -> json.optInt("h").let { h -> if (w > 0 && h > 0) (w / h).coerceIn(.4f, 2.5f) else 1f } }
}

@Immutable
class Song(json: JSONObject) {
    val title: String = json.optString("title")
    val by: String = json.optString("by")
    val cover: String = json.optString("cover")
    val url: String = json.optString("u")
}

/** The photos and videos of one message. A small [Pic] of each is enough for the chat. */
fun shots(json: JSONObject): List<Shot> = json.optJSONArray("shots").items { one ->
    val wide = one.optInt("w"); val high = one.optInt("h")
    val small = one.optString("u"); val full = one.optString("full")
    Shot(one.optString("id"), wide, high, "", listOfNotNull(Pic(full, maxOf(wide * 2, 2_048), maxOf(high * 2, 2_048)).takeIf { full.isNotEmpty() }, Pic(small, wide, high).takeIf { small.isNotEmpty() }),
        one.optString("video"), 0.0, false, emptyList())
}

/** The same as a post, for the page that shows photos and videos large. */
fun asPost(id: String, shots: List<Shot>) = Post(id, "message $id", if (shots[0].video.isEmpty()) "photo" else "video", Author("", "", "", "", false, false, 0, "", null), 0, "", shots,
    0, 0, 0, 0, 0, false, false, false, true, true, true, false, "", false, false, false, false, "", "", null, emptyList(), emptyList(), emptyList(), emptyList(), 0, null)

/** Plays one voice message or song at a time, always with sound, since the reader asked to hear it. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Stable
class Speaker(private val playback: Playback) {
    var id by mutableStateOf("")
        private set
    var playing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var player: ExoPlayer? = null

    fun press(what: String, url: String) {
        failed = false
        if (id == what && player?.playerError == null) {
            val now = player ?: return
            if (now.playbackState == Player.STATE_ENDED) now.seekTo(0)
            if (!now.isPlaying) playback.stop()
            now.playWhenReady = !now.playWhenReady || now.playbackState == Player.STATE_ENDED
            return
        }
        playback.stop()
        val next = player ?: playback.sounds().also { fresh ->
            player = fresh
            fresh.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { fresh.playWhenReady = false; fresh.seekTo(0) } }
                override fun onPlayerError(error: PlaybackException) { failed = true }
            })
        }
        id = what
        next.setMediaSource(playback.sound(Uri.parse(url)))
        next.prepare()
        next.playWhenReady = true
    }

    /** How far [what] is, from 0 to 1. */
    fun progress(what: String): Float = player?.takeIf { id == what && it.duration > 0 }?.let { (it.currentPosition.toFloat() / it.duration).coerceIn(0f, 1f) } ?: 0f

    fun pause() { player?.playWhenReady = false }

    fun stop() { player?.release(); player = null; id = ""; playing = false }
}

/** How far [what] is, asked on every frame while it plays. */
@Composable
private fun progress(speaker: Speaker, what: String): State<Float> {
    val now = remember(what) { mutableFloatStateOf(speaker.progress(what)) }
    val on = speaker.id == what && speaker.playing
    LaunchedEffect(what, on, speaker.id) { now.floatValue = speaker.progress(what); while (on) withFrameNanos { now.floatValue = speaker.progress(what) } }
    return now
}

@Composable
fun SpokenRow(speaker: Speaker, id: String, spoken: Spoken, ink: Color, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val on = speaker.id == id && speaker.playing
    val far = progress(speaker, id)
    Tap(if (on) Icons.Pause else Icons.Play, if (on) "Pause voice message" else "Play voice message, ${length(spoken.ms / 1_000.0)}", tint = ink, size = 22.dp) { speaker.press(id, spoken.url) }
    // Without levels the bars are all alike, which reads as a line of time.
    val wave = spoken.wave.ifEmpty { List(28) { 24 } }
    Canvas(Modifier.weight(1f).height(28.dp)) {
        val step = size.width / wave.size
        wave.forEachIndexed { at, level ->
            val high = (size.height * level / 100f).coerceAtLeast(3.dp.toPx())
            drawRoundRect(ink.copy(alpha = if ((at + .5f) / wave.size <= far.value) 1f else .4f), Offset(at * step, (size.height - high) / 2), Size((step * .6f).coerceAtLeast(2f), high), CornerRadius(step))
        }
    }
    val left by remember(spoken, id) { derivedStateOf { (spoken.ms * if (far.value > 0f) far.value else 1f).toLong() / 1_000 } }
    Label(if (speaker.failed && speaker.id == id) "Try again" else length(left.toDouble()), Modifier.padding(start = 8.dp, end = 12.dp), 13, ink)
}

@Composable
fun SongRow(speaker: Speaker, id: String, song: Song, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val on = speaker.id == id && speaker.playing
    val far = progress(speaker, id)
    val ring = colors.action
    Picture(song.cover, 144, Modifier.size(48.dp), RoundedCornerShape(8.dp))
    Column(Modifier.weight(1f).padding(start = 12.dp)) {
        Label(song.title, size = 15, color = colors.strong, weight = FontWeight.Bold, lines = 1)
        Label(if (speaker.failed && speaker.id == id) "Couldn’t play it" else song.by, size = 13, color = colors.quiet, lines = 1)
    }
    if (song.url.isNotEmpty()) Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(40.dp)) { if (far.value > 0f) drawArc(ring, -90f, 360f * far.value, false, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) }
        Tap(if (on) Icons.Pause else Icons.Play, if (on) "Pause ${song.title}" else "Play a part of ${song.title}", size = 20.dp) { speaker.press(id, song.url) }
    }
}

/** A sticker or GIF that moves. The still picture stands in until it does, and on phones that cannot. */
@Composable
fun MovingPicture(url: String, width: Int, modifier: Modifier, shape: Shape, label: String) {
    val images = LocalImages.current
    var moving by remember(url) { mutableStateOf<Drawable?>(null) }
    if (Build.VERSION.SDK_INT >= 28 && ValueAnimator.areAnimatorsEnabled()) LaunchedEffect(url, width, images.round) { if (moving == null) moving = images.moving(url, width) }
    Box(modifier.clip(shape).semantics { contentDescription = label }) {
        val now = moving
        if (now == null) Picture(url, width, Modifier.fillMaxSize(), back = Color.Transparent, fit = true)
        else AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, Modifier.fillMaxSize(), onRelease = { it.setImageDrawable(null) }) { view ->
            if (view.drawable !== now) { view.setImageDrawable(now); if (Build.VERSION.SDK_INT >= 28) (now as? AnimatedImageDrawable)?.start() }
        }
        if (now != null) DisposableEffect(now) { onDispose { if (Build.VERSION.SDK_INT >= 28) (now as? AnimatedImageDrawable)?.stop() } }
    }
}

@RequiresApi(28)
fun moving(bytes: ByteArray, width: Int): Drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
    val scale = width.toFloat() / info.size.width
    if (scale < 1f) decoder.setTargetSize(width, (info.size.height * scale).toInt().coerceAtLeast(1))
}

/** A few frames of a short film, shown one after another. A whole wall of them would need more film players than a phone has. */
@Composable
fun Flicker(url: String, width: Int, modifier: Modifier, label: String) {
    val images = LocalImages.current
    var frames by remember(url) { mutableStateOf(images.frames(url)) }
    var at by remember(url) { mutableIntStateOf(0) }
    LaunchedEffect(url, images.round) { if (frames.isEmpty()) frames = images.frames(url, width) }
    if (ValueAnimator.areAnimatorsEnabled()) LaunchedEffect(frames) { while (frames.size > 1) { kotlinx.coroutines.delay(180); at = (at + 1) % frames.size } }
    Canvas(modifier.background(colors.field).semantics { contentDescription = label }) { frames.getOrNull(at)?.let { place(it, 1f, false) } }
}

@Composable
fun FilmMark(modifier: Modifier = Modifier) = Icon(Icons.Play, Color.White, modifier.background(Plate.copy(.72f), RoundedCornerShape(4.dp)).padding(10.dp), 22.dp, "Video")
