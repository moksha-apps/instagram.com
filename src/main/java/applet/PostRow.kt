package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

/** How high the line that names a post is, and the reason that may stand over it. [autoPlay] needs both to find the film. */
val HeadHeight = 56.dp
val ContextHeight = 30.dp

/** One post: who, what, the buttons and the words. [whole] shows the picture uncut and the caption in full. */
@Composable
fun PostRow(app: App, live: Live, read: Post, from: Place, whole: Boolean = false) {
    val post = live.feeds.now(read)
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val nudge = remember(post.id) { Nudge() }
    val own = post.author.id == live.account.self?.id
    Column(Modifier.fillMaxWidth().line().padding(bottom = 12.dp)) {
        if (post.suggested) Context(Icons.Spark, "Suggested for you")
        Head(app, live, post, from)
        Gallery(app, live, post, mark, nudge, from, if (whole) (post.cover?.ratio ?: 1f).coerceIn(.5f, 1.91f) else post.frame, whole)
        post.offer?.let { offer -> if (offer.link.isNotEmpty()) Row(Modifier.fillMaxWidth().background(colors.cream).line().clickable(role = Role.Button) { app.postLink(offer.link, post, from) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(offer.action.ifEmpty { "Learn more" }, Modifier.weight(1f), 15, colors.action, FontWeight.Bold, 1)
            Icon(Icons.Right, colors.action, size = 18.dp)
        } }
        Offering(live, post, nudge) { ActionBar(app, live, post, mark, from) }
        LikedBy(app, post, mark)
        Caption(app, live, post, from, whole)
        if (post.noComments) Label("Comments are turned off.", Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp), 13.5f, colors.quiet)
        if (own && post.id.all(Char::isDigit) && post.id.length in 1..30) Row(Modifier.padding(start = 8.dp).clip(Control).clickable(role = Role.Button) { app.reveal(Site.insights(post.id), "Post insights") }.heightIn(min = 44.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Icon(Icons.Stats, colors.action, size = 17.dp)
            Label("View insights", size = 14, color = colors.action, weight = FontWeight.Bold, lines = 1)
        }
    }
}

/** Why something is shown, over a post or a list. */
@Composable
fun Context(glyph: Glyph, text: String) = Row(Modifier.height(ContextHeight).padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    Icon(glyph, colors.quiet, size = 15.dp)
    Label(text, size = 13, color = colors.quiet, lines = 1, height = 18f)
}

/** A handle with its seal. */
@Composable
fun Named(who: Author, modifier: Modifier = Modifier, size: Float = 15f, color: Color = colors.strong) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Label(who.handle, Modifier.weight(1f, false), size, color, FontWeight.Bold, 1, height = size + 6f)
    if (who.verified) Icon(Icons.Seal, if (color == colors.strong) colors.action else color, Modifier.padding(start = 4.dp), (size - 1f).dp, "Verified")
}

@Composable
private fun Head(app: App, live: Live, post: Post, from: Place) = Row(Modifier.fillMaxWidth().heightIn(min = HeadHeight).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    val who = post.author
    val open = { app.person(who.handle) }
    val story = who.story > 0
    Box(Modifier.size(width = 58.dp, height = 48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = if (story) "Open story" else "Open profile") { if (story) app.stories(who) else open() }.semantics { contentDescription = who.handle }, Alignment.Center) {
        if (story) Ringed(who.avatar, 44.dp, true, Modifier.origin(app, "story:${who.id}")) else Avatar(who.avatar, 38.dp)
    }
    Column(Modifier.weight(1f).clip(Control).clickable(onClickLabel = "Open profile", onClick = open).heightIn(min = 44.dp), Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Named(who, Modifier.weight(1f, false), 14.5f)
            if (post.with.isNotEmpty()) BasicText(buildAnnotatedString {
                append(" and ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(if (post.with.size == 1) post.with[0].handle else "${post.with.size} others") }
            }, Modifier.weight(1f, false), style = style(14.5f, colors.strong, height = 20.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val end = listOfNotNull(if (post.offer != null) "Ad" else post.at.takeIf { it > 0 }?.let(::ago), "Edited".takeIf { post.edited }).joinToString(" · ")
            if (end.isNotEmpty()) Label(" · $end", size = 14.5f, color = colors.quiet, lines = 1, height = 20.5f)
        }
        val heard = post.sound?.takeIf { !post.paid && post.offer == null && post.place.isEmpty() }
        val under = when {
            post.offer != null -> post.offer.label.takeIf { it != "Ad" }.orEmpty()
            post.paid -> "Paid partnership"
            else -> post.place.ifEmpty { heard?.let { it.line }.orEmpty() }
        }
        val spot = post.placeId.takeIf { it.isNotEmpty() && under == post.place }
        val made = post.ai.isNotEmpty()
        if (under.isNotEmpty() || made) Row(verticalAlignment = Alignment.CenterVertically) {
            if (under.isNotEmpty()) Label(under, Modifier.weight(1f, false).then(if (spot != null) Modifier.clickable(onClickLabel = "See posts from here", role = Role.Button) { app.location(spot, post.place) } else if (heard == null) Modifier else Modifier.clickable(onClickLabel = "See reels with this audio", role = Role.Button) { app.sound(heard) }),
                12.5f, colors.quiet, lines = 1, height = 17f)
            if (made) Label(if (under.isEmpty()) post.ai else " · ${post.ai}", Modifier.clickable(onClickLabel = "What this means", role = Role.Button) { app.show(about = post) { MadeWith(app, post) } }, 12.5f, colors.quiet, lines = 1, height = 17f)
        }
    }
    if (post.pinned && from.list.startsWith("posts:")) Icon(Icons.Pin, colors.quiet, Modifier.padding(horizontal = 6.dp), 16.dp, "Pinned")
    if (post.suggested) FollowButton(app, live, who, Modifier.padding(start = 8.dp), plain = true)
    Tap(Icons.More, "Post options") { app.options(post, from) }
}

@Composable
private fun MadeWith(app: App, post: Post) {
    SheetTitle(post.ai)
    Note("The person who posted this said it was made or changed with AI, or Instagram found a marker in the file. The label comes from Instagram.")
    Button("Close", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Kind.LINE, wide = true) { app.hide() }
}

/** One of those who liked it, by name, and the way to all of them. */
@Composable
private fun LikedBy(app: App, post: Post, mark: Mark) {
    // A name says nothing about how many there are, so it stays where the count is hidden.
    val name = post.likers.firstOrNull() ?: if (mark.liked && mark.likes > 1 && !app.hideCounts(post)) "you" else return
    BasicText(buildAnnotatedString {
        append("Liked by ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name) }
        if (mark.likes > 1) append(" and others")
    }, Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = "See who liked it") { app.likers(post) }.padding(horizontal = 16.dp, vertical = 2.dp), style = style(14f, colors.text, height = 20f), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The pictures and films of a post. A double tap likes, a drag sideways turns the page. */
@Composable
private fun Gallery(app: App, live: Live, post: Post, mark: Mark, nudge: Nudge, from: Place, frame: Float, whole: Boolean) {
    val first = remember(post.id) { if (mark.slide in 1..post.shots.lastIndex) mark.slide else post.start.also { mark.slide = it } }
    val burst = remember(post.id) { Burst() }
    val scope = rememberCoroutineScope()
    val hidden = app.hideCounts(post)
    val like = { at: Offset -> if (mark.liked) { scope.launch { burst.play(at) }; mark.burst++ } else nudge.make() }
    val taps = remember(post.id) { Taps(app.gestures) }
    val touch = Modifier.noted(taps).pointerInput(post.id, whole) { detectTapGestures(onDoubleTap = { if (taps.twice()) like(it) }, onLongPress = { app.options(post, from) }, onTap = { if (taps.once()) { if (whole) app.media(post, mark.slide) else app.post(post) } }) }
        .semantics { onClick("Open") { if (whole) app.media(post, mark.slide) else app.post(post); true } }
    var names by remember(post.id) { mutableStateOf(false) }
    // On a screen wider than high, a picture is as high as what is free between the bars, so all of it can be seen.
    val screen = LocalConfiguration.current
    val most = if (screen.screenWidthDp > screen.screenHeightDp) (screen.screenHeightDp * .72f * frame).dp else Dp.Infinity
    val viewer = LocalViewer.current
    Column(Modifier.fillMaxWidth().onPlaced { at ->
        // It is placed with every step of a scroll, and writing the same place again would wake all who read it.
        val frame = at.positionInParent().y.toInt().let { it..it + at.size.height }
        if (viewer.frames[post.id] != frame) viewer.frames[post.id] = frame
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.widthIn(max = most).fillMaxWidth().aspectRatio(frame).background(colors.fog)) {
            val width = constraints.maxWidth
            if (post.shots.size == 1) Slide(app, post.shots[0], hidden, width, touch, false, frame, names) { names = !names }
            else if (post.shots.size > 1) {
                val pager = rememberPagerState(first) { post.shots.size }
                val away = LocalAway.current
                val early = rememberEarly(app)
                val shots by rememberUpdatedState(post.shots)
                val across by rememberUpdatedState(width)
                LaunchedEffect(pager) {
                    // The slide may have been changed on another page, such as the full screen one.
                    launch { snapshotFlow { mark.slide }.collect { if (it in shots.indices && it != pager.currentPage && !pager.isScrollInProgress) pager.scrollToPage(it) } }
                    launch { snapshotFlow { pager.settledPage }.drop(1).collect { mark.slide = it } }
                    // The next picture comes ahead, also after the page was left and the slide or the pictures changed meanwhile.
                    snapshotFlow { if (away.value) null else shots.getOrNull(pager.settledPage + 1)?.let { it.url(app.wide(across)) to across } }.collect { if (it != null) early.soon(it.first, it.second) }
                }
                HorizontalPager(pager, Modifier.fillMaxSize(), key = { post.shots[it].id }) { page -> Slide(app, post.shots[page], hidden, width, touch, whole, frame, names, "${page + 1} of ${post.shots.size}", { pager.isScrollInProgress }) { names = !names } }
                Plated("${pager.currentPage + 1}/${post.shots.size}", Modifier.align(Alignment.BottomStart).padding(10.dp).clearAndSetSemantics { })
                Dots(pager, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
            }
            Burst(burst)
        }
    }
}

@Composable
private fun Slide(app: App, shot: Shot, hidden: Boolean, width: Int, touch: Modifier, fit: Boolean, frame: Float, names: Boolean, count: String = "", moving: () -> Boolean = { false }, name: () -> Unit) {
    val viewer = LocalViewer.current
    val film = shot.video.isNotEmpty()
    val what = mediaDescription(shot.alt, hidden).ifEmpty { if (film) "Video" else "Photo" } + if (count.isEmpty()) "" else ", $count"
    Box(Modifier.fillMaxSize().then(touch)) {
        var again by remember(shot.id) { mutableIntStateOf(0) }
        var lost by remember(shot.id) { mutableStateOf(false) }
        val wide = if (fit) width else app.wide(width)
        val url = remember(shot, wide) { shot.url(wide) }
        Picture(url, width, Modifier.fillMaxSize().then(if (film) Modifier else Modifier.origin(app, "shot:${shot.id}")), label = what, fit = fit, again = again) { lost = !it }
        if (lost && !film) Button(AGAIN, Modifier.align(Alignment.Center), Kind.LINE, small = true) { lost = false; again++ }
        if (names && !film) {
            // A fitted photo is smaller than its frame, and the names keep to the photo.
            if (fit) Box(Modifier.align(Alignment.Center).fillMaxWidth(minOf(1f, shot.ratio / frame)).fillMaxHeight(minOf(1f, frame / shot.ratio))) { Names(app, shot, shot.ratio) } else Names(app, shot, frame)
        }
        val heard = film && !shot.silent && viewer.film == shot.id
        if (shot.tags.isNotEmpty()) Box(Modifier.align(Alignment.BottomEnd).padding(end = if (heard) 40.dp else 0.dp).size(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { if (film) app.tagged(shot) else name() }, Alignment.Center) {
            Icon(Icons.PersonFill, OnPlate, Modifier.background(Plate, Control).padding(6.dp), 16.dp, if (names && !film) "Hide who is tagged" else "Show who is tagged")
        }
        if (!film) return@Box
        val slot = viewer.slot(shot.id)
        val active = viewer.film == shot.id
        val run = viewer.run
        if (active) Film(viewer, shot.id, Modifier.fillMaxSize().graphicsLayer { alpha = if (slot?.drawn == true) 1f else 0f }, !fit)
        when {
            slot?.failed == true && active -> Button(AGAIN, Modifier.align(Alignment.Center), Kind.DARK, small = true) { viewer.play(shot.id, shot.video, true) }
            active -> if (!shot.silent && run != null) SoundPlate(viewer, run, Modifier.align(Alignment.BottomEnd), moving)
            !app.autoplay -> PlayMark(Modifier.align(Alignment.Center).clickable(role = Role.Button, onClickLabel = "Play video") { if (app.fronted) viewer.play(shot.id, shot.video, true) })
            else -> PlayMark(Modifier.align(Alignment.Center))
        }
        if (lost && slot?.drawn != true) Button(AGAIN, Modifier.align(Alignment.TopCenter).padding(top = 14.dp), Kind.LINE, small = true) { lost = false; again++ }
        if (!active && shot.seconds > 0 && count.isEmpty()) Plated(length(shot.seconds), Modifier.align(Alignment.BottomStart).padding(10.dp))
    }
}

/** The square with a triangle in the middle of a film that is not playing. */
@Composable
fun PlayMark(modifier: Modifier = Modifier, size: Dp = 56.dp, glyph: Glyph = Icons.Play) =
    Box(modifier.size(size).clip(Control).background(Plate.copy(.72f)), Alignment.Center) { Icon(glyph, OnPlate, size = size * .46f, label = "Play") }

/** At most seven dots, the current one wider. It follows the finger, since it is read while drawing. The rest of a long album is counted in the corner. */
@Composable
private fun Dots(pager: PagerState, modifier: Modifier) {
    val count = pager.pageCount
    val shown = minOf(count, 7)
    Spacer(modifier.size((shown * 12 + 11).dp, 7.dp).drawBehind {
        val at = pager.currentPage + pager.currentPageOffsetFraction
        val from = (at - shown / 2).coerceIn(0f, (count - shown).toFloat())
        val dot = 7.dp.toPx()
        var x = 0f
        for (index in from.toInt()..minOf(count - 1, from.toInt() + shown - 1)) {
            val near = (1f - abs(at - index)).coerceIn(0f, 1f)
            val wide = dot + 11.dp.toPx() * near
            drawRoundRect(OnPlate, Offset(x, 0f), Size(wide, dot), CornerRadius(2.dp.toPx()), alpha = .55f + .45f * near)
            x += wide + 5.dp.toPx()
        }
    })
}

/** A double tap is easily made by accident, so it only offers the way to Instagram's own heart. The offer belongs to the post that was pressed and goes where that goes. */
@Stable
class Nudge {
    internal var made by mutableIntStateOf(0)
    fun make() { made++ }

    /** Ends the offer after a moment, or once the post isn't [there] any more. */
    @Composable
    internal fun End(there: () -> Boolean) {
        val now = made
        val front = LocalFront.current
        LaunchedEffect(this, now, front) { if (front) withTimeoutOrNull(8_000) { snapshotFlow(there).first { !it } }; made = 0 }
    }
}

/** Shows [nudge] for [post] in place of its [actions], at the same height, so nothing on the picture is covered and nothing moves. The way to like is where the heart was. */
@Composable
private fun Offering(live: Live, post: Post, nudge: Nudge, actions: @Composable () -> Unit) = Box {
    val on = nudge.made > 0
    Box(if (on) Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics { } else Modifier) { actions() }
    if (!on) return@Box
    nudge.End { true }
    // Large words leave no room for two things.
    val large = LocalDensity.current.fontScale > 1.3f
    Row(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Button(if (large) "Like on Instagram" else "Open post", kind = Kind.GOLD, small = true) { nudge.made = 0; live.actions.like(post) }
        if (!large) Label("Likes are made on Instagram", Modifier.weight(1f), 13, colors.soft, lines = 2)
    }
}

/** Shows [nudge] over the film of [post], while [there]. On a [low] screen it stands beside the play button, since there is no room above it. */
@Composable
fun BoxScope.Offered(live: Live, post: Post, nudge: Nudge, low: Boolean, there: () -> Boolean) {
    if (nudge.made == 0) return
    nudge.End(there)
    // Above the middle, where a third tap doesn't land on it.
    Column(Modifier.align(BiasAlignment(if (low) -1f else 0f, -.6f)).padding(16.dp).clip(Control).background(Plate).padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
        Label("Likes are made on Instagram", size = 14, color = OnPlate, align = TextAlign.Center)
        Button("Open post", Modifier.padding(top = 8.dp), Kind.GOLD, small = true) { nudge.made = 0; if (there()) live.actions.like(post) }
    }
}

/** The heart that jumps up where a double tap landed. */
@Stable
class Burst {
    val level = Animatable(0f)
    var at by mutableStateOf(Offset.Zero)
    suspend fun play(where: Offset) {
        at = where
        level.snapTo(0f)
        level.animateTo(1f, Motion.heart())
    }
}

@Composable
fun Burst(burst: Burst) {
    val running by remember(burst) { derivedStateOf { burst.level.value > 0f && burst.level.value < 1f } }
    if (running) Icon(Icons.HeartFill, OnPlate, Modifier.offset { IntOffset(burst.at.x.toInt() - 55.dp.roundToPx(), burst.at.y.toInt() - 55.dp.roundToPx()) }.graphicsLayer {
        val now = burst.level.value
        val scale = if (now < .22f) .4f + now / .22f * .75f else if (now < .4f) 1.15f - (now - .22f) * .83f else 1f
        scaleX = scale; scaleY = scale
        alpha = if (now > .7f) (1f - now) / .3f else (now / .1f).coerceAtMost(1f)
        translationY = if (now > .7f) -(now - .7f) * 80.dp.toPx() else 0f
    }, 110.dp)
}

/** Like, Comment, Repost, Send and Save, at the same places in every post. */
@Composable
fun ActionBar(app: App, live: Live, post: Post, mark: Mark, from: Place, comments: () -> Unit = { app.comments(post) }) {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val hidden = app.hideCounts(post)
        Counted(Modifier.weight(1f).fillMaxHeight()) {
            Heart(mark, visibleCount(mark.likes, hidden), colors.strong) { live.actions.like(post) }
            if (!post.noComments) Act(Icons.Comment, "Comments", mark.comments, action = comments)
            if (post.offer == null) Act(Icons.Repost, if (mark.reposted) "Undo repost" else "Repost", visibleCount(mark.reposts, hidden), if (mark.reposted) colors.action else colors.strong, on = mark.reposted) { app.repost(live, post) }
            if (!post.noShare) Act(Icons.Plane, "Share", visibleCount(post.shares, hidden)) { app.share(post) }
        }
        Act(if (mark.saved) Icons.BookmarkFill else Icons.Bookmark, if (mark.saved) "Remove from saved" else "Save", 0, held = { app.collect(post) }, on = mark.saved) { app.save(post) }
    }
}

/** Actions side by side. Each gets the room that is left once every later one has its full touch size, so only counts give way. */
@Composable
private fun Counted(modifier: Modifier, actions: @Composable () -> Unit) = Layout(actions, modifier) { found, limits ->
    val least = 44.dp.roundToPx()
    var room = limits.maxWidth
    val placed = found.mapIndexed { at, action ->
        action.measure(Constraints(maxWidth = (room - least * (found.lastIndex - at)).coerceAtLeast(0), maxHeight = limits.maxHeight)).also { room -= it.width }
    }
    layout(limits.maxWidth, limits.maxHeight) { var x = 0; placed.forEach { it.placeRelative(x, 0); x += it.width } }
}

/** Shown whole or not at all. */
private fun Modifier.whole() = layout { content, limits ->
    val size = content.measure(Constraints(maxHeight = limits.maxHeight))
    if (size.width > limits.maxWidth) layout(0, 0) { } else layout(size.width, size.height) { size.place(0, 0) }
}

/** One mark of a post with its count. [on] makes it jump once when it was just chosen. */
@Composable
fun Act(glyph: Glyph, name: String, count: Long, tint: Color = colors.strong, modifier: Modifier = Modifier, size: Dp = 23.dp, touched: Boolean = false, held: (() -> Unit)? = null, on: Boolean = false, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(modifier.fillMaxHeight().defaultMinSize(minWidth = 44.dp).combinedClickable(source, null, role = Role.Button, onLongClickLabel = held?.let { "Choose a collection" }, onLongClick = held, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = countLabel(name, count) }.padding(horizontal = 8.dp), Arrangement.Center, Alignment.CenterVertically) {
        Icon(glyph, tint, Modifier.give(source).hop(on), size)
        if (count > 0) Count(count, tint, touched, Modifier.whole().padding(start = 6.dp).clearAndSetSemantics { }, 13.5f, if (on) FontWeight.Bold else FontWeight.Medium)
    }
}

/** Jumps once each time [on] turns true, never when it is first drawn. */
@Composable
fun Modifier.hop(on: Boolean): Modifier {
    val size = remember { Animatable(1f) }
    val before = remember { booleanArrayOf(on) }
    LaunchedEffect(on) {
        if (on && !before[0]) { size.snapTo(.7f); size.animateTo(1f, Motion.pop()) }
        before[0] = on
    }
    return graphicsLayer { scaleX = size.value; scaleY = size.value }
}

/** Like, with a short burst for a tap. */
@Composable
fun Heart(mark: Mark, count: Long, quiet: Color, modifier: Modifier = Modifier, size: Dp = 23.dp, action: () -> Unit) {
    val tint = if (mark.liked) colors.like else quiet
    val seen = remember(mark) { mark.burst }
    val swell = remember(mark) { Animatable(1f) }
    val ring = remember(mark) { Animatable(1f) }
    LaunchedEffect(mark.burst) {
        if (mark.burst == seen) return@LaunchedEffect
        launch { ring.snapTo(0f); ring.animateTo(1f, Motion.page()) }
        swell.snapTo(.4f)
        swell.animateTo(1f, Motion.pop())
    }
    val burst = colors.like
    val source = remember { MutableInteractionSource() }
    Row(modifier.fillMaxHeight().defaultMinSize(minWidth = 44.dp).clickable(source, null, role = Role.Button, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = countLabel(if (mark.liked) "Unlike" else "Like", count) }.padding(horizontal = 8.dp), Arrangement.Center, Alignment.CenterVertically) {
        Icon(if (mark.liked) Icons.HeartFill else Icons.Heart, tint, Modifier.drawBehind {
            if (ring.value < 1f) drawCircle(burst, this.size.width * (.3f + ring.value * .7f), alpha = 1f - ring.value, style = Stroke(this.size.width * .16f * (1f - ring.value)))
        }.give(source).graphicsLayer { scaleX = swell.value; scaleY = swell.value }, size)
        if (count > 0) Count(count, tint, mark.burst != seen, Modifier.whole().padding(start = 6.dp).clearAndSetSemantics { }, 13.5f, if (mark.liked) FontWeight.Bold else FontWeight.Medium)
    }
}

/** The handle and the caption. A long one is cut to two lines until it is tapped. */
@Composable
private fun Caption(app: App, live: Live, post: Post, from: Place, whole: Boolean) {
    if (post.caption.isEmpty()) return
    val version = live.feeds.version(post.captionId)
    var open by remember(post.id) { mutableStateOf(whole) }
    // A guess until the words are laid out, so that a tap on a short one does nothing.
    var more by remember(post.id) { mutableStateOf(post.caption.length > 90) }
    Column(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, enabled = !open && more, onClickLabel = "Read more") { open = true }.padding(start = 16.dp, end = 16.dp, top = 4.dp).animateContentSize(Motion.quick())) {
        Linked(version.words(post.author.handle) ?: if (open) post.words else post.brief, 14.5f, 21.75f, lines = if (open) Int.MAX_VALUE else 2, cut = { if (!open) more = it || post.caption.length > 300 }) { app.postLink(it, post, from) }
        if (post.foreign) Translate(version) { live.actions.translate(post, from) }
    }
}
