package applet

import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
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

/**
 * Plays one film at a time and keeps a second one ready, so the next clip starts at once.
 * Films start without sound until the reader turns it on. That holds for the page it was done on, and ends when the page or
 * the applet is left.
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
        internal var size = 0 to 0
        private var tries = 0
        internal var view: TextureView? = null
        internal var crop = true
        internal val player: ExoPlayer = builder()
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 15_000, 400, 1_000).setTargetBufferBytes(8 shl 20).build()).build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0f
                setHandleAudioBecomingNoisy(true)
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { drawn = true }
                    override fun onVideoSizeChanged(videoSize: VideoSize) { size = videoSize.width to videoSize.height; shape() }
                    override fun onPlaybackStateChanged(state: Int) { waiting = state == Player.STATE_BUFFERING }
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        // The headphones were pulled out, or another app took the sound. It stays stopped until the reader goes on.
                        if (!playWhenReady && reason in TAKEN && id == current) paused = true
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        // The phone's own decoders are few and can be taken back or break. The film then goes on
                        // where it was, the second time with the slower decoder that needs no hardware.
                        if (error.errorCode in DECODER && tries++ < 2) { if (tries == 2) soft = true; prepare() } else failed = true
                    }
                })
            }

        internal fun load(film: String, url: String, keep: Boolean) {
            if (id.isNotEmpty()) places[id] = player.currentPosition
            id = film
            drawn = false
            failed = false
            tries = 0
            size = 0 to 0
            player.playWhenReady = false
            player.setMediaSource(ProgressiveMediaSource.Factory(if (keep) stored else direct).createMediaSource(MediaItem.fromUri(url)), places[film] ?: 0L)
            player.prepare()
        }

        internal fun resume() { failed = false; tries = 0; player.prepare() }

        internal fun clear() {
            if (id.isEmpty()) return
            places[id] = player.currentPosition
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
        private val DECODER = PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED

        internal val TAKEN = listOf(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)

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

    /** A player for a video on the phone, silent until [voice] says otherwise. Whoever asks for it releases it. */
    fun local(uri: Uri, failed: () -> Unit): ExoPlayer {
        leave()
        return builder().build().apply {
            var tries = 0
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { if (error.errorCode in DECODER && tries++ < 2) { if (tries == 2) soft = true; prepare() } else failed() }
            })
            repeatMode = Player.REPEAT_MODE_ONE
            setHandleAudioBecomingNoisy(true)
            voice(this, false)
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
    }
    /** The connection is back, so a film that broke off goes on where it was. */
    fun again() { for (slot in slots) if (slot.failed) slot.resume() }

    /** A player for sound alone. Whoever asks for it releases it. */
    fun sounds(): ExoPlayer = builder().build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        setHandleAudioBecomingNoisy(true)
    }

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
        val kept = synchronized(this) { cache ?: SimpleCache(shelf.folder, LeastRecentlyUsedCacheEvictor(48L shl 20), books).also { cache = it } }
        CacheDataSource.Factory().setCache(kept).setUpstreamDataSourceFactory(direct)
            .setCacheKeyFactory { spec -> spec.uri.path.orEmpty() }.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()
    }

    /** The film that has the screen. */
    var current by mutableStateOf("")
        private set
    var muted by mutableStateOf(true)
        private set
    /** The reader stopped it. */
    var paused by mutableStateOf(false)
        private set

    /** The page that chose what plays. A page that goes out of sight stops only its own film. */
    var owner: Any? = null
        set(who) { if (field !== who) mute(); field = who }
    /** A finger holds the film. */
    private var held = false
    /** A panel or a menu lies over the film. */
    private var veiled = false
    /** The activity has the reader's attention. Nothing starts without it, also not what was asked for a moment before. */
    var awake = true
        set(on) { field = on; if (!on) mute(); drive() }
    /** The film the reader had stopped when everything stopped. */
    private var resting = ""

    fun slot(id: String): Slot? = slots.find { it.id == id }

    /** Loads a film without playing it. It never takes the player of the one on screen. Only what is not private or short-lived may be asked to [keep]. */
    fun prepare(id: String, url: String, keep: Boolean = false) {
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

    fun play(id: String, url: String, keep: Boolean = false) {
        if (id == current && slot(id)?.failed == false) return
        slot(current)?.player?.run { playWhenReady = false; volume = 0f }
        slot(id)?.takeIf { it.failed }?.clear()
        current = ""
        prepare(id, url, keep)
        val next = slot(id) ?: return
        current = id
        next.player.setPlaybackSpeed(1f)
        paused = id == resting
        resting = ""
        held = false
        sound(next)
        drive()
    }

    private fun drive() { slot(current)?.player?.playWhenReady = awake && !paused && !held && !veiled }

    /** Stops the film but keeps it loaded, for a touch that holds it. */
    fun hold(on: Boolean) { held = on; drive() }

    fun veil(on: Boolean) { veiled = on; drive() }

    fun pause(on: Boolean) { paused = on; drive() }

    /** The reader's own press on the sound button. Nothing else turns sound on. */
    fun sound() { muted = !muted; slot(current)?.let(::sound) }

    private fun mute() { if (!muted) { muted = true; slot(current)?.let(::sound) } }

    private fun sound(slot: Slot) = voice(slot.player, !muted)

    /** Lets a film be heard, and takes the phone's sound for it only then. */
    fun voice(player: ExoPlayer, on: Boolean) {
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), on)
        player.volume = if (on) 1f else 0f
    }

    /** From 0 to 1. Read it while drawing. */
    fun progress(id: String): Float = slot(id)?.player?.let { if (it.duration > 0) (it.currentPosition.toFloat() / it.duration).coerceIn(0f, 1f) else 0f } ?: 0f

    fun seek(id: String, to: Float) { slot(id)?.player?.let { if (it.duration > 0) it.seekTo((it.duration * to).toLong()) } }

    /** From the start again, also when it was left halfway before. */
    fun rewind(id: String) { places.remove(id); slot(id)?.player?.seekTo(0) }

    fun ended(id: String, limit: Long): Boolean = slot(id)?.player?.let { it.duration > 0 && it.currentPosition >= minOf(it.duration, limit) - 80 } ?: false

    /** [who] was left, so its film stops and what comes next starts without sound. A page that no longer has the screen changes nothing. */
    fun leave(who: Any? = owner) { if (owner === who) { mute(); stop() } }

    /** The same for a page that another one may only pass over. It is silent at once and stops a moment later. */
    suspend fun left(who: Any) {
        if (owner !== who) return
        mute()
        delay(200)
        if (owner === who) stop()
    }

    /** Nothing plays, and the film decoders are free for others. */
    fun stop() {
        if (paused) resting = current
        slots.forEach { it.clear() }
        current = ""
        paused = false
    }

    fun release() {
        warming = false
        slots.forEach { it.clear(); it.player.release() }
        slots = emptyList()
        synchronized(this) { cache?.release(); cache = null }
    }

    /** Nothing that one account saw may stay for the next. */
    fun forget() {
        leave()
        places.clear()
        resting = ""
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

/** Where film [id] is drawn. It shows nothing until its first frame, so keep the still picture under it. */
@OptIn(UnstableApi::class)
@Composable
fun Film(playback: Playback, id: String, modifier: Modifier, crop: Boolean = true) {
    val slot = playback.slot(id) ?: return
    key(slot) {
        AndroidView({ context ->
            TextureView(context).apply {
                isOpaque = false
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> slot.shape() }
            }
        }, modifier.clipToBounds(), onRelease = { view -> if (slot.view === view) { slot.view = null; slot.player.clearVideoTextureView(view) } }) { view ->
            slot.crop = crop
            if (slot.view !== view) { slot.view = view; slot.player.setVideoTextureView(view) }
            slot.shape()
        }
    }
}
