package applet

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// Store each point as one integer so a drawing fits in a draft's metadata.
private const val EDGE = 1023
private const val MAX_POINTS = 2400
private const val MAX_STROKES = 64
private const val MAX_TEXT = 120
private val inks = listOf("White" to -1, "Black" to 0xFF151515.toInt(), "Yellow" to 0xFFFFDF44.toInt(),
    "Coral" to 0xFFFF5261.toInt(), "Blue" to 0xFF488CFF.toInt(), "Mint" to 0xFF64E5C3.toInt())

internal fun storyPoint(x: Float, y: Float): Int =
    ((x.coerceIn(0f, 1f) * EDGE).roundToInt() shl 10) or (y.coerceIn(0f, 1f) * EDGE).roundToInt()

internal class StrokeLine(val color: Int) {
    val points = mutableStateListOf<Int>()
}

internal class StoryArt {
    var words by mutableStateOf("")
    var position by mutableFloatStateOf(.5f)
    var textColor by mutableIntStateOf(-1)
    var pen by mutableIntStateOf(-1)
    val strokes = mutableStateListOf<StrokeLine>()
    private var count by mutableIntStateOf(0)
    val full get() = count >= MAX_POINTS || strokes.size >= MAX_STROKES

    fun add(point: Int, start: Boolean, color: Int = pen): Boolean {
        if (point !in 0..0xfffff || count >= MAX_POINTS || start && strokes.size >= MAX_STROKES) return false
        if (start) strokes.add(StrokeLine(color))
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
    fun draw(canvas: Canvas, width: Float, height: Float) {
        if (strokes.isNotEmpty()) {
            val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = width * .011f
            }
            val path = Path()
            for (stroke in strokes) {
                brush.color = stroke.color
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
        if (words.isBlank()) return
        // Lay out at export resolution so line breaks are identical on a small screen.
        val brush = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 64f
            isFakeBoldText = true
            setShadowLayer(8f, 0f, 2f, if (textColor == inks[1].second) -1 else 0xFF111111.toInt())
        }
        val layout = StaticLayout.Builder.obtain(words, 0, words.length, brush, 960)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val scale = minOf(width / 1080f, height * .8f / layout.height.coerceAtLeast(1))
        val block = layout.height * scale
        canvas.save()
        canvas.translate((width - 960 * scale) / 2f, (height * position - block / 2f).coerceIn(0f, height - block))
        canvas.scale(scale, scale)
        layout.draw(canvas)
        canvas.restore()
    }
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

@Composable
internal fun ArtControls(app: App, art: StoryArt, drawing: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (drawing) {
                Button("Undo", enabled = art.strokes.isNotEmpty(), small = true) { art.undo() }
                Label(if (art.full) "Drawing full. Undo to continue." else "Draw on the photo", Modifier.padding(start = 12.dp), 14, colors.quiet)
            } else {
                Button(if (art.words.isEmpty()) "Add text" else "Edit text", small = true) {
                    app.show {
                        val field = remember { TextFieldState(art.words) }
                        SheetTitle("Story text")
                        Typing(field, "Write on your story", Modifier.fillMaxWidth().padding(16.dp), lines = 4)
                        val length = field.text.length
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label("$length / $MAX_TEXT", Modifier.weight(1f), 14, if (length > MAX_TEXT) colors.danger else colors.quiet)
                            Button("Done", enabled = length <= MAX_TEXT, small = true) {
                                art.words = field.text.toString().trim().replace(Regex("[\\r\\n]+"), " ")
                                app.hide()
                            }
                        }
                    }
                }
                if (art.words.isNotEmpty()) {
                    Tap(Icons.ArrowUp, "Move story text up") { art.position = (art.position - .08f).coerceAtLeast(.08f) }
                    Tap(Icons.ArrowDown, "Move story text down") { art.position = (art.position + .08f).coerceAtMost(.92f) }
                    Tap(Icons.Trash, "Remove story text") { art.words = "" }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            for ((name, ink) in inks) {
                val active = ink == if (drawing) art.pen else art.textColor
                Box(Modifier.size(48.dp).clip(CircleShape).selectable(active, role = Role.RadioButton) {
                    if (drawing) art.pen = ink else art.textColor = ink
                }.semantics { contentDescription = name }, Alignment.Center) {
                    Box(Modifier.size(32.dp).background(Color(ink), CircleShape)
                        .border(if (active) 3.dp else 1.dp, if (active) colors.action else colors.divider, CircleShape))
                }
            }
        }
    }
}
