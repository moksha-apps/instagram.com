package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Pictures to look around in, with the search on top. Typing turns the same page into the search. */
@Stable
class DiscoverScreen : Screen {
    override val key = "discover"
    private val scroll = LazyListState()
    private val words = TextFieldState()
    private var typing by mutableStateOf(false)
    override val place get() = if (typing) Site.typing else Site.explore

    override fun back(): Boolean = typing.also { typing = false; words.clearText() }
    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(Site.explore.list)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight + 4.dp
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val padding = PaddingValues(top = top, bottom = bottom)
        val pull = rememberPull(listing) { live.actions.refresh(listing, Site.explore) }
        Box(Modifier.fillMaxSize()) {
            // The pictures stay below the search, so leaving it shows them where they were.
            Box(if (typing) Modifier.clearAndSetSemantics { } else Modifier) {
                Pulled(pull, top) {
                    Stated(live, listing, Site.explore, Modifier.padding(padding), "Nothing to show yet" to "Follow a few accounts, then come back.", { Tiles() }) {
                        Mosaic(app, live, listing, scroll, Site.explore, padding, "Discover", films = true)
                    }
                }
            }
            if (typing) Box(Modifier.fillMaxSize().background(colors.page).padding(top = top).imePadding()) { Found(app, live, bottom) }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { Field(app) }
        }
    }

    @Composable
    private fun Field(app: App) {
        val focus = remember { FocusRequester() }
        val keys = LocalFocusManager.current
        Row(Modifier.fillMaxWidth().height(BarHeight + 4.dp).padding(start = if (typing) 4.dp else 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (typing) Tap(Icons.Back, "Close search") { keys.clearFocus(); app.back() }
            Row(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.field)
                .then(if (typing) Modifier else Modifier.clickable(role = Role.Button) { typing = true }).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!typing) { Icon(Icons.Search, colors.quiet, Modifier.padding(end = 10.dp), 20.dp); Label("Search", size = 16, color = colors.quiet); return@Row }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Typing(words, "Search people, tags and places", Modifier.weight(1f), action = ImeAction.Search, focus = focus) {
                    val text = words.text.trim().toString()
                    if (text.isNotEmpty()) { keys.clearFocus(); app.search(text) }
                }
                if (words.text.isNotEmpty()) Tap(Icons.Close, "Clear", size = 18.dp, tint = colors.quiet) { words.clearText() }
            }
        }
    }

    @Composable
    private fun Found(app: App, live: Live, bottom: androidx.compose.ui.unit.Dp) {
        var asked by remember { mutableStateOf("") }
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        LaunchedEffect(live) {
            snapshotFlow { words.text.trim().toString().take(200) to again }.collectLatest { (text) ->
                failed = false
                val before = asked
                asked = text
                if (before.isNotEmpty() && before != text) live.feeds.forget("search:$before")
                if (text.isEmpty()) return@collectLatest
                delay(250)
                val list = live.feeds.follow("search:$text")
                if (list.known) return@collectLatest
                val came = live.web.at(Site.typing) { live.actions.view("search", "more search:$text", JSONObject().put("query", text)) } == true
                if (came) withTimeoutOrNull(4_000) { snapshotFlow { list.known }.first { it } }
                failed = !list.known
            }
        }
        val recent = live.feeds.follow(Site.typing.list)
        val shown = if (asked.isEmpty()) recent else live.feeds.follow("search:$asked")
        DisposableEffect(live) {
            onDispose { if (asked.isNotEmpty()) live.feeds.forget("search:$asked") }
        }
        var kind by remember { mutableStateOf("") }
        val rows = if (shown.known && asked == words.text.trim().toString().take(200)) shown.rows else emptyList()
        val gone = remember { mutableStateMapOf<String, Boolean>() }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
            if (asked.isEmpty() && words.text.isNotBlank()) return@LazyColumn
            if (asked.isEmpty()) {
                item("local") { SheetRow("Places and tags", Icons.Bookmark) { app.show { LibrarySheet(app) } } }
                val left = recent.rows.filter { it.key !in gone }
                if (left.isNotEmpty()) item { Label("Recent", Modifier.padding(horizontal = 16.dp, vertical = 12.dp).semantics { heading() }, 17, colors.strong, FontWeight.Bold) }
                items(left, { it.key }) { row -> row.person?.let { who ->
                    PersonRow(app, live, who, "") { Tap(Icons.Close, "Remove ${who.handle}", size = 18.dp, tint = colors.quiet) { live.actions.forgetRecent(who) { gone[row.key] = true } } }
                } }
                if (recent.known && left.isEmpty()) item { Blank("Search Instagram", "Find people, tags and places.") }
                else if (!recent.known) item { Lines(count = 6, face = 48.dp) }
                return@LazyColumn
            }
            item("words") { Plain(Icons.Search, "Search for “$asked”", "") { app.search(asked) } }
            item("types") {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
                    for ((key, name) in listOf("" to "Top", "person" to "Accounts", "hashtag" to "Tags", "place" to "Places"))
                        Pill(name, quiet = kind != key) { kind = key }
                }
            }
            val matches = if (kind.isEmpty()) rows else rows.filter { it.kind == kind }
            if (shown.known && matches.isEmpty()) item("empty") { Blank("No matching suggestions", "Try another search or filter.") }
            items(matches, { it.key }) { row -> when (row.kind) {
                "person" -> row.person?.let { PersonRow(app, live, it) { } }
                "hashtag" -> Plain(null, "#" + row.data.optString("name"), short(row.data.optLong("posts")) + " posts") { app.search("#" + row.data.optString("name")) }
                "place" -> Plain(Icons.Location, row.data.optString("name"), row.data.optString("note")) { app.location(row.data.optString("id"), row.data.optString("name")) }
            } }
            if (failed && !shown.known) item { Blank("Search didn’t answer", "Check the connection, then try again.", action = "Retry") { again++ } }
            else if (!shown.known && rows.isEmpty()) item { Lines(count = 6, face = 48.dp) }
        }
    }

    @Composable
    private fun Plain(glyph: Glyph?, title: String, under: String, action: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action).heightIn(min = 64.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(colors.field, CircleShape), Alignment.Center) { if (glyph != null) Icon(glyph, colors.strong, size = 22.dp) else Label("#", size = 22, color = colors.strong, weight = FontWeight.Medium) }
        Column(Modifier.padding(start = 12.dp)) {
            Label(title, size = 16, color = colors.strong, weight = FontWeight.Medium, lines = 1)
            if (under.isNotEmpty()) Label(under, size = 13, color = colors.quiet, lines = 1)
        }
    }
}

/** Takes a name off the recent searches. */
fun Actions.forgetRecent(who: Author, gone: () -> Unit) {
    scope.launch {
        val result = write("forgetRecent", "recent ${who.id}", JSONObject().put("id", who.id).put("handle", who.handle), Site.typing)
        if (result == Outcome.DONE) gone() else tell("Couldn’t remove ${who.handle}", null) {}
    }
}

private enum class ResultKind(val label: String) { TOP("Top"), REELS("Reels"), AUDIO("Audio") }

/** The posts for some words or a tag. */
@Stable
class ResultsScreen(private val words: String) : Screen {
    override val place = Site.search(words)
    override val key = place.list
    private var kind by mutableStateOf(ResultKind.TOP)
    private val lists = ResultKind.entries.associateWith { LazyListState() }
    private val scroll get() = lists.getValue(kind)

    override suspend fun top(app: App) = glide(scroll)
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val padding = PaddingValues(top = top, bottom = bottom)
        Box(Modifier.fillMaxSize()) {
            Stated(live, listing, place, Modifier.padding(padding), "Nothing found" to "Try other words.", { Tiles(ratio = .8f) }) {
                val inset = PaddingValues(top = top + 52.dp, bottom = bottom)
                if (kind == ResultKind.AUDIO) {
                    val tracks = remember(listing.rows) {
                        listing.rows.mapNotNull { it.post?.sound }.filter { Site.hasSound(it.id) }.distinctBy { it.id }
                    }
                    LazyColumn(Modifier.fillMaxSize(), scroll, inset) {
                        if (tracks.isEmpty()) item { Label("No audio in the loaded posts.", Modifier.padding(16.dp), 15, colors.quiet) }
                        items(tracks, { it.id }) { track ->
                            SheetRow(listOf(track.title.ifBlank { "Original audio" }, track.by).filter(String::isNotBlank).joinToString(" · "), Icons.SoundOn) { app.sound(track) }
                        }
                        loadMatches(live, listing, place)
                    }
                } else Mosaic(app, live, listing, scroll, place, inset, words, .8f, films = true, reelsOnly = kind == ResultKind.REELS)
            }
            Column(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) {
                TopBar(app, words) {
                    tagName(words)?.let { tag ->
                        Tap(Icons.Dots, "Tag options") { app.show { TagOptions(app, tag) } }
                    }
                }
                Row(Modifier.height(52.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (type in ResultKind.entries) Pill(type.label, quiet = kind != type) { kind = type }
                }
            }
        }
    }
}
