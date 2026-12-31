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
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.flow.first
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
fun asPost(id: String, shots: List<Shot>) = Post(id, "message $id", if (shots[0].video.isEmpty()) "photo" else "video", Author("", "", "", "", false, null, 0, "", null), 0, "", shots,
    0, 0, 0, 0, 0, false, false, false, true, true, true, false, "", false, false, false, false, "", "", null, emptyList(), emptyList(), emptyList(), emptyList(), 0, null)

/** Plays one voice message or song at a time, always with sound, since the reader asked to hear it. It plays only as long as [Voice] lets it be heard. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Stable
class Speaker(playback: () -> Playback) {
    private val playback by lazy(LazyThreadSafetyMode.NONE, playback)
    var id by mutableStateOf("")
        private set
    var playing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var player: ExoPlayer? = null
    private var run: Run? = null
    /** The reader wants to hear it, also while its sound is being arranged. */
    private var wanted by mutableStateOf(false)
    private var closed = false
    /** Which file is loaded. The same one can come at another address. */
    private var file = ""
    /** The button that stops it can be pressed where it is now. */
    internal var seen by mutableStateOf(false)
    /** Where that button is. */
    internal var at by mutableStateOf(Rect.Zero)
    /** A message lies over it. */
    internal val under get() = playback.voice.over?.overlaps(at) == true

    /** [what] plays, or will as soon as it can. A press stops either. */
    fun on(what: String) = id == what && wanted

    /** The request that [what] has, for [Meant]. */
    internal fun request(what: String) = if (on(what)) playback.voice.request(run) else 0

    /** One that [ends] a request does only that, and nothing once that request is over. */
    internal fun press(what: String, url: String, ends: Int) {
        if (ends != 0) return if (ends == request(what)) pause() else Unit
        if (closed || !playback.awake) return
        failed = false
        val now = player
        val same = id == what && file == Images.name(url) && now != null && now.playerError == null
        if (same && wanted) return
        playback.leave()
        val next = now ?: playback.sounds().also { fresh ->
            player = fresh
            fresh.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { pause(); fresh.seekTo(0) } }
                override fun onPlayerError(error: PlaybackException) { pause(); failed = true }
            })
        }
        if (!same) {
            if (id != what) seen = false
            id = what
            file = Images.name(url)
            next.playWhenReady = false
            next.setMediaSource(playback.sound(Uri.parse(url)))
            next.prepare()
        }
        val fresh = Run(next).also { it.button = { at } }
        run = fresh
        wanted = true
        playback.voice.give(fresh, { !closed && run === fresh && playback.awake && seen && !under }, { next.playWhenReady = true }) { if (run === fresh) wanted = false; next.playWhenReady = false }
    }

    /** How far [what] is, from 0 to 1. */
    fun progress(what: String): Float = player?.takeIf { id == what && it.duration > 0 }?.let { (it.currentPosition.toFloat() / it.duration).coerceIn(0f, 1f) } ?: 0f

    fun pause() { run?.let(playback.voice::end) }

    fun stop() {
        pause()
        run = null
        player?.let(playback.voice::release)
        player = null
        id = ""
        playing = false
    }

    /** For good. Another person may be signed in, and what the last one pressed plays no more. */
    fun close() { closed = true; stop() }
}

/** How far [what] is, asked on every frame while it plays. */
@Composable
private fun progress(speaker: Speaker, what: String): State<Float> {
    val now = remember(what) { mutableFloatStateOf(speaker.progress(what)) }
    val on = speaker.id == what && speaker.playing
    LaunchedEffect(what, on, speaker.id) { now.floatValue = speaker.progress(what); while (on) withFrameNanos { now.floatValue = speaker.progress(what) } }
    return now
}

/**
 * Put on the button that stops [what]. The sound ends when a message covers the button, when less than half of it can still be pressed, or when it is gone, since
 * nothing would be left to stop it with. A bar covers everything above [under]. A page that builds the button again elsewhere sees to its
 * end itself and says so with [moves].
 */
@Composable
fun Modifier.heard(speaker: Speaker, what: String, under: Int = 0, moves: Boolean = false): Modifier {
    if (speaker.id != what) return this
    LaunchedEffect(speaker, what) { snapshotFlow { speaker.under && speaker.on(what) }.collect { if (it) speaker.pause() } }
    if (!moves) DisposableEffect(speaker, what) { onDispose { if (speaker.on(what)) speaker.pause() } }
    return onGloballyPositioned {
        val part = it.boundsInWindow()
        val seen = part.width >= it.size.width / 2f && part.bottom - maxOf(part.top, under.toFloat()) >= it.size.height / 2f
        speaker.at = part
        speaker.seen = seen
        if (!seen && speaker.on(what)) speaker.pause()
    }
}

@Composable
fun SpokenRow(speaker: Speaker, id: String, spoken: Spoken, ink: Color, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val on = speaker.on(id)
    val meant = rememberMeant { speaker.request(id) }
    val press = { ends: Int -> speaker.press(id, spoken.url, ends) }
    val far = progress(speaker, id)
    Tap(if (on) Icons.Pause else Icons.Play, if (on) "Pause voice message" else "Play voice message, ${length(spoken.ms / 1_000.0)}", Modifier.heard(speaker, id).meant(meant, act = press), tint = ink, size = 22.dp) { press(meant.take()) }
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
    val on = speaker.on(id)
    val meant = rememberMeant { speaker.request(id) }
    val press = { ends: Int -> speaker.press(id, song.url, ends) }
    val far = progress(speaker, id)
    val ring = colors.action
    Picture(song.cover, 144, Modifier.size(48.dp), Control)
    Column(Modifier.weight(1f).padding(start = 12.dp)) {
        Label(song.title, size = 15, color = colors.strong, weight = FontWeight.Bold, lines = 1)
        Label(if (speaker.failed && speaker.id == id) "Couldn’t play it" else song.by, size = 13, color = colors.quiet, lines = 1)
    }
    if (song.url.isNotEmpty()) Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(40.dp)) { if (far.value > 0f) drawArc(ring, -90f, 360f * far.value, false, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) }
        Tap(if (on) Icons.Pause else Icons.Play, if (on) "Pause ${song.title}" else "Play a part of ${song.title}", Modifier.heard(speaker, id).meant(meant, act = press), size = 20.dp) { press(meant.take()) }
    }
}

/** A sticker or GIF that moves. The still picture stands in until it does, and on phones that cannot. */
@Composable
fun MovingPicture(url: String, width: Int, modifier: Modifier, shape: Shape, label: String) {
    val images = LocalImages.current
    var moving by remember(url) { mutableStateOf<Drawable?>(null) }
    val away = LocalAway.current
    if (Build.VERSION.SDK_INT >= 28 && ValueAnimator.areAnimatorsEnabled()) LaunchedEffect(url, width, images.round, images.shortage) {
        // Out of sight it loads nothing, and gives its frames back when memory runs short.
        if (away.value) moving = null
        while (moving == null) {
            snapshotFlow { away.value }.first { !it }
            moving = away.near { images.moving(url, width) }
            if (!away.value) break
        }
    }
    Box(modifier.clip(shape).semantics { contentDescription = label }) {
        val now = moving
        if (now == null) Picture(url, width, Modifier.fillMaxSize(), back = Color.Transparent, fit = true)
        else AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, Modifier.fillMaxSize(), onRelease = { it.setImageDrawable(null) }) { view ->
            if (view.drawable !== now) view.setImageDrawable(now)
        }
        if (now != null) DisposableEffect(now, away.value) { if (Build.VERSION.SDK_INT >= 28 && !away.value) (now as? AnimatedImageDrawable)?.start(); onDispose { if (Build.VERSION.SDK_INT >= 28) (now as? AnimatedImageDrawable)?.stop() } }
    }
}

@RequiresApi(28)
fun moving(bytes: ByteArray, width: Int): Drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
    val scale = width.toFloat() / info.size.width
    if (scale < 1f) decoder.setTargetSize(width, (info.size.height * scale).toInt().coerceAtLeast(1))
}
