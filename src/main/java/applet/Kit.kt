package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Pieces every screen shares. Colours come from Theme.kt.

/** 3 dp corners on controls, cards and pictures; 8 dp only at the top of a sheet. */
val Control = RoundedCornerShape(3.dp)

object Motion {
    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    fun <T> page(): TweenSpec<T> = tween(180, easing = ease)
    fun <T> rise(): TweenSpec<T> = tween(200, easing = ease)
    fun <T> fall(): TweenSpec<T> = tween(180, easing = ease)
    fun <T> quick(): TweenSpec<T> = tween(160, easing = ease)
}

/** A soft tint on press and focus. Clip the target before making it clickable. */
object Press : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1
}

private class PressNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val level = Animatable(0f)
    override fun onAttach() {
        coroutineScope.launch {
            val held = mutableSetOf<Interaction>()
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> held.add(event)
                    is PressInteraction.Release -> held.remove(event.press)
                    is PressInteraction.Cancel -> held.remove(event.press)
                    is FocusInteraction.Focus -> held.add(event)
                    is FocusInteraction.Unfocus -> held.remove(event.focus)
                }
                val target = if (held.isEmpty()) 0f else 1f
                launch { level.animateTo(target, tween(if (target > 0) 60 else 200)) }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (level.value > 0f) drawRect(Color.Gray, alpha = .14f * level.value)
    }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Int = 16, color: Color = colors.text, weight: FontWeight = FontWeight.Normal,
          lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.36f, mono: Boolean = false, tracking: TextUnit = TextUnit.Unspecified) =
    BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, style = style(size, color, weight, align, height, if (mono) fonts.mono else fonts.body, tracking))

@Composable
fun style(size: Int, color: Color, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.36f,
          family: FontFamily = fonts.body, tracking: TextUnit = TextUnit.Unspecified) =
    remember(size, color, weight, align, height, family, tracking) { TextStyle(color, size.sp, weight, fontFamily = family, lineHeight = height.sp, textAlign = align, letterSpacing = tracking) }

/** A small uppercase label in the fixed-width family, the eyebrow over a title or beside a mark. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = colors.quiet, size: Int = 11) =
    Label(text, modifier, size, color, FontWeight.Medium, lines = 1, mono = true, tracking = 0.08.em)

/** Text whose links react. A touch anywhere else belongs to whatever holds the text. */
@Composable
fun Linked(words: Words, size: Int, height: Float, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, cut: ((Boolean) -> Unit)? = null, open: ((Span) -> Unit)? = null) {
    val laid = remember { arrayOfNulls<TextLayoutResult>(1) }
    val links = open != null && words.spans.any { it.to.isNotEmpty() }
    val text: AnnotatedString = words.styled(colors.link)
    BasicText(text, if (!links) modifier else modifier.pointerInput(words) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val layout = laid[0] ?: return@awaitEachGesture
            val line = layout.getLineForVerticalPosition(down.position.y)
            if (down.position.x > layout.getLineRight(line)) return@awaitEachGesture
            val span = words.linkAt(layout.getOffsetForPosition(down.position)) ?: return@awaitEachGesture
            down.consume()
            waitForUpOrCancellation()?.let { it.consume(); open(span) }
        }
    }, style = style(size, colors.text, height = height), maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { laid[0] = it; cut?.invoke(it.hasVisualOverflow) })
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    val color = colors.divider
    Spacer(modifier.fillMaxWidth().height(1.dp).drawBehind { drawRect(color, Offset(0f, size.height - 1f), Size(size.width, 1f)) })
}

/** A round icon button with a full 48 dp touch target. */
@Composable
fun Tap(glyph: Glyph, label: String, modifier: Modifier = Modifier, tint: Color = colors.strong, size: Dp = 24.dp, action: () -> Unit) =
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, tint, size = size, label = label) }

/** A button with words. A [quiet] one has only an outline, and a [wide] one fills its place. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, fill: Color = colors.action, ink: Color = colors.onAction,
         enabled: Boolean = true, height: Dp = 34.dp, wide: Boolean = false, action: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, enabled, role = Role.Button, onClick = action), Alignment.Center) {
        val shape = Control
        Box(Modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).alpha(if (enabled) 1f else .5f).heightIn(min = height).clip(shape)
            .then(if (quiet) Modifier.border(1.dp, colors.divider, shape) else Modifier.background(fill)).padding(horizontal = 18.dp, vertical = 6.dp), Alignment.Center) {
            Label(text, size = 15, color = if (quiet) colors.strong else ink, weight = FontWeight.Bold, lines = 1)
        }
    }

/** What a screen says when it has nothing to list, with the next step when there is one. */
@Composable
fun Blank(title: String, detail: String = "", modifier: Modifier = Modifier, action: String = "", run: () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Label(title, size = 24, color = colors.strong, weight = FontWeight.Bold, height = 30f)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 8.dp), 15, colors.quiet)
        if (action.isNotEmpty()) Pill(action, Modifier.padding(top = 16.dp), fill = colors.action, ink = colors.onAction, height = 44.dp, action = run)
    }

/** A line, or a few, to type in. The words live in [text], so they stay when the page is left and seen again. */
@Composable
fun Typing(text: TextFieldState, hint: String, modifier: Modifier = Modifier, lines: Int = 1, action: ImeAction = ImeAction.Default, focus: FocusRequester? = null, enabled: Boolean = true, size: Int = 16, top: Boolean = false, send: () -> Unit = {}) {
    val empty by remember(text) { derivedStateOf { text.text.isEmpty() } }
    BasicTextField(text, modifier.then(if (focus == null) Modifier else Modifier.focusRequester(focus)).semantics { contentDescription = hint }, enabled,
        textStyle = style(size, colors.text, height = size * 1.4f), cursorBrush = SolidColor(colors.action),
        lineLimits = if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(1, lines),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences.takeIf { lines > 1 } ?: KeyboardCapitalization.None, imeAction = action),
        onKeyboardAction = if (action == ImeAction.Default) null else KeyboardActionHandler { send() },
        decorator = { field -> Box(contentAlignment = if (top) Alignment.TopStart else Alignment.CenterStart) { if (empty) Label(hint, size = size, color = colors.quiet, lines = 1, height = size * 1.4f); field() } })
}

/** The turning ring, about 26 dp wide. It turns while drawing only, so nothing is laid out again. */
@Composable
fun Ring(modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val turn = rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(tween(750, easing = LinearEasing)), label = "ring")
    val color = colors.action
    Spacer(modifier.size(size).semantics { contentDescription = "Loading" }.drawBehind {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, this.size.minDimension / 2 - stroke.width, alpha = .2f, style = stroke)
        val inset = stroke.width
        drawArc(color, turn.value, 90f, false, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2), style = stroke)
    })
}

/** The shapes of two posts. They appear after a moment, so a fast answer never flashes them. */
@Composable
fun Bones(modifier: Modifier = Modifier, count: Int = 2) = Pulse(modifier) { fill ->
    repeat(count) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(40.dp).background(fill, CircleShape))
            Spacer(Modifier.padding(start = 12.dp).size(140.dp, 14.dp).background(fill, RoundedCornerShape(4.dp)))
        }
        Spacer(Modifier.fillMaxWidth().aspectRatio(.8f).background(fill))
        Spacer(Modifier.padding(start = 16.dp, top = 60.dp, bottom = 24.dp).size(240.dp, 14.dp).background(fill, RoundedCornerShape(4.dp)))
    }
}

/** The shape of a grid with [ratio] tiles. */
@Composable
fun Tiles(modifier: Modifier = Modifier, ratio: Float = 1f, rows: Int = 5) = Pulse(modifier) { fill ->
    repeat(rows) { Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), Arrangement.spacedBy(2.dp)) { repeat(3) { Spacer(Modifier.weight(1f).aspectRatio(ratio).background(fill)) } } }
}

/** Rows with a face and two lines, for people, comments and chats. */
@Composable
fun Lines(modifier: Modifier = Modifier, count: Int = 8, face: Dp = 44.dp) = Pulse(modifier) { fill ->
    repeat(count) { index ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(face).background(fill, CircleShape))
            Column(Modifier.padding(start = 12.dp), Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size((110 + index % 3 * 30).dp, 12.dp).background(fill, RoundedCornerShape(4.dp)))
                Spacer(Modifier.size((200 - index % 2 * 40).dp, 12.dp).background(fill, RoundedCornerShape(4.dp)))
            }
        }
    }
}

@Composable
fun Pulse(modifier: Modifier, content: @Composable ColumnScope.(Color) -> Unit) {
    val shown = remember { Animatable(0f) }
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(120); shown.animateTo(1f, tween(200)); delay(1_700); late = true }
    val pulse = rememberInfiniteTransition(label = "bones").animateFloat(1f, .6f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "bones")
    val fill = colors.field
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }.graphicsLayer { alpha = shown.value * pulse.value }) { content(fill) }
        if (late) Label("Waiting for Instagram", Modifier.align(Alignment.TopCenter).padding(top = 96.dp).background(colors.card, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.quiet)
    }
}

/** A number that rolls when the reader changes it, and simply shows otherwise. */
@Composable
fun Count(value: Long, color: Color, touched: Boolean, modifier: Modifier = Modifier, size: Int = 13) {
    val text = if (value > 0) short(value) else ""
    if (!touched) Label(text, modifier, size, color, lines = 1)
    else AnimatedContent(text, modifier, transitionSpec = {
        (slideInVertically(Motion.quick()) { it } + fadeIn(Motion.quick())) togetherWith (slideOutVertically(Motion.quick()) { -it } + fadeOut(Motion.quick()))
    }, label = "count") { Label(it, size = size, color = color, lines = 1) }
}
