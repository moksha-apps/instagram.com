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

/** How a list of people is ordered here. Instagram doesn't say when somebody was followed. */
private enum class Order(val label: String) { GIVEN("Default order"), NAME("Handle, A to Z"), LAST("Handle, Z to A") }

/** The pages beside each other. */
private enum class Side(val label: String) { COMMON("In common"), FOLLOWERS("Followers"), FOLLOWING("Following"), TAGS("Tags") }

/** Who follows someone and whom they follow, side by side. Before them come the followers the reader knows too, and after the reader's [own] the tags they follow on this phone. */
@Stable
class FollowsScreen(private val handle: String, private val id: String, part: String, private val own: Boolean) : Screen {
    override val key = "follows:$id"
    private val parts = listOf("followers", "following")
    private val sides = if (own) listOf(Side.FOLLOWERS, Side.FOLLOWING, Side.TAGS) else listOf(Side.COMMON, Side.FOLLOWERS, Side.FOLLOWING)
    private val pager = PagerState(sides.indexOf(if (part == "following") Side.FOLLOWING else Side.FOLLOWERS)) { sides.size }
    private val lists = List(3) { LazyListState() }
    private val words = List(3) { TextFieldState() }
    private var order by mutableStateOf(Order.GIVEN)
    override val place get() = Site.follows(handle, id, partOf(sides[pager.settledPage]))

    private fun partOf(side: Side) = if (side == Side.FOLLOWING) "following" else "followers"

    override suspend fun top(app: App) = glide(lists[pager.currentPage])
    override fun close(live: Live) { for (part in parts) live.feeds.forget("$part:$id") }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        // Instagram's own count, as the profile gave it. The rows are only those that are loaded.
        val total = if (own) 0L else live.feeds.info("profile:${handle.lowercase()}").value?.optLong("mutual") ?: 0L
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, handle, line = false)
            Tabs(sides.map { if (it == Side.COMMON && total > 0) "${"%,d".format(total)} in common" else it.label }, pager.currentPage, fit = true, at = { pager.currentPage + pager.currentPageOffsetFraction }) { scope.launch { pager.animateScrollToPage(it, animationSpec = Motion.page()) } }
            HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top, key = { it }) { page -> if (sides[page] == Side.TAGS) Tags(app) else People(app, live, page, total) }
        }
    }

    @Composable
    private fun People(app: App, live: Live, page: Int, total: Long) {
        // Of the followers, those the reader follows too.
        val side = sides[page]
        val common = side == Side.COMMON
        val part = partOf(side)
        val place = remember(part) { Site.follows(handle, id, part) }
        val listing = live.feeds.follow(place.list)
        val padding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val empty = when {
            side == Side.FOLLOWERS && own -> "No followers yet" to "When someone follows you, they show up here."
            side != Side.FOLLOWING -> "No followers yet" to ""
            own -> "You don’t follow anyone yet" to "People you follow show up here."
            else -> "Not following anyone yet" to ""
        }
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Pulled(pull) {
            Stated(live, listing, place, Modifier.padding(padding), empty, { Lines(face = 46.dp) }, if (side == Side.FOLLOWING && own) "People to follow" else "", { app.suggestions() }) {
                val asked = words[page].text.toString()
                val shared = remember(listing.rows, common) { derivedStateOf { if (common) listing.rows.filter { row -> row.person?.let { live.feeds.bond(it).following } == true } else listing.rows } }.value
                val rows = remember(shared, asked, order) { matching(shared, asked).let { all -> when (order) {
                    Order.NAME -> all.sortedBy { it.person?.handle }
                    Order.LAST -> all.sortedByDescending { it.person?.handle }
                    Order.GIVEN -> all
                } } }
                if (!common) Ahead(live, listing, place, lists[page]) { asked.isBlank() && listing.rows.size - lists[page].firstVisibleItemIndex < 24 }
                LazyColumn(Modifier.fillMaxSize(), lists[page], padding) {
                    if (!common) item("search") { SearchField(words[page], "Search", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) }
                    if (common && (total == 0L || shared.size < total)) item("common") {
                        val among = "among the ${"%,d".format(listing.rows.size)} followers loaded so far."
                        Note(if (shared.isEmpty()) "Nobody you follow is $among" else if (total > 0) "${"%,d".format(shared.size)} of ${"%,d".format(total)} are $among" else "People you follow $among")
                    }
                    if (side == Side.FOLLOWING && own) item("order") { SheetRow("Sort by", Icons.Sort, value = order.label) { app.show {
                        SheetTitle("Sort by")
                        for (one in Order.entries) ChoiceRow(one.label, order == one) { order = one; app.hide() }
                        Note("This sorts the people loaded so far. Instagram doesn’t say when you followed someone.")
                    } } }
                    if (rows.isEmpty() && !common) item("none") { Note("Nobody by that name in the ${"%,d".format(listing.rows.size)} loaded so far.") }
                    items(rows, { it.key }, { "person" }) { row -> row.person?.let { who -> Someone(app, live, who, side, Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = Motion.settle())) } }
                    if (asked.isBlank() && !common) foot(live, listing, place) else loadMatches(live, listing, place)
                }
            }
        }
    }

    @Composable
    private fun Someone(app: App, live: Live, who: Author, side: Side, modifier: Modifier) = Box(modifier) {
        if (!own || side != Side.FOLLOWERS) return@Box PersonRow(app, live, who)
        val bond = remember(who.id, live) { live.feeds.bond(who) }
        val note = if (!bond.known) who.note else if (bond.following) "You follow each other" else "You don’t follow back"
        PersonRow(app, live, who, note, tie = false) {
            Button("Remove", kind = Kind.LINE, small = true) {
                app.ask("Remove ${who.handle}?", "They aren’t told that you removed them. You do this on Instagram’s own page.", OPEN) { app.reveal(place, "Your followers", "Find ${who.handle} in the list, then tap Remove beside the name.") }
            }
        }
    }

    @Composable
    private fun Tags(app: App) {
        val tags = app.library.followed.sorted()
        if (!app.store.sound) return Unread(app)
        if (tags.isEmpty()) return Blank("No tags yet", "Open a tag and choose Follow. Tags you follow are kept on this phone.", action = "Search") { app.seek() }
        LazyColumn(Modifier.fillMaxSize().background(colors.page), lists[sides.indexOf(Side.TAGS)], PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)) { tags(app, tags) }
    }

    private fun LazyListScope.tags(app: App, tags: List<String>) = items(tags, { it }) { tag ->
        ItemRow("#$tag", Modifier.animateItem(placementSpec = Motion.settle()).clickable { app.tag(tag) }, lead = { Sign(Icons.Hash) }) {
            Button("Following", kind = Kind.LINE, small = true) { app.changeTag(tag, follow = false, hideTag = false) }
        }
    }
}
