package applet

import android.content.ContentResolver
import android.content.Context
import android.graphics.*
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Make(val label: String, val glyph: Glyph) { POST("Post", Icons.Photo), STORY("Story", Icons.Spark), REEL("Reel", Icons.Reels) }

/** The shape every photo and video of a post is cut to. 0 follows the first one. */
enum class Format(val label: String, val ratio: Float) {
    ORIGINAL("Original", 0f), SQUARE("1:1", 1f), PORTRAIT("4:5", .8f), TALL("9:16", 9f / 16), WIDE("16:9", 16f / 9),
}

/** Something the reader can turn up or down, from -1 to 1, or from 0 to 1. */
enum class Level(val label: String, val both: Boolean = true) {
    LIGHT("Brightness"), CONTRAST("Contrast"), FADE("Fade", false), COLOUR("Saturation"), WARMTH("Temperature"), EDGES("Vignette", false),
}

/** A look for a photo, as the matrix it is drawn through. */
enum class Filter(val label: String, private val build: () -> ColorMatrix) {
    NONE("Original", { ColorMatrix() }),
    SOFT("Aden", { colour(.85f).apply { postConcat(contrast(.88f, 14f)) } }),
    VIVID("Clarendon", { colour(1.4f).apply { postConcat(contrast(1.08f)) } }),
    FADED("Crema", { colour(.7f).apply { postConcat(contrast(.8f, 26f)) } }),
    COOL("Gingham", { scaled(.9f, 1f, 1.12f, 2f) }),
    WARM("Juno", { scaled(1.1f, 1.02f, .88f, 4f) }),
    LARK("Lark", { colour(1.12f).apply { postConcat(scaled(1.02f, 1.08f, 1.06f, 10f)) } }),
    LUDWIG("Ludwig", { colour(.92f).apply { postConcat(scaled(1.1f, 1.03f, .98f, -2f)) } }),
    MONO("Moon", { colour(0f).apply { postConcat(contrast(1.08f, 6f)) } }),
    DUSK("Perpetua", { colour(.8f).apply { postConcat(scaled(1.05f, .92f, 1.12f, -4f)) } }),
    SEPIA("Reyes", { ColorMatrix(floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f, .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)) }),
    ROSE("Slumber", { scaled(1.08f, .95f, 1.02f, 6f) });

    val matrix: FloatArray by lazy(LazyThreadSafetyMode.NONE) { build().array }
}

private fun colour(level: Float) = ColorMatrix().apply { setSaturation(level) }
private fun scaled(red: Float, green: Float, blue: Float, lift: Float = 0f) = ColorMatrix(floatArrayOf(red, 0f, 0f, 0f, lift, 0f, green, 0f, 0f, lift, 0f, 0f, blue, 0f, lift, 0f, 0f, 0f, 1f, 0f))
private fun contrast(level: Float, lift: Float = 0f) = (128f * (1 - level) + lift).let { scaled(level, level, level, it) }

/** Someone named on a photo, at a place given as a part of its width and height. */
class Face(val who: Author, val x: Float, val y: Float)

/** One photo or video the reader chose, with everything they changed. The file itself is never touched. */
@Stable
class Item(val uri: Uri, val film: Boolean, val width: Int, val height: Int, val length: Long, val thumb: Bitmap) {
    val key: String = UUID.randomUUID().toString()
    /** A larger picture of it. Only the one on screen has it. */
    var still by mutableStateOf<Bitmap?>(null)
    /** How many pages show the larger picture now. */
    internal var viewers = 0
    var zoom by mutableFloatStateOf(1f)
    /** The middle of what is kept, as a part of the turned picture. */
    var x by mutableFloatStateOf(.5f)
    var y by mutableFloatStateOf(.5f)
    /** Quarter turns to the right. */
    var turns by mutableIntStateOf(0)
    var filter by mutableStateOf(Filter.NONE)
    var strength by mutableFloatStateOf(1f)
    val levels = mutableStateMapOf<Level, Float>()
    var from by mutableLongStateOf(0L)
    var until by mutableLongStateOf(length)
    var sound by mutableStateOf(true)
    /** The moment whose picture stands for the video, or -1 for Instagram's choice. */
    var cover by mutableLongStateOf(-1L)
    /** The moment to show while an edge is being moved, or -1. */
    var scrub by mutableLongStateOf(-1L)
    /** A picture of the reader's own that stands for the video instead of one of its moments. */
    var poster by mutableStateOf<Poster?>(null)
    /** Small pictures along the video, by their place from 0 to [MOMENTS] - 1. */
    val moments = mutableStateMapOf<Int, Bitmap>()
    /** The small picture that stands for it, close to the chosen cover of a video. */
    private val face: Bitmap get() = if (cover < 0) thumb else moments[(cover * MOMENTS / length.coerceAtLeast(1)).toInt().coerceIn(0, MOMENTS - 1)] ?: thumb
    internal val art by lazy { StoryArt() }
    val alt = TextFieldState()
    val people = mutableStateListOf<Face>()

    val across get() = if (turns % 2 == 0) width else height
    val down get() = if (turns % 2 == 0) height else width
    val kept get() = until - from

    /** The part of the turned picture that is kept. Below a zoom of 1 it is larger than the picture. */
    fun frame(ratio: Float): RectF {
        val wide = min(across.toFloat(), down * ratio) / zoom
        val high = wide / ratio
        val left = if (wide >= across) (across - wide) / 2 else (x * across - wide / 2).coerceIn(0f, across - wide)
        val top = if (high >= down) (down - high) / 2 else (y * down - high / 2).coerceIn(0f, down - high)
        return RectF(left, top, left + wide, top + high)
    }

    /** Moves the frame by a part of its own size and zooms it, staying on the picture. */
    fun move(ratio: Float, dx: Float, dy: Float, by: Float, least: Float) {
        zoom = (zoom * by).coerceIn(least, 5f)
        val frame = frame(ratio)
        x = part(frame.centerX() - dx * frame.width(), frame.width(), across)
        y = part(frame.centerY() - dy * frame.height(), frame.height(), down)
    }

    /** Draws the small picture of it as others will first see it. */
    fun small(canvas: Canvas, ratio: Float, wide: Float, back: Int = 0) {
        val own = poster
        if (own != null) fill(canvas, own.thumb, ratio, wide) else paint(canvas, face, this, ratio, wide, back)
    }

    private fun part(centre: Float, size: Float, whole: Int) = if (size >= whole) .5f else centre.coerceIn(size / 2, whole - size / 2) / whole

    fun turn() { turns = (turns + 1) % 4; val old = x; x = 1 - y; y = old }

    /** From a picture of [w] by [h] of this item to an output of [out] pixels across. */
    fun matrix(w: Int, h: Int, ratio: Float, out: Float) = Matrix().apply {
        val frame = frame(ratio)
        setScale(width.toFloat() / w, height.toFloat() / h)
        postRotate(turns * 90f)
        when (turns) { 1 -> postTranslate(height.toFloat(), 0f); 2 -> postTranslate(width.toFloat(), height.toFloat()); 3 -> postTranslate(0f, width.toFloat()) }
        postTranslate(-frame.left, -frame.top)
        (out / frame.width()).let { postScale(it, it) }
    }

    /** The chosen look and levels in one matrix, or null when the colours stay as they are. */
    fun colours(look: Filter = filter, much: Float = strength): ColorMatrix? {
        val light = levels[Level.LIGHT] ?: 0f; val contrast = levels[Level.CONTRAST] ?: 0f; val colour = levels[Level.COLOUR] ?: 0f
        val warm = levels[Level.WARMTH] ?: 0f; val fade = levels[Level.FADE] ?: 0f
        if (look == Filter.NONE && light == 0f && contrast == 0f && colour == 0f && warm == 0f && fade == 0f) return null
        val plain = ColorMatrix().array
        return ColorMatrix(FloatArray(20) { plain[it] + (look.matrix[it] - plain[it]) * much }).apply {
            if (colour != 0f) postConcat(colour(1 + colour))
            if (contrast != 0f) postConcat(contrast(1 + contrast * .5f))
            if (warm != 0f) postConcat(scaled(1 + warm * .14f, 1f, 1 - warm * .14f))
            if (fade != 0f) postConcat(scaled(1 - fade * .3f, 1 - fade * .3f, 1 - fade * .3f, fade * 44f))
            if (light != 0f) postConcat(scaled(1f, 1f, 1f, light * 70f))
        }
    }
}

/** How many moments of a video are shown side by side. */
const val MOMENTS = 7

/** A picture chosen as the cover of a video. */
class Poster(val uri: Uri, val thumb: Bitmap)

/** Draws the middle of [picture] over the whole of a frame. */
fun fill(canvas: Canvas, picture: Bitmap, ratio: Float, wide: Float) {
    val high = wide / ratio
    val scale = max(wide / picture.width, high / picture.height)
    val left = (wide - picture.width * scale) / 2; val top = (high - picture.height * scale) / 2
    canvas.save()
    canvas.clipRect(0f, 0f, wide, high)
    canvas.drawBitmap(picture, null, RectF(left, top, left + picture.width * scale, top + picture.height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
    canvas.restore()
}

/** Draws [item] as it will be sent. The screen and the file use the same lines, so both look the same. */
fun paint(canvas: Canvas, picture: Bitmap, item: Item, ratio: Float, wide: Float, back: Int, look: Filter = item.filter, much: Float = item.strength) {
    val high = wide / ratio
    canvas.save()
    canvas.clipRect(0f, 0f, wide, high)
    canvas.drawColor(back)
    val brush = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    item.colours(look, much)?.let { brush.colorFilter = ColorMatrixColorFilter(it) }
    canvas.drawBitmap(picture, item.matrix(picture.width, picture.height, ratio, wide), brush)
    val edges = item.levels[Level.EDGES] ?: 0f
    if (edges > 0f) canvas.drawRect(0f, 0f, wide, high, Paint().apply {
        shader = RadialGradient(wide / 2, high / 2, max(wide, high) * .75f, intArrayOf(0, 0, Color.argb((edges * 190).toInt(), 0, 0, 0)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
    })
    canvas.restore()
}

/** The editable revision. A saved revision keeps its own media and settings. */
@Stable
class Draft(val make: Make, items: List<Item>) {
    internal var saved: java.io.File? = null
    /** It went to Instagram's app, and nobody has said since whether it was shared. */
    internal var unsure = false
    /** The camera's own file behind it. It stays until there is a copy of the draft or the reader discards it. */
    internal var shot: java.io.File? = null
    /** It comes from what this phone kept, so it shows only once both pages are proven. */
    internal var held = false
    internal val private get() = held || saved != null
    /** What its stored copy holds, as it was opened. Null while there is none. */
    internal var kept: String? = null
    /** What it held when it was first opened to be edited. */
    internal var fresh: String? = null
    /** Nothing was changed since it was opened, so its stored copy, if there is one, is still all of it. */
    internal val unchanged get() = (if (saved != null) kept else fresh) == content()
    val items = mutableStateListOf<Item>().apply { addAll(items) }
    /** What was taken out last. It can come back until something else is changed. */
    internal var removed by mutableStateOf<Removed?>(null)
    var current by mutableIntStateOf(0)
    var shape by mutableStateOf(Format.ORIGINAL)
    val words = TextFieldState()
    var place by mutableStateOf<Venue?>(null)
    val mates = mutableStateListOf<Author>()
    var ai by mutableStateOf(false)
    var quiet by mutableStateOf(false)
    var closed by mutableStateOf(false)
    var captions by mutableStateOf(false)
    /** When Instagram shares it, in seconds. Null for at once. */
    var at by mutableStateOf<Long?>(null)
    /** The song to look for in Instagram's app, in words. */
    var music by mutableStateOf("")
    /** What a reel's own sound is called. Empty for the name Instagram gives it. */
    var title by mutableStateOf("")
    /** Only close friends see it. */
    var near by mutableStateOf(false)
    /** A reel also stands on the profile's grid, and others may use it. Both hold until the reader says no. */
    var grid by mutableStateOf(true)
    var reuse by mutableStateOf(true)
    /** Around a story's photo when it does not fill the screen. */
    var back by mutableIntStateOf(Color.BLACK)

    val item get() = items[current.coerceIn(0, items.lastIndex)]
    /** Instagram makes one video alone into a reel. */
    val name get() = if (make == Make.STORY) "story" else if (reel) "reel" else "post"
    val reel get() = make != Make.STORY && items.size == 1 && items[0].film

    val ratio: Float get() = when {
        make == Make.STORY -> 9f / 16
        shape != Format.ORIGINAL -> shape.ratio
        else -> items[0].let { (it.across.toFloat() / it.down).coerceIn(if (reel) 9f / 16 else .8f, 1.91f) }
    }

    /** What Instagram would refuse, in words, or null. */
    val problem: String? get() {
        val long = items.indexOfFirst { it.film && it.kept > (if (reel) 1_200_000 else 60_000) + 500 }
        val short = items.indexOfFirst { it.film && it.kept < 3_000 }
        return when {
            long >= 0 -> if (reel) "A reel can be 20 minutes long" else "Video ${long + 1} is longer than a minute. Trim it first."
            short >= 0 -> if (reel) "The video has to be at least 3 seconds long" else "Video ${short + 1} is shorter than 3 seconds"
            else -> null
        }
    }
}

/** An [item] that was taken out of a draft at [at], and all that was [left] then. */
internal class Removed(val item: Item, val at: Int, val left: String)

/** A place, and the words that found it. */
class Venue(val id: String, val name: String, val note: String, val words: String)

/** Reads what the reader picked. Null for a file that the phone cannot open. */
suspend fun readItem(context: Context, uri: Uri, video: Boolean? = null): Item? = withContext(Dispatchers.IO) {
    try {
        if (video ?: context.contentResolver.getType(uri).orEmpty().startsWith("video/")) reader(context, uri) { film ->
            val turned = (film.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
            val w = film.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
            val h = film.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
            val length = film.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            Item(uri, true, if (turned) h else w, if (turned) w else h, length, shot(film, 0, 320)!!)
        } else photo(context.contentResolver, uri, 320).let { (picture, size) -> Item(uri, false, size.x, size.y, 0, picture) }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
}

fun <T> reader(context: Context, uri: Uri, work: (MediaMetadataRetriever) -> T): T {
    val film = MediaMetadataRetriever()
    try { film.setDataSource(context, uri); return work(film) } finally { film.release() }
}

/** One picture out of a video, no longer than [most] on its long side. */
fun shot(film: MediaMetadataRetriever, at: Long, most: Int, exact: Boolean = false): Bitmap? {
    val how = if (exact) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
    val found = (if (Build.VERSION.SDK_INT >= 27) film.getScaledFrameAtTime(at * 1000, how, most, most) else film.getFrameAtTime(at * 1000, how)) ?: return null
    val scale = most.toFloat() / max(found.width, found.height)
    return if (scale >= 1f) found else Bitmap.createScaledBitmap(found, (found.width * scale).roundToInt(), (found.height * scale).roundToInt(), true)
}

/** A photo the right way up, no longer than [most] on its long side, with the size of the whole one. */
fun photo(files: ContentResolver, uri: Uri, most: Int): Pair<Bitmap, Point> {
    val whole = Point()
    if (Build.VERSION.SDK_INT >= 28) {
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(files, uri)) { decoder, info, _ ->
            whole.set(info.size.width, info.size.height)
            val scale = min(1f, most.toFloat() / max(whole.x, whole.y))
            decoder.setTargetSize((whole.x * scale).roundToInt().coerceAtLeast(1), (whole.y * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        if ((picture.width > picture.height) != (whole.x > whole.y)) whole.set(whole.y, whole.x)
        return picture to whole
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    files.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    val turn = files.openInputStream(uri)!!.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
    val half = BitmapFactory.Options().apply { inSampleSize = 1; while (max(bounds.outWidth, bounds.outHeight) / (inSampleSize * 2) >= most) inSampleSize *= 2 }
    val raw = files.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, half)!! }
    val scale = min(1f, most.toFloat() / max(raw.width, raw.height))
    val matrix = Matrix().apply { setScale(scale, scale); when (turn) { 3 -> postRotate(180f); 6 -> postRotate(90f); 8 -> postRotate(270f); 2 -> postScale(-1f, 1f); 4 -> postScale(1f, -1f) } }
    if (turn == 6 || turn == 8) whole.set(bounds.outHeight, bounds.outWidth) else whole.set(bounds.outWidth, bounds.outHeight)
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true) to whole
}
