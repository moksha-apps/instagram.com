package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

val BarHeight = 56.dp
/** The bar with the five tabs, without the system's own bar below it. */
val DockHeight = 60.dp

/** The top bar of Home slides away while the reader moves down, and returns as soon as they move up. */
@Stable
class Bars : NestedScrollConnection {
    /** 0 is shown and 1 is hidden. Read it only while drawing. */
    var level by mutableFloatStateOf(0f)
        private set
    /** Without anything left to press. */
    val gone by derivedStateOf { level * FADE >= 1f }
    /** The height of Home's bar, which is how far it goes. */
    var travel by mutableFloatStateOf(1f)
    /** The last bit of the way, which a new touch or [show] takes over. */
    private var settling: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) settling?.cancel()
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) level = (level - consumed.y / travel).coerceIn(0f, 1f)
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (level > 0f && level < 1f) coroutineScope {
            settling = launch { animate(level, if (level > .5f) 1f else 0f, -available.y / travel, Motion.settle()) { now, _ -> level = now.coerceIn(0f, 1f) } }
        }
        return Velocity.Zero
    }

    fun show() { settling?.cancel(); level = 0f }

    companion object { /** It is away before the end of its way. */ const val FADE = 1.6f }
}

/** The five tabs. The line above the chosen one glides to the next, and the bar turns dark with a dark page. Until somebody is proven it is not [enabled]: the tabs hold their places and lead nowhere. [still] is only a drawing of it, for the cover. Only for a proven [self] does it say that something is new. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BottomBar(app: App, self: Self?, modifier: Modifier = Modifier, enabled: Boolean = true, still: Boolean = false) {
    val back by animateColorAsState(if (colors.dark) colors.page else colors.card, Motion.tab(), label = "dock")
    val edge by animateColorAsState(colors.divider, Motion.tab(), label = "edge")
    val mark by animateColorAsState(colors.action, Motion.tab(), label = "mark")
    val at by animateFloatAsState(app.visits.tab.ordinal.toFloat(), Motion.glide(), label = "tab")
    // Five words share the width of the phone.
    Tight {
        Row(modifier.fillMaxWidth().drawBehind {
            drawRect(back)
            drawRect(edge, size = Size(size.width, 1.dp.toPx()))
            val cell = size.width / Tab.entries.size
            drawRect(mark, Offset(at * cell, 0f), Size(cell, 2.dp.toPx()))
        }.then(if (still) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { } }).navigationBarsPadding().height(DockHeight).then(if (still) Modifier else Modifier.selectableGroup())) {
            for (tab in Tab.entries) {
                val chosen = app.visits.tab == tab
                val unread = if (tab == Tab.INBOX) self?.messages ?: 0 else 0
                // A number that may be wrong is left out, and a dot says that there is something.
                val count = if (self?.counted == true) unread else 0
                val dot = self != null && tab == Tab.HOME && app.live?.feeds?.waiting == true || unread > count
                val source = remember { MutableInteractionSource() }
                val tint = animateColorAsState(if (chosen) (if (colors.dark) colors.strong else colors.action) else if (enabled) colors.quiet else colors.quiet.copy(alpha = OFF), Motion.tab(), label = "ink")
                Column(Modifier.weight(1f).fillMaxHeight().then(if (still) Modifier else Modifier.combinedClickable(source, null, enabled, role = Role.Tab,
                    onLongClick = if (tab == Tab.ME) ({ app.accountsMenu() }) else null) { app.choose(tab) }
                    .clearAndSetSemantics {
                        selected = chosen
                        role = Role.Tab
                        contentDescription = tab.label + if (count > 0) ", $count unread" else if (dot) (if (tab == Tab.INBOX) ", new messages" else ", new posts") else ""
                        if (!enabled) disabled()
                        else onClick { app.choose(tab); true }
                        if (enabled && tab == Tab.ME) onLongClick("Switch account") { app.accountsMenu(); true }
                    }), Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Box(Modifier.give(source), Alignment.Center) {
                        Icon(if (chosen) tab.fill else tab.line, { tint.value }, size = 23.dp)
                        if (dot) Spacer(Modifier.offset(13.dp, (-9).dp).size(8.dp).background(colors.mark, CircleShape))
                        if (count > 0) Badge(count, Modifier.offset(14.dp, (-8).dp))
                    }
                    Inked(tab.label, { tint.value }, 11.5f, if (chosen) FontWeight.Bold else FontWeight.Medium, 15f)
                }
            }
        }
    }
}

/** How many are unread. Nothing for none. */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    if (count > 0) Box(modifier.defaultMinSize(16.dp, 16.dp).background(colors.mark, Control).padding(horizontal = 4.dp), Alignment.Center) {
        Tight { Label(if (count > 99) "99+" else count.toString(), size = 10.5f, color = colors.onMark, weight = FontWeight.Bold, lines = 1, height = 14f) }
    }
}

/** A page's own bar, with Back, or a cross when it came up from below. [press] makes the title itself lead somewhere. */
@Composable
fun TopBar(app: App, title: String, sub: String = "", close: Boolean = false, line: Boolean = true, lead: (@Composable () -> Unit)? = null, press: (() -> Unit)? = null, leave: () -> Unit = { app.back() }, end: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().then(if (line) Modifier.line() else Modifier).heightIn(min = BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(if (close) Icons.Close else Icons.Back, if (close) "Close" else "Back", action = leave)
        Row(Modifier.weight(1f).then(if (press == null) Modifier else Modifier.clip(Control).clickable(role = Role.Button, onClick = press)).padding(start = 4.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            lead?.invoke()
            Column(Modifier.weight(1f)) {
                Label(title, Modifier.semantics { heading() }, 18, colors.strong, FontWeight.Bold, if (roomy) 2 else 1, height = 23f)
                if (sub.isNotEmpty()) Label(sub, size = 12.5f, color = colors.quiet, lines = 1, height = 16f)
            }
        }
        end()
    }

/** The bar of a tab's first page: a large title and what can be done there. */
@Composable
fun BigBar(title: String, end: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().line().heightIn(min = BarHeight).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(title, Modifier.weight(1f).semantics { heading() }, 24, colors.strong, FontWeight.Bold, 1, height = 28f, tracking = (-.02).em)
        end()
    }

/** A strip under the top bar that says how things are, with at most one next step. */
@Composable
fun Banner(text: String, glyph: Glyph = Icons.Info, modifier: Modifier = Modifier, action: String = "", run: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().background(colors.cream).line().heightIn(min = 46.dp).padding(start = 16.dp, end = if (action.isEmpty()) 16.dp else 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Icon(glyph, colors.note, size = 19.dp)
        Label(text, Modifier.weight(1f).padding(vertical = 11.dp), 13.5f, colors.soft)
        if (action.isNotEmpty()) Word(action, 14f, action = run)
    }

@Composable
fun Avatar(url: String, size: Dp, modifier: Modifier = Modifier) =
    Picture(url, with(LocalDensity.current) { size.roundToPx() }, modifier.size(size), CircleShape)

/** A face with a ring for a story: red when new, a thin quiet line once seen. [size] is the ring's own. */
@Composable
fun Ringed(url: String, size: Dp, fresh: Boolean, modifier: Modifier = Modifier) {
    val fill by animateColorAsState(if (fresh) colors.mark else colors.edge, Motion.quick(), label = "ring")
    Box(modifier.size(size).drawBehind {
        val width = 2.dp.toPx()
        drawCircle(fill, this.size.width / 2 - width / 2, style = Stroke(width))
    }, Alignment.Center) { Avatar(url, size - 8.dp) }
}

/**
 * The short message above the tabs, with at most one next step. It can be pushed down and away. Nothing is put over the button of
 * something that is heard. A warning then goes under the top bar instead, at once. Anything else waits a moment for its usual place, and is
 * left out when there is room for it nowhere. If that button comes under a message that is there already, the sound ends.
 */
@Composable
fun ToastHost(app: App) {
    val voice = app.playback.voice
    var next by remember { mutableStateOf<Toast?>(null) }
    var low by remember { mutableStateOf<Rect?>(null) }
    var high by remember { mutableStateOf<Rect?>(null) }
    var last by remember { mutableStateOf<Toast?>(null) }
    var top by remember { mutableStateOf(false) }
    var overdue by remember { mutableStateOf(false) }
    val shown = remember { Animatable(0f) }
    val current = app.toast
    suspend fun fall() {
        shown.animateTo(0f, Motion.fall())
        last = null
        voice.over = null
    }
    DisposableEffect(voice) { onDispose { voice.over = null } }
    // The wait belongs to all that is said meanwhile, so a newer message doesn't begin it again.
    val waiting = app.notice != null && app.notice !== last
    LaunchedEffect(waiting) {
        overdue = false
        if (!waiting) return@LaunchedEffect
        delay(PATIENCE)
        overdue = true
        // Behind a warning there is no place for it either.
        app.notice?.takeIf { it !== app.toast }?.let(app::quiet)
    }
    LaunchedEffect(current) {
        next = null
        if (current == null) { if (last != null) fall(); return@LaunchedEffect }
        // It is measured before it is seen, since its words decide how high it is.
        low = null
        high = null
        next = current
        snapshotFlow { low != null && high != null }.first { it }
        val under = { voice.needs(low!!) }
        val up = if (current.warns || !under()) under() && !voice.needs(high!!) else {
            if (last != null) fall()
            // A way back waits as long as it takes.
            snapshotFlow { !under() || (if (current.undoes) !voice.needs(high!!) else overdue) }.first { it }
            if (!current.undoes && under() && voice.needs(high!!)) { app.quiet(current); return@LaunchedEffect }
            under()
        }
        if (last != null && up != top) fall()
        top = up
        voice.over = if (up) high else low
        last = current
        next = null
        shown.animateTo(1f, Motion.rise())
        // One that ends in an ellipsis is replaced by its result.
        val time = when { current.action != null -> 8_000L; current.text.endsWith("…") -> 30_000L; current.warns -> 5_000L; else -> 3_000L }
        // Only time in which it could be read counts.
        val seen = { app.shown && !app.away }
        do { snapshotFlow(seen).first { it } } while (withTimeoutOrNull(time) { snapshotFlow(seen).first { !it } } != null)
        app.quiet(current)
    }
    next?.takeIf { !app.barred(it) }?.let { toast -> key(toast) {
        Floating(app, { low = it }, false, false) { Message(app, toast, Modifier) }
        Floating(app, { high = it }, false, true) { Message(app, toast, Modifier) }
    } }
    last?.takeIf { !app.barred(it) }?.let { toast ->
        val way = if (top) -1f else 1f
        Floating(app, { voice.over = it }, true, top) {
            Message(app, toast, Modifier.graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * Sink.toPx() * way }
                .off { app.toast !== toast }.clip(Control).background(colors.toast).draggable(rememberDraggableState { if (it * way > 6f) app.quiet(toast) }, Orientation.Vertical).pointerInput(Unit) { detectTapGestures { } }
                .semantics { liveRegion = if (toast.warns) LiveRegionMode.Assertive else LiveRegionMode.Polite })
        }
    }
}

/** How far a message moves when it comes. */
private val Sink = 28.dp

/** How long something that is no warning waits for room. */
private const val PATIENCE = 4_000L

/** Holds a message at its place above the tabs, or under the top bar when it is [high], and tells [at] what it covers there, with the way it comes. Until it is [drawn] it only takes its size. */
@Composable
private fun Floating(app: App, at: (Rect) -> Unit, drawn: Boolean, high: Boolean, message: @Composable () -> Unit) {
    val lift = if (app.live?.account?.phase == Phase.READY && !app.visits.top.bare) DockHeight + 12.dp else 84.dp
    val sink = with(LocalDensity.current) { Sink.toPx() }
    val room = if (high) Modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = BarHeight + 8.dp) else Modifier.navigationBarsPadding().imePadding().padding(start = 12.dp, end = 12.dp, bottom = lift)
    Box(Modifier.fillMaxSize().then(room), if (high) Alignment.TopCenter else Alignment.BottomCenter) {
        // The place is only told for something that is itself placed, so what isn't drawn stays one step further in.
        Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().onGloballyPositioned { it.boundsInWindow().run { at(if (high) copy(top = top - sink) else copy(bottom = bottom + sink)) } }) {
            Box(Modifier.layout { content, limits -> content.measure(limits).run { layout(width, height) { if (drawn) place(0, 0) } } }) { message() }
        }
    }
}

@Composable
private fun Message(app: App, toast: Toast, modifier: Modifier) = Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = if (toast.action == null) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
    toast.glyph?.let { Icon(it, colors.onToast, Modifier.padding(end = 10.dp), 19.dp) }
    Label(toast.text, Modifier.weight(1f).padding(vertical = 12.dp), 14.5f, colors.onToast)
    toast.action?.let { action -> Word(action, 14.5f, color = colors.toastAction) { app.take(toast) } }
}
