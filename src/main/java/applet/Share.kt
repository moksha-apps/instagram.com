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

private class Destination(val person: Author?, val chat: Talk? = null) {
    val key = person?.id ?: "group:${requireNotNull(chat).key}"
    val title = chat?.title ?: requireNotNull(person).run { name.ifEmpty { handle } }
    val detail = person?.handle ?: "Group chat"
    val faces = chat?.faces ?: listOf(requireNotNull(person).avatar)
}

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
    // The inbox supplies recent chats even when Share is the first Direct visit.
    private var searching by mutableStateOf(false)
    override val place get() = if (searching) Site.typing.copy(list = "") else Site.inbox
    override val bare = true
    override val rises = true
    override val clear = true
    private val scroll = LazyListState()
    private val panel = Panel()
    private val words = TextFieldState()
    private val writing = Writing(key)
    private val message get() = writing.field
    private val chosen = mutableStateListOf<Destination>()
    /** The picture being copied for a story. */
    private var copying by mutableStateOf<Job?>(null)
    private var failure by mutableStateOf("")
    private val written get() = message.text.isNotBlank()
    override val inner get() = searching || written

    override fun back(): Boolean = when {
        sending -> true
        searching -> { words.clearText(); searching = false; true }
        else -> false
    }

    override fun end(live: Live) { writing.close(live, grant?.allowed == false); copying?.cancel() }

    private fun choose(row: Destination) {
        if (sending) return
        failure = ""
        if (chosen.none { it.key == row.key }) chosen += row else chosen.removeAll { it.key == row.key }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val owners = LocalOwners.current
        // A known inbox may supply suggestions while the document catches up.
        // A fresh recipient match is still mandatory before each website press.
        if (owners.matched && (live.web.prepared == place || chosen.isNotEmpty() ||
                !searching && live.feeds.holds(Site.inbox.list) && live.feeds.live("inbox").known)) People(app, live)
        else Panel(app, this, panel, "Share", foot = { if (!sending && !searching && chosen.isEmpty()) Ways(app, live) }) {
            Checking(owners)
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
                withTimeoutOrNull(20_000) { live.account.proof.first { it != 0L } } != null && app.visits.top === this@ShareScreen && !searching && live.account.self?.id == owner && own(live)?.id == shot.id
            } } finally { if (copying === job) copying = null }
        }
        copying = job
        job.start()
    }

    @Composable
    private fun Ways(app: App, live: Live) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
        @Composable
        fun Way(label: String, icon: Glyph, enabled: Boolean = true, run: () -> Unit) {
            Column(Modifier.weight(1f).clip(Control).clickable(enabled, role = Role.Button) {
                if (app.visits.top === this@ShareScreen && chosen.isEmpty() && !sending) run()
            }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(42.dp).background(colors.field, CircleShape), Alignment.Center) { Icon(icon, colors.strong) }
                Label(label, Modifier.padding(top = 4.dp), 12, colors.strong, lines = 2, align = TextAlign.Center)
            }
        }
        if (own(live) != null) Way(if (copying == null) "Add to story" else "Preparing…", Icons.Create, copying == null) { retell(app, live) }
        Way("Copy link", Icons.Link) { app.copy(Site.address(item.page), "Link copied"); app.back() }
        Way("More apps", Icons.Forward) { app.send(item.page) }
        Way("Choose on Instagram", Icons.Plane) { app.back(); app.finish(Effect.SHARE, item.page, hint = HINT) }
    }

    @Composable
    private fun People(app: App, live: Live) {
        val asked = words.text.toString().trim().trimStart('@').take(100)
        val found = rememberPeople(live) { asked }
        val listing = live.feeds.follow(Site.inbox.list)
        val chats = recentChats(live)
        val ready = listing.known && live.feeds.live("inbox").known
        val matches = recipientRows(live, found, asked, includeSelf = true)
        val rows = remember(chats, matches, asked) {
            val people = matches.mapNotNull { it.person }.associateBy { it.id }
            val recent = chats.mapNotNull { talk ->
                if (talk.group) {
                    if (talk.title.contains(asked, true)) Destination(null, talk) else null
                } else talk.mates.singleOrNull()?.who?.id?.let(people::get)?.let { Destination(it, talk) }
            }
            (recent + people.values.map { Destination(it) }).distinctBy { it.key }
        }
        val current = asked.isEmpty() || !found.waiting && found.asked == asked
        val shown = if (asked.isNotEmpty()) rows else chosen.filter { one -> rows.none { it.key == one.key } } + rows
        val below = with(LocalDensity.current) { panel.foot.toDp() + 16.dp + if (panel.low) panel.rest.toDp() else 0.dp }
        if (!searching) Ahead(live, listing, Site.inbox, scroll) {
            scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 4 }
        }
        Panel(app, this, panel, if (searching || chosen.isNotEmpty()) "Send to" else "Share", foot = {
            if (chosen.isNotEmpty()) Review(app, live) else if (!searching) Ways(app, live)
        }) {
            val field = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            if (searching) {
                Begin(words)
                SearchField(words, "Find people or groups", field)
            } else SearchLink("Find people or groups", field) { searching = true }
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = below)) {
                if (asked.isNotEmpty() || searching || chosen.isNotEmpty()) {
                    items(shown, { it.key }, { "person" }) { row ->
                        val on = chosen.any { it.key == row.key }
                        val ready = !sending && (current || on)
                        ItemRow(row.person?.handle ?: row.title, moving(Modifier.alpha(if (ready || on) 1f else .5f).toggleable(on, ready, role = Role.Checkbox) { choose(row) }),
                            row.title.takeIf { it != row.person?.handle } ?: row.detail, chosen = on, subLines = 1, verified = row.person?.verified == true, lead = { Faces(row.faces, 40.dp) }) { Chosen(on) }
                    }
                    if (asked.isEmpty() && chosen.isEmpty() && chats.isEmpty()) item("recent-state") { RecentState(live, listing) }
                    if (asked.isNotEmpty() && shown.isEmpty()) item("blank") { when {
                        !current -> Lines(count = 4)
                        found.failed -> Blank("Couldn’t search for “$asked”", "Check the connection.", action = AGAIN, small = true) { found.tries++ }
                        else -> Blank("Nobody found", "Try another name.", small = true)
                    } }
                } else {
                    if (chats.isEmpty() && chosen.isEmpty() && !searching && !sending) item("recent-state") { RecentState(live, listing) }
                    // Do not place a tappable self tile where the first chat will arrive.
                    if (chats.isNotEmpty() || searching || chosen.isNotEmpty() || ready)
                        items(shown.chunked(3), { "row ${it.first().key}" }) { group -> Recipients(group) }
                    if (!searching && listing.known && listing.more) foot(live, listing, Site.inbox)
                }
            }
        }
    }

    @Composable
    private fun Recipients(rows: List<Destination>) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        for (row in rows) {
            val on = chosen.any { it.key == row.key }
            Column(Modifier.weight(1f).clip(Control).semantics { contentDescription = row.detail }
                .toggleable(on, !sending, role = Role.Checkbox) { choose(row) }.padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    Faces(row.faces, 60.dp)
                    if (on) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).background(colors.action, CircleShape), Alignment.Center) {
                        Icon(Icons.Check, colors.onAction, size = 15.dp)
                    }
                }
                Label(row.title, Modifier.padding(top = 6.dp), 12.5f, colors.strong, lines = 2, align = TextAlign.Center)
            }
        }
        repeat(3 - rows.size) { Spacer(Modifier.weight(1f)) }
    }

    @Composable
    private fun Review(app: App, live: Live) {
        val keys = LocalFocusManager.current
        val now = LocalOwners.current
        Foot(Modifier.verticalScroll(rememberScrollState())) { Proven(writing) {
            KeptWords(live, key, writing)
            Label("Add a message", Modifier.padding(bottom = 6.dp), 13, colors.strong, androidx.compose.ui.text.font.FontWeight.Bold)
            WriteField(message, "Optional", Modifier.fillMaxWidth())
            val person = chosen.singleOrNull()?.person?.takeUnless { item.story }
            val previous = person?.let { live.actions.earlier(Effect.SHARE, "share ${item.code} ${it.id}") }
            val label = when {
                sending -> "Sending…"
                person == null -> "Review"
                previous != null || person.id in uncertain -> "Check on Instagram"
                else -> "Send to @${person.handle}"
            }
            if (!sending && failure.isNotEmpty()) Note(failure)
            if (person == null) Note("Choose the same chat or people on Instagram to finish sharing.")
            if (person != null && !sending && (previous != null || person.id in uncertain))
                Note("Delivery unconfirmed. Check the chat for the ${item.word} and any note before sharing again.")
            Button(label, Modifier.fillMaxWidth().padding(top = 10.dp), wide = true, enabled = !sending) {
                if (!now.holds() || chosen.isEmpty() || !app.fronted || app.visits.top !== this@ShareScreen || !writing.free(now)) return@Button
                keys.clearFocus()
                val names = chosen.map { row -> if (row.title == row.detail) row.title else "${row.title}, ${row.detail}" }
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
        val started = android.os.SystemClock.elapsedRealtime()
        live.actions.scope.launch {
            failure = "Couldn’t open this ${item.word}. Nothing was sent."
            // Only a new Send gesture can request a fresh document. An earlier
            // recipient match never authorizes another post or another note.
            if (live.feeds.lastShareLookup == (person.id to live.web.loaded)) live.web.outdate(item.page)
            val result = try {
                live.actions.change(item.page, Effect.SHARE, "share ${item.code} ${person.id}", args, ::current) {
                    val proof = OwnerProof(live.account.proof.value, live.desk.proof.value)
                    fun valid() = current() && proof.current(live.account.proof.value, live.desk.proof.value) && !live.account.covered
                    fun lookup() = JSONObject().put("code", item.code).put("person", person.id).put("handle", person.handle)
                    failure = "Couldn’t verify the recipient. Nothing was sent."
                    if (!valid()) return@change false
                    live.feeds.lastShareLookup = person.id to live.web.loaded
                    if (!live.actions.prepareShare("findShareRecipient", "find ${item.code} ${person.id}", lookup(), ::valid)) return@change false
                    failure = "Couldn’t select the recipient. Nothing was sent."
                    if (!valid() || !live.actions.prepareShare("selectShareRecipient", "select ${item.code} ${person.id}", lookup(), ::valid)) return@change false
                    failure = "Couldn’t share here. Your selection is still here."
                    valid()
                }
            } finally { sending = false; Journey.mark("shareReleased", started) }
            if (app.live !== live || live.account.self?.id != owner) return@launch
            when (result) {
                Outcome.DONE -> {
                    failure = ""
                    if (message.text.trim().toString() != text) {
                        if (app.visits.top === this@ShareScreen) app.tell("${item.sent}. Your new message is still here.")
                        return@launch
                    }
                    message.clearText()
                    chosen.clear()
                    words.clearText()
                    searching = false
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
                    failure = ""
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
