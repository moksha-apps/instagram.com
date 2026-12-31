package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal val Scrim = Color(0x801e1419)
val SheetShape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)

/** Moves something that came up from the bottom with the finger. A list inside it hands over what it cannot scroll itself. */
@Stable
class Lift(private val scope: CoroutineScope, private val gestures: Gestures, private val gone: () -> Unit) : NestedScrollConnection {
    /** 0 is away and 1 is in place. Read it only while drawing. */
    val open = Animatable(0f)
    var height by mutableIntStateOf(1)
    /** It is on its way out, and only that moves it. A finger that is still down has no say anymore. */
    var leaving = false
    /** What [Gestures.count] was when the finger last moved it. */
    private var by = 0

    fun drag(delta: Float) { by = gestures.count; scope.launch { if (!leaving) open.snapTo((open.value - delta / height).coerceIn(0f, 1f)) } }

    suspend fun rest(speed: Float) {
        if (leaving) return
        if (by == gestures.count && (speed > 1200f || open.value < .6f && speed > -600f)) gone() else open.animateTo(1f, Motion.settle(), -speed / height)
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || open.value >= 1f || available.y >= 0f) return Offset.Zero
        drag(available.y)
        return Offset(0f, available.y)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        drag(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (open.value >= 1f) return Velocity.Zero
        rest(available.y)
        return available
    }
}

/** Takes no more touches once it is [gone], also while it still moves away. */
@Composable
fun Modifier.inert(gone: () -> Boolean): Modifier {
    val now by rememberUpdatedState(gone)
    return pointerInput(Unit) { awaitPointerEventScope { while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); if (now()) event.changes.forEach { it.consume() } } } }
}

/**
 * A layer that is [gone] takes nothing: no touches, no cursor, no keys and no screen reader, also while it is still drawn on its way
 * out. A cursor inside it leaves. Without [guard] it has no pointer node until then, for a layer that lets touches through beside its buttons.
 */
@Composable
fun Modifier.off(guard: Boolean = true, gone: () -> Boolean): Modifier {
    val now by rememberUpdatedState(gone)
    val out by remember { derivedStateOf { now() } }
    val focus = LocalFocusManager.current
    var inside by remember { mutableStateOf(false) }
    LaunchedEffect(out) { if (out && inside) focus.clearFocus() }
    return then(if (guard || out) Modifier.inert { now() } else Modifier).then(if (out) Modifier.clearAndSetSemantics { } else Modifier)
        .onFocusChanged { inside = it.hasFocus }.focusProperties { onEnter = { if (now()) cancelFocusChange() } }.focusGroup()
}

/** Counts what is drawn above the pages, until it has left. */
@Composable
private fun Over(app: App, layer: Any) = DisposableEffect(app, layer) { app.over++; onDispose { app.over--; app.left(layer) } }

/** [layer] as long as it may be drawn. Once it may not, it is taken away and stays away. */
@Composable
private fun <T : Any> App.lawful(layer: T?): T? {
    if (layer == null || !barred(layer)) return layer
    SideEffect { bar(layer) }
    return null
}

/** The card at the bottom for menus and choices. It keeps its content while it slides away. */
@Composable
fun SheetHost(app: App) {
    var last by remember { mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null) }
    val scope = rememberCoroutineScope()
    val lift = remember { Lift(scope, app.gestures, app::hide) }
    val current = app.sheet
    LaunchedEffect(current) {
        lift.leaving = current == null
        if (current != null) { last = current; lift.open.animateTo(1f, Motion.rise()) }
        else if (last != null) try { lift.open.animateTo(0f, Motion.fall()) } finally { if (app.sheet == null) { app.settled(last); last = null } }
    }
    val content = app.lawful(last) ?: return
    Over(app, content)
    Box(Modifier.fillMaxSize().off { app.sheet !== content }) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Scrim, alpha = lift.open.value) }.pointerInput(Unit) { detectTapGestures { app.hide() } })
        val edge = colors.edge
        Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 48.dp).widthIn(max = 560.dp).fillMaxWidth()
            .onSizeChanged { lift.height = it.height.coerceAtLeast(1) }.graphicsLayer { translationY = (1f - lift.open.value) * size.height + app.peeked(Layer.SHEET) * 32.dp.toPx() }
            .clip(SheetShape).background(colors.card).drawWithContent { drawContent(); drawRoundRect(edge, Offset(-2f, 0f), Size(size.width + 4f, size.height + 40f), CornerRadius(8.dp.toPx()), Stroke(1.dp.toPx())) }
            .pointerInput(Unit) { detectTapGestures { } }
            .draggable(rememberDraggableState(lift::drag), Orientation.Vertical, onDragStopped = { lift.rest(it) }).nestedScroll(lift)
            .semantics { paneTitle = "Options" }.navigationBarsPadding().imePadding().animateContentSize(Motion.quick())) {
            Grip()
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(bottom = 14.dp)) { Reach({ app.sheet !== content }) { content() } }
        }
    }
}

/** The short bar that says a card can be pulled. */
@Composable
fun ColumnScope.Grip() = Spacer(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp, bottom = 5.dp).size(36.dp, 4.dp).background(if (colors.dark) colors.edge else Color(0xffcdbfb3), RoundedCornerShape(2.dp)))

@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier, line: Boolean = true) =
    Label(text, modifier.fillMaxWidth().then(if (line) Modifier.line() else Modifier).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp).semantics { heading() }, 17, colors.strong, FontWeight.Bold)

/** A few words of explanation in a sheet or under a group of lines. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Label(text, modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13.5f, colors.quiet)

/** The box in the middle of the screen that asks before something that is not easily undone. */
@Composable
fun AskHost(app: App) {
    var last by remember { mutableStateOf<Question?>(null) }
    val open = remember { Animatable(0f) }
    val current = app.question
    LaunchedEffect(current) {
        if (current != null) { last = current; open.animateTo(1f, Motion.quick()) }
        else if (last != null) try { open.animateTo(0f, Motion.leave()) } finally { if (app.question == null) { app.settled(last); last = null } }
    }
    val question = app.lawful(last) ?: return
    Over(app, question)
    // Only the question that is being asked takes an answer, and only one. The second half of a double tap never says yes.
    val answer = { run: () -> Unit -> if (app.question === question) { app.answered(); run() } }
    val agree = { run: () -> Unit -> if (question.settled) answer(run) }
    Box(Modifier.fillMaxSize().off { app.question !== question }.drawBehind { drawRect(Scrim, alpha = open.value) }.pointerInput(Unit) { detectTapGestures { if (question.settled) app.answered() } }
        .systemBarsPadding().imePadding().padding(24.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().graphicsLayer { alpha = open.value * (1f - app.peeked(Layer.QUESTION) * .3f); scaleX = Motion.SMALL + (1f - Motion.SMALL) * open.value - .05f * app.peeked(Layer.QUESTION); scaleY = scaleX }
            .clip(RoundedCornerShape(4.dp)).background(colors.card).border(1.dp, colors.edge, RoundedCornerShape(4.dp)).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = question.title }) {
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
                Label(question.title, Modifier.semantics { heading() }, 19, colors.strong, FontWeight.Bold, height = 24f)
                if (question.text.isNotEmpty()) Label(question.text, Modifier.padding(top = 8.dp), 14.5f, colors.soft)
                question.body?.let { Spacer(Modifier.height(14.dp)); Reach({ app.question !== question }) { it() } }
            }
            FlowRow(Modifier.align(Alignment.End).padding(start = 12.dp, end = 20.dp, top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp, Alignment.End), Arrangement.spacedBy(6.dp)) {
                if (question.no.isNotEmpty()) Button(question.no, kind = Kind.TEXT) { answer(question.refuse) }
                if (question.other.isNotEmpty()) Button(question.other, kind = if (question.loss) Kind.DANGER else Kind.LINE) { agree(question.also) }
                Button(question.yes, kind = if (question.danger) Kind.DANGER else Kind.WINE, enabled = question.ready()) { agree(question.run) }
            }
        }
    }
}

/** Remembers where something is drawn, so that a menu can grow from it. */
class Spot { internal var at: LayoutCoordinates? = null; val bounds: Rect get() = at?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero }
fun Modifier.spot(spot: Spot) = onPlaced { spot.at = it }

/** With [peek] it is a card in the middle of the screen, for a closer look at what is held. */
class Popover(val from: Rect, val peek: Boolean = false, val content: @Composable ColumnScope.() -> Unit)

/** The small menu beside what was tapped, or a closer look at it. Either grows out of that spot and goes back into it. */
@Composable
fun MenuHost(app: App) {
    var last by remember { mutableStateOf<Popover?>(null) }
    val open = remember { Animatable(0f) }
    val current = app.menu
    LaunchedEffect(current) {
        if (current != null) { last = current; open.snapTo(0f); open.animateTo(1f, if (current.peek) Motion.page() else Motion.quick()) }
        else if (last != null) try { open.animateTo(0f, if (last?.peek == true) Motion.back() else Motion.leave()) } finally { if (app.menu == null) { app.settled(last); last = null } }
    }
    val menu = app.lawful(last) ?: return
    Over(app, menu)
    val small = if (menu.peek) .5f else Motion.SMALL
    var origin by remember { mutableStateOf(TransformOrigin(0f, 0f)) }
    Box(Modifier.fillMaxSize().off { app.menu !== menu }.drawBehind { drawRect(Scrim, alpha = open.value) }.pointerInput(Unit) { detectTapGestures { app.shut() } }) {
        Column(Modifier.layout { measurable, room ->
            val side = (if (menu.peek) 20.dp else 12.dp).roundToPx()
            val wide = if (menu.peek) (room.maxWidth - side * 2).coerceIn(0, 420.dp.roundToPx()) else 236.dp.roundToPx()
            val card = measurable.measure(Constraints(wide, wide, 0, (room.maxHeight - 120.dp.roundToPx()).coerceAtLeast(0)))
            if (menu.peek) {
                val at = IntOffset((room.maxWidth - card.width) / 2, (room.maxHeight - card.height) / 2)
                origin = TransformOrigin(((menu.from.center.x - at.x) / card.width).coerceIn(0f, 1f), ((menu.from.center.y - at.y) / card.height.coerceAtLeast(1)).coerceIn(0f, 1f))
                return@layout layout(room.maxWidth, room.maxHeight) { card.place(at) }
            }
            val right = menu.from.center.x > room.maxWidth / 2f
            val below = menu.from.bottom + card.height + side * 4 < room.maxHeight
            val x = (if (right) menu.from.right.toInt() - card.width else menu.from.left.toInt()).coerceIn(side, (room.maxWidth - card.width - side).coerceAtLeast(side))
            val y = (if (below) menu.from.bottom.toInt() + 4.dp.roundToPx() else menu.from.top.toInt() - card.height - 4.dp.roundToPx()).coerceAtLeast(side)
            origin = TransformOrigin(((menu.from.center.x - x) / card.width).coerceIn(0f, 1f), if (below) 0f else 1f)
            layout(room.maxWidth, room.maxHeight) { card.place(IntOffset(x, y)) }
        }.graphicsLayer { transformOrigin = origin; alpha = open.value; scaleX = small + (1f - small) * open.value; scaleY = scaleX; shadowElevation = 6.dp.toPx() * open.value; shape = RoundedCornerShape(4.dp) }
            .clip(RoundedCornerShape(4.dp)).background(colors.card).border(1.dp, colors.edge, RoundedCornerShape(4.dp)).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState())
            .semantics { paneTitle = "Menu" }) { menu.content(this) }
    }
}

/** One choice of a [MenuHost] menu. The menu goes before the choice is carried out. */
@Composable
fun MenuRow(app: App, label: String, glyph: Glyph? = null, chosen: Boolean = false, tint: Color = colors.strong, action: () -> Unit) =
    Row(Modifier.fillMaxWidth().line().clickable(role = Role.Button) { app.shut(); action() }.semantics { selected = chosen }.heightIn(min = 48.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (glyph != null) Icon(glyph, if (tint == colors.strong) colors.quiet else tint, size = 20.dp)
        Label(label, Modifier.weight(1f), 15f, tint, if (chosen) FontWeight.Bold else FontWeight.Medium)
        if (chosen) Icon(Icons.Check, colors.action, size = 19.dp)
    }

@Composable
fun LookSheet(app: App) {
    SheetTitle("Appearance")
    if (!app.appearance.store.sound) return Banner("Your theme on this phone can’t be read, so the usual one is shown. Nothing was changed. Until it can be read, no other can be kept.", Icons.Warn, action = AGAIN) {
        if (!app.appearance.reread()) app.warn("Your theme still can’t be read. Nothing was changed.")
    }
    for (look in Look.entries) ChoiceRow(look.label, app.appearance.look == look) { app.appearance.choose(look) }
}

/** This dialog stays above the originating editor. Ignore and Back leave it intact. */
@Composable
internal fun VisitDialog(app: App, visit: App.VisitOffer) {
    fun close() { if (app.offer === visit) app.offer = null }
    androidx.compose.ui.window.Dialog(onDismissRequest = ::close) {
        val shape = RoundedCornerShape(3.dp)
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().clip(shape).background(colors.card)
            .border(1.dp, colors.edge, shape).verticalScroll(rememberScrollState()).padding(20.dp)
            .semantics { paneTitle = visit.title }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label(visit.title, Modifier.semantics { heading() }, 18, colors.strong, FontWeight.Bold)
            Label(visit.message, size = 15, color = colors.soft)
            FlowRow(Modifier.align(Alignment.End), Arrangement.spacedBy(8.dp, Alignment.End)) {
                Button("Ignore", kind = Kind.TEXT) { close() }
                Button("Proceed", kind = Kind.WINE) {
                    if (app.offer === visit && visit.current()) {
                        close()
                        visit.go()
                    }
                }
            }
        }
    }
}
