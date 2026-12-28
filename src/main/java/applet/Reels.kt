package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** One video at a time, filling the screen. Without arguments it is the Reels tab. */
@Stable
class ReelsScreen(private val list: String = Site.reels.list, private val from: Place = Site.reels, private val title: String = "", private val start: String = "", private val first: Post? = null) : Screen {
    override val key = "reels:$list:$start"
    private val filler = Filler(from)
    override val place get() = filler.place
    override val tall = true
    override val dark = true
    private val root get() = title.isEmpty()
    private var films by mutableStateOf<List<Post>>(emptyList())
    private var friends by mutableStateOf(false)
    private var regular: PagerState? = null
    private var social: PagerState? = null
    private val pager get() = if (friends) social else regular
    private var speed by mutableFloatStateOf(1f)

    override suspend fun top(app: App) { pager?.let { if (it.currentPage > 3) it.scrollToPage(3); it.animateScrollToPage(0) } }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(list)
        val loaded = remember(listing.rows, first) {
            (listOfNotNull(first) + listing.rows.mapNotNull { it.post?.takeIf { post -> post.film } }).distinctBy { it.id }
        }
        val bonds = remember(loaded, live) { loaded.associate { it.id to live.feeds.bond(it.author) } }
        val linked by remember(loaded, bonds) {
            derivedStateOf {
                loaded.mapNotNull { post ->
                    friendContext(post.author.handle, bonds.getValue(post.id).following, post.followedLikers, app.hideCounts(post))?.let { post.id to it }
                }.toMap()
            }
        }
        films = remember(loaded, friends, linked) { if (friends) loaded.filter { it.id in linked } else loaded }
        val pager = pager ?: PagerState(films.indexOfFirst { it.id == start }.coerceAtLeast(0)) { films.size }.also {
            if (friends) social = it else regular = it
        }
        val front = LocalFront.current && app.fronted
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val automatic = app.autoplay
        val quality = app.mediaSettings.quality
        LaunchedEffect(front, live, automatic, quality, pager) {
            if (films.isEmpty() && app.playback.owner === pager) app.playback.stop()
            if (!front) { delay(200); if (app.playback.owner === pager) app.playback.stop(); return@LaunchedEffect }
            // The next film is loaded once the one on screen plays, so a fast flick costs nothing.
            // Halfway through a swipe the film that comes in is loaded, and it plays once the swipe has settled on it.
            if (automatic) launch { snapshotFlow { films.getOrNull(pager.currentPage)?.takeIf { pager.currentPage != pager.settledPage } }.collect { post -> post?.shots?.firstOrNull()?.let { app.playback.prepare(it.id, quality.choose(it.video, it.qualities), true) } } }
            snapshotFlow { films.getOrNull(pager.settledPage) }.collectLatest { post ->
                val shot = post?.shots?.firstOrNull()
                if (shot == null) {
                    if (app.playback.owner === pager) app.playback.stop()
                    return@collectLatest
                }
                app.playback.owner = pager
                if (!automatic) {
                    app.playback.stop()
                    return@collectLatest
                }
                app.playback.play(shot.id, quality.choose(shot.video, shot.qualities), true)
                app.playback.slot(shot.id)?.player?.setPlaybackSpeed(speed)
                val next = films.getOrNull(pager.settledPage + 1)?.shots?.firstOrNull() ?: return@collectLatest
                app.images.soon(next.url(width), width)
                snapshotFlow { app.playback.slot(shot.id)?.let { it.drawn && !it.waiting } == true }.collect { if (it) app.playback.prepare(next.id, quality.choose(next.video, next.qualities), true) }
            }
        }
        DisposableEffect(pager) { onDispose { if (app.playback.owner === pager) app.playback.stop() } }
        // Lists that mix photos with videos may have to be read far for the next video.
        Ahead(live, listing, from) { !friends && films.size - pager.currentPage < 4 }
        filler.Fill(live, pager) { films.getOrNull(pager.currentPage) }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            Box(Modifier.fillMaxSize().background(Color.Black).padding(bottom = bottom)) {
                if (films.isEmpty()) {
                    val late = late(listing)
                    if (friends && listing.known && !listing.loading) Night {
                        Blank("No friend activity in these reels", "This filter shows reels from people you follow and their visible likes.", Modifier.align(Alignment.Center),
                            if (listing.more) "Load more" else "Show all reels") {
                            if (listing.more) live.actions.more(listing, from) else friends = false
                        }
                    }
                    else if (listing.problem.isNotEmpty() || late.value || listing.known && !listing.more) Night { Blank("Reels didn’t load", problem(listing), Modifier.align(Alignment.Center), "Try again") { late.value = false; listing.problem = ""; listing.known = false; live.actions.scope.launch { live.actions.again(from) } } }
                    else Night { Ring(Modifier.align(Alignment.Center), 32.dp) }
                } else VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { films[it].id },
                    flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = .3f)) { page -> Reel(app, live, films[page], from, width, speed, linked[films[page].id]) { pager.settledPage == page } }
                if (friends && films.isNotEmpty() && pager.settledPage == films.lastIndex && listing.more) {
                    Button(if (listing.loading) "Loading…" else "Load more", Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = BarHeight + 10.dp), enabled = !listing.loading, small = true) {
                        live.actions.more(listing, from)
                    }
                }
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(.66f), Color.Black.copy(.5f), Color.Transparent))).statusBarsPadding().padding(bottom = 16.dp).height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!root) Tap(Icons.Back, "Back", tint = Color.White) { app.back() }
                    if (root) Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        for ((name, filter) in listOf("Reels" to false, "Friends" to true)) {
                            Label(name, Modifier.clickable(role = Role.Tab) { friends = filter }
                                .semantics { selected = friends == filter }.padding(horizontal = 9.dp, vertical = 12.dp),
                                18, Color.White.copy(alpha = if (friends == filter) 1f else .72f), FontWeight.Bold, 1)
                        }
                    } else Label(title, Modifier.padding(start = 8.dp).weight(1f).semantics { heading() }, 20, Color.White, FontWeight.Bold, 1)
                    Tap(Icons.Clock, "Playback speed and quality, ${speed}×", tint = Color.White) {
                        app.show {
                            SheetTitle("Playback speed")
                            for (rate in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)) ChoiceRow("${rate}×", speed == rate) {
                                speed = rate
                                if (app.playback.owner === pager)
                                    app.playback.slot(app.playback.current)?.player?.setPlaybackSpeed(rate)
                                app.hide()
                            }
                            SheetTitle("Reel quality")
                            Label("For this account on this phone, when Instagram offers multiple sizes.", Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
                            for (rate in Quality.entries) ChoiceRow(rate.label, quality == rate) {
                                if (quality != rate) {
                                    if (app.playback.owner === pager) app.playback.stop()
                                    app.mediaSettings.choose(rate = rate)
                                }
                                app.hide()
                            }
                        }
                    }
                    Tap(Icons.Create, "Create a reel", tint = Color.White) { app.make(Make.REEL) }
                    Tap(if (app.playback.muted) Icons.SoundOff else Icons.SoundOn, if (app.playback.muted) "Turn sound on" else "Turn sound off", tint = Color.White) { app.playback.sound() }
                }
            }
        }
    }
}

/** Draws [content] with the dark colours, for what lies on a film. */
@Composable
fun Night(content: @Composable () -> Unit) = Themed(colors.night, content)

@Composable
private fun Reel(app: App, live: Live, read: Post, from: Place, width: Int, speed: Float, context: String?, settled: () -> Boolean) {
    val post = live.feeds.now(read)
    val playback = app.playback
    val shot = post.shots[0]
    val hidden = app.hideCounts(post)
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val burst = remember(post.id) { Burst() }
    val scope = rememberCoroutineScope()
    val slot = playback.slot(shot.id)
    val active = playback.current == shot.id
    val toggle by rememberUpdatedState<() -> Unit> {
        if (settled() && app.fronted) {
            if (playback.current == shot.id && playback.slot(shot.id)?.failed != true) playback.pause(!playback.paused)
            else {
                playback.play(shot.id, app.mediaSettings.quality.choose(shot.video, shot.qualities), true)
                playback.slot(shot.id)?.player?.setPlaybackSpeed(speed)
            }
        }
    }
    var open by remember(post.id) { mutableStateOf(false) }
    val version = live.feeds.version(post.captionId)
    // A phone on its side has no height to spare: the film is shown whole and the buttons stand closer, without counts.
    val low = LocalConfiguration.current.screenHeightDp < 480
    val fill = shot.ratio < .7f && !low
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pointerInput(post.id) {
            detectTapGestures(
                onPress = { val held = scope.launch { delay(250); if (settled() && playback.current == shot.id) playback.hold(true) }; tryAwaitRelease(); held.cancel(); if (playback.current == shot.id) playback.hold(false) },
                onDoubleTap = { scope.launch { burst.play(it) }; if (!mark.liked) live.actions.like(post, from) else mark.burst++ },
                onLongPress = { },
                onTap = { toggle() })
        }.semantics { contentDescription = "Reel by ${post.author.handle}. " + mediaDescription(shot.alt, hidden); onClick("Play or pause") { toggle(); true } }) {
            Picture(shot.url(width), width, Modifier.fillMaxSize(), fit = !fill, back = Color.Black)
            if (slot != null) Film(playback, shot.id, Modifier.fillMaxSize().graphicsLayer { alpha = if (slot.drawn) 1f else 0f }, fill)
            Burst(burst)
        }
        if (active && slot?.waiting == true && !playback.paused) Night { Late { Ring(Modifier.align(Alignment.Center), 36.dp) } }
        if (active && playback.paused || !active && !app.autoplay) Icon(Icons.Play, Color.White, Modifier.align(Alignment.Center).background(Color.Black.copy(.5f), CircleShape).padding(20.dp), 36.dp)
        if (active && slot?.failed == true) Button("Try again", Modifier.align(Alignment.Center), small = true) { toggle() }
        Night {
            // The shade is as high as what stands on it, so words and buttons stay readable on any picture.
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(if (low) Brush.verticalGradient(.45f to Color.Transparent, 1f to Color.Black.copy(.72f))
                else Brush.verticalGradient(0f to Color.Transparent, .16f to Color.Black.copy(.42f), .5f to Color.Black.copy(.55f), 1f to Color.Black.copy(.72f))).padding(top = if (low) 4.dp else 48.dp, bottom = if (low) 12.dp else 20.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(post.author.avatar, 36.dp, Modifier.clickable(onClickLabel = "Open profile") { app.person(post.author.handle) })
                        Named(post.author, Modifier.padding(horizontal = 10.dp).weight(1f, false).clickable { app.person(post.author.handle) }, 15.5f)
                        val bond = remember(post.author.id, live) { live.feeds.bond(post.author) }
                        // Following says nothing new here, so the button is there only while it can be used.
                        var asked by remember(post.id) { mutableStateOf(false) }
                        if (bond.known && !bond.following && !bond.requested) asked = true
                        if (asked) FollowButton(app, live, post.author)
                    }
                    if (post.caption.isNotEmpty()) Linked(version.words() ?: remember(post.caption, open) { Words.of(if (open) post.caption else post.caption.replace(gaps, " ")) }, 15, 21f, Modifier.padding(top = 6.dp).then(if (open) Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()) else Modifier)
                        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = if (open) "Show less" else "Read more") { open = !open }, if (open) Int.MAX_VALUE else 2) { app.postLink(it, post, from) }
                    if (post.foreign && !low) Translate(version) { live.actions.translate(post, from) }
                    if (context != null && !low) Label(context, Modifier.padding(top = 4.dp), 13, colors.text, lines = 1)
                    val under = listOfNotNull("Paid partnership".takeIf { post.paid }, post.place.ifEmpty { null }, post.ai.ifEmpty { null })
                    if (under.isNotEmpty()) Label(under.joinToString(" · "), Modifier.padding(top = 4.dp), 13, colors.text, lines = 1)
                    post.sound?.let { Row(Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "See reels with this audio", role = Role.Button) { app.sound(it) }.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Music, Color.White, size = 13.dp)
                        Label(listOf(it.by, it.title).filter(String::isNotEmpty).joinToString(" · ").ifEmpty { "Original audio" }, Modifier.padding(start = 6.dp), 13, colors.text, lines = 1)
                    } }
                }
                Column(Modifier.width(60.dp), Arrangement.spacedBy(if (low) 0.dp else 2.dp), Alignment.CenterHorizontally) {
                    val count = { value: Long -> if (value > 0 && !low) short(value) else "" }
                    Side(if (mark.liked) Icons.HeartFill else Icons.Heart, if (mark.liked) "Unlike" else "Like", count(visibleCount(mark.likes, hidden)), if (mark.liked) colors.like else Color.White) { live.actions.like(post, from) }
                    if (!post.noComments) Side(Icons.Comment, "Comments", count(mark.comments)) { app.comments(post) }
                    Side(Icons.Repost, if (mark.reposted) "Undo repost" else "Repost", count(visibleCount(mark.reposts, hidden)), if (mark.reposted) colors.action else Color.White) { live.actions.repost(post, from) }
                    if (!post.noShare) Side(Icons.Plane, "Share", count(visibleCount(post.shares, hidden))) { app.share(post) }
                    Side(if (mark.saved) Icons.BookmarkFill else Icons.Bookmark, if (mark.saved) "Remove from saved" else "Save", "", if (mark.saved) colors.action else Color.White, { app.collect(post, from) }) { app.save(post, from) }
                    Side(Icons.Dots, "Reel options", "") { app.options(post, from) }
                }
            }
            if (active) Line(playback, shot.id, Modifier.align(Alignment.BottomCenter))
        }
    }
}

private val gaps = Regex("""\s*\n[\s.]*""")

/** Nothing for a short wait. */
@Composable
fun Late(content: @Composable () -> Unit) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(400); late = true }
    if (late) content()
}

@Composable
private fun Side(glyph: Glyph, name: String, count: String, tint: Color = Color.White, held: (() -> Unit)? = null, action: () -> Unit) =
    Column(Modifier.width(56.dp).heightIn(min = if (LocalConfiguration.current.screenHeightDp < 480) 42.dp else 52.dp).combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClickLabel = held?.let { COLLECT }, onLongClick = held, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = if (count.isEmpty()) name else "$name, $count" }, Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(glyph, tint, size = 28.dp)
        if (count.isNotEmpty()) Label(count, Modifier.padding(top = 3.dp).clearAndSetSemantics { }, 12, Color.White, FontWeight.Bold, 1, TextAlign.Center)
    }

/** How far the film is. A drag along it looks for another moment. */
@Composable
fun Line(playback: Playback, id: String, modifier: Modifier) {
    var at by remember(id) { mutableFloatStateOf(0f) }
    var drag by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { while (true) { withFrameNanos { }; if (!drag) at = playback.progress(id); if (playback.paused) delay(100) } }
    Spacer(modifier.fillMaxWidth().height(20.dp).pointerInput(id) {
        detectHorizontalDragGestures(onDragStart = { drag = true; playback.hold(true); at = (it.x / size.width).coerceIn(0f, 1f) },
            onDragEnd = { playback.seek(id, at); playback.hold(false); drag = false }, onDragCancel = { playback.hold(false); drag = false }) { change, _ -> at = (change.position.x / size.width).coerceIn(0f, 1f) }
    }.semantics { progressBarRangeInfo = ProgressBarRangeInfo(playback.progress(id), 0f..1f); setProgress { playback.seek(id, it); true } }.drawBehind {
        val thick = (if (drag) 5 else 2).dp.toPx()
        drawRect(Color.White.copy(.3f), Offset(0f, size.height - thick), size.copy(height = thick))
        drawRect(Color.White, Offset(0f, size.height - thick), size.copy(width = size.width * at, height = thick))
    })
}
