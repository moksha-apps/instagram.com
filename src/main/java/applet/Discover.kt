package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** How tall a picture is in a grid that mixes photos and reels. */
internal const val TILE = .84f

/** What Instagram proposes for [words]: people, tags and places. False when it did not answer. */
internal suspend fun Live.propose(words: String): Boolean {
    val list = feeds.follow("search:$words")
    if (list.known) return true
    val came = web.at(Site.typing) { actions.view("search", "more search:$words", JSONObject().put("query", words)) } == true
    if (came) withTimeoutOrNull(4_000) { snapshotFlow { list.known }.first { it } }
    return list.known
}

/** Pictures to look around in, with the search on top. Typing turns the same page into the search. Given [seed], it is the search alone, with those words in it. */
@Stable
class DiscoverScreen(private val seed: String? = null) : Screen {
    override val key = if (seed == null) "discover" else "search"
    private val scroll = LazyListState()
    private val words = TextFieldState(seed.orEmpty())
    private var typing by mutableStateOf(seed != null)
    override val place get() = if (typing) Site.typing else Site.explore
    override val inner get() = seed == null && typing

    override fun back(): Boolean = inner.also { if (it) { typing = false; words.clearText() } }
    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight + 4.dp
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val padding = PaddingValues(top = top, bottom = bottom)
        Box(Modifier.fillMaxSize()) {
            // The pictures stay below the search, so leaving it shows them where they were.
            if (seed == null) Box(if (typing) Modifier.clearAndSetSemantics { } else Modifier) {
                val listing = live.feeds.follow(Site.explore.list)
                val pull = rememberPull(listing) { live.actions.refresh(listing, Site.explore) }
                Pulled(pull, top) {
                    Stated(live, listing, Site.explore, Modifier.padding(padding), "Nothing to show yet" to "Follow a few accounts, then come back.", { Tiles(ratio = TILE) },
                        broken = "Explore didn’t load" to "Search still works.") {
                        Mosaic(app, live, listing, scroll, Site.explore, padding, "Explore", TILE, films = true)
                    }
                }
            }
            AnimatedVisibility(typing, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
                Box(Modifier.fillMaxSize().background(colors.page).padding(top = top).imePadding()) { Found(app, live, bottom) }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { Field(app) }
        }
    }

    /** The field makes room for the arrow and takes the keyboard. It stays where it was. */
    @Composable
    private fun Field(app: App) {
        val focus = remember { FocusRequester() }
        val keys = LocalFocusManager.current
        val side by animateDpAsState(if (typing) 4.dp else 16.dp, Motion.quick(), label = "side")
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight + 4.dp).padding(start = side, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(typing, enter = fadeIn(Motion.quick()) + expandHorizontally(Motion.quick()), exit = fadeOut(Motion.quick()) + shrinkHorizontally(Motion.quick())) {
                Tap(Icons.Back, "Close search") { keys.clearFocus(); app.back() }
            }
            if (!typing) return@Row SearchLink("Search", Modifier.weight(1f)) { typing = true }
            LaunchedEffect(Unit) { focus.requestFocus() }
            SearchField(words, "People, places, sounds or words", Modifier.weight(1f), focus) {
                val text = words.text.trim().toString()
                if (text.isNotEmpty()) { keys.clearFocus(); app.search(text) }
            }
        }
    }

    @Composable
    private fun Found(app: App, live: Live, bottom: Dp) {
        val text by remember { derivedStateOf { words.text.trim().toString().take(200) } }
        // The last answer stays while the next one is on its way, so the list does not blink at every letter.
        var shown by remember { mutableStateOf<Listing?>(null) }
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        LaunchedEffect(live) {
            var before = ""
            snapshotFlow { text to again }.collectLatest { (now) ->
                failed = false
                if (now.isEmpty()) { shown = null; return@collectLatest }
                delay(250)
                if (live.propose(now)) {
                    shown = live.feeds.follow("search:$now")
                    if (before.isNotEmpty() && before != now) live.feeds.forget("search:$before")
                    before = now
                } else failed = true
            }
        }
        val recent = live.feeds.follow(Site.typing.list)
        val gone = remember { mutableStateMapOf<String, Boolean>() }
        val scroll = remember { LazyListState() }
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = bottom)) {
            if (text.isEmpty()) {
                val people = recent.rows.filter { it.key !in gone && it.person != null }
                val before = app.library.searched
                if (people.isNotEmpty() || before.isNotEmpty()) item("recent") { Heading("Recent", moving(), "Clear all") { clear(app, live, people, gone) } }
                items(before, { "words $it" }) { one ->
                    Plain(if (tagName(one) != null) Icons.Hash else Icons.Clock, one.removePrefix("#"), "", moving(), plain = tagName(one) == null, end = {
                        Tap(Icons.Close, "Remove $one", tint = colors.quiet) { app.library.unlook(one) }
                    }) { app.search(one) }
                }
                items(people, { it.key }) { row -> row.person?.let { who -> Box(moving()) {
                    PersonRow(app, live, who, if (live.feeds.bond(who).following) "Following" else "") { Tap(Icons.Close, "Remove ${who.handle}", tint = colors.quiet) { live.actions.forgetRecent(who) { gone[row.key] = true } } }
                } } }
                if (!recent.known) item("bones") { Lines(count = 5, face = 46.dp) }
                else if (people.isEmpty() && before.isEmpty()) item("none") { Blank("Nothing searched yet", "Look for people, places, sounds or a few words.", small = true) }
                return@LazyColumn
            }
            item("words") { Plain(Icons.Search, text, "", plain = true, end = {}) { app.search(text) } }
            // What was searched for before and starts the same way. The arrow puts it in the field to go on from.
            items(app.library.searched.filter { it.startsWith(text, true) && !it.equals(text, true) }.take(3), { "words $it" }) { one ->
                Plain(Icons.Clock, one, "", moving(), true, { Tap(Icons.ArrowUp, "Use $one", tint = colors.quiet) { words.setTextAndPlaceCursorAtEnd(one) } }) { app.search(one) }
            }
            items(shown?.rows.orEmpty(), { it.key }) { row -> Proposed(app, live, row, moving()) }
            if (failed) item("failed") { Blank("Search didn’t answer", "Check the connection, then try again.", action = AGAIN, small = true) { again++ } }
            else if (shown == null) item("bones") { Lines(count = 6, face = 46.dp) }
        }
    }

    private fun clear(app: App, live: Live, people: List<Entry>, gone: MutableMap<String, Boolean>) =
        app.ask("Clear all recent searches?", "You won’t be able to get this list back.", "Clear all", "Not now") {
            app.library.unlook()
            // Each person is taken off by itself, as Instagram does. One that stays is still listed.
            for (row in people) row.person?.let { who -> live.actions.forgetRecent(who) { gone[row.key] = true } }
        }
}

/** Someone, a tag or a place that Instagram proposes. */
@Composable
internal fun Proposed(app: App, live: Live, row: Entry, modifier: Modifier = Modifier, follow: Boolean = false) {
    val name = row.data.optString("name")
    when (row.kind) {
        "person" -> row.person?.let { who -> Box(modifier) { if (follow) PersonRow(app, live, who) else PersonRow(app, live, who) { } } }
        "hashtag" -> row.data.optLong("posts").let { posts -> Plain(Icons.Hash, name, if (posts > 0) short(posts) + " posts" else "", modifier) { app.library.looked("#$name"); app.tag(name, posts) } }
        "place" -> Plain(Icons.Location, name, row.data.optString("note"), modifier) { app.location(row.data.optString("id"), name) }
    }
}

/** A line of the search that is not a person. A [plain] one stands without the square around its sign. */
@Composable
private fun Plain(glyph: Glyph, title: String, under: String, modifier: Modifier = Modifier, plain: Boolean = false, end: @Composable RowScope.() -> Unit = {}, action: () -> Unit) =
    ItemRow(title, modifier.clickable(role = Role.Button, onClick = action), under, lead = {
        if (plain) Box(Modifier.size(46.dp, 38.dp), Alignment.Center) { Icon(glyph, colors.quiet, size = 22.dp) } else Sign(glyph)
    }, end = end)

/** Takes a name off the recent searches. */
fun Actions.forgetRecent(who: Author, gone: () -> Unit) {
    scope.launch {
        val result = write("forgetRecent", "recent ${who.id}", JSONObject().put("id", who.id).put("handle", who.handle), Site.typing)
        if (result == Outcome.DONE) gone() else tell("Couldn’t remove ${who.handle}", null) {}
    }
}
