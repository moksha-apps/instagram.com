package applet

import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*

/** What keeps a film from moving while it is on screen: a finger on it, something over it, or a window without the reader's attention. */
internal enum class Hold { FINGER, PANEL, WINDOW }

/**
 * Plays one film at a time and keeps a second one ready, so the next clip starts at once.
 *
 * Every page with films has its own [Viewer]. The one whose page came to the front last has the screen, and what the others ask
 * for changes nothing. Films start without sound. A press on the sound button gives it to that one [Run], and it is forgotten when
 * the film stops, another one takes its place, something covers it or its page is left.
 */
@Stable
@OptIn(UnstableApi::class)
class Playback(private val context: Context, private val scope: CoroutineScope) {
    /** One player and the film it holds. */
    @Stable
    inner class Slot {
        var id by mutableStateOf("")
            internal set
        /** The first frame is drawn, so the still picture can go. */
        var drawn by mutableStateOf(false)
            internal set
        var waiting by mutableStateOf(false)
            internal set
        var failed by mutableStateOf(false)
            internal set
        /** The film as it plays now. Null when nothing is loaded or it broke off. */
        internal var run by mutableStateOf<Run?>(null)
            private set
        internal var size = 0 to 0
        private var tries = 0
        internal var view: TextureView? = null
        /** How long the film was to play, with a place to be drawn in, and drew nothing. */
        private var blind = 0L
        private var preparedAt = 0L
        private var bufferingAt = 0L
        private var watch: Job? = null
        internal var crop = true
        internal val player: ExoPlayer = silent(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 15_000, 400, 1_000).setTargetBufferBytes(8 shl 20).build()).apply {
                repeatMode = Player.REPEAT_MODE_ONE
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredTextLanguage(java.util.Locale.getDefault().toLanguageTag())
                    .setSelectUndeterminedTextLanguage(true)
                    .build()
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        if (view?.isAvailable == true) {
                            if (!drawn && preparedAt != 0L) Journey.mark("firstVideoFrame", preparedAt)
                            drawn = true
                            watch?.cancel()
                        }
                    }
                    override fun onVideoSizeChanged(videoSize: VideoSize) { size = videoSize.width to videoSize.height; shape() }
                    override fun onPlaybackStateChanged(state: Int) {
                        waiting = state == Player.STATE_BUFFERING
                        if (waiting && drawn) bufferingAt = android.os.SystemClock.elapsedRealtime()
                        if (!waiting && bufferingAt != 0L) {
                            Journey.mark(if (state == Player.STATE_READY) "rebuffer" else "bufferStopped", bufferingAt)
                            bufferingAt = 0L
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        Journey.mark(if (error.errorCode in DECODER) "decoderError" else "mediaError")
                        // The phone's own decoders are few and can be taken back or break. The film then goes on
                        // where it was, the second time with the slower decoder that needs no hardware.
                        if (error.errorCode in DECODER && tries++ < 2) { if (tries == 2) soft = true; begin(); prepare() } else { silence(); failed = true }
                    }
                })
            }

        private fun silence() { run?.let(voice::end); run = null }

        /** Lets the film play or holds it. One that plays and never draws anything, though its sound may run, counts as failed after a while. */
        internal fun go(on: Boolean) {
            player.playWhenReady = on
            watch?.cancel()
            if (!on || drawn || failed) return
            watch = scope.launch {
                while (blind < BLIND) { delay(500); if (view != null) blind += 500 }
                if (drawn || failed) return@launch
                silence()
                player.stop()
                waiting = false
                failed = true
            }
        }

        /** What was given to the film before is not meant for this one. */
        private fun begin() { silence(); run = Run(player) }

        internal fun load(film: String, url: String, keep: Boolean) {
            if (id.isNotEmpty()) places[id] = player.currentPosition
            id = film
            preparedAt = android.os.SystemClock.elapsedRealtime()
            bufferingAt = 0L
            drawn = false
            failed = false
            tries = 0
            blind = 0
            size = 0 to 0
            begin()
            go(false)
            player.setMediaSource(ProgressiveMediaSource.Factory(if (keep) stored else direct).createMediaSource(MediaItem.fromUri(url)), places[film] ?: 0L)
            player.prepare()
        }

        internal fun resume() { failed = false; tries = 0; blind = 0; begin(); player.prepare(); go(player.playWhenReady) }

        internal fun clear() {
            if (id.isEmpty()) return
            silence()
            places[id] = player.currentPosition
            go(false)
            player.stop()
            player.clearMediaItems()
            id = ""
            drawn = false
            waiting = false
            failed = false
        }

        /** The film fills its frame and is cut at the edges, or is shown whole. */
        internal fun shape() {
            val view = view ?: return
            val (width, height) = size
            if (width == 0 || height == 0 || view.width == 0 || view.height == 0) return
            val across = view.width.toFloat() / width
            val down = view.height.toFloat() / height
            val scale = if (crop) maxOf(across, down) else minOf(across, down)
            view.setTransform(Matrix().apply { setScale(width * scale / view.width, height * scale / view.height, view.width / 2f, view.height / 2f) })
        }
    }

    companion object {
        /** A slow line still gets its film within this, or breaks off by itself. */
        private const val BLIND = 20_000L
        private val DECODER = PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED

        /** The phone's decoders, with those that need no special hardware first when it is [soft]. */
        fun decoders(soft: Boolean) = MediaCodecSelector { type, secure, tunnel ->
            MediaCodecUtil.getDecoderInfos(type, secure, tunnel).let { found -> if (soft) found.sortedBy { it.hardwareAccelerated } else found }
        }
    }

    /** The phone's own decoder kept failing, so films use the other one from now on. */
    @Volatile private var soft = false
    private fun builder() = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true).setMediaCodecSelector { type, secure, tunnel ->
        decoders(soft).getDecoderInfos(type, secure, tunnel)
    })

    /** A player that is silent and takes nothing from other apps. Only [voice] gives it sound. */
    private fun silent(load: DefaultLoadControl = DefaultLoadControl(), speech: Boolean = false): ExoPlayer = builder().setLoadControl(load).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(if (speech) C.AUDIO_CONTENT_TYPE_SPEECH else C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
        volume = 0f
    }

    /** The connection is back, so a film that broke off goes on where it was. */
    fun again() { for (slot in slots) if (slot.failed) slot.resume() }

    /** A player for sound alone, silent like the others until [voice] gives it to what it plays. Whoever asks for it hands it to [Voice.release]. */
    internal fun sounds(): ExoPlayer = silent(speech = true)

    /** Sound from Instagram, or from a file this applet recorded. It may be private, so it is never stored. */
    fun sound(uri: Uri): androidx.media3.exoplayer.source.MediaSource =
        ProgressiveMediaSource.Factory(if (uri.scheme == "file") androidx.media3.datasource.FileDataSource.Factory() else direct).createMediaSource(MediaItem.fromUri(uri))

    private val places = HashMap<String, Long>()
    private var slots by mutableStateOf(emptyList<Slot>())
    private val direct = DataSource.Factory { Guarded(DefaultHttpDataSource.Factory().setConnectTimeoutMs(8_000).setReadTimeoutMs(12_000).createDataSource()) }
    private val shelf by lazy { Drawer(File(context.cacheDir, "clips")) }
    private val books by lazy { StandaloneDatabaseProvider(context) }
    private var cache: SimpleCache? = null
    /** Films of posts are kept for a while. The players ask for this from a thread of their own, so opening the store holds up no frame. */
    private val stored = DataSource.Factory {
        val kept = synchronized(this) { cache ?: SimpleCache(shelf.folder, LeastRecentlyUsedCacheEvictor(VIDEO_CACHE_MIB.toLong() shl 20), books).also { cache = it } }
        CacheDataSource.Factory().setCache(kept).setUpstreamDataSourceFactory(direct)
            .setCacheKeyFactory { spec -> spec.uri.path.orEmpty() }.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()
    }

    internal val voice = Voice(context, scope)

    /** The film on screen. */
    private var current by mutableStateOf("")
    /** The reader stopped it, or the phone took its sound. */
    private var stopped by mutableStateOf(false)
    private var viewer by mutableStateOf<Viewer?>(null)
    /** Goes up when another person may be signed in. Viewers from before that have no say any more. */
    internal var era by mutableIntStateOf(0)
        private set
    private val holds = java.util.EnumSet.noneOf(Hold::class.java)
    /** The activity has the reader's attention. Nothing starts without it, also not what was asked for a moment before. */
    var awake: Boolean
        get() = Hold.WINDOW !in holds
        set(on) = hold(Hold.WINDOW, !on)
    /** The film the reader had stopped when everything stopped. */
    private var rested = ""

    /** A panel, a question or comments lie over the page. */
    fun veil(on: Boolean) = hold(Hold.PANEL, on)

    /** Something small lies over the page. What plays goes on, without sound. */
    fun hush() = silence()

    /** The film that the reader stopped while it could be heard, and what the phone played it on. Going on with that film brings its sound back. Whatever else ends sound ends this too. */
    private var paused: Pair<Run, Set<Int>>? = null

    /** Ends the sound, from [run] only when it is given, and with it the way back to it. */
    private fun silence(run: Run? = null) {
        if (run == null || paused?.first === run) paused = null
        voice.end(run)
    }

    private fun hold(by: Hold, on: Boolean) {
        if (on) holds += by else holds -= by
        // What covers a film ends its sound. A finger only holds it still.
        if (on && by != Hold.FINGER) {
            viewer?.forgetSequenceSound()
            silence()
        }
        drive()
    }

    private fun drive() { slot(current)?.go(viewer != null && !stopped && holds.isEmpty()) }

    private fun slot(id: String): Slot? = slots.find { it.id == id }

    /** The way one page plays its films. Whatever it asks for does nothing while another page has the screen. Make it with [rememberViewer]. */
    @Stable
    inner class Viewer internal constructor() {
        private val term = era
        private val has get() = viewer === this && term == era

        /** The film of this page that has the screen. */
        val film get() = if (has) current else ""
        /** That film as it plays now, or null when there is none that can be heard. */
        val run get() = if (has) own ?: slot(current)?.run else null
        /** The video on the phone that this page plays. */
        var own by mutableStateOf<Run?>(null)
            private set
        val stopped get() = has && this@Playback.stopped
        val loud get() = run.let { it != null && it === voice.heard }
        /** Its sound was asked for and is on its way. */
        val pending get() = !loud && run.let { it != null && it === voice.asked }
        /** Where the pictures of each post are drawn, from the top of its row. Only this page's rows, since another page can draw the same post higher. */
        internal val frames = mutableStateMapOf<String, IntRange>()
        /** The button that turns the sound off again. Without one nothing is heard. */
        internal var grip by mutableStateOf<Grip?>(null)
        /** Whether the bars of the page leave the button of the film on screen free. */
        internal var free: () -> Boolean = { true }
        /** The reader can press the button of [run] now, and it stands still. */
        internal fun held(run: Run) = has && run === this.run && awake && Hold.PANEL !in holds && grip?.let { it.run === run && it.ready && voice.over?.overlaps(it.at) != true } == true && free()
        internal fun mute(run: Run) = silence(run)

        fun slot(id: String): Slot? = if (has) this@Playback.slot(id) else null

        /** From 0 to 1. Read it while drawing. */
        fun progress(id: String): Float = slot(id)?.player?.let { if (it.duration > 0) (it.currentPosition.toFloat() / it.duration).coerceIn(0f, 1f) else 0f } ?: 0f

        fun seek(id: String, to: Float) { slot(id)?.player?.let { if (it.duration > 0) it.seekTo((it.duration * to).toLong()) } }

        /** From the start again, also when it was left halfway before. */
        fun rewind(id: String) { if (has) { places.remove(id); slot(id)?.player?.seekTo(0) } }

        fun ended(id: String, limit: Long): Boolean = slot(id)?.player?.let { it.duration > 0 && it.currentPosition >= minOf(it.duration, limit) - 80 } ?: false

        /** The page is in front. Whatever could be heard on another one ends. */
        fun take() {
            if (term != era || viewer === this) return
            viewer?.forgetSequenceSound()
            silence()
            holds -= Hold.FINGER
            viewer = this
        }

        /** Loads a film without playing it. It never takes the player of the one on screen. Only what is not private or short-lived may be asked to [keep]. */
        fun prepare(id: String, url: String, keep: Boolean = false) { if (has) load(id, url, keep) }

        fun play(id: String, url: String, keep: Boolean = false) {
            if (!has || id == current && slot(id)?.failed == false) return
            silence()
            slot(current)?.go(false)
            slot(id)?.takeIf { it.failed }?.clear()
            // The film before keeps its player, and with it its last picture, until this one draws.
            load(id, url, keep)
            current = ""
            val next = slot(id) ?: return
            current = id
            next.player.setPlaybackSpeed(1f)
            this@Playback.stopped = id == rested
            rested = ""
            holds -= Hold.FINGER
            drive()
        }

        /** Holds the film still for a touch. */
        fun hold(on: Boolean) { if (has) hold(Hold.FINGER, on) }

        /** The reader stops the film, or goes on with it, and then hears it again when they did before. Not when the headphones it played on are gone. */
        fun pause(on: Boolean) {
            if (!has) return
            val run = run
            if (on) {
                val heard = loud || pending
                silence()
                if (run != null && heard) paused = run to voice.outputs()
            } else paused?.let { (last, on) -> if (last === run && awake && Hold.PANEL !in holds && voice.outputs().containsAll(on)) return sound(last) else silence() }
            this@Playback.stopped = on
            drive()
        }

        // Scoped to this viewer. Never reuse an audio choice on another output or after focus loss.
        private var sequenceOutputs: Set<Int>? = null
        internal fun forgetSequenceSound() { sequenceOutputs = null }

        internal fun continueSequence(run: Run) {
            val outputs = sequenceOutputs ?: return
            if (!held(run) || loud || pending || stopped) return
            if (voice.outputs() != outputs) return forgetSequenceSound()
            sound(run)
        }

        /** The request that [run] has, for [Meant]. */
        internal fun request(run: Run?) = voice.request(run)

        /**
         * Only an explicit press can enable sound for this film or its viewer sequence. A press that began on another film does
         * nothing. One that [ends] a request does only that, and nothing once that request is over.
         */
        internal fun press(run: Run, ends: Int, pressed: () -> Unit, sequence: Boolean = false) {
            if (ends != 0) return if (ends == voice.request(run)) { forgetSequenceSound(); pressed(); silence() } else Unit
            pressed()
            if (!has || run !== this.run || !awake || Hold.PANEL in holds || loud || pending) return
            if (sequence) sequenceOutputs = voice.outputs()
            sound(run)
        }

        /** Ask for focus again, including when continuing an explicitly enabled sequence. */
        private fun sound(run: Run) {
            paused = null
            voice.give(run, { held(run) }) { taken ->
                if (!taken) return@give
                forgetSequenceSound()
                if (run === own) lost() else if (run === this.run) { this@Playback.stopped = true; drive() }
            }
            this@Playback.stopped = false
            drive()
        }

        fun hush() { if (has) silence() }

        fun speed(rate: Float) { if (has) slot(current)?.player?.setPlaybackSpeed(rate) }

        /** Nothing plays, and the film decoders are free for others. */
        fun stop() { if (has) this@Playback.stop() }

        /** The page went from sight. It is silent at once, and stops a moment later unless it comes back, since another page may only pass over it. */
        suspend fun left() {
            if (!has) return
            forgetSequenceSound()
            silence()
            hold(false)
            delay(200)
            stop()
        }

        private var lost: () -> Unit = {}

        /** Plays a video on the phone in a player of its own. Films of posts stop, since the phone has few decoders. [lost] is called when the phone took its sound. */
        fun local(uri: Uri, failed: () -> Unit, lost: () -> Unit): ExoPlayer {
            this@Playback.stop()
            this.lost = lost
            return silent().apply {
                var tries = 0
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        own?.let(voice::end)
                        val more = error.errorCode in DECODER && tries++ < 2
                        own = if (more) Run(this@apply) else null
                        if (more) { if (tries == 2) soft = true; prepare() } else failed()
                    }
                })
                repeatMode = Player.REPEAT_MODE_ONE
                own = Run(this)
                setMediaItem(MediaItem.fromUri(uri))
                prepare()
            }
        }

        /** Puts away the player that [local] gave. */
        fun drop(player: ExoPlayer) {
            own = null
            lost = {}
            voice.release(player)
        }

        /** The page is gone. */
        fun leave() { if (has) { this@Playback.stop(); viewer = null } }
    }

    private fun load(id: String, url: String, keep: Boolean) {
        if (url.isEmpty() || slot(id) != null || !onServer(Uri.parse(url))) return
        if (slots.size < 2) slots = slots + Slot()
        (slots.find { it.id.isEmpty() } ?: slots.first { it.id != current }).load(id, url, keep)
    }

    /** Builds the first player while the phone has nothing else to do, not in the frame where the first film comes up. */
    fun warm() {
        if (slots.isEmpty() && !warming) {
            warming = true
            android.os.Looper.myQueue().addIdleHandler { if (warming && slots.isEmpty()) slots = listOf(Slot()); warming = false; false }
        }
    }
    private var warming = false

    /** A Story page move can temporarily invalidate proof. Keep the decoder, never its sound. */
    internal fun suspendStory() {
        silence()
        hold(Hold.FINGER, true)
    }

    /** Whatever plays stops, whichever page it is on. */
    fun leave() = stop()

    private fun stop() {
        viewer?.forgetSequenceSound()
        silence()
        if (stopped) rested = current
        slots.forEach { it.clear() }
        current = ""
        stopped = false
    }

    fun release() {
        warming = false
        silence()
        slots.forEach { it.clear(); voice.release(it.player) }
        slots = emptyList()
        synchronized(this) { cache?.release(); cache = null }
    }

    /** Nothing that one account saw may stay for the next. */
    fun forget() {
        stop()
        viewer = null
        era++
        places.clear()
        rested = ""
        val (last, open) = synchronized(this) { shelf.renew() to cache.also { cache = null } }
        scope.launch(Dispatchers.IO + NonCancellable) {
            runCatching { open?.release() }
            runCatching { SimpleCache.delete(last, books) }
            last.deleteRecursively()
        }
    }

    /** Refuses any server but Instagram's own, also when a server points to another. */
    private class Guarded(private val inner: DataSource) : DataSource by inner {
        override fun open(dataSpec: DataSpec): Long {
            if (!onServer(dataSpec.uri)) throw IOException("Not an Instagram server")
            val length = inner.open(dataSpec)
            if (!onServer(inner.uri)) { inner.close(); throw IOException("Not an Instagram server") }
            return length
        }
        override fun getResponseHeaders() = inner.responseHeaders
    }
}

/** The viewer of the page this is called on. It leaves with the page. */
@Composable
fun rememberViewer(playback: Playback): Playback.Viewer {
    val viewer = remember(playback, playback.era) { playback.Viewer() }
    DisposableEffect(viewer) { onDispose { viewer.leave() } }
    return viewer
}

/** What plays the films below this. */
val LocalViewer = staticCompositionLocalOf<Playback.Viewer> { error("No viewer") }

/** A sound button as it is on the screen now. */
@Stable
internal class Grip(val run: Run, private val moving: () -> Boolean) {
    /** At least half of it can be seen, across and down. */
    private var seen by mutableStateOf(false)
    var at by mutableStateOf(Rect.Zero)
        private set
    val ready get() = seen && !moving()

    fun placed(at: LayoutCoordinates) {
        val part = at.boundsInWindow()
        this.at = part
        seen = part.width >= at.size.width / 2f && part.height >= at.size.height / 2f
    }
}

/**
 * Put on the button of [run]. The sound ends when the button is gone, when less than half of it is left to press, and as soon as what it
 * stands on is [moving], or lies under a message. Pressed while that moves, the sound waits until it stands still.
 */
@Composable
private fun Modifier.grip(viewer: Playback.Viewer, run: Run, moving: () -> Boolean): Modifier {
    val now by rememberUpdatedState(moving)
    val grip = remember(viewer, run) { Grip(run) { now() } }
    DisposableEffect(viewer, grip) {
        viewer.grip = grip
        run.button = { grip.at }
        onDispose { if (viewer.grip === grip) { viewer.grip = null; viewer.mute(run) } }
    }
    LaunchedEffect(viewer, grip) {
        var ready = false
        snapshotFlow { if (viewer.loud) viewer.held(run) to true else if (viewer.pending) viewer.held(run) to false else null }.collect { now ->
            if (now != null && !now.first && (now.second || ready)) viewer.mute(run)
            ready = now?.first == true
        }
    }
    return onGloballyPositioned(grip::placed)
}

/** Turns the sound of film [id] on and off. A touch that began on one film never turns on the next. [moving] says that the button doesn't stand still. */
@Composable
fun SoundTap(viewer: Playback.Viewer, id: String, modifier: Modifier = Modifier, moving: () -> Boolean = { false }, sequence: Boolean = false, pressed: () -> Unit = {}) {
    val run = viewer.run.takeIf { viewer.film == id }
    key(run) {
        val modifier = if (run == null) modifier else modifier.grip(viewer, run, moving)
        val on = viewer.loud
        val name = soundName(on, viewer.pending)
        val meant = rememberMeant { viewer.request(run) }
        val press = { ends: Int -> if (run != null) viewer.press(run, ends, pressed, sequence) }
        // It stays the same button while it waits, so a finger that is on it when that ends still counts.
        Tap(if (on) Icons.SoundOn else Icons.SoundOff, name, modifier.meant(meant, run != null, press), enabled = run != null, busy = waits(viewer.pending)) { press(meant.take()) }
    }
}

private fun soundName(on: Boolean, pending: Boolean) = if (on) "Turn sound off" else if (pending) "Don’t turn sound on" else "Turn sound on"

/** Sound mostly comes at once, so only a wait that can be noticed is shown. */
@Composable
private fun waits(pending: Boolean): Boolean {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(pending) { long = false; if (pending) { delay(150); long = true } }
    return pending && long
}

/** The same on the picture itself. */
@Composable
fun SoundPlate(viewer: Playback.Viewer, run: Run, modifier: Modifier, moving: () -> Boolean = { false }, pressed: () -> Unit = {}) = key(run) {
    val mine = viewer.run === run
    val on = mine && viewer.loud
    val pending = mine && viewer.pending
    val name = soundName(on, pending)
    val meant = rememberMeant { viewer.request(run) }
    val press = { ends: Int -> viewer.press(run, ends, pressed) }
    Box(modifier.grip(viewer, run, moving).meant(meant, act = press).size(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { press(meant.take()) }, Alignment.Center) {
        if (waits(pending)) Box(Modifier.background(Plate, Control).padding(6.dp).clearAndSetSemantics { contentDescription = name }) { Ring(size = 16.dp, color = OnPlate) }
        else Icon(if (on) Icons.SoundOn else Icons.SoundOff, OnPlate, Modifier.background(Plate, Control).padding(6.dp), 16.dp, name)
    }
}

/** Where film [id] is drawn. It shows nothing until its first frame, so keep the still picture under it. */
@OptIn(UnstableApi::class)
@Composable
fun Film(viewer: Playback.Viewer, id: String, modifier: Modifier, crop: Boolean, captions: Boolean) {
    val slot = viewer.slot(id) ?: return
    key(slot) {
        Box(modifier.clipToBounds()) {
            AndroidView({ context ->
                TextureView(context).apply {
                    isOpaque = false
                    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> slot.shape() }
                }
            }, Modifier.fillMaxSize(), onRelease = { view -> if (slot.view === view) { slot.view = null; slot.drawn = false; slot.player.clearVideoTextureView(view) } }) { view ->
                slot.crop = crop
                if (slot.view !== view) { slot.view = view; slot.player.setVideoTextureView(view) }
                slot.shape()
            }
            if (captions && slot.drawn && viewer.film == id) key(id) { VideoCaptions(slot.player) }
        }
    }
}

/** Keep timed text with the player displaying this film. A paused film keeps its current cue. */
@OptIn(UnstableApi::class)
@Composable
private fun BoxScope.VideoCaptions(player: ExoPlayer) {
    var current by remember(player) { mutableStateOf(player.currentCues) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) { current = cueGroup }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val text = remember(current) {
        current.cues.mapNotNull { it.text?.toString()?.trim()?.takeIf(String::isNotEmpty) }
            .joinToString("\n").take(500)
    }
    if (text.isNotEmpty()) Label(text, Modifier.align(Alignment.Center).fillMaxWidth(.72f)
        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .8f), Control)
        .padding(horizontal = 8.dp, vertical = 4.dp), size = 16, color = OnPlate,
        align = androidx.compose.ui.text.style.TextAlign.Center, lines = 4)
}
