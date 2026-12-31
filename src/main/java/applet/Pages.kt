package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.*
import androidx.compose.ui.util.lerp

// How pages come, go and stand over one another.

/** Names the place of a face or a picture that a page can grow out of. See [Screen.grows]. */
fun Modifier.origin(app: App, id: String): Modifier = this then OriginElement(app, id)

private data class OriginElement(val app: App, val id: String) : ModifierNodeElement<OriginNode>() {
    override fun create() = OriginNode(app, id)
    override fun update(node: OriginNode) { if (node.id != id) { node.app.lost(node.id, node.at); node.id = id; node.at?.let { app.placed(id, it) } } }
}

private class OriginNode(val app: App, var id: String) : Modifier.Node(), LayoutAwareModifierNode {
    var at: LayoutCoordinates? = null
    override fun onPlaced(coordinates: LayoutCoordinates) { at = coordinates; app.placed(id, coordinates) }
    override fun onDetach() { app.lost(id, at); at = null }
}

/** A window of [size] in the middle of the page, with round corners. */
private class Window(private val size: Size, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val left = (size.width - this.size.width) / 2
        val top = (size.height - this.size.height) / 2
        return Outline.Rounded(RoundRect(left, top, left + this.size.width, top + this.size.height, CornerRadius(corner)))
    }
}

/** Shows the page as if it lay in [from] at 0, and in its own place at 1. A face stays round until it is opened. */
private fun GraphicsLayerScope.grow(from: Rect, part: Float, round: Boolean) {
    val scale = maxOf(from.width / size.width, from.height / size.height).coerceIn(.05f, 1f)
    val now = lerp(scale, 1f, part)
    scaleX = now
    scaleY = now
    translationX = (from.center.x - size.width / 2) * (1f - part)
    translationY = (from.center.y - size.height / 2) * (1f - part)
    val seen = Size(lerp(from.width / scale, size.width, part), lerp(from.height / scale, size.height, part))
    clip = true
    shape = Window(seen, (if (round) minOf(seen.width, seen.height) / 2 else 3.dp.toPx() / scale) * (1f - part))
    alpha = (part * 5f).coerceAtMost(1f)
}

/**
 * The pages of the open tab: the top one, the one under it so that Back has nothing to build, and whatever is still leaving.
 * Below them the other tabs keep their pages, which are built but neither drawn nor reached.
 */
@Composable
fun Pages(app: App, live: Live) {
    val visits = app.visits
    val leaving = visits.leaving
    val past = visits.past
    // While the tabs change, the page under the new one is not to be seen, and is built once they stand still.
    val drawn = listOfNotNull(past) + visits.stack.takeLast(if (leaving == null && (past == null || visits.top.clear)) 2 else 1) + listOfNotNull(leaving)
    val resting = visits.resting
    val paper = colors.page
    val behind = visits.stack.getOrNull(visits.stack.lastIndex - 1)
    (resting + drawn).forEach { page ->
        key(page) {
            DisposableEffect(live) { live.feeds.build(page, true); onDispose { live.feeds.build(page, false) } }
            val rests = page in resting
            val away = rememberUpdatedState(rests)
            val upper = page === drawn.last() && drawn.size > 1 && past == null
            val old = page === past
            val under = !rests && !old && page !== drawn.last()
            // Covered, it cannot be reached. It is still drawn when the page above lets it through.
            val covered by remember(under) { derivedStateOf { under && visits.leaving == null && visits.cover.value == 1f } }
            val moving = drawn.last()
            // Fade one opaque page over the other. Fading both needs two full-size
            // buffers and lets the window color show through between the pages.
            val switching = past != null && !moving.clear
            // Only the page on top takes a tap, from the moment another one comes or it starts to leave.
            Box(Modifier.fillMaxSize().off { visits.top !== page }.graphicsLayer {
                if (rests || old && switching) return@graphicsLayer
                // A translucent panel moves its own content and shade. Neither page layer moves.
                if ((upper || under) && moving.clear && moving.rises) return@graphicsLayer
                val cover = visits.cover.value
                val turn = visits.turn.value
                val peek = app.peeked(Layer.PAGE)
                when {
                    old -> { alpha = 1f - turn; translationX = -visits.way * turn * Motion.PASS.toPx() }
                    under -> if (!moving.clear && !moving.rises && moving.grows == null) {
                        // The page below steps back a little, and comes forward again with the finger.
                        val far = cover * (1f - peek * .6f)
                        scaleX = 1f - Motion.RECEDE * far; scaleY = scaleX
                    }
                    !upper -> if (turn < 1f) { alpha = turn; translationX = visits.way * (1f - turn) * Motion.PASS.toPx() }
                    else -> {
                        val from = page.grows?.takeIf { cover < 1f }?.let(app::where)
                        when {
                            page.rises -> translationY = (1f - cover) * size.height + peek * 48.dp.toPx()
                            from != null -> grow(from, cover, page.grows.orEmpty().startsWith("story:"))
                            page.clear || page.grows != null -> { alpha = cover; scaleX = .94f + .06f * cover; scaleY = scaleX }
                            else -> { translationX = (1f - cover) * Motion.SLIDE.toPx(); alpha = cover }
                        }
                        if (peek > 0f) {
                            scaleX *= 1f - .08f * peek; scaleY *= 1f - .08f * peek
                            if (!page.rises) translationX += app.side * peek * 20.dp.toPx()
                            if (from == null) { clip = true; shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp * peek) }
                        }
                    }
                }
            }.drawWithContent { if (!rests && (!covered || moving.clear || app.peeked(Layer.PAGE) > 0f)) drawContent() }
                .then(if (rests || covered || old || page === leaving || under && visits.top is SourcePostScreen) Modifier.clearAndSetSemantics { } else Modifier)
                .drawBehind {
                    if (switching && page === moving ||
                        upper && !page.clear && (visits.leaving != null || visits.cover.value < 1f || app.peeked(Layer.PAGE) > 0f)
                    ) drawRect(paper)
                }) {
                CompositionLocalProvider(LocalFront provides (page === visits.top || visits.top.clear && visits.top.rises && page === behind), LocalAway provides away) {
                    Reach({ visits.top !== page }) {
                        when {
                            page.grant?.allowed == false -> ClosedPage(app, page)
                            !page.direct || page.checks -> page.Draw(app, live)
                            page.rests -> Resting(app, live, page, rests)
                            LocalOwners.current.matched -> page.Draw(app, live)
                            else -> CheckingPage(app, page, LocalOwners.current)
                        }
                    }
                }
            }
        }
    }
}

/**
 * A private page that stays built once it was shown. Nothing of it is drawn, reached, read out or played before both pages are
 * known to be the reader's again.
 */
@Composable
private fun Resting(app: App, live: Live, page: Screen, away: Boolean) {
    val owners = LocalOwners.current
    var built by remember { mutableStateOf(false) }
    val sure = owners.matched && (built || page !is InboxScreen || live.web.prepared == page.place)
    if (sure && !built) SideEffect { built = true }
    if (sure || built) Box(Modifier.fillMaxSize().off { !sure }.drawWithContent { if (sure) drawContent() }) {
        CompositionLocalProvider(LocalFront provides (LocalFront.current && sure)) { Reach({ !sure }) { page.Draw(app, live) } }
    }
    if (!sure && !away) CheckingPage(app, page, owners)
}

/** How far the tabs are out of sight, from 0 to 1. They make room together with a page that fills the screen. */
fun Visits.sunk(): Float {
    val out = leaving
    val below = stack.getOrNull(stack.lastIndex - 1)
    return when {
        !top.bare -> if (out?.bare == true) cover.value else 0f
        out != null || below == null || below.bare -> 1f
        else -> cover.value
    }
}
