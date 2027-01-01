package applet

import android.os.SystemClock
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.sdk.reconcileLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** How tall a picture is in a grid that mixes photos and reels. */
internal const val TILE = .84f

/** What Instagram proposes for [words]: people, tags and places. False when it did not answer. */
internal suspend fun Live.propose(words: String, current: () -> Boolean = { true }): Boolean {
    val list = feeds.follow("search:$words")
    if (list.known && list.problem.isEmpty()) return true
    list.known = false
    list.problem = ""
    val came = web.at(Site.typing, current) { actions.view("search", "more search:$words", JSONObject().put("query", words), current = current) } == true
    if (came) withTimeoutOrNull(4_000) { snapshotFlow { list.known || list.problem.isNotEmpty() }.first { it } }
    return list.known && list.problem.isEmpty()
}

/** Pictures to look around in, with the search on top. Typing turns the same page into the search. Given [seed], it is the search alone, with those words in it. */
@Stable
class DiscoverScreen(private val seed: String? = null) : Screen {
    override val key = if (seed == null) "discover" else "search"
    private data class Suggestion(val proof: Long, val until: Long, val listing: Listing)
    private val scroll = postList()
    private val words = TextFieldState(seed.orEmpty())
    private var typing by mutableStateOf(seed != null)
    /** How often the search was opened here. */
    private var visit by mutableIntStateOf(0)
    private var opened = 0L
    private var recentRequested by mutableStateOf(false)
    private var suggestionsRequested by mutableStateOf(false)
    override val place get() = when {
        !typing -> Site.explore
        seed != null || recentRequested || suggestionsRequested -> Site.typing
        else -> null
    }
    override val inner get() = seed == null && typing

    override fun back(): Boolean = inner.also { if (it) { typing = false; words.clearText() } }
    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        Headed({ Field(app) }) { above ->
            val padding = above.space(bottom)
            // The pictures stay below the search, so leaving it shows them where they were.
            if (seed == null) Box(Modifier.off(guard = false) { typing }) {
                val listing = live.feeds.follow(Site.explore.list)
                LaunchedEffect(listing, listing.rows.isNotEmpty(), LocalFront.current) {
                    val start = app.discoverStarted
                    if (start != 0L && listing.rows.isNotEmpty() && !typing && app.visits.top === this@DiscoverScreen) {
                        withFrameNanos { }
                        if (app.discoverStarted == start && app.visits.top === this@DiscoverScreen) {
                            Journey.mark("gridFrame", start)
                            app.discoverStarted = 0L
                        }
                    }
                }
                val pull = rememberPull(listing) { live.actions.refresh(listing, Site.explore) }
                Pulled(pull, above) {
                    Stated(live, listing, Site.explore, Modifier.padding(padding), "Nothing to show yet" to "Follow a few accounts, then come back.", { Tiles(ratio = TILE) },
                        broken = "Explore didn’t load" to "Search still works.") {
                        Mosaic(app, live, listing, scroll, Site.explore, padding, "Explore", TILE, films = true)
                    }
                }
            }
            AnimatedVisibility(typing, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
                Box(Modifier.fillMaxSize().off { !typing }.background(colors.page).padding(above.space()).imePadding()) { Found(app, live, bottom) }
            }
        }
    }

    /** The field makes room for the arrow and takes the keyboard. It stays where it was. */
    @Composable
    private fun Field(app: App) {
        val keys = LocalFocusManager.current
        val side = animateDpAsState(if (typing) 4.dp else 16.dp, Motion.quick(), label = "side")
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight + 4.dp).layout { row, room ->
            // Read while placing, so the field is not built again on every frame.
            val start = side.value.roundToPx()
            val placed = row.measure(room.offset(horizontal = -start))
            layout(room.constrainWidth(placed.width + start), placed.height) { placed.placeRelative(start, 0) }
        }.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(typing, enter = fadeIn(Motion.quick()) + expandHorizontally(Motion.quick()), exit = fadeOut(Motion.quick()) + shrinkHorizontally(Motion.quick())) {
                Box(Modifier.off { !typing }) { Tap(Icons.Back, "Close search") { keys.clearFocus(); app.back() } }
            }
            if (!typing) return@Row SearchLink("Search", Modifier.weight(1f)) {
                opened = SystemClock.elapsedRealtime()
                Journey.mark("open")
                recentRequested = false
                suggestionsRequested = false
                visit++
                typing = true
            }
            Begin(words, visit = visit)
            SearchField(words, "People, places, sounds or words", Modifier.weight(1f).onFocusChanged {
                if (it.hasFocus && opened != 0L) {
                    Journey.mark("focus", opened)
                    opened = 0L
                }
            }) {
                val text = words.text.trim().toString()
                if (text.isNotEmpty()) { keys.clearFocus(); app.search(text) }
            }
        }
    }

    @Composable
    private fun Found(app: App, live: Live, bottom: Dp) {
        val text by remember { derivedStateOf { words.text.trim().toString().take(200) } }
        // Only an answer for the current words may supply suggestions.
        // Keep detached answers, never their browser subscriptions. A proof
        // change, retry or leaving the editor prevents reuse.
        val recentAnswers = remember(live, visit) { LinkedHashMap<String, Suggestion>() }
        var shown by remember(live) { mutableStateOf<Listing?>(null) }
        var answered by remember { mutableStateOf("") }
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        // Stop watching abandoned queries even if their read never published.
        // Results and the place picker can still hold the same query.
        val key = "search:$text"
        DisposableEffect(live, key) {
            live.feeds.hold(key, this@DiscoverScreen)
            onDispose { live.feeds.release(key, this@DiscoverScreen) }
        }
        var renderStart by remember { mutableLongStateOf(0L) }
        LaunchedEffect(renderStart) {
            val at = renderStart
            if (at != 0L) {
                withFrameNanos { }
                if (text == answered) Journey.mark("nextFrame", at)
            }
        }
        // Keep this collector through a temporary proof check. No private result
        // is published or command dispatched without current ownership.
        val front = app.shown && app.resumed && !app.away && typing && app.visits.top === this
        LaunchedEffect(live, front, visit, live.account.self?.id, app.accounts.switching) {
            if (!front) return@LaunchedEffect
            val owner = live.account.self?.id ?: return@LaunchedEffect
            var started = 0L
            var reused = false
            var lastAttempt = again
            snapshotFlow { text to again }.onEach { (now, attempt) ->
                started = SystemClock.elapsedRealtime()
                failed = false
                if (lastAttempt != attempt) recentAnswers.remove(now)
                lastAttempt = attempt
                val cached = recentAnswers[now]?.takeIf {
                    started < it.until && !live.account.covered && it.proof == live.account.proof.value &&
                        live.account.self?.id == owner && !app.accounts.switching
                }
                reused = cached != null
                if (now.isNotEmpty()) Journey.mark("edit")
                if (cached != null) {
                    shown = cached.listing
                    answered = now
                    renderStart = started
                    Journey.mark("reused", started)
                } else {
                    shown = null
                    answered = ""
                }
            }.reconcileLatest(
                quietMs = 220,
                wanted = { (now, attempt) ->
                    !reused && now.isNotEmpty() && text == now && attempt == again && typing &&
                        !app.accounts.switching && app.live === live && live.account.self?.id == owner &&
                        app.visits.top === this@DiscoverScreen
                },
                read = { (now), current ->
                    val listing = live.feeds.follow("search:$now")
                    val cached = listing.known && listing.problem.isEmpty()
                    if (!cached) {
                        suggestionsRequested = true
                        val ready = withTimeoutOrNull(12_000) {
                            snapshotFlow { live.web.prepared == Site.typing && live.web.showing(Site.typing) && !live.account.covered }.first { it }
                        }
                        if (ready != true || !current() || !live.propose(now, current)) null
                        else listing to false
                    } else listing to true
                },
                failed = { _, _ ->
                    Journey.mark("failed", started)
                    shown = null
                    answered = ""
                    failed = true
                },
                publish = { (now), answer ->
                    if (live.account.covered || live.account.proof.value == 0L) {
                        failed = true
                    } else if (answer != null) {
                        val listing = answer.first
                        if (listing.rows.size in 1..50 && !listing.stale && listing.problem.isEmpty()) {
                            if (recentAnswers.size >= 4) recentAnswers.remove(recentAnswers.keys.first())
                            val copy = Listing(listing.key).also { it.rows = listing.rows.toList(); it.known = true }
                            recentAnswers[now] = Suggestion(live.account.proof.value, SystemClock.elapsedRealtime() + 30_000, copy)
                        }
                        shown = listing
                        answered = now
                        renderStart = started
                        Journey.mark(if (answer.second) "cached" else if (answer.first.rows.isEmpty()) "empty" else "rows", started)
                    } else {
                        Journey.mark("failed", started)
                        shown = null
                        answered = ""
                        failed = true
                    }
                }
            )
        }
        val recent = live.feeds.follow(Site.typing.list)
        val local = place == null
        val late = if (local) remember { mutableStateOf(false) } else late(recent)
        val scroll = remember { LazyListState() }
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = bottom)) {
            if (text.isEmpty()) {
                val people = recent.rows.filter { it.person != null }
                val before = app.library.searched
                if (people.isNotEmpty() || before.isNotEmpty()) item("recent") { Heading("Recent", moving(), "Clear all") { clear(app, live, people.isNotEmpty()) } }
                items(people, { it.key }, { "person" }) { row -> row.person?.let { who -> Box(moving()) {
                    PersonRow(app, live, who, if (live.feeds.bond(who).following) "Following" else "") { Tap(Icons.Close, "Remove ${who.handle}", tint = colors.quiet) { app.forgetRecent(live, "Remove ${who.handle} here, then close to come back.") } }
                } } }
                items(before, { "words $it" }) { one ->
                    val tag = tagName(one)
                    val count = tag?.let(app.library::postsFor) ?: 0L
                    Plain(if (tag != null) Icons.Hash else Icons.Clock, one, postCount(count), moving(), plain = tag == null, end = {
                        Tap(Icons.Close, "Remove $one", tint = colors.quiet) { app.library.unlook(one) }
                    }) { app.search(one) }
                }
                if (local && people.isEmpty()) item("load-recent") {
                    Plain(Icons.Clock, "Load recent people", "From Instagram") { recentRequested = true }
                }
                else if (people.isEmpty() && (late.value || recent.problem.isNotEmpty())) item("late") { Blank("Recent searches didn’t load", "You can still search.", action = AGAIN, small = true) {
                    late.value = false; recent.problem = ""; recent.known = false
                    live.actions.scope.launch { live.actions.again(Site.typing) }
                } }
                else if (!recent.known) item("bones") { Lines(count = 5, face = 46.dp) }
                else if (people.isEmpty() && before.isEmpty()) item("none") { Blank("Nothing searched yet", "Look for people, places, sounds or a few words.", small = true) }
                return@LazyColumn
            }
            item("words") { Plain(Icons.Search, text, "", plain = true, end = {}) { app.search(text) } }
            val corrected = correction(text, app.library.searched)?.takeUnless { it.startsWith(text, true) }
            if (corrected != null) item("correction") {
                Plain(Icons.Search, corrected, "Did you mean", moving(), true, {
                    Tap(Icons.ArrowUp, "Use $corrected", tint = colors.quiet) { words.setTextAndPlaceCursorAtEnd(corrected) }
                }) { app.search(corrected) }
            }
            // What was searched for before and starts the same way. The arrow puts it in the field to go on from.
            items(app.library.searched.filter { it.startsWith(text, true) && !it.equals(text, true) }.take(3), { "words $it" }) { one ->
                Plain(Icons.Clock, one, "", moving(), true, { Tap(Icons.ArrowUp, "Use $one", tint = colors.quiet) { words.setTextAndPlaceCursorAtEnd(one) } }) { app.search(one) }
            }
            val found = if (text == answered) shown?.rows.orEmpty() else emptyList()
            items(found, { it.key }, { it.kind }) { row -> Proposed(app, live, row, moving()) }
            if (text == answered && found.isEmpty() && !failed) item("none") { Note("No results for these words.") }
            if (failed) item("failed") { Blank("Search didn’t answer", "Check the connection, then try again.", action = AGAIN, small = true) { again++ } }
            else if (found.isEmpty() && text != answered) item("bones") { Lines(count = 6, face = 46.dp) }
        }
    }

    private fun clear(app: App, live: Live, people: Boolean) =
        app.ask("Clear all recent searches?", "You won’t be able to get this list back. Words you searched for are cleared on this phone." + if (people) " People are cleared on Instagram’s own page, which opens next." else "", "Clear all", "Not now") {
            app.library.unlook()
            if (people) app.forgetRecent(live)
        }
}

/** Someone, a tag or a place that Instagram proposes. */
@Composable
internal fun Proposed(app: App, live: Live, row: Entry, modifier: Modifier = Modifier, follow: Boolean = false) {
    val name = row.data.optString("name")
    when (row.kind) {
        "person" -> row.person?.let { who ->
            val count = row.data.optLong("followers", -1L)
            val note = when {
                count < 0 || who.note.contains("follower", true) -> who.note
                else -> listOf(if (count == 1L) "1 follower" else "${short(count)} followers", who.note)
                    .filter(String::isNotBlank).joinToString(" · ")
            }
            Box(modifier) { if (follow) PersonRow(app, live, who, note) else PersonRow(app, live, who, note) { } }
        }
        "hashtag" -> row.data.optLong("posts").let { posts -> Plain(Icons.Hash, "#$name", postCount(posts), modifier) { app.library.looked("#$name", posts); app.tag(name, posts) } }
        "place" -> Plain(Icons.Location, name, row.data.optString("note"), modifier) { app.location(row.data.optString("id"), name) }
    }
}

private fun postCount(posts: Long) = when {
    posts == 1L -> "1 post"
    posts > 1L -> "${short(posts)} posts"
    else -> ""
}

/** Offer one recent phrase with a single typo, including an adjacent swap. Never submit it automatically. */
internal fun correction(words: String, recent: List<String>): String? {
    val query = words.lowercase()
    if (query.length !in 4..200) return null
    return recent.firstOrNull { phrase ->
        val candidate = phrase.lowercase()
        if (candidate == query || kotlin.math.abs(candidate.length - query.length) > 1) return@firstOrNull false
        val at = query.commonPrefixWith(candidate).length
        when {
            candidate.length > query.length -> candidate.removeRange(at, at + 1) == query
            candidate.length < query.length -> query.removeRange(at, at + 1) == candidate
            query.regionMatches(at + 1, candidate, at + 1, query.length - at - 1) -> true
            else -> at + 1 < query.length && query[at] == candidate[at + 1] && query[at + 1] == candidate[at] &&
                query.regionMatches(at + 2, candidate, at + 2, query.length - at - 2)
        }
    }
}

/** A line of the search that is not a person. A [plain] one stands without the square around its sign. */
@Composable
private fun Plain(glyph: Glyph, title: String, under: String, modifier: Modifier = Modifier, plain: Boolean = false, end: @Composable RowScope.() -> Unit = {}, action: () -> Unit) =
    ItemRow(title, modifier.clickable(role = Role.Button, onClick = action), under, lead = {
        if (plain) Box(Modifier.size(46.dp, 38.dp), Alignment.Center) { Icon(glyph, colors.quiet, size = 22.dp) } else Sign(glyph)
    }, end = end)

/** People searched for are kept by Instagram, so they are taken off there. */
private fun App.forgetRecent(live: Live, hint: String = Effect.RECENT.hint) =
    finish(Effect.RECENT, Site.typing, hint = hint) { live.actions.renew(live.feeds.follow(Site.typing.list), Site.typing) }
