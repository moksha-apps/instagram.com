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
import kotlinx.coroutines.yield

@Immutable
private class Destination(val person: Author?, val chat: Talk? = null) {
    val key = person?.id ?: "group:${requireNotNull(chat).key}"
    val title = chat?.title ?: requireNotNull(person).run { name.ifEmpty { handle } }
    val detail = person?.handle ?: "Group chat"
    val faces = chat?.faces ?: listOf(requireNotNull(person).avatar)
}

/** Only a unique one-person conversation can replace the general inbox. */
internal fun Live.shareDestination(person: String): Place {
    if (desk.proof.value == 0L || account.proof.value == 0L) return Site.inbox
    val chat = feeds.live("inbox").rows.asSequence().mapNotNull(Entry::talk).singleOrNull {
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

/** Send one copy per person, or review a link in one conversation. */
@Stable
class ShareScreen(private val item: Shared, override val grant: Grant? = null) : Screen {
    /** Only choosing people needs inbox suggestions and account search. */
    override val direct = true
    private var sending by mutableStateOf(false)
    private var stopping by mutableStateOf(false)
    private var total by mutableIntStateOf(0)
    private val sent = mutableStateListOf<String>()
    private val uncertain = mutableStateListOf<String>()
    override fun waits(live: Live) = writing.claimed || key in live.feeds.kept
    override val checks = true
    override val key = "share:${item.id}"
    // The inbox supplies recent chats even when Share is the first Direct visit.
    private var searching by mutableStateOf(false)
    override val place get() = when {
        sending -> null // The share commands need the post until the last receipt arrives.
        searching -> Site.typing.copy(list = "")
        else -> Site.inbox
    }
    override val bare = true
    override val rises = true
    override val clear = true
    private val scroll = LazyListState()
    private val results = LazyListState()
    private val panel = Panel()
    private val words = TextFieldState()
    private val writing = Writing(key)
    private val message get() = writing.field
    private val chosen = mutableStateListOf<Destination>()
    // Removing a reviewed group must not turn the next Review button into a one-tap Send.
    private var reviewingLinks by mutableStateOf(false)
    /** The picture being copied for a story. */
    private var copying by mutableStateOf<Job?>(null)
    private var failure by mutableStateOf("")
    private val written get() = message.text.isNotBlank()
    override val inner get() = sending || searching || written

    override fun back(): Boolean = when {
        sending && stopping -> false
        sending -> { stopping = true; true }
        searching -> { words.clearText(); searching = false; true }
        else -> false
    }

    override fun end(live: Live) { writing.close(live, grant?.allowed == false); copying?.cancel() }

    private fun choose(row: Destination) {
        if (sending || row.key in sent) return
        failure = ""
        if (chosen.none { it.key == row.key }) chosen += row else chosen.removeAll { it.key == row.key }
        if (chosen.isEmpty()) reviewingLinks = false
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val owners = LocalOwners.current
        // Keep one panel, including its shortcuts, through verification and page moves.
        val picking = searching || chosen.isNotEmpty()
        Panel(app, this, panel, if (picking && owners.matched) "Send to" else "Share", foot = {
            if (!picking && !sending) Ways(app, live)
            else if (owners.matched && chosen.isNotEmpty()) Review(app, live)
        }) {
            when {
                !owners.matched -> Checking(owners)
                picking || live.web.prepared == place || live.feeds.holds(Site.inbox.list) && live.feeds.live("inbox").known ->
                    People(app, live)
                else -> Lines(count = 3, face = 44.dp)
            }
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
        val owners = LocalOwners.current
        if (owners.failed || owners.matched && live.feeds.follow(Site.inbox.list).problem.isNotEmpty())
            Way("Choose on Instagram", Icons.Plane) { app.back(); app.finish(Effect.SHARE, item.page, hint = HINT) }
    }

    @Composable
    private fun People(app: App, live: Live) {
        val owner = live.account.self ?: return
        val asked = words.text.toString().trim().trimStart('@').take(100)
        val found = if (searching && !sending) rememberPeople(live) { asked } else null
        val listing = live.feeds.follow(Site.inbox.list)
        val chats = recentChats(live)
        val ready = listing.known && live.feeds.live("inbox").known
        val matches = if (asked.isNotEmpty() && found?.asked == asked) found.rows else emptyList()
        val rows = remember(chats, matches, asked, owner) {
            val destinations = LinkedHashMap<String, Destination>()
            fun add(who: Author, talk: Talk? = null, remote: Boolean = false) {
                if (who.id.isBlank() || who.handle.isBlank() || who.id in destinations) return
                if (remote || asked.isEmpty() || who.handle.contains(asked, true) || who.name.contains(asked, true))
                    destinations[who.id] = Destination(who, talk)
            }
            for (talk in chats) {
                if (talk.group) {
                    if (talk.title.contains(asked, true)) destinations["group:${talk.key}"] = Destination(null, talk)
                } else talk.mates.singleOrNull()?.who?.let { add(it, talk) }
            }
            add(Author(owner.id, owner.handle, owner.name, owner.avatar, false, null, 0, "", null))
            matches.forEach { add(it, remote = true) }
            destinations.values.toList()
        }
        val current = asked.isEmpty() || found?.asked == asked && !found.waiting
        val selected = chosen.toList()
        val shown = remember(rows, selected, asked) {
            if (asked.isNotEmpty() || selected.isEmpty()) rows
            else rows + selected.filter { choice -> rows.none { it.key == choice.key } }
        }
        // A second tap must reach the same face. Only entering search switches to the checklist.
        val grid = !searching
        val groups = remember(shown, grid) { if (grid) shown.chunked(4) else emptyList() }
        if (searching) LaunchedEffect(asked) { results.scrollToItem(0) }
        val below = with(LocalDensity.current) { panel.foot.toDp() + 16.dp + if (panel.low) panel.rest.toDp() else 0.dp }
        val state = if (grid) scroll else results
        if (!searching && !sending) Ahead(live, listing, Site.inbox, state) {
            state.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 4 }
        }
        Column(Modifier.fillMaxSize()) {
            val field = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            if (searching) {
                Begin(words)
                SearchField(words, "Find people or groups", field)
            } else SearchLink("Find people or groups", field, if (sending) null else ({ searching = true }))
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(bottom = below)) {
                if (!grid) {
                    items(shown, { it.key }, { "person" }) { row ->
                        val on = chosen.any { it.key == row.key }
                        val delivered = row.key in sent
                        val ready = !delivered && !sending && (current || on)
                        ItemRow(row.person?.handle ?: row.title, moving(Modifier.alpha(if (ready || on) 1f else .5f).toggleable(on, ready, role = Role.Checkbox) { choose(row) }),
                            if (delivered) "Sent" else row.title.takeIf { it != row.person?.handle } ?: row.detail, chosen = on, subLines = 1, verified = row.person?.verified == true, lead = { Faces(row.faces, 40.dp) }) { Chosen(on) }
                    }
                    if (asked.isEmpty() && chosen.isEmpty() && chats.isEmpty()) item("recent-state") { RecentState(live, listing) }
                    if (asked.isNotEmpty() && shown.isEmpty()) item("blank") { when {
                        !current -> Lines(count = 4)
                        found?.failed == true -> Blank("Couldn’t search for “$asked”", "Check the connection.", action = AGAIN, small = true) { found.tries++ }
                        else -> Blank("Nobody found", "Try another name.", small = true)
                    } }
                } else {
                    if (chats.isEmpty() && !sending) item("recent-state") { RecentState(live, listing) }
                    // Do not place a tappable self tile where the first chat will arrive.
                    if (chats.isNotEmpty() || ready || selected.isNotEmpty())
                        items(groups, { "row ${it.first().key}" }, { "recipients" }) { group -> Recipients(group) }
                    if (listing.known && listing.more) foot(live, listing, Site.inbox)
                }
            }
        }
    }

    @Composable
    private fun Recipients(rows: List<Destination>) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        for (row in rows) {
            val on = chosen.any { it.key == row.key }
            Column(Modifier.weight(1f).clip(Control).semantics { contentDescription = row.detail }
                .toggleable(on, !sending && row.key !in sent, role = Role.Checkbox) { choose(row) }.padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    Faces(row.faces, 54.dp)
                    if (on) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).background(colors.action, CircleShape), Alignment.Center) {
                        Icon(Icons.Check, colors.onAction, size = 15.dp)
                    }
                }
                Label(row.title, Modifier.padding(top = 6.dp), 12.5f, colors.strong, lines = 2, align = TextAlign.Center)
                if (row.key in sent) Label("Sent", size = 12, color = colors.soft)
            }
        }
        repeat(4 - rows.size) { Spacer(Modifier.weight(1f)) }
    }

    @Composable
    private fun Review(app: App, live: Live) {
        val keys = LocalFocusManager.current
        val now = LocalOwners.current
        Foot(Modifier.verticalScroll(rememberScrollState())) { Proven(writing) {
            KeptWords(live, key, writing)
            Label("Add a message", Modifier.padding(bottom = 6.dp), 13, colors.strong, androidx.compose.ui.text.font.FontWeight.Bold)
            WriteField(message, "Optional", Modifier.fillMaxWidth(), enabled = !sending)
            val selection = chosen.toList()
            if (selection.isEmpty()) return@Proven
            val people = selection.mapNotNull { it.person }
            val direct = !item.story && !reviewingLinks && people.size == selection.size
            val destination = selection.singleOrNull()
            val link = destination?.takeUnless { direct }
            val blocked = people.firstOrNull { it.id in uncertain || earlier(live, it) != null }
            val label = when {
                sending && stopping -> "Stopping…"
                sending && total > 1 -> "Sending ${total - chosen.size + 1} of $total…"
                sending -> "Sending…"
                blocked != null -> "Check @${blocked.handle}"
                link != null -> "Review link in chat"
                !direct -> "Review links in chats"
                people.size > 1 -> "Send separately"
                else -> "Send to @${people.single().handle}"
            }
            val announce = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            if (sending && stopping) Note("No one else will get this. Back closes the panel. A send in progress may still finish.", announce)
            if (!sending && failure.isNotEmpty()) Note(failure, announce)
            if (!sending && blocked != null) Note("Delivery unconfirmed. Check the chat for the ${item.word} and any note before sharing again.")
            else if (link != null) Note("Review a link to this ${item.word} in ${link.title}. Send it there when you’re ready.")
            else if (!direct) Note("Review a link and your note in each of the ${selection.size} chats. Send each message separately.")
            else if (!sending && people.size > 1) Note("One message per person. " + people.joinToString { "@${it.handle}" })
            if (sending && !stopping && chosen.size > 1) Word("Stop after this person") { stopping = true }
            if (!sending && blocked == null && destination != null && direct && failure.isNotEmpty()) {
                Word("Review link in chat") {
                    if (now.holds() && writing.free(now)) reviewLink(app, live, destination)
                }
            }
            Button(label, announce.fillMaxWidth().padding(top = 10.dp), glyph = if (direct && blocked == null) Icons.Plane else null, wide = true, enabled = !sending) {
                if (sending || !now.holds() || selection.isEmpty() || selection != chosen.toList() ||
                    !app.fronted || app.visits.top !== this@ShareScreen || !writing.free(now)) return@Button
                keys.clearFocus()
                val text = message.text.trim().toString()
                if (blocked != null) {
                    val previous = earlier(live, blocked)
                    if (previous != null) app.review(previous)
                    else if (blocked.id in uncertain) app.reveal(live.shareDestination(blocked.id), "Messages", "Check the conversation before sharing again.")
                    return@Button
                }
                if (direct) return@Button send(app, live, people, text)
                if (destination != null) return@Button reviewLink(app, live, destination)
                app.show(paired = true, still = { !sending && selection == chosen.toList() && !item.page.over }) {
                    val owners = LocalOwners.current
                    if (!owners.matched) return@show Checking(owners)
                    SheetTitle("Choose a chat to review")
                    Note("Insert the link in a draft, then go Back for the next chat. Only Send in that chat delivers the message.")
                    for (row in selection) key(row.key) {
                        ItemRow(row.title, Modifier.clickable(role = Role.Button) {
                            if (owners.holds() && writing.free(owners) && selection == chosen.toList() &&
                                message.text.trim().toString() == text) reviewLink(app, live, row)
                        }, sub = row.person?.let { "@${it.handle}" } ?: row.detail, subLines = 1,
                            lead = { Faces(row.faces, 40.dp) }) { Icon(Icons.Right, colors.quiet, size = 18.dp) }
                    }
                }
            }
            if (!direct && blocked == null) Word("Share original on Instagram") {
                if (now.holds() && writing.free(now) && selection == chosen.toList() && !sending &&
                    app.fronted && app.visits.top === this@ShareScreen && !item.page.over && grant?.allowed != false) {
                    if (writing.bare()) app.finish(Effect.SHARE, item.page, hint = HINT)
                    else writing.hand(app, this@ShareScreen, Effect.SHARE, item.page, "message", HINT)
                }
            }
        } }
    }

    /** A later read can withdraw sharing after the picker opens or while a chat is loading. */
    private fun shareable(live: Live): Boolean {
        if (item.page.over || grant?.allowed == false) return false
        if (item.story) {
            val listing = live.feeds.follow(item.page.list)
            val since = live.account.sure
            if (since == 0L || listing.stale) return false
            val slide = listing.shown(false, since).singleOrNull { it.kind == "slide" && it.key == item.id }
            return slide != null && !slide.data.optBoolean("noShare")
        }
        val post = live.feeds.post(item.id)?.let(live.feeds::now) ?: return true
        return !post.noShare && post.code == item.code && live.feeds.mark(post).out == null
    }

    private fun reviewLink(app: App, live: Live, destination: Destination) {
        if (!app.fronted || app.live !== live || app.visits.top !== this || sending ||
            destination !in chosen || destination.key in uncertain || destination.key in sent ||
            destination.person?.let { earlier(live, it) } != null) return
        if (!shareable(live)) return app.warn("This ${item.word} is no longer available to share.", paired = true)
        val before = message.text.toString()
        val body = withOffer(before.trim(), Site.address(item.page))
            ?: return app.warn("Shorten your message to fit the link.", paired = true)
        val group = destination.chat?.takeIf { it.group }
        app.offerMessage(body, "${item.word.replaceFirstChar { it.uppercase() }} link", item.page, destination.person, group,
            permitted = { destination in chosen && shareable(live) }) {
            if (message.text.toString() == before && chosen.remove(destination)) {
                reviewingLinks = chosen.isNotEmpty()
                if (chosen.isEmpty()) message.clearText()
                failure = ""
            }
        }
    }

    private fun earlier(live: Live, person: Author) = live.actions.earlier(Effect.SHARE, "share ${item.code} ${person.id}")

    private fun send(app: App, live: Live, people: List<Author>, text: String) {
        if (sending || text.length > MESSAGE_MOST) return app.warn("Use a shorter message")
        val owner = live.account.self?.id ?: return
        // Mobile navigation renews its proof. An external interruption also
        // changes sure, which invalidates the entire remaining selection.
        val since = live.account.sure
        val desktop = live.desk.proof.value
        val started = android.os.SystemClock.elapsedRealtime()
        val admitted = live.actions.shareAdmission()
        var interrupted = false
        // The mobile page can briefly cover the applet as it navigates to the post.
        // Leaving the picker, pausing the activity or switching accounts ends the gesture.
        fun visible() = app.live === live && app.visits.top === this && app.shown && app.resumed && !app.away &&
            !app.accounts.switching && app.incoming == null && app.sheet == null && app.question == null && app.menu == null
        fun current() = !interrupted && admitted() && visible() && app.fronted && live.account.self?.id == owner &&
            grant?.allowed != false && message.text.trim().toString() == text && since != 0L && live.account.sure == since &&
            desktop != 0L && live.desk.proof.value == desktop && live.account.proof.value != 0L
        fun selected(person: Author) = current() && chosen.firstOrNull()?.person === person &&
            person.id !in sent && person.id !in uncertain && earlier(live, person) == null
        if (!current()) return
        sending = true
        stopping = false
        total = people.size
        searching = false
        words.clearText()
        live.actions.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            failure = ""
            val leaving = launch(start = CoroutineStart.UNDISPATCHED) {
                snapshotFlow { visible() }.first { !it }
                interrupted = true
                stopping = true
            }
            val result = try {
                sendSeparately(people, android.os.SystemClock::elapsedRealtime, ::selected,
                    send = { person, valid -> sendOne(live, person, text, valid) },
                    stopping = { stopping }
                ) { person ->
                    sent += person.id
                    chosen.removeAll { it.key == person.id }
                }
            } finally {
                leaving.cancel()
                sending = false
                Journey.mark("shareReleased", started)
            }
            if (app.live !== live || live.account.self?.id != owner) return@launch
            val delivered = total - chosen.size
            val summary = if (delivered == 0) "" else "Sent to $delivered of $total. "
            when (result) {
                Outcome.DONE -> {
                    failure = ""
                    if (message.text.trim().toString() != text) {
                        if (app.visits.top === this@ShareScreen) app.tell("${item.sent}. Your new message is still here.", paired = true)
                        return@launch
                    }
                    message.clearText()
                    if (visible() && app.fronted) {
                        if (!interrupted && admitted()) app.back()
                        app.tell(if (total == 1) item.sent else "Sent to $total people", paired = true)
                    }
                }
                Outcome.FAILED -> {
                    live.web.outdate(item.page)
                    failure = summary + failure.ifEmpty { "Check the selected accounts." } +
                        if (total == 1) " Your selection is still here." else " The rest are still selected."
                    if (total == 1 && !stopping && current()) app.warn(failure, "Open Instagram", paired = true) {
                        if (current() && !sending && chosen.singleOrNull()?.person === people.single() && earlier(live, people.single()) == null)
                            app.finish(Effect.SHARE, item.page, hint = HINT)
                    }
                }
                Outcome.CHANGED -> failure = summary + "Stopped. The remaining people are still selected."
                Outcome.UNSURE -> {
                    val person = people[delivered]
                    failure = summary + if (chosen.size > 1) "Stopped at @${person.handle}. No later messages were sent." else ""
                    if (earlier(live, person) == null) uncertain += person.id
                }
            }
        }
    }

    private suspend fun sendOne(live: Live, person: Author, text: String, current: () -> Boolean): Outcome {
        val args = JSONObject().put("code", item.code).put("media", item.id)
            .put("person", person.id).put("handle", person.handle).put("text", text)
        fun lookup() = JSONObject().put("code", item.code).put("person", person.id).put("handle", person.handle)
        failure = "Couldn’t open this ${item.word}."
        if (live.feeds.lastShareLookup == (person.id to live.web.loaded)) live.web.outdate(item.page)
        var proof: OwnerProof? = null
        fun valid() = current() && proof?.current(live.account.proof.value, live.desk.proof.value) != false
        return live.actions.change(item.page, Effect.SHARE, "share ${item.code} ${person.id}", args, ::valid) {
            proof = OwnerProof(live.account.proof.value, live.desk.proof.value)
            failure = "Couldn’t verify @${person.handle}."
            if (!valid()) return@change false
            live.feeds.lastShareLookup = person.id to live.web.loaded
            if (!live.actions.prepareShare("findShareRecipient", "find ${item.code} ${person.id}", lookup(), ::valid)) return@change false
            failure = "Couldn’t select @${person.handle}."
            if (!valid() || !live.actions.prepareShare("selectShareRecipient", "select ${item.code} ${person.id}", lookup(), ::valid)) return@change false
            failure = "Couldn’t send to @${person.handle}."
            valid()
        }
    }

    private companion object { const val HINT = "Tap the paper plane, then choose who gets it." }
}

/** Freeze the audience before sending. Never advance past a refusal, a lost receipt or a cancelled selection. */
internal suspend fun sendSeparately(
    people: List<Author>, elapsed: () -> Long, current: (Author) -> Boolean,
    send: suspend (Author, valid: () -> Boolean) -> Outcome, stopping: () -> Boolean = { false },
    confirmed: (Author) -> Unit
): Outcome {
    val selected = people.toList()
    if (selected.isEmpty() || selected.distinctBy { it.id }.size != selected.size ||
        selected.distinctBy { it.handle.lowercase() }.size != selected.size ||
        selected.any { !recipientId.matches(it.id) || !Site.isName(it.handle) }) return Outcome.FAILED
    for (person in selected) {
        yield() // Let a pending Stop or navigation run before starting another lookup.
        if (stopping() || !current(person)) return Outcome.CHANGED
        val began = elapsed()
        // Limit preparation separately for each person. Once dispatched, always wait
        // for the receipt instead of timing out and inviting a duplicate.
        val result = send(person) { elapsed() - began in 0L until 30_000L && current(person) }
        if (result != Outcome.DONE) return result
        confirmed(person)
    }
    return Outcome.DONE
}

private val recipientId = Regex("[0-9]{1,30}")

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
