package applet

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The pictures of a post over the whole screen. Two fingers or a double tap look closer, a drag up or down puts it away. */
@Stable
class MediaScreen(private val post: Post, start: Int, private val keep: Boolean = false) : Screen {
    override val key = "media:${post.code}"
    override val bare = true
    override val clear = true
    override val tall = true
    override val dark = true
    private val pager = PagerState(start.coerceIn(0, (post.shots.size - 1).coerceAtLeast(0))) { post.shots.size }

    @Composable
    override fun Draw(app: App, live: Live) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val pull = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        var bars by remember { mutableStateOf(true) }
        var names by remember { mutableStateOf(false) }
        val mark = remember(post.id, live) { live.feeds.mark(post) }
        val playback = app.playback
        val front = LocalFront.current && app.fronted
        LaunchedEffect(front) {
            if (!front) { delay(200); if (playback.owner === pager) playback.stop(); return@LaunchedEffect }
            snapshotFlow { pager.settledPage }.collect { page ->
                mark.slide = page
                playback.owner = pager
                val shot = post.shots.getOrNull(page) ?: return@collect
                if (shot.video.isEmpty()) playback.stop() else playback.play(shot.id, shot.video, keep)
                post.shots.getOrNull(page + 1)?.let { app.images.soon(it.url(width * 2), width * 2) }
            }
        }
        DisposableEffect(pager) { onDispose { if (playback.owner === pager) playback.stop() } }
        Night {
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = (1f - abs(pull.value) / size.height * 1.6f).coerceIn(0f, 1f)) }) {
                HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer { translationY = pull.value }, key = { post.shots[it].id }, pageSpacing = 16.dp) { page ->
                    val shot = post.shots[page]
                    Close(app, shot, app.hideCounts(post), keep, width, if (post.shots.size > 1) "${page + 1} of ${post.shots.size}" else "", names, { pager.settledPage == page },
                        { by -> scope.launch { pull.snapTo(pull.value + by) } },
                        { speed, height -> if (abs(pull.value) > height * .14f || abs(speed) > 1600f && speed * pull.value > 0) app.back() else scope.launch { pull.animateTo(0f, Motion.quick()) } }) {
                        if (shot.video.isEmpty()) bars = !bars
                        else if (playback.current == shot.id) playback.pause(!playback.paused) else playback.play(shot.id, shot.video, keep)
                    }
                }
                val shown by animateFloatAsState(if (bars) 1f else 0f, Motion.quick(), label = "bars")
                val shot = post.shots.getOrNull(pager.currentPage)
                if (shown > 0f) Row(Modifier.fillMaxWidth().graphicsLayer { alpha = shown * (1f - abs(pull.value) / 300f).coerceIn(0f, 1f) }.background(Color.Black.copy(.62f)).statusBarsPadding().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tap(Icons.Close, "Close", tint = Color.White) { app.back() }
                    Label(if (post.shots.size > 1) "${pager.currentPage + 1} of ${post.shots.size}" else "", Modifier.weight(1f).padding(start = 8.dp), 16, Color.White, FontWeight.Medium, 1)
                    if (shot != null && shot.tags.isNotEmpty()) Tap(Icons.PersonFill, if (names) "Hide who is tagged" else "Show who is tagged", tint = Color.White) { if (shot.video.isEmpty()) names = !names else app.tagged(shot) }
                    if (shot != null && shot.video.isNotEmpty() && !shot.silent) Tap(if (playback.muted) Icons.SoundOff else Icons.SoundOn, if (playback.muted) "Turn sound on" else "Turn sound off", tint = Color.White) { playback.sound() }
                }
                if (shot != null && shot.video.isNotEmpty()) Line(playback, shot.id, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
    }
}

/** How close the reader looks, and at which part. */
@Stable
private class Zoom {
    var scale by mutableFloatStateOf(1f)
    var at by mutableStateOf(Offset.Zero)

    /** Keeps the picture, [part] of the screen large, from leaving a gap at an edge. */
    fun hold(size: IntSize, part: Size) {
        val wide = ((size.width * part.width * scale - size.width) / 2).coerceAtLeast(0f)
        val high = ((size.height * part.height * scale - size.height) / 2).coerceAtLeast(0f)
        at = Offset(at.x.coerceIn(-wide, wide), at.y.coerceIn(-high, high))
    }

    fun by(change: Float, around: Offset, size: IntSize) {
        val next = (scale * change).coerceIn(1f, 5f)
        val middle = around - Offset(size.width / 2f, size.height / 2f)
        at = middle - (middle - at) * (next / scale)
        scale = next
    }

    suspend fun turn(around: Offset, size: IntSize, part: Size) {
        val from = scale
        val to = if (from > 1.05f) 1f else 2.5f
        animate(from, to, animationSpec = Motion.quick()) { value, _ -> by(value / scale, around, size); hold(size, part) }
    }
}

@Composable
private fun Close(app: App, shot: Shot, hidden: Boolean, keep: Boolean, width: Int, count: String, names: Boolean, settled: () -> Boolean, pull: (Float) -> Unit, let: (Float, Int) -> Unit, tap: () -> Unit) {
    val zoom = remember(shot.id) { Zoom() }
    val scope = rememberCoroutineScope()
    val film = shot.video.isNotEmpty()
    val playback = app.playback
    if (!settled() && zoom.scale != 1f) SideEffect { zoom.scale = 1f; zoom.at = Offset.Zero }
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
        val screen = constraints.maxWidth.toFloat() / constraints.maxHeight
        val part = if (shot.ratio > screen) Size(1f, screen / shot.ratio) else Size(shot.ratio / screen, 1f)
        Box(Modifier.fillMaxSize()
            .pointerInput(shot.id) { detectTapGestures(onDoubleTap = { if (!film) scope.launch { zoom.turn(it, size, part) } }, onTap = { tap() }) }
            .pointerInput(shot.id, part) { look(zoom, part, !film, pull, let) }
            .semantics {
                onClick(if (film) "Play or pause" else "Show or hide the buttons") { tap(); true }
                if (!film) customActions = listOf("Zoom in" to 1.6f, "Zoom out" to 1 / 1.6f, "Show the whole photo" to 0f).map { (name, by) -> CustomAccessibilityAction(name) {
                    val all = IntSize(constraints.maxWidth, constraints.maxHeight)
                    zoom.by(by, Offset(all.width / 2f, all.height / 2f), all)
                    zoom.hold(all, part)
                    true
                } }
            }, Alignment.Center) {
            Box(Modifier.fillMaxWidth(part.width).fillMaxHeight(part.height).graphicsLayer { scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.at.x; translationY = zoom.at.y }) {
                Picture(shot.url(width * 2), width * 2, Modifier.fillMaxSize(), label = mediaDescription(shot.alt, hidden).ifEmpty { if (film) "Video" else "Photo" } + if (count.isEmpty()) "" else ", $count", back = Color.Transparent, before = shot.url(width), beforeWidth = width)
                val slot = if (film) playback.slot(shot.id) else null
                if (slot != null && playback.current == shot.id) Film(playback, shot.id, Modifier.fillMaxSize().graphicsLayer { alpha = if (slot.drawn) 1f else 0f }, false)
                if (names && !film && zoom.scale < 1.05f) Names(app, shot, shot.ratio)
            }
            if (film) {
                val slot = playback.slot(shot.id)
                val active = playback.current == shot.id
                if (slot?.failed == true && active) Button("Try again", small = true) { playback.play(shot.id, shot.video, keep) }
                else if (active && playback.paused) Icon(Icons.Play, Color.White, Modifier.background(Color.Black.copy(.5f), CircleShape).padding(20.dp), 36.dp)
                else if (active && slot?.waiting == true) Late { Ring(size = 36.dp) }
            }
        }
    }
}

/**
 * Two fingers zoom. One finger moves a picture that is zoomed in, and hands over to the pager at its edge.
 * On a picture of normal size one finger going up or down pulls it away.
 */
private suspend fun PointerInputScope.look(zoom: Zoom, part: Size, close: Boolean, pull: (Float) -> Unit, let: (Float, Int) -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    val speed = VelocityTracker()
    var moved = Offset.Zero
    var pulling = false
    var paged = false
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.count { it.pressed }
        if (fingers > 1 && close && !pulling) {
            zoom.by(event.calculateZoom(), event.calculateCentroid(), size)
            zoom.at += event.calculatePan()
            zoom.hold(size, part)
            event.changes.forEach { it.consume() }
        } else if (fingers == 1 && !paged) {
            val change = event.changes.first { it.pressed }
            val step = change.positionChange()
            if (zoom.scale > 1.05f) {
                val before = zoom.at
                zoom.at += step
                zoom.hold(size, part)
                moved += step
                // Nothing left to see on that side, so the next picture may come.
                if (zoom.at.x == before.x && abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y)) paged = true else if (step != Offset.Zero) change.consume()
            } else {
                moved += step
                if (!pulling && abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x) * 1.4f && !change.isConsumed) pulling = true
                else if (!pulling && abs(moved.x) > viewConfiguration.touchSlop) paged = true
                if (pulling) { speed.addPosition(change.uptimeMillis, change.position); pull(step.y); change.consume() }
            }
        }
    } while (event.changes.any { it.pressed })
    if (pulling) let(speed.calculateVelocity().y, size.height)
}

/** The people tagged on a photo, each where they were tagged. [frame] is the shape of the box, which may cut the photo. */
@Composable
fun Names(app: App, shot: Shot, frame: Float) = Layout({
    for (tag in shot.tags) Box(Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { app.person(tag.handle) }.padding(vertical = 6.dp)
        .background(Color.Black.copy(.8f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) { Label(tag.handle, size = 13, color = Color.White, weight = FontWeight.Bold, lines = 1) }
}, Modifier.fillMaxSize()) { parts, limits ->
    val edge = 8.dp.roundToPx()
    val placed = parts.map { it.measure(Constraints(maxWidth = (limits.maxWidth - 2 * edge).coerceAtLeast(0))) }
    // The box shows the middle of the photo when their shapes differ.
    val wide = maxOf(1f, shot.ratio / frame)
    val high = maxOf(1f, frame / shot.ratio)
    layout(limits.maxWidth, limits.maxHeight) {
        placed.forEachIndexed { index, one ->
            val tag = shot.tags[index]
            val x = ((tag.x - .5f) * wide + .5f) * limits.maxWidth
            val y = ((tag.y - .5f) * high + .5f) * limits.maxHeight
            one.place((x - one.width / 2).toInt().coerceIn(edge, (limits.maxWidth - one.width - edge).coerceAtLeast(edge)), y.toInt().coerceIn(0, (limits.maxHeight - one.height).coerceAtLeast(0)))
        }
    }
}

/** A video has no places for names, so they are listed. */
fun App.tagged(shot: Shot) = show {
    SheetTitle("In this video")
    for (tag in shot.tags) SheetRow(tag.handle, Icons.Person) { hide(); person(tag.handle) }
}
