package applet

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt
import kotlinx.coroutines.*

/** Instagram keeps its pictures and films on these servers and nowhere else. */
fun onServer(uri: Uri?): Boolean {
    val host = uri?.host?.lowercase() ?: return false
    return uri.scheme == "https" && uri.userInfo == null && (host.endsWith(".cdninstagram.com") || host.endsWith(".fbcdn.net") || host == "cdn.fbsbx.com")
}

/**
 * A folder of stored files that belongs to one person. The next person gets a new one, so nothing that still arrives for
 * the last can reach it.
 */
class Drawer(private val root: File) {
    @Volatile var folder = File(root, (root.list()?.mapNotNull(String::toIntOrNull)?.maxOrNull() ?: 0).toString())
        private set

    /** Starts a new folder and returns the old one, which is to be deleted. */
    fun renew(): File = folder.also { folder = File(root, "${it.name.toInt() + 1}").apply { mkdirs() } }

    /** Deletes what an earlier run could not. */
    fun sweep() { root.listFiles()?.forEach { if (it.name != folder.name) it.deleteRecursively() } }
}

/** Loads pictures from Instagram's image servers, without cookies, at the size they are drawn. */
class Images(context: Context, private val scope: CoroutineScope, private val net: Net) {
    private var renewed by mutableIntStateOf(0)
    /** Goes up when pictures that did not come may be asked for again. */
    val round get() = net.round + renewed

    private val memory = object : LruCache<String, ImageBitmap>(((context.getSystemService(ActivityManager::class.java).memoryClass / 8).coerceAtMost(48)) shl 20) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val shelf = Drawer(File(context.cacheDir, "pictures"))
    private val fetching = Lane(6, 2)
    private val decoding = Lane(2, 1)

    /** The work for one person. What it still brings after [forget] is thrown away. */
    private inner class Era {
        val folder = shelf.folder
        val scope = CoroutineScope(this@Images.scope.coroutineContext + SupervisorJob(this@Images.scope.coroutineContext[Job]))
        val loading = HashMap<String, Work>()
        val current get() = this === era
        fun file(url: String) = File(folder, ownerKey(name(url)))
    }
    @Volatile private var era = Era()

    /** A picture on its way. It is [seen] once a place on screen waits for it. */
    private class Work(@Volatile var seen: Boolean) { lateinit var picture: Deferred<ImageBitmap?> }

    init { scope.launch(Dispatchers.IO) { shelf.sweep(); tidy() } }

    private fun key(url: String, width: Int) = "${name(url)} ${size(width)}"
    /** Nearly equal widths share one decoded picture. */
    private fun size(width: Int) = (width + 31) / 32 * 32

    fun ready(url: String, width: Int): ImageBitmap? = if (url.isEmpty()) null else memory.get(key(url, width))

    suspend fun load(url: String, width: Int, seen: Boolean = true): ImageBitmap? {
        if (url.isEmpty()) return null
        val key = key(url, width)
        memory.get(key)?.let { return it }
        val era = era
        // Rows leave the screen while their pictures arrive. The picture is kept, since the row often comes back.
        val work = era.loading.getOrPut(key) {
            Work(seen).also { work -> work.picture = era.scope.async { try { read(era, url, size(width), work)?.also { if (era.current) memory.put(key, it) } } finally { era.loading.remove(key) } } }
        }
        if (seen) { work.seen = true; fetching.move(url, true); decoding.move(url, true) }
        return try { work.picture.await() } catch (cancelled: CancellationException) { currentCoroutineContext().ensureActive(); null }
    }

    /** Fetches what is about to be scrolled to. */
    fun soon(url: String, width: Int) {
        val expected = era
        if (url.isNotEmpty() && ready(url, width) == null) expected.scope.launch {
            if (expected.current) load(url, width, seen = false)
        }
    }

    /** The picture's place left the screen before it came: the ones on screen go first. */
    fun later(url: String) = fetching.move(url, false)

    fun trim() { memory.evictAll(); flicks.evictAll() }

    /** Nothing that one account saw may stay for the next. */
    fun forget() {
        val last = era
        shelf.renew()
        era = Era()
        last.scope.cancel()
        trim()
        renewed++
        scope.launch(Dispatchers.IO) { last.folder.deleteRecursively() }
    }

    /** A sticker or GIF whose picture moves. Each place needs one of its own. */
    @androidx.annotation.RequiresApi(28)
    suspend fun moving(url: String, width: Int): android.graphics.drawable.Drawable? = withContext(Dispatchers.IO) {
        val file = file(era, url, true) ?: return@withContext null
        decoding.pass(url, true) { runCatching { moving(file.readBytes(), width) }.getOrNull() }
    }

    private val flicks = LruCache<String, List<ImageBitmap>>(48)

    /** The frames of a short film that were read before. */
    fun frames(url: String): List<ImageBitmap> = flicks.get(name(url)).orEmpty()

    suspend fun frames(url: String, width: Int): List<ImageBitmap> = withContext(Dispatchers.IO) {
        val era = era
        val file = file(era, url, true) ?: return@withContext emptyList()
        decoding.pass(url, true) {
            runCatching {
                val film = android.media.MediaMetadataRetriever()
                try {
                    film.setDataSource(file.path)
                    val long = film.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    (0 until FLICKS).mapNotNull { at -> currentCoroutineContext().ensureActive(); shot(film, long * at / FLICKS * 1_000, width, true)?.asImageBitmap() }
                } finally { film.release() }
            }.getOrDefault(emptyList())
        }.also { if (it.isNotEmpty() && era.current) flicks.put(name(url), it) }
    }

    /** Writes the picture to [to] as a JPEG, for the reader to keep. Nothing is left there when that fails. */
    suspend fun copy(url: String, to: File): Boolean = withContext(Dispatchers.IO) {
        val era = era
        var whole = false
        try {
            val file = file(era, url, true) ?: return@withContext false
            to.parentFile?.mkdirs()
            val jpeg = file.inputStream().use { it.read() == 0xFF && it.read() == 0xD8 }
            if (jpeg) file.copyTo(to, true)
            else {
                val made = decoding.pass(url, true) {
                    val picture = decode(file, SIDE_MAX)
                    to.outputStream().use { picture.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.JPEG, 95, it) }
                }
                if (!made) return@withContext false
            }
            whole = era.current && to.length() > 0
            whole
        } catch (_: java.io.IOException) { false }
        finally { if (!whole) to.delete() }
    }

    /** The stored picture, fetched first when it is not there yet. */
    private suspend fun file(era: Era, url: String, seen: Boolean): File? {
        val file = era.file(url)
        if (file.exists()) { file.setLastModified(System.currentTimeMillis()); return file }
        return file.takeIf { fetching.pass(url, seen) { fetch(era, url, file) } }
    }

    private suspend fun read(era: Era, url: String, width: Int, work: Work): ImageBitmap? = withContext(Dispatchers.IO) {
        val file = file(era, url, work.seen) ?: return@withContext null
        decoding.pass(url, work.seen) { runCatching { decode(file, width).apply { prepareToDraw() }.asImageBitmap() }.onFailure { file.delete() }.getOrNull() }
    }

    @Volatile private var diskMax = DISK_MAX
    private val added = java.util.concurrent.atomic.AtomicLong()

    fun limit(mebibytes: Int) {
        diskMax = mebibytes.toLong() shl 20
        scope.launch(Dispatchers.IO) { tidy() }
    }

    private fun tidy() {
        // A picture that is shown meanwhile gets a new time, and a sort fails when the times change under it. So each is read once.
        val files = shelf.folder.listFiles()?.filterNot { it.name.startsWith("part") }?.map { it to it.lastModified() }?.sortedByDescending { it.second } ?: return
        var held = 0L
        for ((file) in files) { held += file.length(); if (held > diskMax) file.delete() }
    }

    /** Writes the picture to [file] as it comes. One that turns out too large is given up on the way. */
    private suspend fun fetch(era: Era, url: String, file: File): Boolean {
        if (!onServer(Uri.parse(url))) return false
        repeat(2) { attempt ->
            var part: File? = null
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                // One address of a server can be dead while the next answers, and each is tried for this long.
                connection.connectTimeout = if (attempt == 0) 3_000 else 8_000
                connection.readTimeout = 12_000
                connection.instanceFollowRedirects = false
                val status = connection.responseCode
                if (status == 200 && connection.contentLengthLong <= BYTES_MAX) {
                    era.folder.mkdirs()
                    val room = File.createTempFile("part", null, era.folder).also { part = it }
                    // A body read to its end leaves the connection open for the next picture.
                    val whole = connection.inputStream.use { from -> room.outputStream().use { to ->
                        val piece = ByteArray(16 shl 10)
                        var held = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = from.read(piece)
                            if (count < 0) return@use true
                            held += count
                            if (held > BYTES_MAX) { connection.disconnect(); return@use false }
                            to.write(piece, 0, count)
                        }
                        @Suppress("UNREACHABLE_CODE") false
                    } }
                    val committed = whole && era.current && room.renameTo(file)
                    if (committed && added.addAndGet(file.length()) >= diskMax / 8 && added.getAndSet(0) > 0) {
                        era.scope.launch(Dispatchers.IO) { tidy() }
                    }
                    return committed
                }
                connection.disconnect()
                if (status < 500) return false
            } catch (_: java.io.IOException) { if (attempt == 0) delay(400) }
            finally { part?.delete() }
        }
        return false
    }

    private fun decode(file: File, width: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val scale = minOf(width.toFloat() / info.size.width, SIDE_MAX.toFloat() / info.size.height)
            if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var step = 1
        while (bounds.outWidth / (step * 2) >= width || bounds.outHeight / step > SIDE_MAX) step *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = step }) ?: throw java.io.IOException("Not a picture")
    }

    private companion object {
        const val FLICKS = 6
        const val DISK_MAX = 64L shl 20
        const val BYTES_MAX = 12L shl 20
        /** No picture is drawn taller than this many pixels. */
        const val SIDE_MAX = 4_096
        /** An address without its signature, which changes with every answer. `stp` says which cut of the picture it is. */
        fun name(url: String): String = url.substringBefore('?').substringAfter("//").substringAfter('/') + " " + Regex("[?&]stp=([^&]*)").find(url)?.groupValues?.get(1).orEmpty()
    }
}

/**
 * Lets [most] works run at once. Those for the screen go first, in order. The others start only when no such work is left,
 * and never more than [spare], so a reader who moves on finds room at once.
 */
private class Lane(private val most: Int, private val spare: Int) {
    private class Turn(val url: String, var seen: Boolean) { val come = CompletableDeferred<Unit>() }
    private val waiting = ArrayDeque<Turn>()
    private val running = ArrayList<Turn>(most)

    suspend fun <T> pass(url: String, seen: Boolean, run: suspend () -> T): T {
        val turn = Turn(url, seen)
        synchronized(this) { waiting.addLast(turn); start() }
        // Whoever leaves while waiting gives up the turn, also one that was handed over just before.
        try { turn.come.await(); return run() } finally { synchronized(this) { if (!running.remove(turn)) waiting.remove(turn); start() } }
    }

    private fun start() {
        while (true) {
            val next = waiting.firstOrNull { it.seen }?.takeIf { running.size < most }
                ?: waiting.firstOrNull()?.takeIf { !it.seen && running.size < spare && running.none(Turn::seen) } ?: return
            waiting.remove(next)
            running.add(next)
            next.come.complete(Unit)
        }
    }

    fun move(url: String, seen: Boolean) = synchronized(this) {
        for (turn in running) if (turn.url == url) turn.seen = seen
        for (turn in waiting.filter { it.url == url && it.seen != seen }) { waiting.remove(turn); turn.seen = seen; if (seen) waiting.addLast(turn) else waiting.addFirst(turn) }
        start()
    }
}

val LocalImages = staticCompositionLocalOf<Images> { error("No image loader") }

/**
 * Draws a picture [width] pixels wide, cropped to fill its place or whole when [fit]. Only drawing runs again when it arrives.
 * Until then it shows [before], when a list already loaded that at [beforeWidth]. A new number in [again] tries once more,
 * and [done] hears each time whether the picture came.
 */
@Composable
fun Picture(url: String, width: Int, modifier: Modifier = Modifier, shape: Shape = RectangleShape, label: String? = null, back: Color = colors.field, fit: Boolean = false,
            before: String = "", beforeWidth: Int = 0, again: Int = 0, done: ((Boolean) -> Unit)? = null) {
    val images = LocalImages.current
    val picture = remember(url, width) { mutableStateOf(images.ready(url, width)) }
    val small = remember(url) { if (before.isNotEmpty() && picture.value == null) images.ready(before, beforeWidth) else null }
    val shown = remember(url) { androidx.compose.animation.core.Animatable(if (picture.value == null) 0f else 1f) }
    LaunchedEffect(url, width, again, images.round) {
        val late = picture.value == null
        if (late && url.isNotEmpty()) try { picture.value = images.load(url, width) } finally { if (picture.value == null) images.later(url) }
        done?.invoke(picture.value != null)
        if (late && picture.value != null) shown.animateTo(1f, Motion.pick())
    }
    Canvas(modifier.then(if (label.isNullOrEmpty()) Modifier else Modifier.semantics { contentDescription = label }).clip(shape)) {
        // A picture that hides all of its bed is drawn without one.
        if (fit || shown.value < 1f || picture.value?.asAndroidBitmap()?.hasAlpha() != false) drawRect(back)
        small?.let { if (shown.value < 1f) place(it, 1f, fit) }
        picture.value?.let { place(it, shown.value, fit) }
    }
}

fun DrawScope.place(image: ImageBitmap, alpha: Float, fit: Boolean) {
    if (fit) {
        val scale = minOf(size.width / image.width, size.height / image.height)
        val drawn = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
        return drawImage(image, dstOffset = IntOffset(((size.width - drawn.width) / 2).roundToInt(), ((size.height - drawn.height) / 2).roundToInt()), dstSize = drawn, alpha = alpha, filterQuality = FilterQuality.Low)
    }
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val seen = IntSize((size.width / scale).roundToInt().coerceAtMost(image.width), (size.height / scale).roundToInt().coerceAtMost(image.height))
    drawImage(image, IntOffset((image.width - seen.width) / 2, (image.height - seen.height) / 2), seen, IntOffset.Zero,
        IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = alpha, filterQuality = FilterQuality.Low)
}
