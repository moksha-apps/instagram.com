package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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

// Words, buttons and fields. Colours come from Theme.kt and movement from Motion.kt.

/** 3 dp corners on controls, cards and pictures; 8 dp only at the top of a sheet. */
val Control = RoundedCornerShape(3.dp)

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
                val down = held.isNotEmpty()
                // A quick tap is let go before the tint has come. It still has to be seen.
                launch { if (!down && level.value < .6f) level.snapTo(.6f); level.animateTo(if (down) 1f else 0f, Motion.press(down)) }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (level.value > 0f) drawRect(Color.Gray, alpha = .18f * level.value)
    }
}

/** Shrinks a little under the finger, for a mark or a button that has no plate to tint. */
@Composable
fun Modifier.give(source: InteractionSource, by: Float = .1f): Modifier {
    val level = remember { Animatable(0f) }
    LaunchedEffect(source) {
        source.interactions.collect { event ->
            if (event is PressInteraction.Press) launch { level.animateTo(1f, Motion.press(true)) }
            else if (event is PressInteraction.Release || event is PressInteraction.Cancel) launch { level.animateTo(0f, Motion.pop()) }
        }
    }
    return graphicsLayer { scaleX = 1f - by * level.value; scaleY = scaleX }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Float = 15f, color: Color = colors.text, weight: FontWeight = FontWeight.Normal,
          lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.4f, mono: Boolean = false, tracking: TextUnit = TextUnit.Unspecified) =
    BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, style = style(size, color, weight, align, height, if (mono) fonts.mono else fonts.body, tracking))

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Int, color: Color = colors.text, weight: FontWeight = FontWeight.Normal,
          lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.4f, mono: Boolean = false, tracking: TextUnit = TextUnit.Unspecified) =
    Label(text, modifier, size.toFloat(), color, weight, lines, align, height, mono, tracking)

/** One line in an [ink] that changes its colour on the way. Only drawing runs again for that. */
@Composable
fun Inked(text: String, ink: () -> Color, size: Float, weight: FontWeight, height: Float = size * 1.4f) =
    BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style(size, Color.Unspecified, weight, height = height), color = { ink() })

@Composable
fun style(size: Float, color: Color, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.4f,
          family: FontFamily = fonts.body, tracking: TextUnit = TextUnit.Unspecified) =
    remember(size, color, weight, align, height, family, tracking) { TextStyle(color, size.sp, weight, fontFamily = family, lineHeight = height.sp, textAlign = align, letterSpacing = tracking) }

/** A small uppercase label in the fixed-width family, the eyebrow over a title or beside a mark. */
/** The reader's text is so large that things side by side go below each other. */
val roomy: Boolean @Composable get() = LocalDensity.current.fontScale > 1.35f

/** Words that share a narrow, fixed place follow the reader's text size only up to [most]. */
@Composable
fun Tight(most: Float = 1.3f, content: @Composable () -> Unit) {
    val phone = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(phone.density, phone.fontScale.coerceAtMost(most)), content = content)
}

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = colors.note, size: Int = 11) =
    Label(text.uppercase(), modifier, size, color, FontWeight.Medium, lines = 2, mono = true, tracking = 0.08.em)

/** Text whose links react. A touch anywhere else belongs to whatever holds the text. */
@Composable
fun Linked(words: Words, size: Float, height: Float, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, cut: ((Boolean) -> Unit)? = null, ink: Color = colors.text, link: Color = colors.link, open: ((Span) -> Unit)? = null) {
    val laid = remember { arrayOfNulls<TextLayoutResult>(1) }
    val links = open != null && words.spans.any { it.to.isNotEmpty() }
    val text: AnnotatedString = words.styled(link, colors.quiet)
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
    }, style = style(size, ink, height = height), maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { laid[0] = it; cut?.invoke(it.hasVisualOverflow) })
}

@Composable
fun Linked(words: Words, size: Int, height: Float, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, cut: ((Boolean) -> Unit)? = null, open: ((Span) -> Unit)? = null) =
    Linked(words, size.toFloat(), height, modifier, lines, cut, open = open)

/** A hairline along the bottom, or the [top], of whatever this is put on. */
@Composable
fun Modifier.line(top: Boolean = false, color: Color = colors.divider): Modifier = drawWithContent {
    drawContent()
    val thick = 1.dp.toPx().coerceAtMost(3f)
    drawRect(color, Offset(0f, if (top) 0f else size.height - thick), Size(size.width, thick))
}

/** How much of its colour an icon keeps while it can't be pressed. */
internal const val OFF = .4f

/** An icon button. Its touch target is 44 dp wide and the whole bar high. While [busy], a ring stands in for the icon. */
@Composable
fun Tap(glyph: Glyph, label: String, modifier: Modifier = Modifier, tint: Color = colors.strong, size: Dp = 22.dp, enabled: Boolean = true, busy: Boolean = false, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(modifier.size(48.dp).clip(Control).clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = action), Alignment.Center) {
        if (busy) Ring(Modifier.clearAndSetSemantics { contentDescription = label }, 20.dp, tint) else Icon(glyph, if (enabled) tint else tint.copy(tint.alpha * OFF), Modifier.give(source), size, label)
    }
}

/** The same icon in the same place, for a bar that only holds its shape. Nothing in it can be pressed or reached. */
@Composable
fun Still(glyph: Glyph, tint: Color = colors.strong, size: Dp = 22.dp) = Box(Modifier.size(48.dp), Alignment.Center) { Icon(glyph, tint, size = size) }

enum class Kind { WINE, LINE, GOLD, TEXT, DANGER, DARK }

/** A button with words: 46 dp high, 36 inside a row, or 44 across a profile when [tall]. Its touch target is never lower than 48. */
@Composable
fun Button(text: String, modifier: Modifier = Modifier, kind: Kind = Kind.WINE, glyph: Glyph? = null, enabled: Boolean = true, small: Boolean = false, wide: Boolean = false, tall: Boolean = false, action: () -> Unit) {
    val ink = when (kind) {
        Kind.WINE -> colors.onAction
        Kind.LINE -> colors.strong
        Kind.GOLD -> GoldInk
        Kind.TEXT -> colors.action
        Kind.DANGER -> colors.danger
        Kind.DARK -> OnPlate
    }.let { if (enabled) it else colors.quiet }
    val source = remember { MutableInteractionSource() }
    Box(modifier.heightIn(min = 48.dp).clickable(source, null, enabled, role = Role.Button, onClick = action), Alignment.Center) {
        Row(Modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).give(source, .03f).heightIn(min = if (tall) 44.dp else if (small) 36.dp else 46.dp).clip(Control).then(when {
            !enabled && kind != Kind.TEXT -> Modifier.background(colors.fog)
            kind == Kind.WINE -> Modifier.background(colors.action)
            kind == Kind.GOLD -> Modifier.background(Gold).border(1.dp, GoldEdge, Control)
            kind == Kind.LINE -> Modifier.border(1.dp, colors.rim, Control)
            kind == Kind.DANGER -> Modifier.border(1.dp, colors.danger, Control)
            kind == Kind.DARK -> Modifier.background(OnPlate.copy(.1f)).border(1.dp, OnPlate.copy(.5f), Control)
            else -> Modifier
        }).indication(source, LocalIndication.current).padding(horizontal = if (kind == Kind.TEXT) 12.dp else if (small) 14.dp else 20.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (glyph != null) Icon(glyph, ink, size = 18.dp)
            Label(text, Modifier.weight(1f, false), if (small) 14f else 15f, ink, FontWeight.Bold, align = TextAlign.Center)
        }
    }
}

/**
 * The field that asks for the cursor by itself, known by its words.
 *
 * Each visit asks once. The cursor is given once, as soon as the field is placed, nothing hides it and the window takes keys.
 * Whatever the reader does before that ends the request, and nothing asks again. A cursor the reader put somewhere is never moved.
 *
 * When the pages are hidden while someone types, typing ends first, so what was typed until then is whole and the keyboard goes.
 * The reader hears about it only when words may be missing: they wrote in the field while it had the cursor, or something they typed
 * was refused. How long ago they wrote says nothing, since the next letter can come just as the pages are hidden.
 *
 * A field can also be out of reach because something opened over it or another page came. What it refuses then is noted with the field,
 * and the reader hears about it when they see that field again. If the field closes for good, they hear about it at once, in words that
 * don't say where it was.
 */
@Stable
class Keys {
    private var wanted by mutableStateOf<TextFieldState?>(null)
    /** Grows with everything that ends a request, also one that still waits. */
    private var moves = 0
    /** For which visit each field asked last. A page that is built again within the same visit doesn't ask a second time. */
    private val begun = java.util.WeakHashMap<TextFieldState, Any>()
    /** The field with the cursor. */
    private var at: TextFieldState? = null
    /** The field in which typing was cut short, and what [moves] was then. */
    private var cut: Pair<TextFieldState, Int>? = null
    /** Grows with each field that was [cut], so a check that is over before the next frame counts too. */
    internal var cuts by mutableIntStateOf(0)
        private set
    /** The reader changed the words in the field with the cursor since it got that. */
    private var wrote = false
    /** What was typed may not all have reached its field. It stays until the reader is told. */
    private var lost = false
    /** The pages are hidden, or wait for a proof. */
    internal var shut: () -> Boolean = { false }
    /** The fields that refused something because the reader had just gone on to something else. */
    private var late by mutableStateOf<Set<TextFieldState>>(emptySet())
    /** Tells the reader that the field they look at now left something out. */
    internal var told: () -> Unit = {}
    /** Tells the reader that a field which is gone had left something out. */
    internal var gone: () -> Unit = {}

    internal suspend fun begin(text: TextFieldState, visit: Any, wait: Long, on: Boolean) {
        if (begun.put(text, visit) == visit || !on) return
        val before = moves
        delay(wait)
        if (moves == before) wanted = text
    }
    /** The reader chose this field themselves, with a button that leads to it. */
    fun want(text: TextFieldState) { moves++; wanted = text }
    internal fun wants(text: TextFieldState) = wanted === text
    /** True once for each request. */
    internal fun take(text: TextFieldState) = wants(text).also { if (it) wanted = null }
    /** The reader did something else, or can't see the field anymore. */
    fun drop() { moves++; wanted = null }
    internal fun moved(text: TextFieldState, here: Boolean) {
        if (here) { if (at !== text) wrote = false; at = text } else if (at === text) at = null
    }
    /** The reader changed the words in [text]. [refused] when the field was out of reach and kept what it had. */
    internal fun wrote(text: TextFieldState, refused: Boolean) { if (!refused) wrote = true else if (cut != null || shut()) { lost = true; cuts++ } else late = late + text }
    /** Whether [text] refused something the reader doesn't know of yet. */
    internal fun owes(text: TextFieldState) = text in late
    /** The reader can see [text]. */
    internal fun seen(text: TextFieldState) { if (owes(text)) { late = late - text; told() } }

    /** [text] is not drawn any more and nothing here holds on to it. What it refused is told in general, as nobody will look at it again. */
    internal fun closed(text: TextFieldState) {
        if (wants(text)) drop()
        if (at === text) { at = null; wrote = false }
        if (owes(text)) { late = late - text; gone() }
    }

    /** The pages are about to be hidden. [end] takes the cursor away while the field can still finish its last word. Whoever [left] by themselves had stopped typing. */
    internal fun cut(left: Boolean, end: () -> Unit) {
        // Messages can lose one of their two pages just before the other. The field that was cut first still gets its cursor back.
        val earlier = cut?.takeIf { it.second == moves }?.first
        val field = at
        end()
        drop()
        cuts++
        if (field != null) { cut = field to moves; if (wrote && !left && field.text.isNotEmpty()) lost = true } else if (earlier != null) cut = earlier to moves
    }
    /** The pages are back. Says whether words may be missing, and gives the cursor back unless the reader did something else meanwhile. */
    internal fun mend(): Boolean {
        cut?.let { (field, then) -> if (moves == then) wanted = field }
        cut = null
        return lost.also { lost = false }
    }
}

val LocalKeys = staticCompositionLocalOf { Keys() }

/** Whether the reader can't see or reach what is drawn here, because it is covered, beneath something else or on its way out. */
val LocalGone = staticCompositionLocalOf<() -> Boolean> { { false } }

/** Puts [content] out of reach of the keyboard while [gone], and whenever what is around it is. */
@Composable
fun Reach(gone: () -> Boolean, content: @Composable () -> Unit) {
    val now by rememberUpdatedState(gone)
    val around = LocalGone.current
    val either = remember(around) { { around() || now() } }
    CompositionLocalProvider(LocalGone provides either, content = content)
}

/** Puts the cursor in [text] by itself after [wait], which lets a page arrive before the keyboard does. It happens once for each [visit]. */
@Composable
fun Begin(text: TextFieldState, wait: Long = 0, visit: Any = Unit, on: Boolean = true) {
    val keys = LocalKeys.current
    LaunchedEffect(keys, text, visit) { keys.begin(text, visit, wait, on) }
}

/** Takes the cursor once when [Keys] wants it here, and ends every request when the reader moves it. Out of reach, it takes no keys. */
@Composable
fun Modifier.typed(text: TextFieldState): Modifier {
    val keys = LocalKeys.current
    val gone = LocalGone.current
    val window = LocalWindowInfo.current
    val focus = remember { FocusRequester() }
    var here by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf(false) }
    val due = placed && keys.wants(text) && window.isWindowFocused && !gone()
    LaunchedEffect(keys, text, due) { if (due && keys.take(text) && !here) focus.requestFocus() }
    DisposableEffect(keys, text) { onDispose { keys.closed(text) } }
    return onPlaced { placed = true }.focusRequester(focus).onFocusChanged {
        // A field that loses the cursor because something came over it says nothing about what the reader wants there.
        if (it.isFocused != here && (it.isFocused || !gone())) keys.drop()
        here = it.isFocused
        keys.moved(text, here)
    }.onPreviewKeyEvent { it.key != Key.Back && gone() }
}

/** Refuses what a keyboard still sends to a field that is out of reach. Typing has ended before that, so this only catches what was late. */
@Composable
fun rememberShut(text: TextFieldState): InputTransformation {
    val gone = LocalGone.current
    val keys = LocalKeys.current
    LaunchedEffect(keys, text, gone) { snapshotFlow { keys.owes(text) && !gone() }.collect { if (it) keys.seen(text) } }
    return remember(gone, keys, text) {
        InputTransformation {
            if (originalText.contentEquals(asCharSequence())) return@InputTransformation
            val shut = gone()
            if (shut) revertAllChanges()
            keys.wrote(text, shut)
        }
    }
}

/** A line, or a few, to type in. The words live in [text], so they stay when the page is left and seen again. */
@Composable
fun Typing(text: TextFieldState, hint: String, modifier: Modifier = Modifier, lines: Int = 1, action: ImeAction = ImeAction.Default, enabled: Boolean = true, size: Int = 15, top: Boolean = false, ink: Color = colors.text, faint: Color = colors.quiet, send: () -> Unit = {}) {
    val empty by remember(text) { derivedStateOf { text.text.isEmpty() } }
    val gone = LocalGone.current
    BasicTextField(text, modifier.typed(text).semantics { contentDescription = hint }, enabled, inputTransformation = rememberShut(text),
        textStyle = style(size.toFloat(), ink, height = size * 1.45f), cursorBrush = SolidColor(colors.action),
        lineLimits = if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(1, lines),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences.takeIf { lines > 1 } ?: KeyboardCapitalization.None, imeAction = action),
        onKeyboardAction = if (action == ImeAction.Default) null else KeyboardActionHandler { if (!gone()) send() },
        decorator = { field -> Box(contentAlignment = if (top) Alignment.TopStart else Alignment.CenterStart) { if (empty) Label(hint, size = size, color = faint, lines = 1, height = size * 1.45f); field() } })
}

/** The outline of a field. It warms up while the reader types in it. */
@Composable
private fun Modifier.outlined(focused: Boolean, wrong: Boolean, fill: Color, ring: Boolean = true): Modifier {
    val warm by animateColorAsState(if (wrong || focused) colors.note else colors.edge, Motion.quick(), label = "field")
    val halo by animateFloatAsState(if (focused && ring) .12f else 0f, Motion.quick(), label = "halo")
    val tint = colors.note
    return drawBehind {
        if (halo > 0f) { val out = 2.dp.toPx(); drawRoundRect(tint, Offset(-out, -out), Size(size.width + out * 2, size.height + out * 2), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()), alpha = halo) }
    }.clip(Control).background(fill).drawWithContent { drawContent(); drawRoundRect(warm, cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), style = Stroke(1.dp.toPx() * 2)) }
}

/** A named field with room for a count, a hint or what is wrong with it. */
@Composable
fun Field(text: TextFieldState, name: String, modifier: Modifier = Modifier, hint: String = "", most: Int = 0, lines: Int = 1, help: String = "", wrong: String = "", enabled: Boolean = true,
          action: ImeAction = ImeAction.Default, send: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        val length by remember(text) { derivedStateOf { text.text.codePoints().count().toInt() } }
        val over = most in 1..<length
        Row(Modifier.padding(bottom = 6.dp)) {
            Label(name, Modifier.weight(1f), 13, colors.strong, FontWeight.Bold)
            if (most > 0) Label("%,d/%,d".format(length, most), size = 13, color = if (over) colors.danger else colors.quiet)
        }
        Box(Modifier.fillMaxWidth().outlined(focused, over || wrong.isNotEmpty(), if (colors.dark) colors.field else colors.page).heightIn(min = if (lines > 1) (24 * lines.coerceAtMost(5) + 22).dp else 46.dp)
            .padding(horizontal = 13.dp, vertical = 11.dp), if (lines > 1) Alignment.TopStart else Alignment.CenterStart) {
            Typing(text, hint.ifEmpty { name }, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }, lines, action, enabled, top = lines > 1, send = send)
        }
        AnimatedVisibility(wrong.isNotEmpty(), enter = Motion.open, exit = Motion.shut) {
            val last = remember { mutableStateOf(wrong) }.also { if (wrong.isNotEmpty()) it.value = wrong }.value
            Row(Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) { Icon(Icons.Warn, colors.danger, Modifier.padding(top = 1.dp, end = 6.dp), 16.dp); Label(last, size = 13, color = colors.danger) }
        }
        if (wrong.isEmpty() && help.isNotEmpty()) Label(help, Modifier.padding(top = 6.dp), 13, colors.quiet)
    }
}

/** Where a comment or a message is written. It grows with the words, up to [lines]. */
@Composable
fun WriteField(text: TextFieldState, hint: String, modifier: Modifier = Modifier, lines: Int = 5, enabled: Boolean = true, action: ImeAction = ImeAction.Default, send: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    Box(modifier.outlined(focused, false, if (colors.dark) colors.field else colors.page).heightIn(min = 44.dp).padding(horizontal = 13.dp, vertical = 10.dp), Alignment.CenterStart) {
        Typing(text, hint, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }, lines, action, enabled, send = send)
    }
}

/** Where words are searched for, with a way to empty it. */
@Composable
fun SearchField(text: TextFieldState, hint: String, modifier: Modifier = Modifier, action: ImeAction = ImeAction.Search, send: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    val filled by remember(text) { derivedStateOf { text.text.isNotEmpty() } }
    Row(modifier.outlined(focused, false, colors.card, false).heightIn(min = 44.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Search, colors.quiet, Modifier.padding(end = 9.dp), 19.dp)
        Typing(text, hint, Modifier.weight(1f).padding(end = 12.dp).onFocusChanged { focused = it.isFocused }, action = action, send = send)
        AnimatedVisibility(filled, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) { Tap(Icons.Close, "Clear search", tint = colors.quiet) { text.clearText() } }
    }
}

/** Looks like the search field and opens the page that has it. */
@Composable
fun SearchLink(hint: String, modifier: Modifier = Modifier, action: (() -> Unit)?) =
    Row(modifier.heightIn(min = 44.dp).clip(Control).background(colors.card).border(1.dp, colors.edge, Control).then(if (action == null) Modifier else Modifier.clickable(role = Role.Button, onClick = action)).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(Icons.Search, colors.quiet, size = 19.dp)
        Label(hint, size = 15, color = colors.quiet, lines = 1)
    }

/** The turning ring. It turns while drawing only, so nothing is laid out again. On a page that is out of sight it stands still and asks for no frames. */
@Composable
fun Ring(modifier: Modifier = Modifier, size: Dp = 26.dp, color: Color = colors.action) {
    val turn = if (LocalFront.current) rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, Motion.turn(), label = "ring") else null
    Spacer(modifier.size(size).semantics { contentDescription = "Loading" }.drawBehind {
        val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, this.size.minDimension / 2 - stroke.width, alpha = .2f, style = stroke)
        val inset = stroke.width
        drawArc(color, turn?.value ?: 0f, 90f, false, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2), style = stroke)
    })
}

/** How much of something is done, from 0 to 1. Read while drawing, so progress costs no layout. */
@Composable
fun Progress(modifier: Modifier = Modifier, height: Dp = 4.dp, fill: Color = colors.action, groove: Color = colors.fog, part: () -> Float) =
    Spacer(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(2.dp)).drawBehind { drawRect(groove); drawRect(fill, size = size.copy(width = size.width * part().coerceIn(0f, 1f))) })

/** A number that rolls when the reader changes it, and simply shows otherwise. */
@Composable
fun Count(value: Long, color: Color, touched: Boolean, modifier: Modifier = Modifier, size: Float = 13f, weight: FontWeight = FontWeight.Normal) {
    if (!touched) Label(if (value > 0) short(value) else "", modifier, size, color, weight, 1)
    else AnimatedContent(value, modifier, transitionSpec = { Motion.roll(targetState > initialState) }, label = "count") { Label(if (it > 0) short(it) else "", size = size, color = color, weight = weight, lines = 1) }
}
