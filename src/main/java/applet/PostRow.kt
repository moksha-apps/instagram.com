package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop

/** One post: who, what, the buttons and the words. [whole] shows the picture uncut and the caption in full. */
@Composable
fun PostRow(app: App, live: Live, read: Post, from: Place, whole: Boolean = false) {
    val post = live.feeds.now(read)
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Head(app, post, from)
        Gallery(app, live, post, mark, from, if (whole) (post.cover?.ratio ?: 1f).coerceIn(.5f, 1.91f) else post.frame, whole)
        post.offer?.let { offer -> if (offer.link.isNotEmpty()) Row(Modifier.fillMaxWidth().background(colors.field).clickable(role = Role.Button) { app.postLink(offer.link, post, from) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(offer.action.ifEmpty { "Learn more" }, Modifier.weight(1f), 15, colors.strong, FontWeight.SemiBold, 1)
            Icon(Icons.Right, colors.strong, size = 18.dp)
        } }
        ActionBar(app, live, post, mark, from)
        if (!app.hideCounts(post) && post.likers.isNotEmpty()) Linked(remember(post, mark.likes) { Words.of("Liked by @${post.likers[0]}" + if (mark.likes > 1) " and others" else "") }, 14, 20f, Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) { app.link(it) }
        Caption(app, live, post, from, whole)
        Label(listOfNotNull(post.at.takeIf { it > 0 }?.let(::ago)?.let { if (it == "now") "Just now" else if (it.last() in "mhd" && it.first().isDigit() && !it.contains(' ')) "$it ago" else it }, "Edited".takeIf { post.edited }, post.ai.ifEmpty { null }).joinToString(" · "),
            Modifier.padding(horizontal = 16.dp).padding(top = 4.dp), 13, colors.quiet, height = 18f)
    }
}

/** A handle with its seal. */
@Composable
fun Named(who: Author, modifier: Modifier = Modifier, size: Int = 17) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Label(who.handle, Modifier.weight(1f, false), size, colors.strong, FontWeight.SemiBold, 1, height = size + 6f)
    if (who.verified) Icon(Icons.Seal, colors.action, Modifier.padding(start = 4.dp), (size - 2).dp, "Verified")
}

@Composable
private fun Head(app: App, post: Post, from: Place) = Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open profile") { app.person(post.author.handle) }, verticalAlignment = Alignment.CenterVertically) {
        Avatar(post.author.avatar, 40.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Named(post.author, Modifier.weight(1f, false))
                if (post.with.isNotEmpty()) Label(" and " + if (post.with.size == 1) post.with[0].handle else "${post.with.size} others", Modifier.weight(1f, false), 15, colors.quiet, lines = 1)
            }
            val under = post.offer?.label ?: if (post.paid) "Paid partnership" else if (post.suggested) "Suggested for you" else post.place.ifEmpty { post.sound?.let { listOf(it.by, it.title).filter(String::isNotEmpty).joinToString(" · ") }.orEmpty() }
            val heard = post.sound?.takeIf { !post.paid && !post.suggested && post.offer == null && post.place.isEmpty() }
            val spot = post.placeId.takeIf { it.isNotEmpty() && under == post.place }
            if (under.isNotEmpty()) Row(if (spot != null) Modifier.clickable(onClickLabel = "See posts from here", role = Role.Button) { app.location(spot, post.place) } else if (heard == null) Modifier else Modifier.clickable(onClickLabel = "See reels with this audio", role = Role.Button) { app.sound(heard) }, verticalAlignment = Alignment.CenterVertically) {
                if (under == post.place) Icon(Icons.Location, colors.quiet, Modifier.padding(end = 3.dp), 13.dp)
                else if (heard != null) Icon(Icons.Music, colors.quiet, Modifier.padding(end = 3.dp), 13.dp)
                Label(under, size = 13, color = colors.quiet, lines = 1, height = 18f)
            }
        }
    }
    if (post.pinned && from.list.startsWith("posts:")) Icon(Icons.Pin, colors.quiet, Modifier.padding(horizontal = 4.dp), 16.dp, "Pinned")
    Tap(Icons.Dots, "Post options", tint = colors.quiet, size = 22.dp) { app.options(post, from) }
}

/** The pictures and films of a post. A double tap likes, a drag sideways turns the page. */
@Composable
private fun Gallery(app: App, live: Live, post: Post, mark: Mark, from: Place, frame: Float, whole: Boolean) {
    val first = remember(post.id) { if (mark.slide in 1..post.shots.lastIndex) mark.slide else post.start.also { mark.slide = it } }
    val burst = remember(post.id) { Burst() }
    val scope = rememberCoroutineScope()
    val hidden = app.hideCounts(post)
    val like = { at: Offset -> scope.launch { burst.play(at) }; if (!mark.liked) live.actions.like(post, from) else mark.burst++ }
    val touch = Modifier.pointerInput(post.id, whole) { detectTapGestures(onDoubleTap = { like(it) }, onLongPress = { app.options(post, from) }, onTap = { if (whole) app.media(post, mark.slide) else app.post(post) }) }
        .semantics { onClick("Open") { if (whole) app.media(post, mark.slide) else app.post(post); true } }
    var names by remember(post.id) { mutableStateOf(false) }
    // On a screen wider than high, a picture is as high as what is free between the bars, so all of it can be seen.
    val screen = LocalConfiguration.current
    val most = if (screen.screenWidthDp > screen.screenHeightDp) (screen.screenHeightDp * .72f * frame).dp else Dp.Infinity
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.widthIn(max = most).fillMaxWidth().aspectRatio(frame)) {
            val width = constraints.maxWidth
            if (post.shots.size == 1) Slide(app, post.shots[0], hidden, width, touch, false, frame, names) { names = !names }
            else if (post.shots.size > 1) {
                val pager = rememberPagerState(first) { post.shots.size }
                LaunchedEffect(pager) {
                    // The slide may have been changed on another page, such as the full screen one.
                    launch { snapshotFlow { mark.slide }.collect { if (it in post.shots.indices && it != pager.currentPage && !pager.isScrollInProgress) pager.scrollToPage(it) } }
                    post.shots.getOrNull(first + 1)?.let { next -> app.images.soon(next.url(width), width) }
                    snapshotFlow { pager.settledPage }.drop(1).collect { mark.slide = it; post.shots.getOrNull(it + 1)?.let { next -> app.images.soon(next.url(width), width) } }
                }
                HorizontalPager(pager, Modifier.fillMaxSize(), key = { post.shots[it].id }) { page -> Slide(app, post.shots[page], hidden, width, touch, whole, frame, names, "${page + 1} of ${post.shots.size}") { names = !names } }
                Label("${pager.currentPage + 1}/${post.shots.size}", Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(.7f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp).clearAndSetSemantics { }, 13, Color.White, FontWeight.Medium)
            }
            Burst(burst)
        }
        if (post.shots.size > 1) Dots(post.shots.size, mark.slide, Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp))
    }
}

@Composable
private fun Slide(app: App, shot: Shot, hidden: Boolean, width: Int, touch: Modifier, fit: Boolean, frame: Float, names: Boolean, count: String = "", name: () -> Unit) {
    val playback = app.playback
    val film = shot.video.isNotEmpty()
    val what = mediaDescription(shot.alt, hidden).ifEmpty { if (film) "Video" else "Photo" } + if (count.isEmpty()) "" else ", $count"
    Box(Modifier.fillMaxSize().then(touch)) {
        var again by remember(shot.id) { mutableIntStateOf(0) }
        var lost by remember(shot.id) { mutableStateOf(false) }
        Picture(shot.url(width), width, Modifier.fillMaxSize(), label = what, fit = fit, again = again) { lost = !it }
        if (lost && !film) Pill("Try again", Modifier.align(Alignment.Center)) { lost = false; again++ }
        if (names && !film) {
            // A fitted photo is smaller than its frame, and the names keep to the photo.
            if (fit) Box(Modifier.align(Alignment.Center).fillMaxWidth(minOf(1f, shot.ratio / frame)).fillMaxHeight(minOf(1f, frame / shot.ratio))) { Names(app, shot, shot.ratio) } else Names(app, shot, frame)
        }
        if (shot.tags.isNotEmpty()) Box(Modifier.align(Alignment.BottomStart).size(52.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { if (film) app.tagged(shot) else name() }, Alignment.Center) {
            Icon(Icons.PersonFill, Color.White, Modifier.background(Color.Black.copy(.7f), CircleShape).padding(7.dp), 16.dp, if (names && !film) "Hide who is tagged" else "Show who is tagged")
        }
        if (!film) return@Box
        val slot = playback.slot(shot.id)
        val active = playback.current == shot.id
        if (active) Film(playback, shot.id, Modifier.fillMaxSize().graphicsLayer { alpha = if (slot?.drawn == true) 1f else 0f }, !fit)
        when {
            slot?.failed == true && active -> Pill("Try again", Modifier.align(Alignment.Center)) { playback.play(shot.id, shot.video, true) }
            active -> if (!shot.silent) Box(Modifier.align(Alignment.BottomEnd).size(52.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { playback.sound() }, Alignment.Center) {
                Icon(if (playback.muted) Icons.SoundOff else Icons.SoundOn, Color.White, Modifier.background(Color.Black.copy(.7f), CircleShape).padding(7.dp), 16.dp, if (playback.muted) "Turn sound on" else "Turn sound off")
            }
            !app.autoplay -> Tap(Icons.Play, "Play video", Modifier.align(Alignment.Center).background(Color.Black.copy(.6f), CircleShape), tint = Color.White) {
                if (app.fronted) playback.play(shot.id, shot.video, true)
            }
            else -> Icon(Icons.Play, Color.White, Modifier.align(Alignment.Center).background(Color.Black.copy(.6f), CircleShape).padding(16.dp), 28.dp)
        }
        if (!active && shot.seconds > 0) Label(length(shot.seconds), Modifier.align(Alignment.BottomStart).padding(start = if (shot.tags.isEmpty()) 12.dp else 56.dp, bottom = if (shot.tags.isEmpty()) 12.dp else 16.dp).background(Color.Black.copy(.7f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp), 12, Color.White, FontWeight.Medium)
    }
}

/** At most seven dots. The rest of a long album is counted in the corner. */
@Composable
private fun Dots(count: Int, at: Int, modifier: Modifier) {
    val shown = minOf(count, 7)
    val from = (at - shown / 2).coerceIn(0, count - shown)
    val on = colors.action
    val off = colors.divider
    Spacer(modifier.size((shown * 10).dp, 6.dp).drawBehind {
        repeat(shown) { drawCircle(if (from + it == at) on else off, (if (from + it == at) 3.5f else 2.5f).dp.toPx(), Offset((it * 10 + 5).dp.toPx(), size.height / 2)) }
    })
}

/** The heart that jumps up where a double tap landed. */
@Stable
class Burst {
    val level = Animatable(0f)
    var at by mutableStateOf(Offset.Zero)
    suspend fun play(where: Offset) {
        at = where
        level.snapTo(0f)
        level.animateTo(1f, tween(700))
    }
}

@Composable
fun Burst(burst: Burst) {
    val running by remember(burst) { derivedStateOf { burst.level.value > 0f && burst.level.value < 1f } }
    if (running) Icon(Icons.HeartFill, Color.White, Modifier.offset { IntOffset(burst.at.x.toInt() - 48.dp.roundToPx(), burst.at.y.toInt() - 48.dp.roundToPx()) }.graphicsLayer {
        val now = burst.level.value
        val scale = if (now < .25f) .4f + now / .25f * .75f else if (now < .4f) 1.15f - (now - .25f) else 1f
        scaleX = scale; scaleY = scale
        alpha = if (now > .7f) (1f - now) / .3f else 1f
        translationY = if (now > .7f) -(now - .7f) * 80.dp.toPx() else 0f
    }, 96.dp)
}

/** Like, Comment, Repost, Send and Save, at the same places in every post. */
@Composable
fun ActionBar(app: App, live: Live, post: Post, mark: Mark, from: Place) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val hidden = app.hideCounts(post)
        Heart(mark, visibleCount(mark.likes, hidden), colors.strong) { live.actions.like(post, from) }
        if (!post.noComments) Act(Icons.Comment, "Comments", mark.comments) { app.comments(post) }
        if (post.offer == null) Act(Icons.Repost, if (mark.reposted) "Undo repost" else "Repost", visibleCount(mark.reposts, hidden), if (mark.reposted) colors.action else colors.strong, touched = "setReposted" in mark.busy) { live.actions.repost(post, from) }
        if (!post.noShare) Act(Icons.Plane, "Share", visibleCount(post.shares, hidden)) { app.share(post) }
        Spacer(Modifier.weight(1f))
        Act(if (mark.saved) Icons.BookmarkFill else Icons.Bookmark, if (mark.saved) "Remove from saved" else "Save", 0, if (mark.saved) colors.action else colors.strong, held = { app.collect(post, from) }) { app.save(post, from) }
    }
}

@Composable
fun Act(glyph: Glyph, name: String, count: Long, tint: Color = colors.strong, modifier: Modifier = Modifier, size: Dp = 25.dp, touched: Boolean = false, held: (() -> Unit)? = null, action: () -> Unit) =
    Row(modifier.fillMaxHeight().defaultMinSize(minWidth = 44.dp).combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClickLabel = held?.let { COLLECT }, onLongClick = held, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = countLabel(name, count) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, tint, size = size)
        if (count > 0) Count(count, tint, touched, Modifier.padding(start = 6.dp).clearAndSetSemantics { }, 14)
    }

/** Like, with a short burst for a tap. */
@Composable
fun Heart(mark: Mark, count: Long, quiet: Color, modifier: Modifier = Modifier, size: Dp = 25.dp, action: () -> Unit) {
    val tint = if (mark.liked) colors.like else quiet
    val seen = remember(mark) { mark.burst }
    val swell = remember(mark) { Animatable(1f) }
    val ring = remember(mark) { Animatable(1f) }
    LaunchedEffect(mark.burst) {
        if (mark.burst == seen) return@LaunchedEffect
        launch { ring.snapTo(0f); ring.animateTo(1f, tween(280)) }
        swell.animateTo(1f, keyframes { durationMillis = 280; .3f at 0; 1.28f at 150; .94f at 220 })
    }
    val burst = colors.like
    Row(modifier.fillMaxHeight().defaultMinSize(minWidth = 44.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = countLabel(if (mark.liked) "Unlike" else "Like", count) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (mark.liked) Icons.HeartFill else Icons.Heart, tint, Modifier.drawBehind {
            if (ring.value < 1f) drawCircle(burst, this.size.width * (.3f + ring.value * .7f), alpha = 1f - ring.value, style = Stroke(this.size.width * .16f * (1f - ring.value)))
        }.graphicsLayer { scaleX = swell.value; scaleY = swell.value }, size)
        if (count > 0) Count(count, quiet, mark.burst != seen || "setLiked" in mark.busy, Modifier.padding(start = 6.dp).clearAndSetSemantics { }, 14)
    }
}

/** The handle and the caption. A long one is cut to two lines until it is tapped. */
@Composable
private fun Caption(app: App, live: Live, post: Post, from: Place, whole: Boolean) {
    if (post.caption.isEmpty()) return
    val version = live.feeds.version(post.captionId)
    var open by remember(post.id) { mutableStateOf(whole) }
    // A guess until the words are laid out, so that most rows keep their height.
    var more by remember(post.id) { mutableStateOf(post.caption.length > 90) }
    Column(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, enabled = !open && more, onClickLabel = "Read more") { open = true }.padding(horizontal = 16.dp)) {
        Linked(version.words(post.author.handle) ?: if (open) post.words else post.brief, 16, 23f, lines = if (open) Int.MAX_VALUE else 2, cut = { if (!open) more = it || post.caption.length > 300 }) { app.postLink(it, post, from) }
        if (!open && more) Label("more", size = 14, color = colors.quiet)
        if (post.foreign) Translate(version) { live.actions.translate(post, from) }
    }
}
