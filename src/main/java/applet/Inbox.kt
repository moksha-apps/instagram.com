package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The chats, with the notes of the day above them. */
@Stable
class InboxScreen : Screen {
    override val direct = true
    override val rests = true
    override val key = "inbox"
    override val place = Site.inbox
    private val scroll = LazyListState()
    private val shelf = LazyListState()

    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val chats = live.feeds.live("inbox")
        val notes = live.feeds.live("notes")
        val asks = live.feeds.live("asks").rows.size
        val talks = remember(chats.rows) { chats.rows.mapNotNull(Entry::talk) }
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val late = late(listing)
        Ahead(live, listing, place, scroll) { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
        Headed({ BigBar("Messages") { Tap(Icons.Edit, "New message") { app.newChat() } } }) { above ->
            val padding = above.space(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
            Pulled(pull, above) {
                LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                    item("find") { SearchLink("Search people and messages", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) { app.open(ChatSearchScreen()) } }
                    item("notes") { Notes(app, live, notes.rows) }
                    item("title") { Heading("Chats", action = if (asks == 0) "Requests" else "Requests ($asks)") { app.asks() } }
                    items(talks, { it.key }, { "chat" }) { TalkRow(app, it, moving()) { app.show { Options(app, live, it) } } }
                    when {
                        talks.isNotEmpty() -> if (listing.more && listing.known) item("foot") { Foot(live, listing, place) }
                        listing.problem.isNotEmpty() || late.value -> item("blank") { Blank("Your messages didn’t load", problem(listing), action = AGAIN) { late.value = false; pull.run() } }
                        !listing.known || !chats.known -> item("bones") { Lines(face = 48.dp) }
                        else -> item("blank") { Blank("Say hello to someone", "Send a picture, a post or a few words.", action = "New message", small = true) { app.newChat() } }
                    }
                }
            }
        }
    }

    @Composable
    private fun Notes(app: App, live: Live, notes: List<Entry>) {
        val self = live.account.self
        val own = notes.find { it.data.optBoolean("mine") }
        LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), shelf, PaddingValues(horizontal = 11.dp), verticalAlignment = Alignment.Bottom) {
            item("own") { NoteTile(self?.avatar.orEmpty(), "Your note", own?.data?.optString("text")?.ifEmpty { "A song" } ?: "Leave a note", own == null, false) { if (own == null) app.note() else app.show { NoteSheet(app, live, own) } } }
            items(notes.filter { it !== own }, { it.key }) { row -> row.person?.let { who -> NoteTile(who.avatar, who.handle, row.data.optString("text").ifEmpty { "A song" }, false, row.data.optBoolean("close")) { app.show { NoteSheet(app, live, row) } } } }
        }
    }

    @Composable
    private fun Options(app: App, live: Live, talk: Talk) {
        SheetTitle(talk.title)
        if (!talk.group) talk.mates.firstOrNull()?.let { mate -> SheetRow("View profile", Icons.Person) { app.hide(); app.person(mate.who.handle) } }
        if (!talk.unread) SheetRow("Mark as unread", Icons.Mail, note = OPENS) { app.hide(); app.alter(live, talk, Alter.UNREAD) }
        PinRow(app, live, talk)
        if (talk.muted) SheetRow("Turn messages back on", Icons.Bell, note = OPENS) { app.hide(); app.alter(live, talk, Alter.UNMUTE) }
        else SheetRow("Mute messages", Icons.BellOff, note = OPENS) { app.hide(); app.alter(live, talk, Alter.MUTE) }
        SheetRow("Move to General", Icons.Folder, note = OPENS) { app.reveal(Site.chat(talk.key), "Move to General", "Open the i beside “${talk.title}”, then Move to General, if Instagram offers it for your account.") }
        DeleteRow(app, live, talk)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TalkRow(app: App, talk: Talk, modifier: Modifier = Modifier, ask: Boolean = false, closed: Boolean = false, options: (() -> Unit)? = null) {
    val rules = app.library.words
    val preview = remember(ask, talk, rules, closed) {
        if (closed) "Message hidden. Tap to see it." else mailbox(talk.folder, ask).preview(rules, talk.mine, talk.text) ?: "Message hidden by your word list"
    }
    ItemRow(talk.title, modifier.combinedClickable(onLongClickLabel = if (options == null) null else "Chat options", onLongClick = options, role = Role.Button) { app.chat(talk, ask) }
        .semantics(mergeDescendants = true) { stateDescription = if (talk.unread) "Unread" else "Read" },
        preview.ifEmpty { if (talk.at > 0) "Message" else "Say hello" }.replace('\n', ' '), if (talk.at > 0) ago(talk.at) else "", talk.unread, subLines = 1, lead = { Faces(talk.faces, 48.dp) }) {
        if (talk.pinned) Icon(Icons.Pin, colors.quiet, size = 17.dp, label = "Pinned")
        if (talk.muted) Icon(Icons.BellOff, colors.quiet, size = 17.dp, label = "Muted")
        if (talk.unread) Spacer(Modifier.size(8.dp).background(colors.mark, CircleShape))
    }
}

/** Looks through the chats and the people in them. */
@Stable
class ChatSearchScreen : Screen {
    override val direct = true
    override val key = "inbox search"
    override val place = Site.inbox
    override val bare = true
    private val query = TextFieldState()
    private val scroll = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        Begin(query, 250, on = query.text.isEmpty())
        val term = query.text.trim().toString()
        val all = recentChats(live)
        fun Talk.named() = title.contains(term, true) || mates.any { it.who.handle.contains(term, true) || it.name.contains(term, true) }
        val people = remember(all, term) { if (term.isEmpty()) emptyList() else all.filter { it.named() } }
        val byKey = remember(all) { all.associateBy { it.key } }
        val said = loadedMatches(live, all, term)
        LaunchedEffect(term) { if (term.isNotEmpty()) scroll.scrollToItem(0) }
        // People Instagram already named in this session, whom no loaded chat is with.
        val proposed = live.feeds.live("recipients").rows
        val others = remember(proposed, all, term) { if (term.isEmpty()) emptyList() else proposed.mapNotNull { it.person }
            .filter { who -> (who.handle.contains(term, true) || who.name.contains(term, true)) && all.none { talk -> !talk.group && talk.mates.any { it.who.id == who.id } } }.distinctBy { it.id }.take(10) }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().line().heightIn(min = BarHeight).padding(start = 4.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Back") { app.back() }
                SearchField(query, "Search loaded chats", Modifier.weight(1f).padding(vertical = 6.dp))
            }
            LazyColumn(Modifier.weight(1f).imePadding(), scroll, PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
                if (term.isEmpty()) {
                    item("recent") { Section("Recent chats") }
                    items(all, { "recent ${it.key}" }, { "chat" }) { TalkRow(app, it, moving()) }
                    if (all.isEmpty()) item("empty") { RecentState(live, listing) }
                    if (listing.known && listing.more) loadMatches(live, listing, place)
                }
                if (people.isNotEmpty()) { item("people") { Section("People") }; items(people, { "who ${it.key}" }, { "chat" }) { talk ->
                    ItemRow(talk.title, moving(Modifier.clickable(role = Role.Button) { app.chat(talk) }), if (talk.group) "${talk.mates.size + 1} people" else talk.mates.firstOrNull()?.who?.handle.orEmpty(), lead = { Faces(talk.faces, 44.dp) })
                } }
                if (others.isNotEmpty()) { item("others") { Section("No chat yet") }; items(others, { "new ${it.id}" }, { "person" }) { who ->
                    ItemRow(who.name.ifEmpty { who.handle }, moving(Modifier.clickable(role = Role.Button) { app.write(who) }), who.handle, subLines = 1, verified = who.verified, lead = { Avatar(who.avatar, 44.dp) })
                } }
                if (said == null) item("looking") { Lines(count = 2, face = 48.dp) }
                else if (said.isNotEmpty()) {
                    item("messages") { Section(if (said.size == MATCH_LIMIT) "Newest $MATCH_LIMIT matches" else "Messages") }
                    items(said, { "said ${it.thread} ${it.id}" }, { "message" }) { hit ->
                        val talk = byKey.getValue(hit.thread)
                        ItemRow(talk.title, moving(Modifier.clickable(role = Role.Button, onClickLabel = "Open matching message") {
                            if (app.visits.top === this@ChatSearchScreen && app.live === live && app.fronted &&
                                query.text.trim().toString() == term && live.feeds.live("inbox").rows.any { it.talk === talk })
                                app.open(ChatScreen(talk.key, talk, focus = hit.id))
                        }), (if (hit.mine) "You: " else "") + hit.text.replace('\n', ' '), ago(hit.at), subLines = 2,
                            lead = { Faces(talk.faces, 48.dp) })
                    }
                }
                if (term.isNotEmpty()) {
                    if (people.isEmpty() && said?.isEmpty() == true && others.isEmpty() && listing.known) item("blank") { Blank("Nothing for “$term”", "Search covers inbox previews and messages loaded on this phone.", small = true) }
                    item("write") { SheetRow("Write to someone new", Icons.Edit) { app.open(NewChatScreen(null, term)) } }
                    if (listing.known && listing.more) loadMatches(live, listing, place)
                }
            }
        }
    }
}

/** Chats from people the reader does not know, or with [closed] the ones Instagram set aside. Reading one here tells them nothing. */
@Stable
class AsksScreen(private val closed: Boolean = false) : Screen {
    override val direct = true
    override val key = if (closed) "hidden asks" else "asks"
    override val place = Site.asks
    private val scroll = LazyListState()
    private val query = TextFieldState()

    override fun back(): Boolean = query.text.isNotEmpty().also { if (it) query.clearText() }
    override val inner get() = query.text.isNotEmpty()

    override fun close(live: Live) { if (!closed) live.feeds.forget(place.list) }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val asks = live.feeds.live(if (closed) "hidden" else "asks")
        val aside = live.feeds.live("hidden").rows.size
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val late = late(listing)
        val rules = app.library.words
        val term = query.text.trim().toString()
        val loaded = remember(asks.rows) { asks.rows.mapNotNull(Entry::talk) }
        // What Instagram set aside keeps its words to itself, in the list and in a search.
        val rows = remember(loaded, rules, term) { loaded.filter { talk -> term.isEmpty() || matchesRequest(term,
            listOf(talk.title) + talk.mates.flatMap { listOf(it.name, it.who.handle) }, if (closed) null else rules.preview(talk.mine, talk.text)) } }
        Ahead(live, listing, place, scroll) { term.isEmpty() && scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
        Headed({ TopBar(app, if (closed) "Hidden requests" else "Requests") }) { above ->
            val padding = above.space(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
            Pulled(pull, above) {
                LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                    if (loaded.isNotEmpty()) item("about") { Label(if (closed) "Instagram moved these here because they may be spam or rude." else "They won’t know you’ve seen it until you accept.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), 13.5f, colors.quiet) }
                    if (loaded.size > SEARCHED || term.isNotEmpty()) item("search") { SearchField(query, "Search requests", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    items(rows, { it.key }, { "chat" }) { TalkRow(app, it, moving(), ask = true, closed = closed) }
                    if (rows.isEmpty()) item("blank") { when {
                        listing.problem.isNotEmpty() || late.value -> Blank("The requests didn’t load", problem(listing), action = AGAIN) { late.value = false; pull.run() }
                        !listing.known -> Lines(face = 48.dp)
                        term.isNotEmpty() -> Blank("No requests from “$term”", "Try another name.", action = "Clear search", small = true) { query.clearText() }
                        else -> Blank("No requests", if (closed) "Requests that may be spam or rude wait here." else "Messages from people you don’t follow wait here.")
                    } }
                    if (!closed && aside > 0) item("hidden") { Go("Hidden requests", note = if (aside == 1) "1 that may be unwanted" else "$aside that may be unwanted", glyph = Icons.EyeOff) { app.open(AsksScreen(true)) } }
                    if (loaded.isNotEmpty()) item("site") { Button("Delete or accept several on Instagram", Modifier.fillMaxWidth().padding(16.dp), Kind.LINE, wide = true) { app.reveal(place, "Requests", "Open a request to accept or delete it. Delete all is at the bottom of the list.") } }
                    if (listing.known && (listing.more || listing.problem.isNotEmpty()) && listing.rows.isNotEmpty()) {
                        if (term.isEmpty()) foot(live, listing, place) else loadMatches(live, listing, place)
                    }
                }
            }
        }
    }

    private companion object {
        /** A shorter list is read faster than it is searched. */
        const val SEARCHED = 8
    }
}

/** A group is one destination. Its members are not individual recent chats. */
@Composable
internal fun recentChats(live: Live): List<Talk> {
    val rows = live.feeds.live("inbox").rows
    return remember(rows) { rows.mapNotNull(Entry::talk).filter { it.folder == "inbox" } }
}

@Composable
internal fun RecentState(live: Live, listing: Listing) {
    val late = late(listing)
    when {
        listing.problem.isNotEmpty() || late.value -> Blank("Recent chats didn’t load", "You can still search for someone.", action = AGAIN, small = true) {
            late.value = false
            live.actions.scope.launch { live.actions.refresh(listing, Site.inbox) }
        }
        !listing.known || !live.feeds.live("inbox").known -> Lines(count = 3, face = 44.dp)
        else -> Note("No recent chats. Search for someone to message.")
    }
}

/** A search result alone never authorizes delivery. */
@Composable
internal fun recipientRows(live: Live, inbox: List<Talk>, found: Finding, query: String): List<Entry> {
    if (live.account.self == null) return emptyList()
    return remember(inbox, found.rows, found.asked, query) {
        val local = inbox.filterNot { it.group }.mapNotNull { it.mates.singleOrNull()?.who }
            .filter { it.handle.contains(query, true) || it.name.contains(query, true) }
        val remote = if (query.isNotEmpty() && found.asked == query) found.rows else emptyList()
        (local + remote).filter { it.id.isNotEmpty() && it.handle.isNotBlank() }
            .distinctBy { it.id }.map { Entry(it.id, "person", null, it, JSONObject()) }
    }
}

/** Finds someone to write to. With [to] it looks for that person by itself and goes on to their chat. */
@Stable
class NewChatScreen(private val to: Author?, start: String = "") : Screen {
    override val direct = true
    override val key = "new chat ${to?.id.orEmpty()}"
    private var searching by mutableStateOf(to != null || start.isNotEmpty())
    override val place get() = if (searching) Site.writing.copy(list = "") else Site.inbox
    private val words = TextFieldState(to?.handle ?: start)
    private val scroll = LazyListState()
    private var chosenFor = ""
    private var chosen by mutableStateOf<Entry?>(null)
    internal var offer: MessageOffer? = null

    private fun review(app: App, live: Live, chat: ChatScreen) {
        if (app.live !== live || app.visits.top !== this || !app.fronted) return
        val item = offer
        if (item != null && !item.available(live)) return app.warn("This item is no longer available.")
        val previous = app.visits.stack.getOrNull(app.visits.stack.lastIndex - 1) as? ChatScreen
        if (previous != null && previous.real == chat.real) {
            if (previous.offer != null) return app.warn("Review or dismiss the copy already in that chat.", paired = true)
            previous.offer = item
            app.back()
        } else {
            chat.offer = item
            app.visits.swap(chat)
            app.closed(this)
        }
    }
    override val rises get() = to == null
    override val bare = true

    private fun open(app: App, live: Live, row: Entry, query: String) {
        if (app.live !== live || app.visits.top !== this || !app.fronted ||
            words.text.toString().trim().trimStart('@').take(100) != query) return
        val who = row.person ?: return
        live.conversation(who)?.let { return review(app, live, it) }
        val result = live.feeds.follow("recipients:$query").rows.singleOrNull {
            it.person?.id == who.id && it.person.handle == who.handle
        }
        val id = result?.data?.optString("fbid").orEmpty()
        if (id.matches(Regex("[0-9]{1,30}")) && result != null) {
            val seed = JSONObject().put("users", org.json.JSONArray().put(result.data))
            review(app, live, ChatScreen(id, Talk(id, seed), recipient = who))
        } else if (to == null) app.warn("Couldn’t verify this chat", "Open profile") {
            if (app.visits.top === this) app.reveal(Site.profile(who.handle), who.handle, "Tap Message at the top of this profile.")
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        if (to != null && !to.identifiable()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                TopBar(app, "Messages")
                Blank("Couldn’t verify this person", "Go back to Messages and search for them by username.")
            }
            return
        }
        if (live.web.prepared != place) {
            CheckingPage(app, this, LocalOwners.current)
            return
        }
        val listing = live.feeds.follow(Site.inbox.list)
        val chats = recentChats(live)
        if (searching) Begin(words, 250, on = to == null)
        val asked = words.text.toString().trim().trimStart('@').take(100)
        val found = rememberPeople(live, direct = true) { asked }
        val rows = recipientRows(live, chats, found, asked)
        val current = asked.isEmpty() || found.asked == asked && !found.waiting
        val missing = current && found.failed && rows.isEmpty()
        var unavailable by remember(to, asked, found.tries) { mutableStateOf(false) }
        val active = app.visits.top === this && app.fronted && LocalOwners.current.matched
        LaunchedEffect(asked) { if (chosenFor != asked) chosen = null }
        LaunchedEffect(current, rows, asked, active) {
            if (to == null || !active || !current || asked != to.handle) return@LaunchedEffect
            rows.singleOrNull {
                it.person?.id == to.id && it.person.handle == to.handle
            }?.let { open(app, live, it, asked) }
            // A contact can lack a unique chat address, or an older inbox row may name another handle.
            unavailable = app.visits.top === this@NewChatScreen
        }
        val known = remember(chats, asked) { if (asked.isEmpty()) chats else chats.filter { it.group && it.title.contains(asked, true) } }
        if (!searching) Ahead(live, listing, Site.inbox, scroll) {
            scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 5 }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (to != null) {
                TopBar(app, to.handle)
                if (unavailable) Blank("Couldn’t verify this chat", "Instagram didn’t identify one chat for @${to.handle}. Nothing was sent.",
                    action = if (found.failed) AGAIN else "", site = { app.reveal(Site.profile(to.handle), to.handle, "Tap Message at the top of this profile, if they take messages.") }) {
                    found.tries++
                } else Lines(count = 5)
                return@Column
            }
            val selected = rows.singleOrNull { it.key == chosen?.key && it.person?.handle == chosen?.person?.handle && chosenFor == asked }
            TopBar(app, if (offer == null) "New message" else "Send to", close = true) {
                if (asked.isNotEmpty()) Button(if (offer == null) "Chat" else "Review", Modifier.padding(end = 10.dp), enabled = current && selected != null, small = true) {
                    selected?.let { open(app, live, it, asked) }
                }
            }
            offer?.let { Note("Choose a conversation to review a new message. Nothing is sent yet.") }
            val field = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            if (searching) SearchField(words, "Search people", field)
            else SearchLink("Search people", field) { searching = true }
            LazyColumn(Modifier.weight(1f).imePadding(), scroll, PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
                if (asked.isEmpty()) {
                    if (offer == null) item("group") { Go("Create a group chat", note = OPENS, glyph = Icons.People) { app.reveal(Site.writing, "New group", "Choose everyone who should be in the group, then Chat.") } }
                    if (known.isNotEmpty()) item("recent") { Section("Recent chats") }
                }
                items(known, { "chat ${it.key}" }, { "chat" }) { talk ->
                    val who = talk.mates.singleOrNull()?.who?.takeUnless { talk.group }
                    ItemRow(talk.title, moving(Modifier.clickable(role = Role.Button) {
                        if (live.feeds.live("inbox").rows.any { it.talk === talk }) review(app, live, ChatScreen(talk.key, talk))
                    }), if (talk.group) "Group chat" else who?.handle.orEmpty(), verified = who?.verified == true,
                        lead = { Faces(talk.faces, 44.dp) })
                }
                if (asked.isEmpty()) {
                    if (known.isEmpty()) item("recent-state") { RecentState(live, listing) }
                    if (!searching && listing.known && listing.more) foot(live, listing, Site.inbox)
                    return@LazyColumn
                }
                items(rows, { it.key }, { "person" }) { row -> row.person?.let { who ->
                    val on = selected === row
                    ItemRow(who.handle, moving(Modifier.alpha(if (current || on) 1f else .5f).selectable(on, current || on, role = Role.RadioButton) { chosenFor = asked; chosen = if (on) null else row }), who.name, chosen = on, subLines = 1, verified = who.verified, lead = { Avatar(who.avatar, 44.dp) }) { Chosen(on, true) }
                } }
                if (missing || rows.isEmpty() && known.isEmpty()) item("blank") { when {
                    missing -> Blank(if (asked.isEmpty()) "The people didn’t load" else "Couldn’t search for “$asked”", "Check the connection, then try again.", action = AGAIN) { found.tries++ }
                    !current -> Lines(count = 4)
                    else -> Blank("Nobody found", "Try another name.", small = true)
                } }
            }
        }
    }
}

/** A note over the face of who shared it. */
@Composable
private fun NoteTile(face: String, name: String, text: String, empty: Boolean, close: Boolean, open: () -> Unit) = Tight(1.2f) {
    Column(Modifier.width(81.dp).clip(Control).clickable(role = Role.Button, onClick = open).padding(horizontal = 5.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(6.dp)).background(colors.card).border(1.dp, if (close) colors.mark else colors.edge, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 5.dp), Alignment.Center) {
            Label(text, size = 11.5f, color = if (empty) colors.quiet else colors.text, lines = 3, align = TextAlign.Center, height = 13f)
        }
        Avatar(face, 46.dp, Modifier.padding(top = 5.dp).size(46.dp))
        Label(name, Modifier.padding(top = 5.dp), 12, colors.quiet, lines = 1, align = TextAlign.Center)
    }
}
