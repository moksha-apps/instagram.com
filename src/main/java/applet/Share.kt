package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
    private val scroll = LazyGridState()
    private val panel = Panel()
    private val words = TextFieldState()
    private val message = TextFieldState()
    private val chosen = mutableStateListOf<Entry>()
    private var asked by mutableStateOf("")
    private var failed by mutableStateOf(false)
    private var tries by mutableIntStateOf(0)
    private var used by mutableStateOf(false)

    override fun back(): Boolean = words.text.isNotEmpty().also { if (it) words.clearText() }

    override fun close(live: Live) {
        if (asked.isNotEmpty()) live.feeds.forget("$FIRST:$asked")
        // What is being sent closes the website's sheet by itself.
        if (used) live.actions.scope.launch { live.web.at(from) { live.actions.view("closeShare", "share", JSONObject()) } }
    }

    private fun choose(row: Entry) { if (chosen.none { it.key == row.key }) chosen += row else chosen.removeAll { it.key == row.key } }

    @Composable
    override fun Draw(app: App, live: Live) {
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
        Panel(app, this, panel, "Share", { Foot(app, live) }) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Search, colors.quiet, Modifier.padding(end = 10.dp), 20.dp)
                Typing(words, "Search people", Modifier.weight(1f))
                if (words.text.isNotEmpty()) Tap(Icons.Close, "Clear", size = 18.dp, tint = colors.quiet) { words.clearText() }
            }
            LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.fillMaxSize(), scroll,
                PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 128.dp + (if (panel.shift > 0f) rest else 0.dp) + WindowInsets.ime.asPaddingValues().calculateBottomPadding())) {
                items(shown, { it.key }) { row -> row.person?.let { Face(it, chosen.any { one -> one.key == row.key }) { choose(row) } } }
                val line: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                if (failed && !listing.known) item(span = line) { Blank("The people didn’t load", "You can still send the link with another app.", action = "Try again") { tries++ } }
                else if (listing.known && shown.isEmpty()) item(span = line) { Blank("Nobody found", "Try another name.") }
                else if (!listing.known && shown.isEmpty()) item(span = line) { Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { Ring() } }
            }
        }
    }

    @Composable
    private fun Face(who: Author, on: Boolean, choose: () -> Unit) =
        Column(Modifier.clip(RoundedCornerShape(12.dp)).toggleable(on, role = Role.Checkbox) { choose() }.padding(horizontal = 6.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Avatar(who.avatar, 64.dp)
                if (on) Box(Modifier.align(Alignment.BottomEnd).size(24.dp).background(colors.action, CircleShape).border(2.dp, colors.page, CircleShape), Alignment.Center) { Icon(Icons.Check, colors.onAction, size = 14.dp) }
            }
            Label(who.name.ifEmpty { who.handle }, Modifier.padding(top = 8.dp), 13, colors.strong, if (on) FontWeight.SemiBold else FontWeight.Normal, 1, TextAlign.Center)
            Label(who.handle, size = 12, color = colors.quiet, lines = 1, align = TextAlign.Center)
        }

    @Composable
    private fun Foot(app: App, live: Live) {
        val edge = colors.divider
        val keys = LocalFocusManager.current
        AnimatedContent(chosen.isNotEmpty(), Modifier.fillMaxWidth().drawBehind { drawRect(edge, size = size.copy(height = 1f)) }, transitionSpec = { fadeIn(Motion.quick()) togetherWith fadeOut(Motion.quick()) }, label = "foot") { ready ->
            if (!ready) Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
                Pill("Copy link", Modifier.weight(1f), quiet = true, height = 44.dp, wide = true) { app.copy(Site.address(item.page), "Link copied"); app.back() }
                Pill("Another app", Modifier.weight(1f), quiet = true, height = 44.dp, wide = true) { app.send(item.page) }
            } else Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.padding(end = 8.dp, bottom = 2.dp).weight(1f).clip(RoundedCornerShape(12.dp)).background(colors.field).heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 10.dp), Alignment.CenterStart) {
                    Typing(message, "Add a message", Modifier.fillMaxWidth())
                }
                Pill(if (chosen.size > 1) "Send to ${chosen.size}" else "Send", height = 44.dp) {
                    if (sending || chosen.isEmpty() || !app.fronted || app.visits.top !== this@ShareScreen) return@Pill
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
