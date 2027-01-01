package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** One way through the reels. [at] is the film on the screen, by its ID. */
@Stable
private class Course(start: String) {
    var pager by mutableStateOf<PagerState?>(null)
    var at by mutableStateOf(start)
    /** A film has stood on the screen, or the reader went on. Until then the tab may begin with whatever is first. */
    var moved by mutableStateOf(false)

    /** The film that the pager settled on, as it was last laid out. */
    fun still(): String? = pager?.run { layoutInfo.visiblePagesInfo.firstOrNull { it.index == settledPage }?.key as? String }

    /** Learns where the reader is before the list changes. */
    fun look() = Snapshot.withoutReadObservation { still()?.let { if (it != at) at = it } }

    fun leave() { pager = null; at = ""; moved = false }
}

/** One video at a time, filling the screen. Without arguments it is the Reels tab. */
@Stable
class ReelsScreen(private val list: String = Site.reels.list, private val from: Place = Site.reels, private val title: String = "", private val start: String = "", private val first: Post? = null, private val access: Access? = null, override val grant: Grant? = null) : Screen {
    override val key = "reels:$list:$start"
    private val filler = Filler(from)
    override val place get() = filler.place
    override val tall = true
    override val dark = true
    private val root get() = title.isEmpty()
    private var films by mutableStateOf<List<Post>>(emptyList())
    private var friends by mutableStateOf(false)
    private val regular = Course(start)
    private val social = Course("")
    private val way get() = if (friends) social else regular
    private var speed by mutableFloatStateOf(1f)
    private var viewer: Playback.Viewer? = null
    private var pass: (Post) -> Grant? = { null }
    override fun grants(post: Post) = pass(post) ?: grant

    override suspend fun top(app: App) {
        val way = way
        way.pager?.let { if (it.currentPage > 3) it.scrollToPage(3); it.animateScrollToPage(0) }
        if (films.isEmpty()) way.leave()
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(list)
        SideEffect { pass = { post -> access?.let { Grant(it, post.id) { listOf(listing) } } } }
        val seen by remember(listing) { derivedStateOf { access.rows(listing) } }
        val all = remember(seen, first) {
            val listed = seen.mapNotNull { it.post?.takeIf { post -> post.film } }
            // The one it was opened with stays in front, as the list has it now.
            (listOfNotNull(first?.let { one -> listed.firstOrNull { it.id == one.id } ?: one }) + listed).distinctBy { it.id }
        }
        // One that the reader opened stays. The others go as soon as they are not wanted.
        val loaded by remember(all, live) { derivedStateOf { all.filter { it.id == start || !app.gone(live, it) && live.feeds.mark(it).out == null } } }
        val bonds = remember(loaded, live) { loaded.associate { it.id to live.feeds.bond(it.author) } }
        val linked by remember(loaded, bonds) {
            derivedStateOf {
                loaded.mapNotNull { post ->
                    friendContext(post.author.handle, // A reel that is here for a friend's like says so, also when the reader follows whoever posted it.
                        bonds.getValue(post.id).following && !(friends && post.followedLikers.isNotEmpty()), post.followedLikers, app.hideCounts(post))?.let { post.id to it }
                }.toMap()
            }
        }
        // Only a like that Instagram shows counts here. Following whoever posted a reel says nothing about a friend's like.
        val able = remember(loaded, friends, linked) { if (friends) loaded.filter { it.id in linked && it.followedLikers.isNotEmpty() && !app.hideCounts(it) } else loaded }
        val way = way
        // The film on the screen is known by its ID. A newer list may move it, and never puts another one in its place.
        way.look()
        if (able.none { it.id == way.at }) {
            // The reader sent this one away, so the next one comes.
            val away = all.indexOfFirst { it.id == way.at }.takeIf { it >= 0 && loaded.none { film -> film.id == way.at } }
            if (away != null) way.at = (all.drop(away) + all.take(away).asReversed()).firstOrNull { it in able }?.id.orEmpty()
            else if (root && !way.moved) way.at = able.firstOrNull()?.id.orEmpty()
        }
        val spot = able.indexOfFirst { it.id == way.at }
        val lost = spot < 0 && way.at.isNotEmpty()
        films = if (lost) emptyList() else able
        val none = remember { PagerState { 0 } }
        val pager = way.pager?.also { if (spot >= 0 && it.settledPage != spot) it.requestScrollToPage(spot) }
            ?: if (spot < 0) none else PagerState(spot) { films.size }.also { way.pager = it }
        val front = LocalFront.current && app.fronted
        val shown by rememberUpdatedState(front)
        LaunchedEffect(way, pager) {
            launch { snapshotFlow { pager.isScrollInProgress }.collect { if (it) way.moved = true } }
            snapshotFlow { way.still() to shown }.collect { (film, shown) -> if (film != null) { way.at = film; if (shown) way.moved = true } }
        }
        val viewer = rememberViewer(app.playback)
        SideEffect { this.viewer = viewer }
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val status = WindowInsets.statusBars.getTop(LocalDensity.current)
        val tip = with(LocalDensity.current) { 10.dp.roundToPx() }
        // Where the space under the bar begins.
        var bar by remember { mutableIntStateOf(0) }
        val automatic = app.autoplay
        val quality = app.mediaSettings.quality
        LaunchedEffect(front, live, automatic, quality, pager, viewer) {
            if (!front) return@LaunchedEffect viewer.left()
            // The next film is loaded once the one on screen plays, so a fast flick costs nothing.
            // Halfway through a swipe the film that comes in is loaded, and it plays once the swipe has settled on it.
            if (automatic) launch { snapshotFlow { films.getOrNull(pager.currentPage)?.takeIf { pager.currentPage != pager.settledPage } }.collect { post -> post?.shots?.firstOrNull()?.let { viewer.prepare(it.id, quality.choose(it.video, it.qualities), true) } } }
            snapshotFlow { films.firstOrNull { it.id == way.at } }.collectLatest { post ->
                val shot = post?.shots?.firstOrNull()
                viewer.take()
                if (shot == null || !automatic) return@collectLatest viewer.stop()
                viewer.play(shot.id, quality.choose(shot.video, shot.qualities), true)
                viewer.speed(speed)
                val next = films.getOrNull(films.indexOf(post) + 1)?.shots?.firstOrNull() ?: return@collectLatest
                app.images.soon(next.url(app.wide(width)), width)
                snapshotFlow { viewer.slot(shot.id)?.let { it.drawn && !it.waiting } == true }.collect { if (it) viewer.prepare(next.id, quality.choose(next.video, next.qualities), true) }
            }
        }
        LaunchedEffect(pager, viewer) { snapshotFlow { pager.currentPage != pager.settledPage }.collect { if (it) viewer.hush() } }
        // Lists that mix photos with videos may have to be read far for the next video.
        Ahead(live, listing, from) { access?.shut != true && !lost && !friends && films.size - pager.currentPage < 4 }
        filler.Fill(live, pager) { films.firstOrNull { it.id == way.at } }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        CompositionLocalProvider(LocalOverscrollFactory provides null, LocalViewer provides viewer) {
            Box(Modifier.fillMaxSize().background(colors.night.page).padding(bottom = bottom)) {
                if (films.isEmpty()) {
                    val late = late(listing)
                    if (access?.shut == true) Night { Closed(access, Modifier.statusBarsPadding().padding(top = BarHeight)) }
                    else if (lost && listing.known && listing.problem.isEmpty()) Night {
                        if (root) Blank("This reel isn’t here any more", "The list changed while you watched it.", Modifier.align(Alignment.Center), "Show other reels") { way.leave() }
                        else Blank("This reel isn’t here any more", "The list changed since you opened it. Go back to see what is in it now.", Modifier.align(Alignment.Center))
                    }
                    else if (friends && listing.known && !listing.loading) Night {
                        Blank("No friends’ likes in these reels", "This shows the loaded reels that Instagram says someone you follow liked.", Modifier.align(Alignment.Center),
                            if (listing.more) "Load more" else "Show all reels") {
                            if (listing.more) live.actions.more(listing, from) else friends = false
                        }
                    }
                    else if (listing.problem.isNotEmpty() || late.value || listing.known && !listing.more) Night { Blank("Reels didn’t load", problem(listing), Modifier.align(Alignment.Center), "Try again") { if (root) way.leave(); late.value = false; listing.problem = ""; listing.known = false; live.actions.scope.launch { live.actions.again(from) } } }
                    else Night { Late { Ring(Modifier.align(Alignment.Center), 32.dp) } }
                } else VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { films.getOrNull(it)?.id ?: it },
                    flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = .3f)) { page ->
                    films.getOrNull(page)?.let { film ->
                        Reel(app, live, film, from, width, speed, linked[film.id], { options(app, live, film) }) {
                            // A preloaded page, a departing page and a row displaced by a refresh are never targets.
                            shown && app.fronted && app.live === live && app.visits.top === this@ReelsScreen &&
                                app.visits.still && this@ReelsScreen.way === way && way.pager === pager &&
                                !pager.isScrollInProgress && pager.currentPage == page && pager.settledPage == page &&
                                films.getOrNull(page)?.id == film.id && way.at == film.id && way.still() == film.id
                        }
                    }
                }
                if (friends && films.isNotEmpty() && films.last().id == way.at && listing.more) {
                    Button(if (listing.loading) "Loading…" else "Load more", Modifier.align(Alignment.TopCenter).offset { IntOffset(0, bar) }, enabled = !listing.loading, small = true) {
                        live.actions.more(listing, from)
                    }
                }
                Night { Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Shade.copy(.7f), Shade.copy(.45f), Color.Transparent))).statusBarsPadding().padding(bottom = 24.dp).onSizeChanged { bar = it.height + status + tip }.heightIn(min = BarHeight).padding(start = if (root) 8.dp else 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (root) {
                        for ((name, filter) in listOf("Reels" to false, "Friends" to true)) {
                            val ink by animateColorAsState(if (friends == filter) OnPlate else OnPlate.copy(.7f), Motion.pick(), label = name)
                            Label(name, Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { friends = filter }
                                .semantics { selected = friends == filter }.padding(horizontal = 8.dp, vertical = 12.dp), 18, ink, FontWeight.Bold, 1)
                        }
                        Spacer(Modifier.weight(1f))
                    } else {
                        Tap(Icons.Back, "Back") { app.back() }
                        Label(title, Modifier.padding(start = 4.dp).weight(1f).semantics { heading() }, 18, OnPlate, FontWeight.Bold, 1)
                    }
                    val selected = films.firstOrNull { it.id == way.at }?.shots?.firstOrNull()
                    val slot = selected?.let { viewer.slot(it.id) }
                    val run = slot?.run
                    val resumeAudio = front && automatic && !pager.isScrollInProgress &&
                        selected?.silent == false && slot?.drawn == true && !slot.waiting &&
                        run != null && viewer.held(run)
                    LaunchedEffect(run, resumeAudio) {
                        if (resumeAudio) viewer.continueSequence(run)
                    }
                    SoundTap(viewer, selected?.id ?: "none", moving = { pager.isScrollInProgress }, sequence = true)
                    Tap(Icons.Camera, "New reel") { app.make(Make.REEL) }
                } }
            }
        }
    }

    /** They stay with [film], wherever the list puts it, and go when it leaves the list. */
    private fun options(app: App, live: Live, film: Post) {
        val now = { films.firstOrNull { it.id == film.id } }
        app.show(about = film, still = { now() != null }) { now()?.let { Options(app, live, it) } }
    }

    /** What changes how the reel plays, then what every post offers. */
    @Composable
    private fun ColumnScope.Options(app: App, live: Live, post: Post) {
        SheetRow("Speed", Icons.Speed, value = pace(speed)) { app.show {
            SheetTitle("Speed")
            for (rate in listOf(.5f, 1f, 1.5f, 2f)) ChoiceRow(pace(rate), speed == rate) {
                speed = rate
                viewer?.speed(rate)
                app.hide()
            }
        } }
        val settings = app.mediaSettings
        SheetRow("Captions", Icons.Captions, value = if (settings.captions) "On" else "Off") {
            app.show {
                SheetTitle("Captions")
                ChoiceRow("On", settings.captions) { settings.choose(showCaptions = true); app.hide() }
                ChoiceRow("Off", !settings.captions) { settings.choose(showCaptions = false); app.hide() }
                Note("Applies to videos with a text track on this account. Words in the picture itself stay visible.")
            }
        }
        SheetRow("Quality", Icons.Stats, value = app.mediaSettings.quality.label) { app.show { QualitySheet(app) { viewer?.stop() } } }
        PostSheet(app, live, live.feeds.now(post), from, reel = true)
    }
}

private fun pace(rate: Float) = "${if (rate % 1f == 0f) rate.toInt().toString() else rate.toString()}x"

/** What darkens a film under words and buttons. */
private val Shade = Color(0xff22100c)

/** Draws [content] with the dark colours, for what lies on a film. */
@Composable
fun Night(content: @Composable () -> Unit) = Themed(colors.night, content)

@Composable
private fun Reel(app: App, live: Live, read: Post, from: Place, width: Int, speed: Float, context: String?, options: () -> Unit, settled: () -> Boolean) {
    val post = live.feeds.now(read)
    val viewer = LocalViewer.current
    val shot = post.shots[0]
    val hidden = app.hideCounts(post)
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val burst = remember(post.id) { Burst() }
    val scope = rememberCoroutineScope()
    val slot = viewer.slot(shot.id)
    val active = viewer.film == shot.id
    // A keyed page can move while a press is waiting for its second tap.
    val current by rememberUpdatedState(settled)
    val toggle by rememberUpdatedState<() -> Unit> {
        if (current()) {
            if (viewer.film == shot.id && viewer.slot(shot.id)?.failed != true) viewer.pause(!viewer.stopped)
            else {
                viewer.play(shot.id, app.mediaSettings.quality.choose(shot.video, shot.qualities), true)
                viewer.speed(speed)
            }
        }
    }
    var open by remember(post.id) { mutableStateOf(false) }
    val version = live.feeds.version(post.captionId)
    // A phone on its side has no height to spare: the film is shown whole and the buttons stand closer, without counts.
    val low = LocalConfiguration.current.screenHeightDp < 480
    val fill = shot.ratio < .7f && !low
    Box(Modifier.fillMaxSize()) {
        val taps = remember(post.id) { Taps(app.gestures) }
        Box(Modifier.fillMaxSize().noted(taps).pointerInput(post.id, shot.id, viewer) {
            detectTapGestures(
                onPress = press@{
                    if (!current()) return@press
                    val held = scope.launch {
                        delay(250)
                        if (current() && viewer.film == shot.id) viewer.hold(true)
                    }
                    try { tryAwaitRelease() } finally {
                        held.cancel()
                        if (viewer.film == shot.id) viewer.hold(false)
                    }
                },
                onDoubleTap = { at ->
                    if (taps.twice() && current()) {
                        if (mark.liked) mark.burst++ else live.actions.like(post, true)
                        scope.launch { burst.play(at) }
                    }
                },
                onLongPress = { },
                onTap = { if (taps.once()) toggle() })
        }.semantics {
            contentDescription = "Reel by ${post.author.handle}. " + mediaDescription(shot.alt, hidden)
            onClick("Play or pause") { if (current()) { toggle(); true } else false }
        }) {
            val wide = app.wide(width)
            Picture(remember(shot, wide) { shot.url(wide) }, width, Modifier.fillMaxSize(), fit = !fill, back = Color.Black)
            if (slot != null) Film(viewer, shot.id, Modifier.fillMaxSize().graphicsLayer { alpha = if (slot.drawn) 1f else 0f }, fill, app.mediaSettings.captions)
            Burst(burst)
        }
        val coming = app.autoplay && LocalFront.current && shot.video.isNotEmpty() && slot?.drawn != true
        if (active && !viewer.stopped && slot?.failed != true && (coming || slot?.waiting == true)) Night {
            Late { Ring(Modifier.align(Alignment.Center), 32.dp) }
        }
        val failed = active && slot?.failed == true
        AnimatedVisibility(!failed && (active && viewer.stopped || !active && !app.autoplay), Modifier.align(Alignment.Center), Motion.show, Motion.hide) { PlayTile(size = 76.dp) }
        if (failed) Night { Column(Modifier.fillMaxSize().background(colors.page).padding(horizontal = 32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Warn, colors.strong, size = 40.dp)
            Label("This reel won’t play", Modifier.padding(top = 14.dp), 21, colors.strong, FontWeight.Bold, align = TextAlign.Center)
            Label("Check your connection, or go to the next one.", Modifier.padding(top = 10.dp, bottom = 20.dp), 15, colors.soft, align = TextAlign.Center)
            Button(AGAIN, kind = Kind.GOLD) { toggle() }
        } }
        else Night {
            // The shade is as high as what stands on it, so words and buttons stay readable on any picture.
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(if (low) Brush.verticalGradient(.45f to Color.Transparent, 1f to Shade.copy(.84f))
                else Brush.verticalGradient(0f to Color.Transparent, .16f to Shade.copy(.34f), .5f to Shade.copy(.6f), 1f to Shade.copy(.84f))).padding(top = if (low) 4.dp else 48.dp, bottom = if (low) 12.dp else 18.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(start = 16.dp, bottom = 4.dp)) {
                    if (context != null && !low) Label(context, Modifier.padding(bottom = 6.dp), 14, colors.text, lines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(post.author.avatar, 36.dp, Modifier.clickable(onClickLabel = "Open profile") { if (current()) app.person(post.author.handle) })
                        Named(post.author, Modifier.padding(horizontal = 10.dp).weight(1f, false).clickable { if (current()) app.person(post.author.handle) }, 15.5f)
                        val bond = remember(post.author.id, live) { live.feeds.bond(post.author) }
                        // Following says nothing new here, so the button is there only while it can be used.
                        var asked by remember(post.id) { mutableStateOf(false) }
                        if (bond.known && !bond.following && !bond.requested) asked = true
                        if (asked) FollowButton(app, live, post.author, plain = true, current = current)
                    }
                    if (post.caption.isNotEmpty()) Linked(version.words() ?: remember(post.caption, open) { Words.of(if (open) post.caption else post.caption.replace(gaps, " ")) }, 15, 21f, Modifier.padding(top = 6.dp).then(if (open) Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()) else Modifier)
                        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = if (open) "Show less" else "Read more") { if (current()) open = !open }, if (open) Int.MAX_VALUE else 2) { if (current()) app.postLink(it, post, from) }
                    if (post.foreign && !low) Translate(version) { if (current()) live.actions.translate(post, from) }
                    val under = listOfNotNull("Paid partnership".takeIf { post.paid }, post.place.ifEmpty { null }, post.ai.ifEmpty { null })
                    if (under.isNotEmpty()) Label(under.joinToString(" · "), Modifier.padding(top = 4.dp), 13, colors.text, lines = 1)
                    post.sound?.let { Row(Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "See reels with this audio", role = Role.Button) { if (current()) app.sound(it) }.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Music, colors.text, size = 14.dp)
                        Label(it.line.ifEmpty { "Original audio" }, Modifier.padding(start = 8.dp), 14, colors.text, lines = 1)
                    } }
                }
                Column(Modifier.width(64.dp).padding(end = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val count = { value: Long, name: String -> if (low) "" else if (value > 0) short(value) else name }
                    Side(if (mark.liked) Icons.HeartFill else Icons.Heart, if (mark.liked) "Unlike" else "Like", count(visibleCount(mark.likes, hidden), "Like"), mark.liked) { if (current()) live.actions.like(post) }
                    if (!post.noComments) Side(Icons.Comment, "Comments", count(mark.comments, "Comment")) { if (current()) app.comments(post, over = true) }
                    Side(Icons.Repost, if (mark.reposted) "Undo repost" else "Repost", count(visibleCount(mark.reposts, hidden), "Repost"), mark.reposted) { if (current()) app.repost(live, post) }
                    if (!post.noShare) Side(Icons.Plane, "Share", count(0, "Share")) { if (current()) app.share(post) }
                    Side(if (mark.saved) Icons.BookmarkFill else Icons.Bookmark, if (mark.saved) "Remove from saved" else "Save", count(0, if (mark.saved) "Saved" else "Save"), mark.saved, { if (current()) app.collect(post) }) { if (current()) app.save(post) }
                    Side(Icons.Dots, "Reel options", count(0, "More")) { if (current()) options() }
                    post.sound?.takeIf { it.cover.isNotEmpty() && !low }?.let { sound ->
                        Picture(sound.cover, 126, Modifier.padding(top = 6.dp).size(42.dp).clickable(onClickLabel = "See reels with this audio") { if (current()) app.sound(sound) }, Control)
                    }
                }
            }
            if (active) Line(viewer, shot.id, Modifier.align(Alignment.BottomCenter))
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
private fun Side(glyph: Glyph, name: String, count: String, on: Boolean = false, held: (() -> Unit)? = null, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val ink by animateColorAsState(if (on) colors.action else OnPlate, Motion.pick(), label = name)
    val size = remember { Animatable(1f) }
    var was by remember { mutableStateOf(on) }
    LaunchedEffect(on) { if (on != was) { was = on; if (on) { size.snapTo(.7f); size.animateTo(1f, Motion.pop()) } } }
    Column(Modifier.width(60.dp).heightIn(min = if (count.isEmpty()) 42.dp else 58.dp).combinedClickable(source, null, role = Role.Button, onLongClickLabel = held?.let { "Choose a collection" }, onLongClick = held, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = if (count.isEmpty() || !count[0].isDigit()) name else "$name, $count" }, Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(glyph, ink, Modifier.give(source, .14f).graphicsLayer { scaleX = size.value; scaleY = size.value }, 26.dp)
        if (count.isNotEmpty()) Tight { AnimatedContent(count, Modifier.padding(top = 4.dp).clearAndSetSemantics { }, transitionSpec = { Motion.roll(on) }, label = "count") { Label(it, size = 12.5f, color = ink, weight = FontWeight.Bold, lines = 1) } }
    }
}

private val Peach = Color(0xffecc6a0)

/** How far the film is. A drag along it looks for another moment. */
@Composable
fun Line(viewer: Playback.Viewer, id: String, modifier: Modifier) {
    var at by remember(id) { mutableFloatStateOf(0f) }
    var drag by remember(id) { mutableStateOf(false) }
    val front = LocalFront.current
    LaunchedEffect(id, viewer, front) { while (front) { withFrameNanos { }; if (!drag) at = viewer.progress(id); if (viewer.stopped) delay(100) } }
    Spacer(modifier.fillMaxWidth().height(20.dp).pointerInput(id, viewer) {
        detectHorizontalDragGestures(onDragStart = { drag = true; viewer.hold(true); at = (it.x / size.width).coerceIn(0f, 1f) },
            onDragEnd = { viewer.seek(id, at); viewer.hold(false); drag = false }, onDragCancel = { viewer.hold(false); drag = false }) { change, _ -> at = (change.position.x / size.width).coerceIn(0f, 1f) }
    }.semantics { progressBarRangeInfo = ProgressBarRangeInfo(viewer.progress(id), 0f..1f); setProgress { viewer.seek(id, it); true } }.drawBehind {
        val thick = (if (drag) 6 else 3).dp.toPx()
        drawRect(OnPlate.copy(.3f), Offset(0f, size.height - thick), size.copy(height = thick))
        drawRect(Peach, Offset(0f, size.height - thick), size.copy(width = size.width * at, height = thick))
    })
}
