package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** The people Instagram offers first when a message is written. */
private const val FIRST = "recipients"
private const val SHOWN = 8

/** What is sent: a post, or one slide of a story. The website shares it where [page] is, and knows it by [code]. */
@Immutable
class Shared(val id: String, val code: String, val page: Place, val story: Boolean) {
    constructor(post: Post) : this(post.id, post.code, Site.post(post.code), false)
    val word get() = if (story) "story" else "post"
}

/**
 * Prepares a post or a story for someone, or gives its link to anything else. Who gets it and the words with it are chosen here,
 * and sent on Instagram's own page, where the same people are chosen again.
 */
@Stable
class ShareScreen(private val item: Shared, override val grant: Grant? = null) : Screen {
    /** The link needs nobody's chats, so Instagram's page for a new message opens only once the reader goes to choose people. */
    private var people by mutableStateOf(false)
    override val direct get() = people
    override fun waits(live: Live) = writing.claimed || key in live.feeds.kept
    override val checks = true
    override val key = "share:${item.id}"
    override val place = null
    override val bare = true
    override val rises = true
    override val clear = true
    private val scroll = LazyListState()
    private val panel = Panel()
    private val words = TextFieldState()
    private val writing = Writing(key)
    private val message get() = writing.field
    private val chosen = mutableStateListOf<Entry>()
    private var asked by mutableStateOf("")
    /** The picture being copied for a story. */
    private var copying by mutableStateOf<Job?>(null)
    private var failed by mutableStateOf(false)
    private var tries by mutableIntStateOf(0)
    /** Whether everyone is listed instead of the first few faces. */
    private var more by mutableStateOf(false)
    private val picking get() = more || chosen.isNotEmpty() || words.text.isNotEmpty()
    private val written get() = message.text.isNotBlank()
    override val inner get() = people || written

    override fun back(): Boolean = when {
        !people -> false
        more || words.text.isNotEmpty() -> { words.clearText(); more = false; true }
        else -> { people = false; true }
    }

    override fun end(live: Live) { writing.close(live, grant?.allowed == false); copying?.cancel() }

    private fun choose(row: Entry) { if (chosen.none { it.key == row.key }) chosen += row else chosen.removeAll { it.key == row.key } }

    @Composable
    override fun Draw(app: App, live: Live) {
        val owners = LocalOwners.current
        when {
            !people -> Panel(app, this, panel, "Share") { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) { Ways(app, live) } }
            owners.matched -> People(app, live)
            else -> Panel(app, this, panel, "Choose people") { Checking(owners) }
        }
    }

    /** The first picture of the reader's own post, which may be used again. Whose it is goes by number. */
    private fun own(live: Live): Shot? {
        val self = live.account.self?.id.orEmpty()
        val post = live.feeds.post(item.id)?.takeIf { !item.story && it.author.id == self && self.isNotEmpty() && it.reusable } ?: return null
        return post.shots.firstOrNull()?.takeIf { it.video.isEmpty() && it.pics.isNotEmpty() }
    }

    /** Begins a story with that picture. Whose it is and this panel are looked at again once the copy is there. */
    private fun retell(app: App, live: Live) {
        val shot = own(live) ?: return
        val owner = live.account.self?.id
        if (copying != null) return
        app.outbox.current?.let { last -> return app.warn("Decide about your last ${last.draft.name} first. It is at the top of Home.") }
        lateinit var job: Job
        job = live.actions.scope.launch(start = CoroutineStart.LAZY) {
            try { app.repeatStory(shot, Make.STORY) {
                withTimeoutOrNull(20_000) { live.account.proof.first { it != 0L } } != null && app.visits.top === this@ShareScreen && !people && live.account.self?.id == owner && own(live)?.id == shot.id
            } } finally { if (copying === job) copying = null }
        }
        copying = job
        job.start()
    }

    @Composable
    private fun Ways(app: App, live: Live) {
        val act = { run: () -> Unit -> if (app.visits.top === this) run() }
        SheetRow("Choose people", Icons.People, value = if (chosen.isEmpty()) "" else "${chosen.size} chosen") { act { people = true } }
        SheetRow("Choose on Instagram", Icons.Plane, note = OPENS) { act { app.back(); app.finish(Effect.SHARE, item.page, hint = HINT) } }
        if (own(live) != null) SheetRow(if (copying == null) "Add to your story" else "Getting the picture…", Icons.Create, enabled = copying == null) { act { retell(app, live) } }
        SheetRow("Copy link", Icons.Link) { act { app.copy(Site.address(item.page), "Link copied"); app.back() } }
        SheetRow("More apps", Icons.Forward) { act { app.send(item.page) } }
        Note("Choose people here first if you want to add a message. You send it on Instagram.")
    }

    @Composable
    private fun People(app: App, live: Live) {
        val first = live.feeds.follow(FIRST)
        LaunchedEffect(live, tries) {
            snapshotFlow { words.text.trim().toString().take(100) }.collectLatest { text ->
                failed = false
                if (text.isNotEmpty()) delay(300)
                val before = asked
                asked = text
                if (text.isNotEmpty()) live.feeds.hold("$FIRST:$text", this@ShareScreen)
                val list = if (text.isEmpty() || !SEEKS) first else live.feeds.follow("$FIRST:$text")
                if (!list.known) {
                    // Opening the page for a new message lists the first people. Its field appears a moment later.
                    var found = false
                    repeat(3) { if (!found) { if (it > 0) delay(700); found = live.web.at(Site.writing) { text.isEmpty() || !SEEKS || live.actions.view("findPeople", "more $FIRST:$text", JSONObject().put("query", text)) } == true } }
                    if (found) withTimeoutOrNull(if (text.isEmpty() || !SEEKS) 6_000 else 2_000) { while (!list.known) delay(30) }
                    failed = !list.known
                }
                if (before.isNotEmpty() && before != text) live.feeds.release("$FIRST:$before", this@ShareScreen)
            }
        }
        val listing = if (asked.isEmpty() || !SEEKS) first else live.feeds.follow("$FIRST:$asked")
        // The faces found before stay in sight until the new ones are in, but nobody can choose them under other words. A failed search drops them.
        var kept by remember { mutableStateOf<List<Entry>>(emptyList()) }
        LaunchedEffect(listing.rows, listing.known, failed) { if (listing.known) kept = listing.rows else if (failed) kept = emptyList() }
        val missing = failed && !listing.known
        val rows = (if (listing.known) listing.rows else if (missing) emptyList() else kept).let { if (SEEKS) it else it.named(asked) }
        val current = listing.known && words.text.trim().take(100).toString() == asked
        // Someone found by a search stays in sight once the search is gone.
        val shown = if (asked.isNotEmpty()) rows else chosen.filter { one -> rows.none { it.key == one.key } } + rows
        val rest = with(LocalDensity.current) { panel.rest.toDp() }
        Panel(app, this, panel, "Choose people", { if (chosen.isNotEmpty()) Review(app, live) }) {
            SearchField(words, "Find people or groups", Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = (if (chosen.isEmpty()) 24.dp else if (waits(live)) 210.dp else 150.dp) + (if (panel.low) rest else 0.dp) + WindowInsets.ime.asPaddingValues().calculateBottomPadding())) {
                if (picking) items(shown, { it.key }, { "person" }) { row -> row.person?.let { who ->
                    val on = chosen.any { it.key == row.key }
                    val ready = current || on
                    ItemRow(who.name.ifEmpty { who.handle }, moving(Modifier.alpha(if (ready) 1f else .5f).toggleable(on, ready, role = Role.Checkbox) { choose(row) }), who.handle, chosen = on, subLines = 1, verified = who.verified, lead = { Avatar(who.avatar, 44.dp) }) { Chosen(on, false) }
                } } else if (shown.isNotEmpty() || !listing.known && !missing) item("faces") { Faces(shown.take(SHOWN), current) }
                if (missing) item("blank") { Blank(if (asked.isEmpty()) "The people didn’t load" else "Couldn’t search for “$asked”", "Check the connection. You can also go back to copy the link or use another app.", action = AGAIN, small = true) { tries++ } }
                else if (picking && shown.isEmpty()) item("blank") { when {
                    !listing.known -> Lines(count = 4)
                    SEEKS -> Blank("Nobody found", "Try another name.", small = true)
                    else -> Blank("Not among the people here", "This list holds the people Instagram suggests. You can search for everyone on Instagram’s own page.", action = OPEN, small = true) { app.back(); app.finish(Effect.SHARE, item.page, hint = "Tap the paper plane, then search for $asked.") }
                } }
                if (!picking && shown.size > SHOWN) item("more") { SheetRow("More people", Icons.People) { more = true } }
            }
        }
    }

    /** The first people, four to a row. */
    @Composable
    private fun Faces(rows: List<Entry>, ready: Boolean) = Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 10.dp)) {
        if (rows.isEmpty()) Placeholders(Modifier) { fill -> repeat(2) { Row(Modifier.fillMaxWidth()) { repeat(4) { Column(Modifier.weight(1f).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.size(54.dp).background(fill, CircleShape)); Spacer(Modifier.padding(top = 8.dp).size(52.dp, 10.dp).background(fill, Control))
        } } } } }
        for (four in rows.chunked(4)) Row(Modifier.fillMaxWidth()) {
            for (row in four) row.person?.let { who ->
                Column(Modifier.weight(1f).clip(Control).alpha(if (ready) 1f else .5f).clickable(ready, role = Role.Button, onClickLabel = "Choose ${who.handle}") { choose(row) }.padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(who.avatar, 54.dp)
                    Label(who.name.ifEmpty { who.handle }, Modifier.padding(top = 6.dp), 12.5f, colors.strong, lines = 1, align = TextAlign.Center)
                }
            }
            repeat(4 - four.size) { Spacer(Modifier.weight(1f)) }
        }
    }

    @Composable
    private fun Review(app: App, live: Live) {
        val keys = LocalFocusManager.current
        val now = LocalOwners.current
        Foot { Proven(writing) {
            KeptWords(live, key, writing)
            WriteField(message, "Add a message", Modifier.fillMaxWidth())
            Button("Review", Modifier.fillMaxWidth().padding(top = 10.dp), wide = true) {
                if (chosen.isEmpty() || !app.fronted || app.visits.top !== this@ShareScreen || !writing.free(now)) return@Button
                keys.clearFocus()
                val names = chosen.mapNotNull { row -> row.person?.let { if (it.name.isEmpty()) it.handle else "${it.name}, ${it.handle}" } }
                val text = message.text.trim().toString()
                app.show {
                    val owners = LocalOwners.current
                    if (!owners.matched) return@show Checking(owners)
                    SheetTitle("Not sent yet")
                    ItemRow(if (names.size == 1) "Send this ${item.word} to" else "Send this ${item.word} to ${names.size} people", sub = names.joinToString("\n"), subLines = 40, top = true)
                    if (text.isNotEmpty()) ItemRow("Your message", sub = text, subLines = 20, top = true)
                    Note("Your choice doesn’t carry over. Tap the paper plane on Instagram and choose ${if (names.size == 1) "them" else "the same people"} there." + if (text.isEmpty()) "" else " Your message is copied when it opens.")
                    if (names.size > 1) Note("If Instagram asks, you can send it to each person separately or start a group.")
                    Button(OPEN, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), wide = true) { if (!writing.free(owners)) return@Button; if (text.isEmpty()) app.finish(Effect.SHARE, item.page, hint = HINT) else writing.hand(app, this@ShareScreen, Effect.SHARE, item.page, "message", HINT) }
                }
            }
        } }
    }

    private companion object { const val HINT = "Tap the paper plane, then choose who gets it." }
}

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
