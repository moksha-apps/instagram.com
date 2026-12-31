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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Narrower than this many pixels a picture is a face or a sign, and never what a page is about. */
private const val SMALL = 300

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
    private val fetching = Lane(6, 4, 2, 4)
    private val decoding = Lane(2, 2, 1, 2)

    /** The work for one person. What it still brings after [forget] is thrown away. */
    private inner class Era {
        val folder = shelf.folder
        val scope = CoroutineScope(this@Images.scope.coroutineContext + SupervisorJob(this@Images.scope.coroutineContext[Job]))
        val loading = HashMap<String, Work>()
        val current get() = this === era
        fun file(url: String) = File(folder, ownerKey(name(url)))
    }
    @Volatile private var era = Era()

    /** A picture on its way. It is [seen] while a place on screen waits for it, and [places] counts those. A [small] one is a face or a sign. [url] is the newest address known for it. */
    private class Work(@Volatile var url: String, @Volatile var seen: Boolean, val small: Boolean) { lateinit var picture: Deferred<ImageBitmap?>; var places = 0 }

    /** The places that hold a picture. Those on a page out of sight give theirs back when memory runs short. */
    internal val places = HashSet<PictureSpot>()
    /** Goes up when memory ran short. */
    var shortage by mutableIntStateOf(0)
        private set

    /** Deletes the folders an earlier run left behind. What is stored for the open account is only trimmed once its limit is known. */
    fun begin() { scope.launch(Dispatchers.IO) { shelf.sweep() } }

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
            Work(url, seen, width < SMALL).also { work -> work.picture = era.scope.async { try { bring(era, size(width), work)?.also { if (era.current) memory.put(key, it) } } finally { era.loading.remove(key, work) } } }
        }
        // The same picture can come with a new signature while it is on its way, so its turn goes by the work and not by the address.
        if (url != work.url && until(url) >= until(work.url)) work.url = url
        if (seen && work.places++ == 0) move(work, true)
        return try { work.picture.await() } catch (cancelled: CancellationException) { currentCoroutineContext().ensureActive(); null }
        // Its last place left the screen before it came: the ones on screen go first.
        finally { if (seen && --work.places == 0 && !work.picture.isCompleted) move(work, false) }
    }

    private fun move(work: Work, seen: Boolean) { work.seen = seen; fetching.move(work, seen); decoding.move(work, seen) }

    /** Fetches what is about to be scrolled to. */
    fun soon(url: String, width: Int) {
        val expected = era
        if (url.isNotEmpty() && ready(url, width) == null) expected.scope.launch {
            if (expected.current) load(url, width, seen = false)
        }
    }

    /** Ends the work for a picture that nothing on screen waits for any more. */
    fun leave(url: String, width: Int) { val key = key(url, width); era.loading[key]?.takeIf { it.places == 0 }?.let { drop(key, it) } }

    /** Ends all work that was only meant to be ready early, since the reader went to another page. */
    fun settle() { era.loading.filterValues { it.places == 0 }.forEach(::drop) }

    private fun drop(key: String, work: Work) { era.loading.remove(key, work); work.picture.cancel() }

    fun trim() { memory.evictAll(); flicks.evictAll(); shortage++; places.toList().forEach(PictureSpot::give) }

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
        val file = file(era, url) ?: return@withContext null
        decoding.pass(Any(), true, false) { runCatching { moving(file.readBytes(), width) }.getOrNull() }
    }

    private val flicks = LruCache<String, List<ImageBitmap>>(48)

    /** The frames of a short film that were read before. */
    fun frames(url: String): List<ImageBitmap> = flicks.get(name(url)).orEmpty()

    suspend fun frames(url: String, width: Int): List<ImageBitmap> = withContext(Dispatchers.IO) {
        val era = era
        val file = file(era, url) ?: return@withContext emptyList()
        decoding.pass(Any(), true, false) {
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
            val file = file(era, url) ?: return@withContext false
            to.parentFile?.mkdirs()
            val jpeg = file.inputStream().use { it.read() == 0xFF && it.read() == 0xD8 }
            if (jpeg) file.copyTo(to, true)
            else {
                val made = decoding.pass(Any(), true, false) {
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
    private suspend fun file(era: Era, url: String, work: Work? = null): File? {
        val file = era.file(url)
        if (file.exists()) { file.setLastModified(System.currentTimeMillis()); return file }
        // The same picture in another size may have brought it meanwhile.
        return file.takeIf { fetching.pass(work ?: Any(), work?.seen ?: true, work?.small ?: false) { file.exists() || fetch(era, url, file) } }
    }

    /**
     * An address that ran out can have been replaced while it was asked, or while what came was found to be no picture. The new one is then
     * asked, once for all who wait. This looks at the address where [load] writes it, so none comes between the look and the end of the work.
     */
    private suspend fun bring(era: Era, width: Int, work: Work): ImageBitmap? {
        val tried = work.url
        return read(era, tried, width, work) ?: work.url.takeIf { it != tried }?.let { read(era, it, width, work) }
    }

    private suspend fun read(era: Era, url: String, width: Int, work: Work): ImageBitmap? = withContext(Dispatchers.IO) {
        val file = file(era, url, work) ?: return@withContext null
        decoding.pass(work, work.seen, work.small) { runCatching { decode(file, width).apply { prepareToDraw() }.asImageBitmap() }.onFailure { file.delete() }.getOrNull() }
    }

    /** How much may be kept, or null while that is not known. Then no picture is deleted to make room. */
    @Volatile private var diskMax: Long? = null
    private val added = java.util.concurrent.atomic.AtomicLong()

    fun limit(mebibytes: Int?) {
        diskMax = mebibytes?.let { it.toLong() shl 20 }
        if (mebibytes != null) scope.launch(Dispatchers.IO) { tidy() }
    }

    private fun tidy() {
        val most = diskMax ?: return
        // A picture that is shown meanwhile gets a new time, and a sort fails when the times change under it. So each is read once.
        val files = shelf.folder.listFiles()?.filterNot { it.name.startsWith("part") }?.map { it to it.lastModified() }?.sortedByDescending { it.second } ?: return
        var held = 0L
        for ((file) in files) { held += file.length(); if (held > most) file.delete() }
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
                    val most = diskMax
                    if (committed && added.addAndGet(file.length()) >= (most ?: Long.MAX_VALUE) / 8 && added.getAndSet(0) > 0) {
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

    internal companion object {
        const val FLICKS = 6
        const val BYTES_MAX = 12L shl 20
        /** No picture is drawn taller than this many pixels. */
        const val SIDE_MAX = 4_096
        /** When the signature of an address runs out, or 0 when it doesn't say. */
        private fun until(url: String) = Regex("[?&]oe=([0-9A-Fa-f]{1,15})(?:&|$)").find(url)?.groupValues?.get(1)?.toLong(16) ?: 0L
        /** An address without its signature, which changes with every answer. `stp` says which cut of the picture it is. */
        fun name(url: String): String = url.substringBefore('?').substringAfter("//").substringAfter('/') + " " + Regex("[?&]stp=([^&]*)").find(url)?.groupValues?.get(1).orEmpty()
    }
}

/**
 * Lets [most] works run at once. Those for the screen go first, in order, and among them the small ones wait for the large.
 * At most [few] small ones run at once: a row of faces above the first post would otherwise take every place before the post
 * is asked for. After [turns] large ones went ahead of a small one that could have started, the oldest small one gets a turn,
 * so faces also come while large pictures keep coming. Work that is not for the screen starts only when no such work is left, and never more than [spare], so a
 * reader who moves on finds room at once.
 */
private class Lane(private val most: Int, private val few: Int, private val spare: Int, private val turns: Int) {
    private class Turn(val work: Any, var seen: Boolean, val small: Boolean) { val come = CompletableDeferred<Unit>() }
    private val waiting = ArrayDeque<Turn>()
    private val running = ArrayList<Turn>(most)
    /** How many large ones started in a row while a small one could have. */
    private var passed = 0

    suspend fun <T> pass(work: Any, seen: Boolean, small: Boolean, run: suspend () -> T): T {
        val turn = Turn(work, seen, small)
        synchronized(this) { waiting.addLast(turn); start() }
        // Whoever leaves while waiting gives up the turn, also one that was handed over just before.
        try { turn.come.await(); return run() } finally { synchronized(this) { if (!running.remove(turn)) waiting.remove(turn); start() } }
    }

    private fun start() {
        while (true) {
            if (running.size >= most) return
            val large = waiting.firstOrNull { it.seen && !it.small }
            val small = waiting.firstOrNull { it.seen && it.small }?.takeIf { running.count(Turn::small) < few }
            passed = if (small == null || large == null || passed >= turns) 0 else passed + 1
            val next = (if (passed > 0) large else small ?: large)
                ?: waiting.firstOrNull()?.takeIf { !it.seen && running.size < spare && running.none(Turn::seen) } ?: return
            waiting.remove(next)
            running.add(next)
            next.come.complete(Unit)
        }
    }

    fun move(work: Any, seen: Boolean) = synchronized(this) {
        for (turn in running) if (turn.work === work) turn.seen = seen
        for (turn in waiting.filter { it.work === work && it.seen != seen }) { waiting.remove(turn); turn.seen = seen; if (seen) waiting.addLast(turn) else waiting.addFirst(turn) }
        start()
    }
}

val LocalImages = staticCompositionLocalOf<Images> { error("No image loader") }

/**
 * Whether the page belongs to a tab that is out of sight. It is read while something runs and not while the page is built, so changing
 * tabs builds nothing again.
 */
val LocalAway = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** Runs [work] while the page is not out of sight. Null when it was left before the end. */
internal suspend fun <T> State<Boolean>.near(work: suspend () -> T): T? = coroutineScope {
    val job = async { work() }
    val leave = launch { snapshotFlow { value }.first { it }; job.cancel() }
    try { job.await() } catch (left: CancellationException) { currentCoroutineContext().ensureActive(); null } finally { leave.cancel() }
}

/** The picture that one place shows. */
@Stable
internal class PictureSpot(private val images: Images, private val away: State<Boolean>, first: ImageBitmap?) : RememberObserver {
    var picture by mutableStateOf(first)
    /** How often it was given back. */
    var lost by mutableIntStateOf(0)
        private set
    /** Memory is short. What is out of sight reads its picture again when it is shown. */
    fun give() { if (away.value && picture != null) { picture = null; lost++ } }
    override fun onRemembered() { images.places += this }
    override fun onForgotten() { images.places -= this }
    override fun onAbandoned() = Unit
}

/**
 * Draws a picture [width] pixels wide, cropped to fill its place or whole when [fit]. Only drawing runs again when it arrives.
 * Until then it shows [before], when a list already loaded that at [beforeWidth]. A new number in [again] tries once more,
 * and [done] hears each time whether the picture came. One that did not come is asked for again by a tap on its empty place,
 * which still does what the tap does there, and once by itself when it next comes on screen.
 */
@Composable
fun Picture(url: String, width: Int, modifier: Modifier = Modifier, shape: Shape = RectangleShape, label: String? = null, back: Color = colors.field, fit: Boolean = false,
            before: String = "", beforeWidth: Int = 0, again: Int = 0, done: ((Boolean) -> Unit)? = null) {
    val images = LocalImages.current
    val away = LocalAway.current
    // A new answer signs the address again. It is the same picture then, and what is drawn stays.
    val name = remember(url) { Images.name(url) }
    val held = remember(name, width) { PictureSpot(images, away, images.ready(url, width)) }
    val small = remember(name) { if (before.isNotEmpty() && held.picture == null) images.ready(before, beforeWidth) else null }
    val shown = remember(name) { androidx.compose.animation.core.Animatable(if (held.picture == null) 0f else 1f) }
    var failed by remember(url, width) { mutableStateOf(false) }
    var tries by remember(url, width) { mutableIntStateOf(0) }
    LaunchedEffect(url, width, again, tries, images.round, held.lost) {
        failed = false
        // A page out of sight loads nothing. It goes on when it is shown again.
        while (held.picture == null && url.isNotEmpty() && !failed) {
            if (away.value) snapshotFlow { away.value }.first { !it }
            held.picture = away.near { images.load(url, width) }
            if (held.picture == null) if (away.value) images.leave(url, width) else failed = true
        }
        done?.invoke(held.picture != null)
    }
    // It fades in whenever there is a picture, also when the reason to load it changed on the way.
    LaunchedEffect(held, shown) {
        if (shown.value == 1f) return@LaunchedEffect
        snapshotFlow { held.picture != null }.first { it }
        away.near { shown.animateTo(1f, Motion.pick()) }
        shown.snapTo(1f)
    }
    Canvas(modifier.then(if (failed) Modifier.retry(width >= SMALL) { tries++ } else Modifier).then(if (label.isNullOrEmpty()) Modifier else Modifier.semantics { contentDescription = label }).clip(shape)) {
        // A picture that hides all of its bed is drawn without one.
        if (fit || shown.value < 1f || held.picture?.asAndroidBitmap()?.hasAlpha() != false) drawRect(back)
        small?.let { if (shown.value < 1f) place(it, 1f, fit) }
        held.picture?.let { place(it, shown.value, fit) }
    }
}

/**
 * Only an empty place has this, and each attempt starts it over. So it asks by itself once for each time the place was off
 * the screen and came back. It watches the tap and leaves it to whoever owns the place.
 */
@Composable
private fun Modifier.retry(large: Boolean, run: () -> Unit): Modifier {
    val latest by rememberUpdatedState(run)
    var seen by remember { mutableStateOf<Boolean?>(null) }
    var left by remember { mutableStateOf(false) }
    val front = LocalFront.current
    LaunchedEffect(seen, front) {
        val now = seen ?: return@LaunchedEffect
        if (!now || !front) left = true else if (left) { left = false; latest() }
    }
    return onGloballyPositioned { seen = !it.boundsInWindow().isEmpty }
        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(false); if (waitForUpOrCancellation() != null) latest() } }
        .then(if (large) Modifier.semantics { customActions = listOf(CustomAccessibilityAction("Load the picture again") { latest(); true }) } else Modifier)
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

/** What a list or an album asks for before it is seen. When its page goes out of sight, what has not come yet is not fetched any more. */
class Early(private val images: Images) {
    private val asked = ArrayDeque<Pair<String, Int>>()

    fun soon(url: String, width: Int) {
        if (images.ready(url, width) != null) return
        if (asked.size == 16) asked.removeFirst()
        asked.addLast(url to width)
        images.soon(url, width)
    }

    fun drop() { asked.forEach { (url, width) -> images.leave(url, width) }; asked.clear() }
}

@Composable
fun rememberEarly(app: App): Early {
    val away = LocalAway.current
    val early = remember(app) { Early(app.images) }
    LaunchedEffect(early, away) { snapshotFlow { away.value }.collect { if (it) early.drop() } }
    return early
}
