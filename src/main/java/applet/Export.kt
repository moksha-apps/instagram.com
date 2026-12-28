package applet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.*
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.*

/** Makes the files that go to Instagram, already cut, turned and coloured, so the website has nothing left to change. */
class Export(private val context: Context) {
    private val folder = File(context.cacheDir, "outgoing")

    /** Nothing of a post stays on the phone longer than it takes to send it. */
    fun clear() { folder.deleteRecursively() }

    fun room(): File = File(folder, System.nanoTime().toString()).apply { mkdirs() }

    internal suspend fun photo(item: Item, ratio: Float, back: Int, wide: Int, room: File, art: StoryArt? = null): File = withContext(Dispatchers.IO) {
        val frame = item.frame(ratio)
        // A story always fills the phone. A post never gets more pixels than its photo has.
        val out = even(if (item.zoom < 1f || wide == STORY) wide.toFloat() else min(wide.toFloat(), frame.width()))
        val most = (max(item.width, item.height) * min(1f, out / frame.width())).roundToInt().coerceIn(1, 6_000)
        write(photo(context.contentResolver, item.uri, most).first, item, ratio, back, out, room, art)
    }

    suspend fun cover(item: Item, ratio: Float, room: File): File = withContext(Dispatchers.IO) {
        val own = item.poster
        if (own == null) return@withContext write(reader(context, item.uri) { shot(it, item.cover, 1_920, true) } ?: throw IllegalStateException("No picture there"), item, ratio, 0, 1_080, room)
        val picture = photo(context.contentResolver, own.uri, 1_920).first
        val done = Bitmap.createBitmap(1_080, even(1_080 / ratio), Bitmap.Config.ARGB_8888)
        fill(Canvas(done), picture, ratio, 1_080f)
        store(done, item, room).also { picture.recycle() }
    }

    private fun store(done: Bitmap, item: Item, room: File) = File(room, "${item.key}.jpg").also { file ->
        file.outputStream().use { check(done.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
        done.recycle()
    }

    private fun write(picture: Bitmap, item: Item, ratio: Float, back: Int, wide: Int, room: File, art: StoryArt? = null): File {
        val done = Bitmap.createBitmap(wide, even(wide / ratio), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(done)
        paint(canvas, picture, item, ratio, wide.toFloat(), back)
        art?.draw(canvas, wide.toFloat(), done.height.toFloat(), context)
        return store(done, item, room).also { picture.recycle() }
    }

    /** [rate] is how many bits a second may take, so that all videos of a post fit. */
    @OptIn(UnstableApi::class)
    suspend fun film(item: Item, ratio: Float, rate: Int, room: File, progress: (Float) -> Unit): File {
        val file = File(room, "${item.key}.mp4")
        val frame = item.frame(ratio)
        val whole = item.turns == 0 && frame.width() >= item.width - 2 && frame.height() >= item.height - 2
        if (whole && item.sound && item.from == 0L && item.until == item.length && fits(item, rate)) {
            withContext(Dispatchers.IO) { context.contentResolver.openInputStream(item.uri)!!.use { from -> file.outputStream().use { from.copyTo(it) } } }
            return file
        }
        val short = min(if (rate < 2_500_000) 720f else 1_080f, min(frame.width(), frame.height()))
        val (wide, high) = if (ratio < 1) even(short) to even(short / ratio) else even(short * ratio) to even(short)
        val effects = buildList<Effect> {
            // Media3 turns to the left.
            if (item.turns != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(360f - item.turns * 90f).build())
            if (!whole) add(Crop(frame.left / item.across * 2 - 1, frame.right / item.across * 2 - 1, 1 - frame.bottom / item.down * 2, 1 - frame.top / item.down * 2))
            add(Presentation.createForWidthAndHeight(wide, high, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        }
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(item.from).setEndPositionMs(item.until).build()
        val part = EditedMediaItem.Builder(MediaItem.Builder().setUri(item.uri).setClippingConfiguration(clip).build())
            .setRemoveAudio(!item.sound).setEffects(Effects(emptyList(), effects)).build()
        val work = Composition.Builder(EditedMediaItemSequence.Builder(part).build()).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
        try { make(work, file, rate, false, progress) } catch (error: ExportException) {
            // Some phones have a hardware decoder that starts and then takes no video.
            if (error.errorCode !in 3_000..3_999) throw error
            file.delete()
            make(work, file, rate, true, progress)
        }
        return file
    }

    @OptIn(UnstableApi::class)
    private suspend fun make(work: Composition, file: File, rate: Int, soft: Boolean, progress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        val end = CompletableDeferred<Unit>()
        val decoders = DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true).setMediaCodecSelector(Playback.decoders(soft)).build()
        val maker = Transformer.Builder(context).setLooper(Looper.getMainLooper()).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, decoders, Clock.DEFAULT, null))
            .setEncoderFactory(DefaultEncoderFactory.Builder(context).setEnableFallback(true).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(rate).build()).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { end.complete(Unit) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { end.completeExceptionally(exportException) }
            }).build()
        maker.start(work, file.path)
        val watch = launch { val held = ProgressHolder(); while (true) { if (maker.getProgress(held) == Transformer.PROGRESS_STATE_AVAILABLE) progress(held.progress / 100f); delay(200) } }
        try { end.await() } finally { watch.cancel(); if (!end.isCompleted) maker.cancel() }
    }

    /** The phone's own file is good enough to send as it is. */
    private suspend fun fits(item: Item, rate: Int): Boolean = withContext(Dispatchers.IO) {
        if (min(item.width, item.height) > 1_080 || context.contentResolver.getType(item.uri) != "video/mp4") return@withContext false
        val size = context.contentResolver.openAssetFileDescriptor(item.uri, "r")?.use { it.length } ?: return@withContext false
        if (size <= 0 || size * 8_000 / item.length > max(rate, 1) * 1.2) return@withContext false
        val tracks = MediaExtractor()
        try {
            tracks.setDataSource(context, item.uri, null)
            (0 until tracks.trackCount).all { tracks.getTrackFormat(it).getString(MediaFormat.KEY_MIME) in setOf("video/avc", "audio/mp4a-latm") }
        } catch (_: Exception) { false } finally { tracks.release() }
    }

    companion object {
        const val POST = 1_440
        const val STORY = 1_080
        private fun even(size: Float) = (size / 2).roundToInt().coerceAtLeast(1) * 2

        /** All the files of one post together stay under what the runtime lends to a page. */
        fun rate(items: List<Item>): Int {
            val seconds = items.filter { it.film }.sumOf { it.kept } / 1000f
            return if (seconds <= 0) 5_000_000 else min(5_000_000f, 200f * 8 * (1 shl 20) / seconds - 128_000).toInt().coerceAtLeast(300_000)
        }
    }
}
