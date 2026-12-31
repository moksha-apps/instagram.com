package applet

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A page that lies over the lower part of the one below. It is pulled up to fill the screen, or down to go away. */
@Stable
class Panel : NestedScrollConnection {
    /** How far its top is below its highest place. */
    var shift by mutableFloatStateOf(0f)
        private set
    /** Below its highest place. It changes once, however far the panel is dragged. */
    val low by derivedStateOf { shift > 0f }
    /** How much of the panel's lower end its foot covers, with the keyboard. */
    var foot by mutableIntStateOf(0)
    internal var height by mutableFloatStateOf(0f)
        private set
    /** Where it first stops. */
    var rest by mutableFloatStateOf(0f)
        private set
    internal var scope: CoroutineScope? = null
    internal var leave: () -> Unit = {}
    internal var gestures = Gestures()
    /** What [Gestures.count] was when the finger last moved it. */
    private var by = 0
    private var motion: Job? = null

    internal fun size(height: Float) {
        this.height = height
        val next = height * .36f
        if (next == rest) return
        if (shift == rest) shift = next
        rest = next
    }

    fun move(by: Float): Float {
        this.by = gestures.count
        motion?.cancel()
        val to = (shift + by).coerceAtLeast(0f)
        return (to - shift).also { shift = to }
    }

    fun full() = go(0f, 0f)

    private fun go(to: Float, speed: Float) {
        motion?.cancel()
        motion = scope?.launch { animate(shift, to, speed, Motion.settle()) { now, _ -> shift = now.coerceAtLeast(0f) } }
    }

    /** The finger let go with this [speed], down being more than 0. */
    fun settle(speed: Float) {
        when {
            by != gestures.count -> go(if (shift < rest * .5f) 0f else rest, 0f)
            shift > rest && (speed > 700f || shift > rest * 1.5f) -> leave()
            speed < -700f || shift < rest * .5f && speed < 700f -> go(0f, speed)
            else -> go(rest, speed)
        }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0f && shift > 0f && source == NestedScrollSource.UserInput) Offset(0f, move(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (available.y > 0f && source == NestedScrollSource.UserInput) Offset(0f, move(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (shift == 0f || shift == rest) return Velocity.Zero
        settle(available.y)
        return available
    }
}

/** [foot] stays at the bottom of the screen, above the keyboard, wherever the panel is. */
@Composable
fun Panel(app: App, screen: Screen, panel: Panel, title: String, foot: @Composable () -> Unit = {}, end: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    panel.scope = scope
    panel.gestures = app.gestures
    val visits = app.visits
    // On its way out it closes nothing more, or the page below would go too.
    val leave = { if (visits.top === screen) app.back() }
    panel.leave = leave
    // Only this page's own coming and going moves it, not that of a page opened from it.
    val cover = { if (visits.leaving === screen || visits.leaving == null && visits.top === screen) visits.cover.value else 1f }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(typing) { if (typing) panel.full() }
    Box(Modifier.fillMaxSize().onSizeChanged { panel.size(it.height.toFloat()) }) {
        // One rectangle. Change its opacity without recording its drawing again during the slide.
        Spacer(Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            val travel = (size.height - panel.rest).coerceAtLeast(1f)
            alpha = cover() * (1f - ((panel.shift - panel.rest) / travel).coerceIn(0f, 1f))
        }.background(Scrim)
            .pointerInput(Unit) { detectTapGestures { leave() } }.semantics { onClick("Close") { leave(); true } })
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp).graphicsLayer { translationY = panel.shift + (1f - cover()) * (size.height - panel.shift) }
            .clip(SheetShape).background(colors.card).pointerInput(Unit) { detectTapGestures { } }.nestedScroll(panel).semantics { paneTitle = title }) {
            Column(Modifier.fillMaxWidth().draggable(rememberDraggableState { panel.move(it) }, Orientation.Vertical, onDragStopped = { panel.settle(it) })) {
                Grip()
                Box { SheetTitle(title); Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) { end() } }
            }
            content()
        }
        Box(Modifier.align(Alignment.BottomCenter).statusBarsPadding().fillMaxWidth().onSizeChanged { panel.foot = it.height }.graphicsLayer { translationY = maxOf((panel.shift - panel.rest).coerceAtLeast(0f), (1f - cover()) * panel.height) }.background(colors.card).navigationBarsPadding().imePadding()) { foot() }
    }
}
