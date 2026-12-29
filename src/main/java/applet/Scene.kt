package applet

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import kotlinx.coroutines.delay

/** A video of the reader's own, playing only the part that will be shared and cut the way it will be cut. A tap stops it.
 * It plays without sound until the reader turns that on, which says nothing about whether the shared video has sound. */
@OptIn(UnstableApi::class)
@Composable
fun BoxScope.Scene(app: App, item: Item, ratio: Float, still: Boolean) {
    var broken by remember { mutableStateOf(false) }
    var drawn by remember { mutableStateOf(false) }
    var stopped by remember { mutableStateOf(false) }
    /** The video has a sound track. */
    var voiced by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    val here = LocalFront.current && app.fronted
    val front = here && app.sheet == null && app.question == null
    val awake by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(item) {
        val made = app.playback.local(item.uri) { broken = true }
        made.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { drawn = true }
            override fun onTracksChanged(tracks: Tracks) { voiced = tracks.containsType(C.TRACK_TYPE_AUDIO) }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (!playWhenReady && reason in Playback.TAKEN) stopped = true }
        })
        player = made
        onDispose { player = null; made.release() }
    }
    val now = player
    val point = if (item.scrub >= 0) item.scrub else if (still) (if (item.cover >= 0) item.cover else item.from) else -1
    LaunchedEffect(now, point) {
        if (now == null || point < 0) return@LaunchedEffect
        now.setSeekParameters(if (item.scrub >= 0) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
        now.seekTo(point)
    }
    LaunchedEffect(here) { if (!here) heard = false }
    val loud = heard && here && item.sound
    LaunchedEffect(now, loud) { if (now != null) app.playback.voice(now, loud) }
    LaunchedEffect(now, stopped, front, awake, point >= 0) {
        if (now == null) return@LaunchedEffect
        now.playWhenReady = !stopped && front && point < 0 && awake.isAtLeast(Lifecycle.State.RESUMED)
        if (now.playWhenReady) while (true) {
            if (now.currentPosition >= item.until || now.currentPosition < item.from - 250) { now.setSeekParameters(SeekParameters.EXACT); now.seekTo(item.from); delay(300) }
            delay(40)
        }
    }
    val touch = remember(item) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().clipToBounds().framing(item, ratio, 1f) { touch.value = it }.pointerInput(Unit) { detectTapGestures { stopped = !stopped } }
        .semantics { contentDescription = "Preview"; onClick(if (stopped) "Play" else "Pause") { stopped = !stopped; true } }) {
        if (now != null) AndroidView({ context -> TextureView(context).apply { isOpaque = false; now.setVideoTextureView(this) } }, Modifier.fillMaxSize(), onRelease = { now.clearVideoTextureView(it) }) { view ->
            // The film arrives the right way up and stretched over the whole view. This puts it where the frame has it.
            val change = item.matrix(1, 1, ratio, 1f)
            fun shape() {
                if (view.width == 0) return
                view.setTransform(android.graphics.Matrix().apply { setScale(1f / view.width, 1f / view.height); postConcat(change); postScale(view.width.toFloat(), view.width.toFloat()) })
            }
            shape()
            view.addOnLayoutChangeListener(object : android.view.View.OnLayoutChangeListener {
                override fun onLayoutChange(v: android.view.View?, a: Int, b: Int, c: Int, d: Int, e: Int, f: Int, g: Int, h: Int) { view.removeOnLayoutChangeListener(this); shape() }
            })
        }
        if (!drawn) Spacer(Modifier.fillMaxSize().drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.thumb, item, ratio, size.width, 0) } })
        if (touch.value) Spacer(Modifier.fillMaxSize().drawBehind { thirds() })
        if (broken) Label("This video can’t be shown here, but it can still be shared.", Modifier.align(Alignment.Center).padding(24.dp), 15, Color.White)
        else if (stopped) Icon(Icons.Play, Color.White, Modifier.align(Alignment.Center), 56.dp)
    }
    if (item.sound && voiced && !still && !broken) Box(Modifier.align(Alignment.BottomEnd).size(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { heard = !heard }, Alignment.Center) {
        Icon(if (heard) Icons.SoundOn else Icons.SoundOff, OnPlate, Modifier.background(Plate, Control).padding(6.dp), 16.dp, if (heard) "Turn sound off" else "Turn sound on")
    }
}
