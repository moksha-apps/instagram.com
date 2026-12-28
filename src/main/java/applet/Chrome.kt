package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

val BarHeight = 56.dp
/** The bar with the five tabs, without the system's own bar below it. */
val DockHeight = 64.dp

/** The top bar of Home slides away while the reader moves down, and returns as soon as they move up. */
@Stable
class Bars : NestedScrollConnection {
    /** 0 is shown and 1 is hidden. Read it only while drawing. */
    val hidden = Animatable(0f)
    private var shift by mutableFloatStateOf(0f)
    val level get() = shift
    var travel = 1f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) shift = (shift - consumed.y / travel).coerceIn(0f, 1f)
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (shift > 0f && shift < 1f) {
            hidden.snapTo(shift)
            hidden.animateTo(if (shift > .5f) 1f else 0f, Motion.quick()) { shift = value }
        }
        return Velocity.Zero
    }

    fun show() { shift = 0f }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BottomBar(app: App, self: Self?, modifier: Modifier = Modifier) {
    val edge = colors.divider
    Row(modifier.fillMaxWidth().background(colors.page).drawBehind { drawRect(edge, size = size.copy(height = 1f)) }
        .pointerInput(Unit) { detectTapGestures { } }.navigationBarsPadding().height(DockHeight).selectableGroup()) {
        for (tab in Tab.entries) {
            val chosen = app.visits.tab == tab
            val count = if (tab == Tab.INBOX) self?.messages ?: 0 else 0
            val dot = tab == Tab.HOME && app.live?.feeds?.waiting == true
            Column(Modifier.weight(1f).fillMaxHeight().combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Tab,
                onLongClick = if (tab == Tab.ME) ({ app.accountsMenu() }) else null) { app.choose(tab) }
                .clearAndSetSemantics {
                    selected = chosen
                    role = Role.Tab
                    contentDescription = tab.label + if (count > 0) ", $count unread" else if (dot) ", new posts" else ""
                    onClick { app.choose(tab); true }
                    if (tab == Tab.ME) onLongClick("Switch account") { app.accountsMenu(); true }
                }, Arrangement.Center, Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    val tint = if (chosen) colors.action else colors.quiet
                    if (tab == Tab.ME && self != null && self.avatar.isNotEmpty()) Avatar(self.avatar, 20.dp, Modifier.border(2.dp, if (chosen) colors.action else colors.page, CircleShape).padding(3.dp))
                    else Icon(if (chosen) tab.fill else tab.line, tint, size = 26.dp)
                    if (dot) Spacer(Modifier.offset(12.dp, (-10).dp).size(8.dp).background(colors.mark, CircleShape))
                    Badge(count, Modifier.offset(13.dp, (-9).dp))
                }
                Label(tab.label, Modifier.padding(top = 3.dp), 12, if (chosen) colors.action else colors.quiet, if (chosen) FontWeight.SemiBold else FontWeight.Medium, 1)
            }
        }
    }
}

/** How many are unread. Nothing for none. */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    if (count > 0) Box(modifier.defaultMinSize(18.dp, 18.dp).background(colors.mark, CircleShape).padding(horizontal = 4.dp), Alignment.Center) {
        Label(if (count > 99) "99+" else count.toString(), size = 11, color = colors.onMark, weight = FontWeight.Bold, lines = 1)
    }
}

/** A page's own bar, with Back. */
@Composable
fun TopBar(app: App, title: String, end: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Back, "Back") { app.back() }
        Label(title, Modifier.padding(start = 8.dp).weight(1f).semantics { heading() }, 20, colors.strong, FontWeight.Bold, 1)
        end()
    }

@Composable
fun Avatar(url: String, size: Dp, modifier: Modifier = Modifier) =
    Picture(url, with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }, modifier.size(size), CircleShape)

/** A face with a ring for a story: gold and warm when new, a thin line once seen. */
@Composable
fun Ringed(url: String, size: Dp, fresh: Boolean, modifier: Modifier = Modifier) {
    val from = colors.mark
    val to = colors.action
    val seen = colors.divider
    Box(modifier.size(size).drawBehind {
        val width = (if (fresh) 2.5f else 1.5f).dp.toPx()
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width)
        if (fresh) drawCircle(androidx.compose.ui.graphics.Brush.linearGradient(listOf(from, to)), this.size.width / 2 - width / 2, style = stroke)
        else drawCircle(seen, this.size.width / 2 - width / 2, style = stroke)
    }, Alignment.Center) { Avatar(url, size - 10.dp) }
}

/** The message at the top of the screen, with at most one next step. */
@Composable
fun ToastHost(app: App) {
    var last by remember { mutableStateOf<Toast?>(null) }
    val shown = remember { Animatable(0f) }
    val current = app.toast
    LaunchedEffect(current) {
        if (current != null) {
            last = current
            shown.animateTo(1f, Motion.rise())
            // One that ends in an ellipsis is replaced by its result.
            delay(when { current.action != null -> 8_000; current.text.endsWith("…") -> 30_000; else -> 3_000 })
            app.quiet(current)
        } else if (last != null) {
            shown.animateTo(0f, Motion.fall())
            last = null
        }
    }
    val toast = last ?: return
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp, start = 24.dp, end = 24.dp), Alignment.TopCenter) {
        Row(Modifier.widthIn(max = 400.dp).graphicsLayer { alpha = shown.value; translationY = (shown.value - 1f) * 40.dp.toPx() }
            .clip(RoundedCornerShape(12.dp)).background(colors.strong).pointerInput(Unit) { detectTapGestures { } }.semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 48.dp).padding(start = 16.dp, end = if (toast.action == null) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            toast.glyph?.let { Icon(it, colors.page, Modifier.padding(end = 10.dp), 20.dp) }
            Label(toast.text, Modifier.weight(1f, false).padding(vertical = 12.dp), 15, colors.page, FontWeight.Medium)
            toast.action?.let { action ->
                Box(Modifier.padding(start = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { app.quiet(toast); toast.run() }.padding(horizontal = 12.dp), Alignment.Center) {
                    Label(action, size = 15, color = colors.page, weight = FontWeight.Bold, lines = 1)
                }
            }
        }
    }
}
