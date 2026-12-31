package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What is shown for some words. [proposed] is the kind of row that comes from Instagram's proposals instead of from the posts. */
private enum class Result(val label: String, val proposed: String = "") {
    TOP("For you"), ACCOUNTS("Accounts", "person"), AUDIO("Audio"), TAGS("Tags", "hashtag"), PLACES("Places", "place"), REELS("Reels")
}

private val none = "No results" to "Check the spelling or try fewer words."

/** Everything found for some words, one kind to a tab. */
@Stable
class ResultsScreen(private val words: String) : Screen {
    private val posts = Site.search(words)
    override val key = posts.list
    private val pager = PagerState { Result.entries.size }
    private val kind get() = Result.entries[pager.settledPage]
    override val place get() = if (kind.proposed.isEmpty()) posts else Site.typing
    private val lists = Result.entries.associateWith { LazyListState() }

    override suspend fun top(app: App) = glide(lists.getValue(kind))
    override fun close(live: Live) = live.feeds.forget(posts.list)

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = BarHeight + 4.dp).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Back") { app.back() }
                Row(Modifier.weight(1f).heightIn(min = 44.dp).clip(Control).background(colors.card).border(1.dp, colors.edge, Control)
                    .clickable(onClickLabel = "Change the search", role = Role.Button) { change(app) }.padding(start = 12.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    Icon(Icons.Search, colors.quiet, size = 19.dp)
                    Label(words, Modifier.weight(1f).semantics { heading() }, 15, colors.strong, lines = 1)
                    Tap(Icons.Close, "Close these results", tint = colors.quiet) { app.back() }
                }
            }
            Tabs(Result.entries.map { it.label }, pager.targetPage, at = { pager.currentPage + pager.currentPageOffsetFraction }) { to ->
                if (to == pager.currentPage) scope.launch { top(app) } else scope.launch { pager.animateScrollToPage(to, animationSpec = Motion.settle()) }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Top, key = { Result.entries[it].name }) { page ->
                val kind = Result.entries[page]
                val scroll = lists.getValue(kind)
                val padding = PaddingValues(bottom = bottom)
                if (kind.proposed.isEmpty()) Posts(app, live, kind, scroll, padding) else Proposals(app, live, kind, scroll, padding, page == pager.settledPage)
            }
        }
    }

    /** Goes back to the search these words were typed in, or opens one with them. */
    private fun change(app: App) {
        val stack = app.visits.stack
        if (stack.getOrNull(stack.lastIndex - 1) is DiscoverScreen) app.back() else app.open(DiscoverScreen(words))
    }

    /** Fewer words find more. The first is tried when there are several. */
    private val firstWord = words.trim().split(' ').first().takeIf { it.length > 1 && it != words.trim() }

    @Composable
    private fun Posts(app: App, live: Live, kind: Result, scroll: LazyListState, padding: PaddingValues) {
        val listing = live.feeds.follow(posts.list)
        val fewer = remember(app.library.searched) { correction(words, app.library.searched) ?: firstWord }
        val ratio = if (kind == Result.REELS) .5625f else TILE
        Stated(live, listing, posts, Modifier.padding(padding), none, { if (kind == Result.AUDIO) Lines(face = 40.dp) else Tiles(ratio = ratio) }, fewer?.let { "Search “$it”" }.orEmpty(), { fewer?.let { app.search(it) } }) {
            if (kind != Result.AUDIO) return@Stated Mosaic(app, live, listing, scroll, posts, padding, words, ratio, films = true, reelsOnly = kind == Result.REELS)
            // Instagram has no list of sounds here. These are the ones the posts were made with.
            val sounds = remember(listing.rows) { listing.rows.mapNotNull { it.post?.sound }.filter { Site.hasSound(it.id) }.distinctBy { it.id } }
            LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                if (sounds.isEmpty()) item("none") { Blank("No audio in these results", "Sounds from the posts and reels found so far show here.", small = true) }
                items(sounds, { it.id }, { "sound" }) { sound ->
                    ItemRow(sound.title.ifBlank { "Original audio" }, Modifier.clickable(onClickLabel = "Open audio", role = Role.Button) { app.sound(sound) }, sound.by, lead = {
                        if (sound.cover.isEmpty()) Sign(Icons.Music, size = 40.dp) else Picture(sound.cover, 120, Modifier.size(40.dp), RoundedCornerShape(2.dp))
                    }) { Icon(Icons.Right, colors.quiet, size = 18.dp) }
                }
                loadMatches(live, listing, posts)
            }
        }
    }

    @Composable
    private fun Proposals(app: App, live: Live, kind: Result, scroll: LazyListState, padding: PaddingValues, front: Boolean) {
        val listing = live.feeds.follow("search:$words")
        SideEffect { live.feeds.hold(listing.key, this) }
        val fewer = remember(app.library.searched) { correction(words, app.library.searched) ?: firstWord }
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        LaunchedEffect(listing, front, again) { if (front && (!listing.known || listing.problem.isNotEmpty())) { failed = false; failed = !live.propose(words) } }
        val rows = listing.rows.filter { it.kind == kind.proposed }
        when {
            rows.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                if (failed || listing.problem.isNotEmpty()) item("old") { Banner("Couldn’t refresh. These results are from before.", action = AGAIN) { again++ } }
                items(rows, { it.key }, { "person" }) { Proposed(app, live, it, follow = true) }
            }
            failed || listing.problem.isNotEmpty() -> Blank("This didn’t load", "Check the connection, then try again.", Modifier.padding(padding), AGAIN, site = { app.reveal(posts, "Instagram") }) { again++ }
            listing.known -> Blank(none.first, none.second, Modifier.padding(padding), fewer?.let { "Search “$it”" }.orEmpty()) { fewer?.let { app.search(it) } }
            else -> Lines(face = 46.dp)
        }
    }
}

/** The posts with a tag, and whether the reader wants to see more or less of it. */
@Stable
class HashtagScreen(private val name: String, private val posts: Long) : Screen {
    override val place = Site.search("#$name")
    override val key = place.list
    private val scroll = LazyListState()

    override suspend fun top(app: App) = glide(scroll)
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val padding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, "#$name", if (posts > 0) "%,d posts".format(posts) else "") {
                Tap(Icons.Plane, "Share this tag") { app.send(place) }
                Tap(Icons.Dots, "More about this tag") { app.show { Options(app) } }
            }
            Pulled(pull) {
                if (listing.rows.isEmpty()) Column { Follow(app); Stated(live, listing, place, Modifier, "No posts yet" to "Posts with this tag show here.", { Tiles(ratio = TILE) }) {} }
                else Mosaic(app, live, listing, scroll, place, padding, "#$name", TILE, films = true) { item("follow") { Follow(app) } }
            }
        }
    }

    @Composable
    private fun Follow(app: App) {
        val on = name in app.library.followed
        Button(if (on) "Following this tag" else "Follow this tag", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), if (on) Kind.LINE else Kind.WINE, wide = true) { app.changeTag(name, !on, false) }
    }

    @Composable
    private fun Options(app: App) {
        val hidden = name in app.library.hidden
        SheetTitle("#$name")
        SheetRow("Copy link", Icons.Link) { app.copy(Site.address(place), "Link copied") }
        SheetRow(if (hidden) "Show this tag in suggestions" else "Don’t show this tag in suggestions", if (hidden) Icons.Eye else Icons.EyeOff, note = "On Home, on this phone") { app.changeTag(name, false, !hidden) }
        SheetRow("Your places and tags", Icons.Hash) { app.show { LibrarySheet(app) } }
        SheetRow("Report", Icons.Flag, colors.danger, note = OPENS) { app.reveal(place, "Report", "Open the three dots on the post that breaks the rules, then Report.") }
    }
}
