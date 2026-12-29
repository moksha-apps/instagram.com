package applet

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The pictures of a post, or of a message when [direct] is set, over the whole screen. Two fingers or a double tap look closer, a drag up or down puts it away. */
@Stable
class MediaScreen(private val post: Post, start: Int, private val keep: Boolean = false, override val direct: Boolean = false) : Screen {
    override val key = "media:${post.code}"
    override val bare = true
    override val clear = true
    override val tall = true
    override val dark = true
    override val grows get() = post.shots.getOrNull(pager.currentPage)?.let { "shot:${it.id}" }
    private val pager = PagerState(start.coerceIn(0, (post.shots.size - 1).coerceAtLeast(0))) { post.shots.size }

    @Composable
    override fun Draw(app: App, live: Live) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val pull = remember { Animatable(0f) }
        // What the count of gestures was when the finger last pulled.
        var began by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        var bars by remember { mutableStateOf(true) }
        var names by remember { mutableStateOf(false) }
        val mark = remember(post.id, live) { live.feeds.mark(post) }
        val viewer = rememberViewer(app.playback)
        val front = LocalFront.current && app.fronted
        LaunchedEffect(front, viewer) {
            if (!front) return@LaunchedEffect viewer.left()
            snapshotFlow { pager.settledPage }.collect { page ->
                mark.slide = page
                viewer.take()
                val shot = post.shots.getOrNull(page) ?: return@collect
                if (shot.video.isEmpty()) viewer.stop() else viewer.play(shot.id, shot.video, keep)
                post.shots.getOrNull(page + 1)?.let { app.images.soon(it.url(width * 2), width * 2) }
            }
        }
        Night {
            val back = colors.page
            Box(Modifier.fillMaxSize().drawBehind { drawRect(back, alpha = (1f - abs(pull.value) / size.height * 1.6f).coerceIn(0f, 1f)) }) {
                HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer {
                    translationY = pull.value
                    val scale = 1f - (abs(pull.value) / size.height * .3f).coerceAtMost(.2f)
                    scaleX = scale; scaleY = scale
                }, key = { post.shots[it].id }, pageSpacing = 16.dp) { page ->
                    val shot = post.shots[page]
                    Close(app, viewer, shot, app.hideCounts(post), keep, width, if (post.shots.size > 1) "${page + 1} of ${post.shots.size}" else "", names, { pager.settledPage == page },
                        { by -> began = app.gestures.count; scope.launch { pull.snapTo(pull.value + by) } },
                        { speed, height ->
                            // The page then shrinks into its place in the post, so what was pulled comes back to the middle meanwhile.
                            val away = began == app.gestures.count && (abs(pull.value) > height * .14f || abs(speed) > 1600f && speed * pull.value > 0)
                            if (away) app.back()
                            scope.launch { if (away) pull.animateTo(0f, Motion.back()) else pull.animateTo(0f, Motion.settle(), speed) }
                        }) {
                        if (shot.video.isEmpty()) bars = !bars
                        else if (viewer.film == shot.id) viewer.pause(!viewer.stopped) else viewer.play(shot.id, shot.video, keep)
                    }
                }
                val shown by animateFloatAsState(if (bars) 1f else 0f, Motion.quick(), label = "bars")
                val seen by remember { derivedStateOf { shown > 0f && abs(pull.value) < FAR } }
                // Without the bars there is no button to turn the sound off.
                LaunchedEffect(seen, viewer) { if (!seen) viewer.hush() }
                LaunchedEffect(pager, viewer) { snapshotFlow { pager.currentPage != pager.settledPage }.collect { if (it) viewer.hush() } }
                val shot = post.shots.getOrNull(pager.currentPage)
                if (seen) {
                    val fade = Modifier.graphicsLayer { alpha = shown * (1f - abs(pull.value) / FAR).coerceIn(0f, 1f) }
                    Row(Modifier.fillMaxWidth().then(fade).background(Brush.verticalGradient(listOf(back.copy(.7f), Color.Transparent))).statusBarsPadding().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tap(Icons.Close, "Close") { app.back() }
                        Label(if (post.shots.size > 1) "${pager.currentPage + 1} of ${post.shots.size}" else "", Modifier.weight(1f).padding(start = 8.dp), 13, weight = FontWeight.Bold, lines = 1, mono = true)
                        if (shot != null && shot.tags.isNotEmpty()) Tap(Icons.PersonTab, if (names) "Hide who is tagged" else "Show who is tagged") { if (shot.video.isEmpty()) names = !names else app.tagged(shot) }
                        if (shot != null && shot.video.isNotEmpty() && !shot.silent) SoundTap(viewer, shot.id)
                        Tap(Icons.More, "More options") { app.options(post, app.visits.stack.getOrNull(app.visits.stack.lastIndex - 1)?.place?.takeIf { !it.desk } ?: Site.post(post.code)) }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(fade).background(Brush.verticalGradient(listOf(Color.Transparent, back.copy(.85f)))).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 16.dp)) {
                        Label(post.author.handle, size = 15, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                        val words = shot?.let { mediaDescription(it.alt, app.hideCounts(post)) }.orEmpty()
                        if (words.isNotEmpty()) Label("${if (shot?.video?.isNotEmpty() == true) "Video" else "Picture"} description: $words", Modifier.padding(top = 2.dp), 13.5f, colors.quiet, lines = 4)
                        if (shot != null && shot.video.isNotEmpty()) Line(viewer, shot.id, Modifier.padding(top = 12.dp))
                    }
                }
            }
        }
    }
}

/** Pulled this far, the bars are out of sight. */
private const val FAR = 300f

/** How close the reader looks, and at which part. */
@Stable
private class Zoom(private val scope: CoroutineScope) {
    var scale by mutableFloatStateOf(1f)
    var at by mutableStateOf(Offset.Zero)
    /** What still moves after the fingers left. A new touch stops it. */
    private var moving: Job? = null

    private fun room(size: IntSize, part: Size) = Offset(((size.width * part.width * scale - size.width) / 2).coerceAtLeast(0f), ((size.height * part.height * scale - size.height) / 2).coerceAtLeast(0f))

    /** Keeps the picture, [part] of the screen large, from leaving a gap at an edge. */
    fun hold(size: IntSize, part: Size) {
        val room = room(size, part)
        at = Offset(at.x.coerceIn(-room.x, room.x), at.y.coerceIn(-room.y, room.y))
    }

    /** Fingers may go a little past the closest and the farthest look. [rest] brings that back. */
    fun by(change: Float, around: Offset, size: IntSize, least: Float = 1f, most: Float = MOST) {
        val next = (scale * change).coerceIn(least, most)
        val middle = around - Offset(size.width / 2f, size.height / 2f)
        at = middle - (middle - at) * (next / scale)
        scale = next
    }

    fun stop() { moving?.cancel() }

    fun turn(around: Offset, size: IntSize, part: Size) {
        stop()
        val to = if (scale > 1.05f) 1f else 2.5f
        moving = scope.launch { animate(scale, to, animationSpec = Motion.settle()) { value, _ -> by(value / scale, around, size); hold(size, part) } }
    }

    /** Goes on with the speed of the finger, and back to where the picture fills its place. */
    fun rest(speed: Offset, around: Offset, size: IntSize, part: Size) {
        stop()
        moving = scope.launch {
            val to = scale.coerceIn(1f, MOST)
            if (to != scale) animate(scale, to, animationSpec = Motion.settle()) { value, _ -> by(value / scale, around, size, .1f, 10f); hold(size, part) }
            else if (scale > 1.05f && speed.getDistance() > 200f) {
                var last = Offset.Zero
                AnimationState(Offset.VectorConverter, Offset.Zero, speed).animateDecay(exponentialDecay(1.6f)) {
                    val before = at + value - last
                    at = before
                    last = value
                    hold(size, part)
                    if (at.x != before.x && at.y != before.y) cancelAnimation()
                }
            }
        }
    }

    private companion object { const val MOST = 5f }
}

@Composable
private fun Close(app: App, viewer: Playback.Viewer, shot: Shot, hidden: Boolean, keep: Boolean, width: Int, count: String, names: Boolean, settled: () -> Boolean, pull: (Float) -> Unit, let: (Float, Int) -> Unit, tap: () -> Unit) {
    val scope = rememberCoroutineScope()
    val zoom = remember(shot.id) { Zoom(scope) }
    val film = shot.video.isNotEmpty()
    LaunchedEffect(settled()) { if (!settled()) { zoom.stop(); zoom.scale = 1f; zoom.at = Offset.Zero } }
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
        val screen = constraints.maxWidth.toFloat() / constraints.maxHeight
        val part = if (shot.ratio > screen) Size(1f, screen / shot.ratio) else Size(shot.ratio / screen, 1f)
        val taps = remember(shot.id) { Taps(app.gestures) }
        Box(Modifier.fillMaxSize().noted(taps)
            .pointerInput(shot.id) { detectTapGestures(onDoubleTap = { if (!film && taps.twice()) zoom.turn(it, size, part) }, onTap = { if (taps.once()) tap() }) }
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
                val slot = if (film) viewer.slot(shot.id) else null
                if (slot != null && viewer.film == shot.id) Film(viewer, shot.id, Modifier.fillMaxSize().graphicsLayer { alpha = if (slot.drawn) 1f else 0f }, false)
                val near by remember { derivedStateOf { zoom.scale > 1.05f } }
                if (names && !film && !near) Names(app, shot, shot.ratio)
            }
            if (film) {
                val slot = viewer.slot(shot.id)
                val active = viewer.film == shot.id
                if (slot?.failed == true && active) Button("Try again", small = true) { viewer.play(shot.id, shot.video, keep) }
                else if (active && viewer.stopped) PlayTile()
                else if (active && slot?.waiting == true) Late { Ring(size = 36.dp) }
            }
        }
    }
}

/** The square that says a film can be played. */
@Composable
fun PlayTile(modifier: Modifier = Modifier, size: Dp = 56.dp) = Box(modifier.size(size).background(Plate.copy(.72f), RoundedCornerShape(4.dp)), Alignment.Center) { Icon(Icons.Play, OnPlate, size = size * .5f) }

/**
 * Two fingers zoom. One finger moves a picture that is zoomed in, and hands over to the pager at its edge.
 * On a picture of normal size one finger going up or down pulls it away.
 */
private suspend fun PointerInputScope.look(zoom: Zoom, part: Size, close: Boolean, pull: (Float) -> Unit, let: (Float, Int) -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    zoom.stop()
    val speed = VelocityTracker()
    var moved = Offset.Zero
    var middle = Offset.Zero
    var pulling = false
    var paged = false
    var pinched = false
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.count { it.pressed }
        if (fingers > 1 && close && !pulling) {
            pinched = true
            middle = event.calculateCentroid()
            zoom.by(event.calculateZoom(), middle, size, .7f, 6.5f)
            zoom.at += event.calculatePan()
            zoom.hold(size, part)
            speed.resetTracking()
            event.changes.forEach { it.consume() }
        } else if (fingers == 1 && !paged) {
            val change = event.changes.first { it.pressed }
            val step = change.positionChange()
            if (zoom.scale > 1.05f) {
                val before = zoom.at
                zoom.at += step
                zoom.hold(size, part)
                moved += step
                speed.addPointerInputChange(change)
                // Nothing left to see on that side, so the next picture may come.
                if (zoom.at.x == before.x && abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y)) paged = true else if (step != Offset.Zero) change.consume()
            } else if (!pinched) {
                moved += step
                if (!pulling && abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x) * 1.4f && !change.isConsumed) pulling = true
                else if (!pulling && abs(moved.x) > viewConfiguration.touchSlop) paged = true
                if (pulling) { speed.addPointerInputChange(change); pull(step.y); change.consume() }
            }
        }
    } while (event.changes.any { it.pressed })
    if (pulling) let(speed.calculateVelocity().y, size.height)
    else if (close && !paged && zoom.scale != 1f) zoom.rest(speed.calculateVelocity().let { Offset(it.x, it.y) }, middle, size, part)
}

/** The people tagged on a photo, each where they were tagged. [frame] is the shape of the box, which may cut the photo. */
@Composable
fun Names(app: App, shot: Shot, frame: Float) = Layout({
    for (tag in shot.tags) Box(Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { app.person(tag.handle) }.padding(vertical = 6.dp)
        .background(Plate, RoundedCornerShape(3.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) { Label(tag.handle, size = 13, color = OnPlate, weight = FontWeight.Bold, lines = 1) }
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
