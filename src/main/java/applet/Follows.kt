package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Names in a list that hold every word typed. */
internal fun matching(rows: List<Entry>, asked: String): List<Entry> {
    val words = asked.trim().lowercase().split(' ').filter(String::isNotEmpty)
    return if (words.isEmpty()) rows else rows.filter { row -> row.person?.let { who -> "${who.handle} ${who.name}".lowercase().let { name -> words.all(name::contains) } } == true }
}

/** Who follows someone and whom they follow, side by side. The reader's own also has the tags they follow on this phone. */
@Stable
class FollowsScreen(private val handle: String, private val id: String, part: String) : Screen {
    override val key = "follows:$id"
    private val parts = listOf("followers", "following")
    private var own by mutableStateOf(false)
    private val pager = PagerState(if (part == "following") 1 else 0) { if (own) 3 else 2 }
    private val lists = List(3) { LazyListState() }
    private val words = List(2) { TextFieldState() }
    override val place get() = Site.follows(handle, id, parts[pager.settledPage.coerceAtMost(1)])

    override suspend fun top(app: App) = glide(lists[pager.currentPage])
    override fun close(live: Live) { for (part in parts) live.feeds.forget("$part:$id") }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val mine = live.account.self?.id == id
        LaunchedEffect(mine) { own = mine }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, handle, line = false)
            Tabs(listOf("Followers", "Following") + if (own) listOf("Tags") else emptyList(), pager.currentPage, fit = true, at = { pager.currentPage + pager.currentPageOffsetFraction }) { scope.launch { pager.animateScrollToPage(it, animationSpec = Motion.page()) } }
            HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top, key = { it }) { page -> if (page == 2) Tags(app) else People(app, live, page) }
        }
    }

    @Composable
    private fun People(app: App, live: Live, page: Int) {
        val part = parts[page]
        val place = remember(part) { Site.follows(handle, id, part) }
        val listing = live.feeds.follow(place.list)
        val padding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val empty = when {
            page == 0 && own -> "No followers yet" to "When someone follows you, they show up here."
            page == 0 -> "No followers yet" to ""
            own -> "You don’t follow anyone yet" to "People you follow show up here."
            else -> "Not following anyone yet" to ""
        }
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Pulled(pull, 0.dp) {
            Stated(live, listing, place, Modifier.padding(padding), empty, { Lines(face = 46.dp) }, if (page == 1 && own) "People to follow" else "", { app.suggestions() }) {
                val asked = words[page].text.toString()
                val rows = remember(listing.rows, asked) { matching(listing.rows, asked) }
                Ahead(live, listing, place) { asked.isBlank() && listing.rows.size - lists[page].firstVisibleItemIndex < 24 }
                LazyColumn(Modifier.fillMaxSize(), lists[page], padding) {
                    item("search") { SearchField(words[page], "Search", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) }
                    if (rows.isEmpty()) item("none") { Note("Nobody by that name in the ${"%,d".format(listing.rows.size)} loaded so far.") }
                    items(rows, { it.key }, { "person" }) { row -> row.person?.let { who -> Someone(app, live, who, page, Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = Motion.settle())) } }
                    if (asked.isBlank()) foot(live, listing, place) else loadMatches(live, listing, place)
                }
            }
        }
    }

    @Composable
    private fun Someone(app: App, live: Live, who: Author, page: Int, modifier: Modifier) = Box(modifier) {
        if (!own || page == 1) return@Box PersonRow(app, live, who)
        val bond = remember(who.id, live) { live.feeds.bond(who) }
        val note = if (!bond.known) who.note else if (bond.following) "You follow each other" else "You don’t follow back"
        PersonRow(app, live, who, note) {
            Button("Remove", kind = Kind.LINE, small = true) {
                app.ask("Remove ${who.handle}?", "They aren’t told that you removed them. You do this on Instagram’s own page, beside their name.", "Open Instagram", danger = false) { app.reveal(place, "Your followers") }
            }
        }
    }

    @Composable
    private fun Tags(app: App) {
        val tags = app.library.followed.sorted()
        if (tags.isEmpty()) return Blank("No tags yet", "Open a tag and choose Follow. Tags you follow are kept on this phone.", action = "Search") { app.choose(Tab.DISCOVER) }
        LazyColumn(Modifier.fillMaxSize().background(colors.page), lists[2], PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)) { tags(app, tags) }
    }

    private fun LazyListScope.tags(app: App, tags: List<String>) = items(tags, { it }) { tag ->
        ItemRow("#$tag", Modifier.animateItem(placementSpec = Motion.settle()).clickable { app.tag(tag) }, lead = { Sign(Icons.Hash) }) {
            Button("Following", kind = Kind.LINE, small = true) { app.changeTag(tag, follow = false, hideTag = false) }
        }
    }
}
