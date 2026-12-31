package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.*
import computer.nirvana.moksha.sdk.PlaybackChoice
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

/** The website answers a few posts at a time and takes a second or two, so more are asked for well before the end. */
private const val AHEAD = 8

/** A list of posts that asks the website for more as the reader nears the end. */
@Composable
fun Timeline(app: App, live: Live, listing: Listing, scroll: LazyListState, place: Place, padding: PaddingValues, all: List<Entry> = listing.rows, gone: () -> Float = { 0f }, head: LazyListScope.() -> Unit = {}) {
    val chronological = place == Site.following || place == Site.favorites
    val hidden = if (chronological || place == Site.home) app.library.hidden else emptySet()
    val until = if (place == Site.home) app.library.pausedUntil else 0L
    val paused = suggestionsPaused(until, System.currentTimeMillis())
    LaunchedEffect(until, app.fronted) {
        if (until > 0 && app.fronted) {
            delay((until - System.currentTimeMillis()).coerceIn(0L, PAUSE_LENGTH))
            if (app.fronted && app.library.pausedUntil == until) app.library.pause(0L)
        }
    }
    val aside = chronological || place == Site.home
    val shown = remember(live, all, aside) { derivedStateOf {
        if (!aside || app.library.away.isEmpty() && app.library.aside.isEmpty()) all else all.filter { row -> row.post?.let { app.gone(live, it) } != true }
    } }.value
    val fresh = remember(shown, chronological, hidden, paused) {
        if (!chronological && hidden.isEmpty() && !paused) shown
        else shown.filter { row ->
            (!paused || row.kind != "post" || row.post?.suggested != true) &&
            (!chronological || row.kind == "post" && row.post?.suggested == false) &&
                !hiddenCaption(row.post?.caption.orEmpty(), hidden)
        }
    }
    // The older posts wait until the reader asks for them. Nothing more is loaded meanwhile.
    val cutoff = remember(fresh, chronological) { if (chronological) System.currentTimeMillis().let { now -> fresh.indexOfFirst { row -> row.post?.let { catchesUp(it.at / 1000, now / 1000) } == true } } else -1 }
    val cut = cutoff >= 0 && !listing.older
    val rows = remember(fresh, cutoff, cut) { if (cut) fresh.take(cutoff) else fresh }
    val people = if (cut) live.feeds.follow(Site.home.list).rows.firstOrNull { it.kind == "people" } else null
    Ahead(live, listing, place, scroll) { !cut && rows.isNotEmpty() && rows.size - scroll.firstVisibleItemIndex < AHEAD }
    // Looked up for every frame of a fling, so never by walking the list.
    val places = remember(all) { HashMap<Any, Int>(all.size * 2).apply { all.forEachIndexed { at, row -> put(row.key, at) } } }
    val viewer = autoPlay(app, live, scroll, gone) { key -> places[key]?.let(all::getOrNull)?.post?.let(live.feeds::now)?.takeIf { live.feeds.mark(it).out == null } }
    Coming(app, scroll, all, places, place == Site.home)
    CompositionLocalProvider(LocalViewer provides viewer) { LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
        head()
        if (cutoff < 0) posts(app, live, rows, place)
        else {
            posts(app, live, fresh.subList(0, cutoff), place)
            item("caught up", "caught up") { CaughtUp(cutoff > 0, listing.older) { listing.older = true } }
            if (!cut) posts(app, live, fresh.subList(cutoff, fresh.size), place)
        }
        if (cut) { if (people != null) item("people", "people") { Suggested(app, live, people) } }
        else if (rows.isEmpty() && all.isNotEmpty()) {
            item("filtered") {
                if (paused) SuggestionAction(app)
                Blank("No matching updates", if (hidden.isEmpty()) "There are no posts from this feed in the loaded results."
                    else "Check your hidden tags or load more posts.", action = if (hidden.isEmpty()) "" else "Review tags") {
                    app.show { LibrarySheet(app) }
                }
            }
            loadMatches(live, listing, place)
        } else foot(live, listing, place)
    } }
}

/**
 * Asks for the next rows while [near] says the reader gets close to the end. With [scroll], a list that was left near its end does not
 * take the website from another place just for being shown again. It waits until the reader scrolls, or nothing is left below.
 */
@Composable
fun Ahead(live: Live, listing: Listing, place: Place, scroll: ScrollableState? = null, near: () -> Boolean) {
    val latest by rememberUpdatedState(near)
    val close by remember(listing) { derivedStateOf { latest() } }
    val wanted by live.web.visible.collectAsState()
    val front = LocalFront.current && live.app.fronted && (place.desk || wanted?.path == place.path)
    LaunchedEffect(listing, front, close, listing.rows.size, listing.loading, listing.problem, listing.needsRefresh) {
        if (!front || !close || listing.rows.isEmpty() || !listing.more || listing.loading || listing.problem.isNotEmpty()) return@LaunchedEffect
        if (listing.needsRefresh) return@LaunchedEffect
        // Re-entering a populated tab should not page the website simply
        // because its initial batch is short. Let a short viewport fill.
        if (scroll != null && !place.desk) {
            withFrameNanos { }
            // A saved scroll offset is not a new gesture. A short first page
            // may still fill the viewport without waiting for a swipe.
            snapshotFlow { scroll.isScrollInProgress || !scroll.canScrollForward && !scroll.canScrollBackward }.first { it }
        }
        if (scroll != null && (place == Site.home || place == Site.explore)) {
            snapshotFlow { !scroll.isScrollInProgress && live.app.fronted }.first { it }
        }
        if (close && live.app.fronted && !listing.asked) live.actions.more(listing, place)
    }
}

/**
 * The place in a list of posts. The posts of about one screen above stay built, and the next ones are built early, so a change of
 * direction finds them ready.
 */
@OptIn(ExperimentalFoundationApi::class)
fun postList(first: Int = 0) = LazyListState(LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = 1f), first)

/** Fetches the pictures of the next two posts in the direction the reader goes, so they are there when the reader reaches them. */
@Composable
private fun Coming(app: App, scroll: LazyListState, rows: List<Entry>, places: Map<Any, Int>, home: Boolean) {
    val width = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val away = LocalAway.current
    val early = rememberEarly(app)
    val slots = remember(home, scroll, away) {
        derivedStateOf { if (away.value || home && scroll.isScrollInProgress) 0 else 2 }
    }
    val soon = { row: Entry -> row.post?.let { post -> post.shots.getOrNull(post.start)?.let { early.soon(it.url(app.wide(width)), width) } } }
    LaunchedEffect(scroll, rows, width) {
        snapshotFlow { if (away.value || slots.value == 0) null else scroll.layoutInfo.visibleItemsInfo.run { if (isEmpty()) null else lastOrNull { it.key in places }?.key ?: Unit } }.collectLatest { last ->
            // Before the first layout nothing says what is on screen, and that goes first. On a page out of sight nothing is to come.
            if (last == null) return@collectLatest
            // Without a post on screen the reader is above the first one, or at the end, where nothing is to come.
            if (last == Unit && scroll.firstVisibleItemIndex > 0) return@collectLatest
            val at = (places[last] ?: -1) + 1
            for (row in rows.subList(at, minOf(at + slots.value, rows.size))) soon(row)
        }
    }
    // On the way up only a few large pictures are still in memory, so the ones above are read again before they are seen.
    LaunchedEffect(scroll, rows, width) {
        snapshotFlow { if (away.value || slots.value == 0 || !scroll.lastScrolledBackward) null else scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key in places }?.key }.collectLatest { first ->
            val at = places[first ?: return@collectLatest] ?: return@collectLatest
            for (row in rows.subList(maxOf(at - slots.value, 0), at).asReversed()) soon(row)
        }
    }
}

fun LazyListScope.posts(app: App, live: Live, rows: List<Entry>, place: Place) {
    items(rows, { it.key }, { it.post?.let { post -> if (post.shots.size > 1) "album" else if (post.film) "film" else "photo" } ?: it.kind }) { row ->
        when (row.kind) {
            "post", "ad" -> row.post?.let { seed ->
                val changes = remember(live, live.feeds.age, seed.id) { live.feeds.observePost(seed.id) }
                val canonical by changes.collectAsState(live.feeds.post(seed.id))
                // Keep placement and ad context on the row. An older detail must not replace a newer preview.
                val post = canonical?.takeIf { it.asked >= seed.asked && it.suggested == seed.suggested && row.kind == "post" } ?: seed
                if (live.feeds.mark(post).out == null) PostRow(app, live, post, place) else Unwanted(app, live, post)
            }
            "people" -> Suggested(app, live, row)
        }
    }
}

/** Stands between the new posts and those the reader has most likely seen. */
@Composable
private fun CaughtUp(new: Boolean, older: Boolean, more: () -> Unit) = Column(Modifier.fillMaxWidth().line()) {
    if (new) Scenery(false, modifier = Modifier.padding(start = 16.dp, top = 20.dp))
    Label("You’re caught up", Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp).semantics { heading() }, 21, colors.strong, FontWeight.Bold)
    Label(if (new) "That’s every new post from the last 3 days." else "There is nothing new from the last 3 days.", Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = if (older) 20.dp else 14.dp), 15, colors.soft)
    if (!older) Button("See older posts", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp), Kind.LINE, action = more)
}

/** People Instagram suggests between two posts. */
@Composable
private fun Suggested(app: App, live: Live, row: Entry) = Column(Modifier.fillMaxWidth().line().padding(bottom = 16.dp)) {
    val people = remember(row) { row.data.optJSONArray("people").items(Read::author) }
    Heading("Suggested for you", action = "See all") { app.suggestions() }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(people, { it.id }) { who -> PersonCard(app, live, who) }
    }
}

/** The end of a list: more is coming, it stopped, or there is nothing left. */
fun LazyListScope.foot(live: Live, listing: Listing, place: Place, done: String = "") = item("foot", "foot") { Foot(live, listing, place, done) }

@Composable
fun Foot(live: Live, listing: Listing, place: Place, done: String = "") = Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), Alignment.Center) {
    when {
        listing.problem.isNotEmpty() -> Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(if (listing.problem == "limit") "Instagram is limiting how much you can read for now" else if (listing.stale) "Couldn’t refresh. This is from before." else "The rest didn’t load", size = 15, color = colors.quiet, align = TextAlign.Center)
            Button(AGAIN, Modifier.padding(top = 8.dp), Kind.LINE, small = true) { if (listing.stale) live.actions.scope.launch { live.actions.refresh(listing, place) } else live.actions.more(listing, place) }
        }
        listing.more -> Ring()
        done.isNotEmpty() -> Label(done, size = 14, color = colors.quiet)
        else -> Spacer(Modifier.size(24.dp, 2.dp).background(colors.divider))
    }
}

/** Plays the film that is mostly on screen. It starts at 65% and stops below 45%, so it never flickers at an edge. When the list goes, its film goes too. [gone] is how much of the top bar has slid away. */
@Composable
fun autoPlay(app: App, live: Live, scroll: LazyListState, gone: () -> Float = { 0f }, post: (Any) -> Post?): Playback.Viewer {
    val viewer = rememberViewer(app.playback)
    val playback = remember { PlaybackChoice<Shot>() }
    val find by rememberUpdatedState(post)
    val front by rememberUpdatedState(LocalFront.current && app.fronted)
    val head = with(LocalDensity.current) { HeadHeight.roundToPx() }
    val reason = with(LocalDensity.current) { ContextHeight.roundToPx() }
    val plate = with(LocalDensity.current) { 48.dp.roundToPx() }
    // The bars lie over the list, so a button under one of them can't be pressed although the list still draws it.
    DisposableEffect(scroll, viewer) {
        viewer.free = {
            val layout = scroll.layoutInfo
            layout.visibleItemsInfo.any { item ->
                val found = find(item.key)
                val frame = found?.let { viewer.frames[it.id] }
                if (found == null || frame == null || found.shots.none { it.id == viewer.film }) return@any false
                val low = item.offset + frame.last
                low - plate / 2 <= layout.viewportEndOffset - layout.afterContentPadding && low - plate / 2 >= layout.viewportStartOffset + layout.beforeContentPadding - gone()
            }
        }
        onDispose { viewer.free = { true } }
    }
    LaunchedEffect(front) { if (front) app.playback.warm() }
    LaunchedEffect(scroll, live, viewer) {
        snapshotFlow<Any?> {
            if (!front) return@snapshotFlow Unit
            if (scroll.isScrollInProgress) return@snapshotFlow false
            val layout = scroll.layoutInfo
            val top = layout.viewportStartOffset + layout.beforeContentPadding
            val bottom = layout.viewportEndOffset - layout.afterContentPadding
            val seen = layout.visibleItemsInfo.mapNotNull { item ->
                val found = find(item.key) ?: return@mapNotNull null
                val shot = found.shots.getOrNull(live.feeds.mark(found).slide)?.takeIf { it.video.isNotEmpty() } ?: return@mapNotNull null
                // Large text makes the lines above the film higher, so the place it was drawn at counts once that is known.
                val frame = viewer.frames[found.id]
                val start = item.offset + (frame?.first ?: (head + if (found.suggested) reason else 0))
                val height = (frame?.run { last - first } ?: (layout.viewportSize.width / found.frame).toInt()).coerceAtLeast(1)
                shot to ((minOf(bottom, start + height) - maxOf(top, start)).coerceAtLeast(0).toFloat() / minOf(height, bottom - top).coerceAtLeast(1))
            }
            playback.choose(seen, { it.id == viewer.film }, app.autoplay)
        }.collectLatest { found ->
            // Behind another page, that page decides what plays.
            if (found == Unit) return@collectLatest viewer.left()
            if (found == false) return@collectLatest viewer.hush()
            viewer.take()
            val shot = found as? Shot
            if (shot == null) return@collectLatest viewer.stop()
            if (shot.id != viewer.film) {
                // The film before has lost its place, so its sound ends now and not when the next one starts.
                viewer.hush()
                // Loading a decoder and handing it a surface can hold up a frame, so nothing starts while the list runs.
                delay(80)
                if (!front || scroll.isScrollInProgress) return@collectLatest
                viewer.play(shot.id, shot.video, true)
            }
        }
    }
    return viewer
}
