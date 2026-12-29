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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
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
        val talks = remember(chats.rows) { chats.rows.map(::Talk) }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val padding = PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val late = late(listing)
        Ahead(live, listing, place) { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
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
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { BigBar("Messages") { Tap(Icons.Edit, "New message") { app.newChat() } } }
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
        preview.ifEmpty { "Say hello" }.replace('\n', ' '), if (talk.at > 0) ago(talk.at) else "", talk.unread, subLines = 1, lead = { Faces(talk.faces, 48.dp) }) {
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
        val chats = live.feeds.live("inbox")
        Begin(query, 250, on = query.text.isEmpty())
        val term = query.text.trim().toString()
        val rules = app.library.words
        val all = remember(chats.rows) { chats.rows.map(::Talk) }
        fun Talk.named() = title.contains(term, true) || mates.any { it.who.handle.contains(term, true) || it.name.contains(term, true) }
        val people = remember(all, term) { if (term.isEmpty()) emptyList() else all.filter { it.named() } }
        val said = remember(all, term, rules) { if (term.isEmpty()) emptyList() else all.filter { talk -> mailbox(talk.folder).preview(rules, talk.mine, talk.text)?.contains(term, true) == true } }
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
                if (term.isEmpty()) item("scope") { Note("This looks through the chats loaded on this phone: names, and the latest message of each. It doesn’t search older messages.") }
                if (people.isNotEmpty()) { item("people") { Section("People") }; items(people, { "who ${it.key}" }, { "chat" }) { talk ->
                    ItemRow(talk.title, moving(Modifier.clickable(role = Role.Button) { app.chat(talk) }), if (talk.group) "${talk.mates.size + 1} people" else talk.mates.firstOrNull()?.who?.handle.orEmpty(), lead = { Faces(talk.faces, 44.dp) })
                } }
                if (others.isNotEmpty()) { item("others") { Section("No chat yet") }; items(others, { "new ${it.id}" }, { "person" }) { who ->
                    ItemRow(who.name.ifEmpty { who.handle }, moving(Modifier.clickable(role = Role.Button) { app.write(who) }), who.handle, subLines = 1, verified = who.verified, lead = { Avatar(who.avatar, 44.dp) })
                } }
                if (said.isNotEmpty()) { item("messages") { Section("Messages") }; items(said, { "said ${it.key}" }, { "chat" }) { TalkRow(app, it, moving()) } }
                if (term.isNotEmpty()) {
                    if (people.isEmpty() && said.isEmpty() && others.isEmpty() && listing.known) item("blank") { Blank("Nothing for “$term”", "This looks at the chats that are loaded and their latest messages.", small = true) }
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
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val padding = PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val late = late(listing)
        val rules = app.library.words
        val term = query.text.trim().toString()
        val loaded = remember(asks.rows) { asks.rows.map(::Talk) }
        // What Instagram set aside keeps its words to itself, in the list and in a search.
        val rows = remember(loaded, rules, term) { loaded.filter { talk -> term.isEmpty() || matchesRequest(term,
            listOf(talk.title) + talk.mates.flatMap { listOf(it.name, it.who.handle) }, if (closed) null else rules.preview(talk.mine, talk.text)) } }
        Ahead(live, listing, place) { term.isEmpty() && scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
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
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, if (closed) "Hidden requests" else "Requests") }
        }
    }

    private companion object {
        /** A shorter list is read faster than it is searched. */
        const val SEARCHED = 8
    }
}

/** Finds someone to write to. With [to] it looks for that person by itself and goes on to their chat. */
@Stable
class NewChatScreen(private val to: Author?, start: String = "") : Screen {
    override val direct = true
    override val key = "new chat ${to?.id.orEmpty()}"
    override val place = Site.writing
    private val words = TextFieldState(to?.handle ?: start)
    private val scroll = LazyListState()
    private var asked by mutableStateOf("")
    private var failed by mutableStateOf(false)
    private var tries by mutableIntStateOf(0)
    private var chosen by mutableStateOf<Entry?>(null)
    override val rises get() = to == null
    override val bare = true

    override fun close(live: Live) { if (asked.isNotEmpty()) live.feeds.forget("recipients:$asked") }

    private fun open(app: App, live: Live, row: Entry, swap: Boolean) {
        val who = row.person ?: return
        val known = live.feeds.live("inbox").rows.map(::Talk).find { talk -> !talk.group && talk.mates.any { it.who.id == who.id } }
        val fbid = row.data.optString("fbid")
        if (known == null && fbid.isEmpty()) return app.reveal(Site.profile(who.handle), who.handle, "Tap Message at the top of this profile, if they take messages.")
        val seed = known ?: Talk(fbid, JSONObject().put("users", org.json.JSONArray().put(JSONObject(row.data.toString()).put("id", who.id))))
        val screen = ChatScreen(seed.key, seed)
        if (swap) { app.visits.swap(screen); close(live) } else app.open(screen)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val first = live.feeds.follow("recipients")
        Begin(words, 250, on = to == null)
        LaunchedEffect(live, tries) {
            snapshotFlow { words.text.trim().toString().take(100) }.collectLatest { text ->
                failed = false
                if (text.isEmpty()) { asked = ""; return@collectLatest }
                if (!SEEKS) {
                    asked = text
                    failed = withTimeoutOrNull(6_000) { while (!first.known) delay(30) } == null
                    return@collectLatest
                }
                delay(300)
                val before = asked
                asked = text
                val list = live.feeds.follow("recipients:$text")
                if (!list.known) {
                    // The page draws its field a moment after it is reached.
                    var found = false
                    repeat(3) { if (!found) { if (it > 0) delay(700); found = live.web.at(place) { live.actions.view("findPeople", "more recipients:$text", JSONObject().put("query", text)) } == true } }
                    if (found) withTimeoutOrNull(2_000) { while (!list.known) delay(30) }
                    failed = !list.known
                }
                if (before.isNotEmpty() && before != text) live.feeds.forget("recipients:$before")
            }
        }
        val listing = if (asked.isEmpty() || !SEEKS) first else live.feeds.follow("recipients:$asked")
        var kept by remember { mutableStateOf<List<Entry>>(emptyList()) }
        LaunchedEffect(listing.rows, listing.known, failed) { if (listing.known) kept = listing.rows else if (failed) kept = emptyList() }
        LaunchedEffect(listing.known, asked) {
            if (to != null && asked == to.handle && listing.known) listing.rows.find { it.person?.id == to.id }?.let { open(app, live, it, true) } ?: run { failed = true }
        }
        val missing = failed && !listing.known
        // Whoever an earlier search found stays in sight while the next one runs, and nobody can choose them under other words.
        val rows = (if (listing.known) listing.rows else if (missing) emptyList() else kept).let { if (SEEKS) it else it.named(asked) }
        val current = listing.known && words.text.trim().take(100).toString() == asked
        val chats = live.feeds.live("inbox")
        val known = remember(chats.rows, asked) { if (asked.isEmpty()) emptyList() else chats.rows.map(::Talk).filter { talk -> talk.group && talk.title.contains(asked, true) } }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (to != null) {
                TopBar(app, to.handle)
                if (failed) Blank("Couldn’t open this chat", "Instagram didn’t offer ${to.handle} as someone to write to.", site = { app.reveal(Site.profile(to.handle), to.handle, "Tap Message at the top of this profile, if they take messages.") }) else Lines(count = 5)
                return@Column
            }
            TopBar(app, "New message", close = true) { Button("Chat", Modifier.padding(end = 10.dp), enabled = chosen != null, small = true) { chosen?.let { open(app, live, it, true) } } }
            SearchField(words, "Search people", Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            LazyColumn(Modifier.weight(1f).imePadding(), scroll, PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
                if (asked.isEmpty()) {
                    item("group") { Go("Create a group chat", note = OPENS, glyph = Icons.People) { app.reveal(place, "New group", "Choose everyone who should be in the group, then Chat.") } }
                    if (rows.isNotEmpty()) item("suggested") { Section("Suggested") }
                }
                items(known, { "chat ${it.key}" }, { "chat" }) { TalkRow(app, it, moving()) }
                items(rows, { it.key }, { "person" }) { row -> row.person?.let { who ->
                    val on = chosen?.key == row.key
                    ItemRow(who.handle, moving(Modifier.alpha(if (current || on) 1f else .5f).selectable(on, current || on, role = Role.RadioButton) { chosen = if (on) null else row }), who.name, chosen = on, subLines = 1, verified = who.verified, lead = { Avatar(who.avatar, 44.dp) }) { Chosen(on, true) }
                } }
                if (missing || rows.isEmpty() && known.isEmpty()) item("blank") { when {
                    missing -> Blank(if (asked.isEmpty()) "The people didn’t load" else "Couldn’t search for “$asked”", "Check the connection, then try again.", action = AGAIN) { tries++ }
                    !listing.known -> Lines(count = 5)
                    SEEKS -> Blank("Nobody found", "Try another name.", small = true)
                    else -> Blank("Not among the people here", "This list holds the people Instagram suggests. You can search for everyone on Instagram’s own page.", action = OPEN, small = true) { app.reveal(place, "New message", "Search for $asked there, then tap Chat.") }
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
