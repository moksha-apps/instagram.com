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
import androidx.compose.foundation.background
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
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Instagram keeps its pictures and films on these servers and nowhere else. */
fun onServer(uri: Uri?): Boolean {
    val host = uri?.host?.lowercase() ?: return false
    return uri.scheme == "https" && uri.userInfo == null && (host.endsWith(".cdninstagram.com") || host.endsWith(".fbcdn.net") || host == "cdn.fbsbx.com")
}

/** Loads pictures from Instagram's image servers, without cookies, at the size they are drawn. */
class Images(context: Context, private val scope: CoroutineScope) {
    private val memory = object : LruCache<String, ImageBitmap>(((context.getSystemService(ActivityManager::class.java).memoryClass / 8).coerceAtMost(48)) shl 20) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val folder = File(context.cacheDir, "pictures")
    private val loading = HashMap<String, Deferred<ImageBitmap?>>()
    private val fetching = Lane(6)
    private val decoding = Semaphore(2)

    init { scope.launch(Dispatchers.IO) { tidy() } }

    private fun key(url: String, width: Int) = "${name(url)} ${size(width)}"
    /** Nearly equal widths share one decoded picture. */
    private fun size(width: Int) = (width + 31) / 32 * 32

    fun ready(url: String, width: Int): ImageBitmap? = if (url.isEmpty()) null else memory.get(key(url, width))

    suspend fun load(url: String, width: Int, seen: Boolean = true): ImageBitmap? {
        if (url.isEmpty()) return null
        val key = key(url, width)
        memory.get(key)?.let { return it }
        if (seen) fetching.move(url, true)
        // Rows leave the screen while their pictures arrive. The picture is kept, since the row often comes back.
        val work = loading.getOrPut(key) {
            scope.async { try { read(url, size(width), seen)?.also { memory.put(key, it) } } finally { loading.remove(key) } }
        }
        return work.await()
    }

    /** Fetches what is about to be scrolled to. */
    fun soon(url: String, width: Int) { if (url.isNotEmpty() && ready(url, width) == null) scope.launch { load(url, width, seen = false) } }

    /** The picture's place left the screen before it came: the ones on screen go first. */
    fun later(url: String) = fetching.move(url, false)

    fun trim() { memory.evictAll(); flicks.evictAll() }

    /** Nothing that one account saw may stay for the next. */
    fun forget() {
        trim()
        scope.launch(Dispatchers.IO) { folder.listFiles()?.forEach { it.delete() } }
    }

    /** A sticker or GIF whose picture moves. Each place needs one of its own. */
    @androidx.annotation.RequiresApi(28)
    suspend fun moving(url: String, width: Int): android.graphics.drawable.Drawable? = withContext(Dispatchers.IO) {
        val bytes = bytes(url, true) ?: return@withContext null
        decoding.withPermit { runCatching { moving(bytes, width) }.getOrNull() }
    }

    private val flicks = LruCache<String, List<ImageBitmap>>(48)

    /** The frames of a short film that were read before. */
    fun frames(url: String): List<ImageBitmap> = flicks.get(name(url)).orEmpty()

    suspend fun frames(url: String, width: Int): List<ImageBitmap> = withContext(Dispatchers.IO) {
        val file = File(folder, ownerKey(name(url)))
        bytes(url, true) ?: return@withContext emptyList()
        decoding.withPermit {
            runCatching {
                val film = android.media.MediaMetadataRetriever()
                try {
                    film.setDataSource(file.path)
                    val long = film.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    (0 until FLICKS).mapNotNull { at -> ensureActive(); shot(film, long * at / FLICKS * 1_000, width, true)?.asImageBitmap() }
                } finally { film.release() }
            }.getOrDefault(emptyList())
        }.also { if (it.isNotEmpty()) flicks.put(name(url), it) }
    }

    private suspend fun bytes(url: String, seen: Boolean): ByteArray? {
        val file = File(folder, ownerKey(name(url)))
        val kept = runCatching { file.takeIf { it.exists() }?.readBytes()?.also { file.setLastModified(System.currentTimeMillis()) } }.getOrNull()
        return kept ?: fetching.pass(url, seen) { fetch(url) }?.also { keep(file, it) }
    }

    private suspend fun read(url: String, width: Int, seen: Boolean): ImageBitmap? = withContext(Dispatchers.IO) {
        val file = File(folder, ownerKey(name(url)))
        val bytes = bytes(url, seen) ?: return@withContext null
        decoding.withPermit { runCatching { decode(bytes, width).asImageBitmap() }.onFailure { file.delete() }.getOrNull() }
    }

    private fun keep(file: File, bytes: ByteArray) {
        runCatching {
            folder.mkdirs()
            val part = File.createTempFile("part", null, folder)
            part.writeBytes(bytes)
            part.renameTo(file)
        }
    }

    private fun tidy() {
        val files = folder.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var held = 0L
        for (file in files) { held += file.length(); if (held > DISK_MAX) file.delete() }
    }

    private suspend fun fetch(url: String): ByteArray? {
        if (!onServer(Uri.parse(url))) return null
        repeat(2) { attempt ->
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 8_000
                connection.readTimeout = 12_000
                connection.instanceFollowRedirects = false
                // A body read to its end leaves the connection open for the next picture.
                val status = connection.responseCode
                if (status == 200 && connection.contentLengthLong <= BYTES_MAX) return connection.inputStream.use { it.readBytes() }
                connection.disconnect()
                if (status < 500) return null
            } catch (_: java.io.IOException) { if (attempt == 0) delay(400) }
        }
        return null
    }

    private fun decode(bytes: ByteArray, width: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val scale = width.toFloat() / info.size.width
            if (scale < 1f) decoder.setTargetSize(width, (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var step = 1
        while (bounds.outWidth / (step * 2) >= width) step *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = step })
    }

    private companion object {
        const val FLICKS = 6
        const val DISK_MAX = 64L shl 20
        const val BYTES_MAX = 12L shl 20
        /** An address without its signature, which changes with every answer. `stp` says which cut of the picture it is. */
        fun name(url: String): String = url.substringBefore('?').substringAfter("//").substringAfter('/') + " " + Regex("[?&]stp=([^&]*)").find(url)?.groupValues?.get(1).orEmpty()
    }
}

/** Lets a few downloads run at once. Those on screen go first, in order; the others follow. */
private class Lane(private var free: Int) {
    private class Turn(val url: String) { val come = CompletableDeferred<Unit>() }
    private val near = ArrayDeque<Turn>()
    private val far = ArrayDeque<Turn>()

    suspend fun <T> pass(url: String, seen: Boolean, run: suspend () -> T): T {
        val turn = synchronized(this) { if (free > 0) { free--; null } else Turn(url).also { (if (seen) near else far).addLast(it) } }
        turn?.come?.await()
        try { return run() } finally { synchronized(this) { (near.removeFirstOrNull() ?: far.removeFirstOrNull())?.come?.complete(Unit) ?: free++ } }
    }

    fun move(url: String, seen: Boolean) = synchronized(this) {
        val from = if (seen) far else near
        from.find { it.url == url }?.let { from.remove(it); if (seen) near.addLast(it) else far.addFirst(it) }
    }
}

val LocalImages = staticCompositionLocalOf<Images> { error("No image loader") }

/**
 * Draws a picture [width] pixels wide, cropped to fill its place or whole when [fit]. Only drawing runs again when it arrives.
 * Until then it shows [before], when a list already loaded that at [beforeWidth].
 */
@Composable
fun Picture(url: String, width: Int, modifier: Modifier = Modifier, shape: Shape = RectangleShape, label: String? = null, back: Color = colors.field, fit: Boolean = false,
            before: String = "", beforeWidth: Int = 0) {
    val images = LocalImages.current
    val picture = remember(url, width) { mutableStateOf(images.ready(url, width)) }
    val small = remember(url) { if (before.isNotEmpty() && picture.value == null) images.ready(before, beforeWidth) else null }
    val shown = remember(url) { androidx.compose.animation.core.Animatable(if (picture.value == null) 0f else 1f) }
    LaunchedEffect(url, width) {
        if (picture.value == null && url.isNotEmpty()) {
            try { picture.value = images.load(url, width) } finally { if (picture.value == null) images.later(url) }
            shown.animateTo(1f, Motion.quick())
        }
    }
    Canvas(modifier.then(if (label.isNullOrEmpty()) Modifier else Modifier.semantics { contentDescription = label }).clip(shape).background(back)) {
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
