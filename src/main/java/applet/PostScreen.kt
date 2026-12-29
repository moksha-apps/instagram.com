package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** One post, and under it the other posts of the same person. [seed] is the row it was opened from, so it is drawn at once. A post from a link is read first. */
@Stable
class PostScreen(private val code: String, private val seed: Post?) : Screen {
    override val key = "post:$code"
    private val here = Site.post(code, seed == null || seed.scant)
    /** Where the person's other posts are, once the reader has come to the end of this one. The website stays with this post until then. */
    private var next by mutableStateOf<Place?>(null)
    override val place get() = next ?: here
    private val scroll = LazyListState()

    override suspend fun top(app: App) = glide(scroll)

    override fun close(live: Live) {
        live.feeds.drop("whole:$code")
        next?.let { live.feeds.release(it.list, this) }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val post = seed ?: live.feeds.info("whole:$code").value?.let { json -> remember(json) { Read.post(json) } }
        if (post?.kind == "reel" && post.film) {
            LaunchedEffect(post, app.visits.top) {
                if (app.visits.top === this@PostScreen) {
                    app.visits.swap(ReelsScreen(title = "Reels", start = post.id, first = post))
                    close(live)
                }
            }
            return
        }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        Box(Modifier.fillMaxSize()) {
            if (seed?.scant == true) LaunchedEffect(live) { if (live.feeds.now(seed).scant) live.feeds.fill(seed) }
            val more = next
            val listing = more?.let { live.feeds.follow(it.list) }
            if (listing != null) SideEffect { live.feeds.hold(listing.key, this@PostScreen) }
            val rows = remember(listing, listing?.rows, post?.id) { listing?.rows.orEmpty().filter { row -> row.post != null && row.post.id != post?.id } }
            val byKey = remember(rows) { rows.associate { it.key to it.post } }
            val viewer = autoPlay(app, live, scroll) { key -> if (key == "post") post else byKey[key]?.let(live.feeds::now)?.takeIf { live.feeds.mark(it).out == null } }
            if (listing != null) Ahead(live, listing, more) { rows.size - scroll.firstVisibleItemIndex < 8 }
            val front = LocalFront.current
            val whole = post != null && !live.feeds.now(post).scant && Site.isName(post.author.handle)
            LaunchedEffect(front, whole) {
                if (!front || !whole || next != null) return@LaunchedEffect
                snapshotFlow { !scroll.isScrollInProgress && scroll.layoutInfo.run { visibleItemsInfo.any { it.key == "post" && it.offset + it.size <= viewportEndOffset - afterContentPadding } } }.collectLatest { end ->
                    // The page comes to rest first, and somebody who only looks in and leaves asks for nothing more.
                    if (end) { delay(600); next = Site.profile(post.author.handle) }
                }
            }
            var late by remember { mutableStateOf(false) }
            LaunchedEffect(post == null, front) { late = false; if (front && post == null) { delay(20_000); late = true } }
            CompositionLocalProvider(LocalViewer provides viewer) { LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(top = top, bottom = bottom + 16.dp)) {
                item("post") {
                    if (post != null) PostRow(app, live, post, here, true)
                    else if (late) Blank("This post isn’t here", "It was deleted, or the account is private and you don’t follow it.", action = "Back to Home", broken = true, site = { app.reveal(here, "Post") }) { app.choose(Tab.HOME) }
                    else Bones(count = 1)
                }
                if (listing != null) {
                    posts(app, live, rows, more)
                    if (rows.isNotEmpty() || listing.problem.isNotEmpty()) foot(live, listing, more)
                    else if (!listing.known || listing.more) item("coming") { Coming(live, more, listing) }
                }
            } }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Posts", post?.author?.handle.orEmpty()) }
        }
    }
}

/** Stands in for the other posts until the first of them comes. They may never come, and the post above is whole without them. */
@Composable
private fun Coming(live: Live, place: Place, listing: Listing) {
    var late by remember(listing) { mutableStateOf(false) }
    val front = LocalFront.current
    LaunchedEffect(listing, front, late) { if (!front) late = false else if (!late) { delay(20_000); late = true } }
    Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), Alignment.Center) {
        if (!late) Ring() else Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Label("More posts didn’t load", size = 15, color = colors.quiet)
            Button(AGAIN, Modifier.padding(top = 8.dp), Kind.LINE, small = true) { late = false; live.actions.scope.launch { live.web.again(place) } }
        }
    }
}
