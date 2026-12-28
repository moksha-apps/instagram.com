package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlinx.coroutines.flow.first

/** The people Instagram offers first. They stay for the next post. */
private const val FIRST = "recipients"
private const val SHOWN = 8

/** What is sent: a post, or one slide of a story. The website shares it where [page] is, and knows it by [code]. */
@Immutable
class Shared(val id: String, val code: String, val page: Place, val story: Boolean) {
    constructor(post: Post) : this(post.id, post.code, Site.post(post.code), false)
    val word get() = if (story) "story" else "post"
}

/** Sends a post or a story to people in Instagram, or its link to another app. */
@Stable
class ShareScreen(private val item: Shared, private val from: Place) : Screen {
    override val direct = true
    private var sending = false
    override val key = "share:${item.id}"
    /** A story plays on by itself, but stands still under its open sheet, so there the website stays until this is over. */
    override val place get() = if (item.story && used) from else null
    override val bare = true
    override val rises = true
    override val clear = true
    private val scroll = LazyListState()
    private val panel = Panel()
    private val words = TextFieldState()
    private val message = TextFieldState()
    private val chosen = mutableStateListOf<Entry>()
    private var asked by mutableStateOf("")
    private var failed by mutableStateOf(false)
    private var tries by mutableIntStateOf(0)
    private var used by mutableStateOf(false)
    /** Whether everyone is listed instead of the first few faces. */
    private var more by mutableStateOf(false)
    override val inner get() = more || words.text.isNotEmpty()

    override fun back(): Boolean = inner.also { words.clearText(); more = false }

    override fun close(live: Live) {
        if (asked.isNotEmpty()) live.feeds.forget("$FIRST:$asked")
        // What is being sent closes the website's sheet by itself.
        if (used) live.actions.scope.launch { live.web.at(from) { live.actions.view("closeShare", "share", JSONObject()) } }
    }

    private fun choose(row: Entry) { if (chosen.none { it.key == row.key }) chosen += row else chosen.removeAll { it.key == row.key } }

    @Composable
    override fun Draw(app: App, live: Live) {
        val owners = LocalOwners.current
        if (owners.matched) People(app, live) else Panel(app, this, panel, "Share") { Checking(owners) }
    }

    @Composable
    private fun People(app: App, live: Live) {
        val first = live.feeds.follow(FIRST)
        LaunchedEffect(live, tries) {
            failed = false
            if (first.known) return@LaunchedEffect
            used = true
            failed = !live.actions.openShare(item, from) { withTimeoutOrNull(2_000) { while (!first.known) delay(30) } != null }
        }
        LaunchedEffect(live, tries) {
            snapshotFlow { words.text.trim().toString().take(100) }.collectLatest { text ->
                if (text.isEmpty()) { asked = ""; return@collectLatest }
                failed = false
                delay(300)
                val before = asked
                asked = text
                val list = live.feeds.follow("$FIRST:$text")
                used = true
                if (!list.known) failed = !live.actions.openShare(item, from) {
                    live.actions.view("findShare", "share", JSONObject().put("query", text)) && withTimeoutOrNull(2_000) { while (!list.known) delay(30) } != null
                }
                if (before.isNotEmpty() && before != text) live.feeds.forget("$FIRST:$before")
            }
        }
        val listing = if (asked.isEmpty()) first else live.feeds.follow("$FIRST:$asked")
        // The faces found before stay until the new ones are in.
        var kept by remember { mutableStateOf<List<Entry>>(emptyList()) }
        LaunchedEffect(listing.rows, listing.known) { if (listing.known) kept = listing.rows }
        val rows = if (listing.known) listing.rows else kept
        // Someone found by a search stays in sight once the search is gone.
        val shown = if (asked.isNotEmpty()) rows else chosen.filter { one -> rows.none { it.key == one.key } } + rows
        val rest = with(LocalDensity.current) { panel.rest.toDp() }
        val picking = more || chosen.isNotEmpty() || words.text.isNotEmpty()
        Panel(app, this, panel, if (picking) "Send to" else "Share", { if (chosen.isNotEmpty()) Send(app, live) }) {
            SearchField(words, "Find people or groups", Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = (if (chosen.isEmpty()) 24.dp else 150.dp) + (if (panel.shift > 0f) rest else 0.dp) + WindowInsets.ime.asPaddingValues().calculateBottomPadding())) {
                val missing = failed && !listing.known && shown.isEmpty()
                if (picking) items(shown, { it.key }) { row -> row.person?.let { who ->
                    val on = chosen.any { it.key == row.key }
                    ItemRow(who.name.ifEmpty { who.handle }, moving(Modifier.toggleable(on, role = Role.Checkbox) { choose(row) }), who.handle, chosen = on, subLines = 1, verified = who.verified, lead = { Avatar(who.avatar, 44.dp) }) { Chosen(on, false) }
                } } else if (!missing) item("faces") { Faces(shown.take(SHOWN)) }
                if (missing) item("blank") { Blank("The people didn’t load", "You can still copy the link or use another app.", action = AGAIN, small = true) { tries++ } }
                else if (picking && shown.isEmpty()) item("blank") { if (listing.known) Blank("Nobody found", "Try another name.", small = true) else Lines(count = 4) }
                if (!picking) {
                    if (shown.size > SHOWN) item("more") { SheetRow("More people", Icons.People) { more = true } }
                    item("link") { SheetRow("Copy link", Icons.Link) { app.copy(Site.address(item.page), "Link copied"); app.back() } }
                    item("apps") { SheetRow("More apps", Icons.Forward) { app.send(item.page) } }
                }
            }
        }
    }

    /** The first people, four to a row. */
    @Composable
    private fun Faces(rows: List<Entry>) = Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 10.dp)) {
        if (rows.isEmpty()) Placeholders(Modifier) { fill -> repeat(2) { Row(Modifier.fillMaxWidth()) { repeat(4) { Column(Modifier.weight(1f).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.size(54.dp).background(fill, CircleShape)); Spacer(Modifier.padding(top = 8.dp).size(52.dp, 10.dp).background(fill, Control))
        } } } } }
        for (four in rows.chunked(4)) Row(Modifier.fillMaxWidth()) {
            for (row in four) row.person?.let { who ->
                Column(Modifier.weight(1f).clip(Control).clickable(role = Role.Button, onClickLabel = "Send to ${who.handle}") { choose(row) }.padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(who.avatar, 54.dp)
                    Label(who.name.ifEmpty { who.handle }, Modifier.padding(top = 6.dp), 12.5f, colors.strong, lines = 1, align = TextAlign.Center)
                }
            }
            repeat(4 - four.size) { Spacer(Modifier.weight(1f)) }
        }
    }

    @Composable
    private fun Send(app: App, live: Live) {
        val keys = LocalFocusManager.current
        Foot {
            WriteField(message, "Add a message", Modifier.fillMaxWidth())
            Button(if (chosen.size > 1) "Send separately" else "Send", Modifier.fillMaxWidth().padding(top = 10.dp), wide = true) {
                if (sending || chosen.isEmpty() || !app.fronted || app.visits.top !== this@ShareScreen) return@Button
                sending = true
                keys.clearFocus()
                used = false
                live.actions.share(item, from, chosen.toList(), message.text.trim().toString())
                words.clearText()
                app.back()
            }
        }
    }
}

/** Runs [work] with Instagram's own share sheet open for [item]. It opens where that is shown, or else on its own page. */
suspend fun Actions.openShare(item: Shared, from: Place, work: suspend () -> Boolean): Boolean {
    for (place in listOf(from, item.page).distinct()) {
        val done = web.at(place) {
            if (find("share", item.code) == 0) null
            else view("openShare", "share", JSONObject().put("code", item.code)) && work()
        }
        if (done != null) return done
    }
    return false
}

/** Someone to send to, and whether the post or story itself still has to go. */
private class Rest(val row: Entry, val words: String)

internal enum class Delivery { COMPLETE, FAILED, POST_ONLY, TEXT_ONLY, CHECK_CHAT }

/** A single press may send two messages. Missing evidence is never a reason to resend either. */
internal fun delivery(result: Outcome, withText: Boolean, post: Boolean?, text: Boolean?): Delivery = when {
    result == Outcome.DONE -> Delivery.COMPLETE
    !withText -> if (result == Outcome.FAILED) Delivery.FAILED else Delivery.CHECK_CHAT
    post == null || text == null -> Delivery.CHECK_CHAT
    post && text -> Delivery.COMPLETE
    post -> Delivery.POST_ONLY
    result != Outcome.FAILED -> Delivery.CHECK_CHAT
    text -> Delivery.TEXT_ONLY
    else -> Delivery.FAILED
}

/** Sends [item] to each of [people] on its own, so one that fails leaves the others alone. */
fun Actions.share(item: Shared, from: Place, people: List<Entry>, words: String) = share(item, from, people.map { Rest(it, words) })

private fun Actions.share(item: Shared, from: Place, people: List<Rest>) {
    val names = { some: List<Entry> -> some.first().person!!.let { it.name.ifEmpty { it.handle } } + if (some.size > 1) " and ${some.size - 1} more" else "" }
    tell("Sending…", null) {}
    scope.launch {
        val failed = mutableListOf<Rest>()
        val unsure = mutableListOf<Entry>()
        // The post and the words are two messages, and Instagram may take one and refuse the other.
        val wordless = mutableListOf<Entry>()
        val postless = mutableListOf<Entry>()
        for (one in people) {
            val row = one.row
            val who = row.person ?: continue
            var result = Outcome.FAILED
            val told = feeds.info("shared")
            // The website says this again with how each part went, so that an earlier answer is never taken for this one.
            val ask = java.util.UUID.randomUUID().toString()
            var begun = false
            openShare(item, from) {
                view("findShare", "share", JSONObject().put("query", who.handle).put("handle", who.handle)) && run {
                    begun = true
                    result = submit("share", "sent ${item.id} ${who.id}", JSONObject().put("ask", ask).put("id", who.id).put("fbid", row.data.optString("fbid")).put("handle", who.handle).put("code", item.code).put("text", one.words))
                    true
                }
            }
            if (result == Outcome.DONE) continue
            val both = one.words.isNotEmpty() && begun
            val parts = if (!both) null else withTimeoutOrNull(2_000) { snapshotFlow { told.value }.first { it != null && it.optString("ask") == ask && it.has("post") && it.has("words") } }
            when (delivery(result, both, parts?.opt("post") as? Boolean, parts?.opt("words") as? Boolean)) {
                Delivery.COMPLETE -> Unit
                Delivery.CHECK_CHAT -> unsure += row
                Delivery.POST_ONLY -> wordless += row
                Delivery.TEXT_ONLY -> { postless += row; failed += Rest(row, "") }
                Delivery.FAILED -> failed += one
            }
        }
        val nothing = failed.map { it.row } - postless.toSet()
        if (failed.isNotEmpty()) web.at(from) { view("closeShare", "share", JSONObject()) }
        val news = listOfNotNull(
            nothing.ifEmpty { null }?.let { "Couldn’t send to ${names(it)}." },
            postless.ifEmpty { null }?.let { "Only your message reached ${names(it)}, not the ${item.word}." },
            wordless.ifEmpty { null }?.let { "The ${item.word} reached ${names(it)}, but your message didn’t." },
            unsure.ifEmpty { null }?.let { "Not confirmed for ${names(it)}. Look at the chat before you send it again." })
        when {
            news.isEmpty() -> tell("Sent to ${names(people.map { it.row })}", null) {}
            failed.isNotEmpty() -> tell(news.joinToString(" "), "Try again") { share(item, from, failed) }
            else -> tell(news.joinToString(" "), null) {}
        }
    }
}
