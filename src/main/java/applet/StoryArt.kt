package applet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import applet.android.R
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

// Store each point as one integer so a drawing fits in a draft's metadata.
private const val EDGE = 1023
private const val MAX_POINTS = 2400
private const val MAX_STROKES = 64
internal const val MAX_TEXT = 120

/** The colours of text and pen, by name. */
internal val inks = listOf("Cream" to 0xFFFBF7EF.toInt(), "Peach" to 0xFFECC6A0.toInt(), "Red" to 0xFFA0322F.toInt(),
    "Wine" to 0xFF5E1A14.toInt(), "Indigo" to 0xFF4E4A78.toInt(), "Black" to 0xFF22100C.toInt())

/** Whether text in [ink] needs a light plate behind it. */
internal fun deep(ink: Int) = android.graphics.Color.luminance(ink) < .3f

/** How the words of a story are written. */
internal enum class Hand(val label: String) {
    CLEAN("Clean"), MONO("Mono"), HEAVY("Heavy"), OUTLINE("Outline");

    fun face(context: Context): Typeface = when (this) {
        MONO -> context.resources.getFont(R.font.ibm_plex_mono)
        HEAVY -> Typeface.create("sans-serif-black", Typeface.NORMAL)
        else -> context.resources.getFont(R.font.zen_maru_bold)
    }
}

internal fun storyPoint(x: Float, y: Float): Int =
    ((x.coerceIn(0f, 1f) * EDGE).roundToInt() shl 10) or (y.coerceIn(0f, 1f) * EDGE).roundToInt()

internal class StrokeLine(val color: Int, val wide: Boolean = false) {
    val points = mutableStateListOf<Int>()
}

internal class StoryArt {
    var words by mutableStateOf("")
    var hand by mutableStateOf(Hand.CLEAN)
    /** The middle of the text, as a part of the frame. */
    var across by mutableFloatStateOf(.5f)
    var position by mutableFloatStateOf(.5f)
    var size by mutableFloatStateOf(1f)
    var textColor by mutableIntStateOf(inks[0].second)
    var pen by mutableIntStateOf(inks[1].second)
    /** The next stroke is wide and lets the picture through. */
    var marker by mutableStateOf(false)
    val strokes = mutableStateListOf<StrokeLine>()
    private var count by mutableIntStateOf(0)
    val full get() = count >= MAX_POINTS || strokes.size >= MAX_STROKES
    val empty get() = words.isBlank() && strokes.isEmpty()
    /** Where the text was last drawn, as parts of the frame. */
    private val box = RectF()

    fun holds(x: Float, y: Float) = words.isNotBlank() && box.contains(x, y)

    fun add(point: Int, start: Boolean, color: Int = pen, wide: Boolean = marker): Boolean {
        if (point !in 0..0xfffff || count >= MAX_POINTS || start && strokes.size >= MAX_STROKES) return false
        if (start) strokes.add(StrokeLine(color, wide))
        val stroke = strokes.lastOrNull() ?: return false
        if (stroke.points.lastOrNull() != point) {
            stroke.points.add(point)
            count++
        }
        return true
    }

    fun undo() {
        if (strokes.isNotEmpty()) count -= strokes.removeAt(strokes.lastIndex).points.size
    }

    /** Coordinates belong to the final frame, independent of the photo's crop. */
    fun draw(canvas: Canvas, width: Float, height: Float, context: Context, text: Boolean = true) {
        if (strokes.isNotEmpty()) {
            val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val path = Path()
            for (stroke in strokes) {
                brush.color = stroke.color
                brush.alpha = if (stroke.wide) 130 else 255
                brush.strokeWidth = width * if (stroke.wide) .045f else .014f
                path.rewind()
                stroke.points.forEachIndexed { index, point ->
                    val x = (point ushr 10) * width / EDGE
                    val y = (point and EDGE) * height / EDGE
                    when {
                        stroke.points.size == 1 -> canvas.drawPoint(x, y, brush)
                        index == 0 -> path.moveTo(x, y)
                        else -> path.lineTo(x, y)
                    }
                }
                canvas.drawPath(path, brush)
            }
        }
        if (words.isBlank() || !text) return
        // Lay out at export resolution so line breaks are identical on a small screen.
        val brush = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 88f
            typeface = hand.face(context)
            if (hand == Hand.OUTLINE) { style = Paint.Style.STROKE; strokeWidth = 5f; strokeJoin = Paint.Join.ROUND }
        }
        val layout = StaticLayout.Builder.obtain(words, 0, words.length, brush, 860).build()
        val wide = ceil((0 until layout.lineCount).maxOf { layout.getLineWidth(it) }) + 2 * SIDE
        val high = layout.height + 2f * SIDE * .6f
        val scale = minOf(width / 1080f * size, height * .8f / high)
        val left = width * across - wide * scale / 2
        val top = height * position - high * scale / 2
        box.set(left / width, top / height, (left + wide * scale) / width, (top + high * scale) / height)
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(scale, scale)
        if (hand != Hand.OUTLINE) canvas.drawRoundRect(0f, 0f, wide, high, 9f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (deep(textColor)) 0xF2FBF7EF.toInt() else 0xF222100C.toInt() })
        canvas.translate(SIDE, SIDE * .6f)
        layout.draw(canvas)
        canvas.restore()
    }

    private companion object { const val SIDE = 42f }
}

internal fun Modifier.sketch(art: StoryArt) = pointerInput(art) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        val started = art.add(storyPoint(down.position.x / size.width, down.position.y / size.height), true)
        do {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (started) art.add(storyPoint(change.position.x / size.width, change.position.y / size.height), false)
            change.consume()
        } while (change.pressed)
    }
}

/**
 * A finger on the text moves it and two make it larger. Beside it they frame the photo. A tap on the text calls [edit].
 * [held] hears whether the text is being moved, and [middle] when it comes to rest on the middle line.
 */
internal fun Modifier.arrange(item: Item, ratio: Float, held: (Boolean) -> Unit, middle: () -> Unit, edit: () -> Unit) = pointerInput(item, ratio) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val art = item.art
        val text = art.holds(down.position.x / size.width, down.position.y / size.height)
        var way = Offset.Zero
        var moving = false
        var across = art.across
        do {
            val event = awaitPointerEvent()
            val pan = event.calculatePan()
            way += pan
            if (!moving && (way.getDistance() > viewConfiguration.touchSlop || event.changes.count { it.pressed } > 1)) { moving = true; if (text) held(true) }
            if (moving && text) {
                across = (across + pan.x / size.width).coerceIn(0f, 1f)
                val next = if (abs(across - .5f) < .02f) .5f else across
                if (next == .5f && art.across != .5f) middle()
                art.across = next
                art.position = (art.position + pan.y / size.height).coerceIn(.04f, .96f)
                art.size = (art.size * event.calculateZoom()).coerceIn(.5f, 3f)
            } else if (moving) item.move(ratio, pan.x / size.width, pan.y / size.height, event.calculateZoom(), .4f)
            event.changes.forEach { if (moving) it.consume() }
        } while (event.changes.any { it.pressed })
        if (moving && text) held(false) else if (!moving && text) edit()
    }
}
