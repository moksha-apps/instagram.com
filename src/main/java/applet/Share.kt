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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import org.json.JSONObject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val SHOWN = 8

/** Only a unique one-person conversation can replace the general inbox. */
internal fun Live.shareDestination(person: String): Place {
    if (desk.proof.value == 0L || account.proof.value == 0L) return Site.inbox
    val chat = feeds.live("inbox").rows.map(::Talk).singleOrNull {
        !it.group && it.mates.singleOrNull()?.who?.id == person
    } ?: return Site.inbox
    return runCatching { Site.chat(chat.key) }.getOrDefault(Site.inbox)
}

/** What is sent: a post, or one slide of a story. The website shares it where [page] is, and knows it by [code]. */
@Immutable
class Shared(val id: String, val code: String, val page: Place, val story: Boolean, val reel: Boolean = false) {
    constructor(post: Post) : this(post.id, post.code, Site.post(post.code), false, post.kind == "reel")
    val word get() = if (story) "story" else if (reel) "reel" else "post"
    val sent get() = if (reel) "Reel sent" else "Post sent"
}

/** Choose a recipient here. Multi-person and story shares still need Instagram. */
@Stable
class ShareScreen(private val item: Shared, override val grant: Grant? = null) : Screen {
    /** Only choosing people needs inbox suggestions and account search. */
    override val direct = true
    private var sending by mutableStateOf(false)
    private val uncertain = mutableStateListOf<String>()
    override fun waits(live: Live) = writing.claimed || key in live.feeds.kept
    override val checks = true
    override val key = "share:${item.id}"
    // The picker uses the search field, never the recent-search list.
    // Move before accepting keystrokes and stay there when the field clears.
    override val place = Site.typing.copy(list = "")
    override val bare = true
    override val rises = true
    override val clear = true
    private val scroll = LazyListState()
    private val panel = Panel()
    private val words = TextFieldState()
    private val writing = Writing(key)
    private val message get() = writing.field
    private val chosen = mutableStateListOf<Entry>()
    /** The picture being copied for a story. */
    private var copying by mutableStateOf<Job?>(null)
    /** Whether everyone is listed instead of the first few faces. */
    private var more by mutableStateOf(false)
    private val picking get() = more || words.text.isNotEmpty()
    private val written get() = message.text.isNotBlank()
    override val inner get() = picking || written

    override fun back(): Boolean = when {
        sending -> true
        more || words.text.isNotEmpty() -> { words.clearText(); more = false; true }
        else -> false
    }

    override fun end(live: Live) { writing.close(live, grant?.allowed == false); copying?.cancel() }

    private fun choose(row: Entry) { if (sending) return else if (chosen.none { it.key == row.key }) chosen += row else chosen.removeAll { it.key == row.key } }

    @Composable
    override fun Draw(app: App, live: Live) {
        val owners = LocalOwners.current
        if (owners.matched && live.web.prepared == place) People(app, live)
        else Panel(app, this, panel, "Share") {
            Checking(owners)
            Ways(app, live)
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
                withTimeoutOrNull(20_000) { live.account.proof.first { it != 0L } } != null && app.visits.top === this@ShareScreen && !picking && live.account.self?.id == owner && own(live)?.id == shot.id
            } } finally { if (copying === job) copying = null }
        }
        copying = job
        job.start()
    }

    @Composable
    private fun Ways(app: App, live: Live) {
        val act = { run: () -> Unit -> if (app.visits.top === this) run() }
        SheetRow("Choose on Instagram", Icons.Plane, note = OPENS) { act { app.back(); app.finish(Effect.SHARE, item.page, hint = HINT) } }
        if (own(live) != null) SheetRow(if (copying == null) "Add to your story" else "Getting the picture…", Icons.Create, enabled = copying == null) { act { retell(app, live) } }
        SheetRow("Copy link", Icons.Link) { act { app.copy(Site.address(item.page), "Link copied"); app.back() } }
        SheetRow("More apps", Icons.Forward) { act { app.send(item.page) } }
    }

    @Composable
    private fun People(app: App, live: Live) {
        val asked = words.text.toString().trim().trimStart('@').take(100)
        val found = rememberPeople(live) { asked }
        val rows = recipientRows(live, found, asked, includeSelf = true)
        val current = asked.isEmpty() || !found.waiting && found.asked == asked
        val missing = current && found.failed && rows.isEmpty()
        // Someone found by a search stays in sight once the search is gone.
        val shown = if (asked.isNotEmpty()) rows else chosen.filter { one -> rows.none { it.key == one.key } } + rows
        val below = with(LocalDensity.current) { panel.foot.toDp() + 16.dp + if (panel.low) panel.rest.toDp() else 0.dp }
        Panel(app, this, panel, "Share", { if (chosen.isNotEmpty()) Review(app, live) }) {
            SearchField(words, "Find people", Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = below)) {
                item("scope") {
                    Note(if (item.story) "Choose recipients again on Instagram to send this story."
                        else "Send to one person here. For several people, choose them again on Instagram.")
                }
                if (picking) items(shown, { it.key }, { "person" }) { row -> row.person?.let { who ->
                    val on = chosen.any { it.key == row.key }
                    val ready = current || on
                    ItemRow(who.name.ifEmpty { who.handle }, moving(Modifier.alpha(if (ready) 1f else .5f).toggleable(on, ready, role = Role.Checkbox) { choose(row) }), who.handle, chosen = on, subLines = 1, verified = who.verified, lead = { Avatar(who.avatar, 44.dp) }) { Chosen(on, false) }
                } } else if (shown.isNotEmpty() || !current && !missing) item("faces") { Faces(shown.take(SHOWN), current) }
                if (missing) item("blank") { Blank(if (asked.isEmpty()) "The people didn’t load" else "Couldn’t search for “$asked”", "Check the connection. You can also go back to copy the link or use another app.", action = AGAIN, small = true) { found.tries++ } }
                else if (shown.isEmpty() && (picking || current)) item("blank") { when {
                    !current -> Lines(count = 4)
                    asked.isEmpty() -> Blank("Find someone", "Search by name or username.", small = true)
                    else -> Blank("Nobody found", "Try another name.", small = true)
                } }
                if (!picking && chosen.isEmpty()) item("ways") { Ways(app, live) }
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
                Column(Modifier.weight(1f).semantics { selected = chosen.any { it.key == row.key } }.clip(Control).alpha(if (ready) 1f else .5f).clickable(ready, role = Role.Button, onClickLabel = "Choose ${who.handle}") { choose(row) }.padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(who.avatar, 54.dp)
                    Label(if (chosen.any { it.key == row.key }) "✓ ${who.handle}" else who.name.ifEmpty { who.handle }, Modifier.padding(top = 6.dp), 12.5f, colors.strong, lines = 1, align = TextAlign.Center)
                }
            }
            repeat(4 - four.size) { Spacer(Modifier.weight(1f)) }
        }
    }

    @Composable
    private fun Review(app: App, live: Live) {
        val keys = LocalFocusManager.current
        val now = LocalOwners.current
        Foot(Modifier.verticalScroll(rememberScrollState())) { Proven(writing) {
            KeptWords(live, key, writing)
            WriteField(message, "Add a message", Modifier.fillMaxWidth())
            val person = chosen.singleOrNull()?.person?.takeUnless { item.story }
            val previous = person?.let { live.actions.earlier(Effect.SHARE, "share ${item.code} ${it.id}") }
            val label = when {
                sending -> "Sending…"
                person == null -> "Review"
                previous != null || person.id in uncertain -> "Check on Instagram"
                else -> "Send to @${person.handle}"
            }
            if (person != null && !sending && (previous != null || person.id in uncertain))
                Note("Delivery unconfirmed. Check the chat for the ${item.word} and any note before sharing again.")
            Button(label, Modifier.fillMaxWidth().padding(top = 10.dp), wide = true, enabled = !sending) {
                if (!now.holds() || chosen.isEmpty() || !app.fronted || app.visits.top !== this@ShareScreen || !writing.free(now)) return@Button
                keys.clearFocus()
                val names = chosen.mapNotNull { row -> row.person?.let { if (it.name.isEmpty()) it.handle else "${it.name}, ${it.handle}" } }
                val text = message.text.trim().toString()
                if (person != null) {
                    if (previous != null) app.review(previous)
                    else if (person.id in uncertain) app.reveal(live.shareDestination(person.id), "Messages", "Check the conversation before sharing again.")
                    else send(app, live, person, text)
                    return@Button
                }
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

    private fun send(app: App, live: Live, person: Author, text: String) {
        if (sending || text.length > MESSAGE_MOST) return app.warn("Use a shorter message")
        val owner = live.account.self?.id ?: return
        val args = JSONObject().put("code", item.code).put("media", item.id)
            .put("person", person.id).put("handle", person.handle).put("text", text)
        fun current() = app.live === live && app.visits.top === this && app.fronted && live.account.self?.id == owner &&
            grant?.allowed != false && chosen.singleOrNull()?.person === person && message.text.trim().toString() == text
        sending = true
        live.actions.scope.launch {
            var failure = "Couldn’t open this ${item.word}. Nothing was sent."
            val result = try {
                live.actions.change(item.page, Effect.SHARE, "share ${item.code} ${person.id}", args, ::current) {
                    val proof = OwnerProof(live.account.proof.value, live.desk.proof.value)
                    fun valid() = current() && proof.current(live.account.proof.value, live.desk.proof.value) && !live.account.covered
                    fun lookup() = JSONObject().put("code", item.code).put("person", person.id).put("handle", person.handle)
                    failure = "Couldn’t verify the recipient. Nothing was sent."
                    if (!valid() || !live.actions.prepareShare("findShareRecipient", "find ${item.code} ${person.id}", lookup(), ::valid)) return@change false
                    failure = "Couldn’t select the recipient. Nothing was sent."
                    if (!valid() || !live.actions.prepareShare("selectShareRecipient", "select ${item.code} ${person.id}", lookup(), ::valid)) return@change false
                    failure = "Couldn’t share here. Your selection is still here."
                    valid()
                }
            } finally { sending = false }
            if (app.live !== live || live.account.self?.id != owner) return@launch
            when (result) {
                Outcome.DONE -> {
                    if (message.text.trim().toString() != text) {
                        if (app.visits.top === this@ShareScreen) app.tell("${item.sent}. Your new message is still here.")
                        return@launch
                    }
                    message.clearText()
                    chosen.clear()
                    words.clearText()
                    more = false
                    if (app.visits.top === this@ShareScreen) { app.back(); app.tell(item.sent) }
                }
                Outcome.FAILED -> if (current()) {
                    // A failed lookup can leave an old dialog or a cached search.
                    // Start fresh only when the reader chooses to visit again.
                    live.web.outdate(item.page)
                    app.warn(failure, "Open Instagram", paired = true) {
                        if (current()) app.finish(Effect.SHARE, item.page, hint = HINT)
                    }
                }
                else -> {
                    if (live.actions.earlier(Effect.SHARE, "share ${item.code} ${person.id}") == null) uncertain += person.id
                }
            }
        }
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
