package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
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
    override val key = "inbox"
    override val place = Site.inbox
    private val scroll = LazyListState()
    private val shelf = LazyListState()
    private val query = TextFieldState()
    private var unreadOnly by mutableStateOf(false)
    override fun back(): Boolean = when {
        query.text.isNotEmpty() -> { query.clearText(); true }
        unreadOnly -> { unreadOnly = false; true }
        else -> false
    }

    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val chats = live.feeds.live("inbox")
        val notes = live.feeds.live("notes")
        val all = remember(chats.rows) { chats.rows.map(::Talk) }
        val term = query.text.trim().toString()
        val rules = app.library.words
        val talks = remember(all, term, unreadOnly, rules) {
            all.filter { talk ->
                (!unreadOnly || talk.unread) && (term.isBlank() || talk.title.contains(term, true) ||
                    mailbox(talk.folder).preview(rules, talk.mine, talk.text)?.contains(term, true) == true ||
                    talk.mates.any { it.who.handle.contains(term, true) || it.name.contains(term, true) })
            }
        }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val padding = PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val late = late(listing)
        val filtering = term.isNotEmpty() || unreadOnly
        Ahead(live, listing, place) { !filtering && scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                    item("find") { ChatSearch(query, "Search chats") }
                    if (term.isEmpty()) item("notes") { Notes(app, live, notes.rows) }
                    item("title") { Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label("Messages", Modifier.weight(1f).semantics { heading() }, 17, colors.strong, FontWeight.Bold)
                        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { app.asks() }.padding(horizontal = 8.dp), Alignment.Center) { Label("Requests", size = 15, color = colors.action, weight = FontWeight.Bold) }
                    } }
                    items(talks, { it.key }, { "chat" }) { TalkRow(app, it, Modifier.animateItem(), doing = live.actions.talks[it.key]) { app.show { Options(app, live, it) } } }
                    when {
                        talks.isNotEmpty() -> if (!filtering && listing.more && listing.known) item("foot") { Foot(live, listing, place) }
                        filtering && chats.known -> item("blank") {
                            Blank("No matching chats", "Search checks loaded chats and their latest messages.", action = "Clear filters") {
                                query.clearText()
                                unreadOnly = false
                            }
                        }
                        listing.problem.isNotEmpty() || late.value -> item("blank") { Blank("Your messages didn’t load", problem(listing), action = "Try again") { late.value = false; pull.run() } }
                        !listing.known || !chats.known -> item("bones") { Lines(face = 56.dp) }
                        else -> item("blank") { Blank("No messages yet", "Send someone a message, or share a post with them.", action = "New message") { app.newChat() } }
                    }
                    if (filtering && listing.known && listing.more) loadMatches(live, listing, place)
                }
            }
            Row(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding().height(BarHeight).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Inbox", Modifier.weight(1f).semantics { heading() }, 24, colors.strong, FontWeight.Bold, 1, height = 30f)
                Button(if (unreadOnly) "Show all" else "Unread", kind = if (!unreadOnly) Kind.LINE else Kind.WINE, small = true) { unreadOnly = !unreadOnly }
                Tap(Icons.Edit, "New message") { app.newChat() }
            }
        }
    }

    @Composable
    private fun Notes(app: App, live: Live, notes: List<Entry>) {
        val self = live.account.self
        val own = notes.find { it.data.optBoolean("mine") }
        LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), shelf, PaddingValues(horizontal = 8.dp)) {
            item("own") { NoteTile(self?.avatar.orEmpty(), "Your note", own?.data?.optString("text") ?: "Share a thought", own == null, false) { if (own == null) app.note() else app.show { NoteSheet(app, live, own) } } }
            items(notes.filter { it !== own }, { it.key }) { row -> row.person?.let { who -> NoteTile(who.avatar, who.name.ifEmpty { who.handle }, row.data.optString("text"), false, row.data.optBoolean("close")) { app.show { NoteSheet(app, live, row) } } } }
        }
    }

    @Composable
    private fun Options(app: App, live: Live, talk: Talk) {
        SheetTitle(talk.title)
        SheetRow("Open chat", Icons.Comment) { app.hide(); app.chat(talk) }
        if (!talk.group) talk.mates.firstOrNull()?.let { mate -> SheetRow("View profile", Icons.Person) { app.hide(); app.person(mate.who.handle) } }
        if (talk.key in live.actions.talks) return
        if (!talk.unread) SheetRow("Mark as unread", Icons.Eye) { app.hide(); live.actions.alter(talk, Alter.UNREAD) }
        PinRow(app, live, talk)
        if (talk.muted) SheetRow("Unmute", Icons.Bell) { app.hide(); live.actions.alter(talk, Alter.UNMUTE) }
        else SheetRow("Mute", Icons.Mute) { app.show { MuteFor(app) { live.actions.alter(talk, Alter.MUTE, it) } } }
        DeleteRow(app, live, talk) {}
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TalkRow(app: App, talk: Talk, modifier: Modifier = Modifier, ask: Boolean = false, doing: Alter? = null, options: () -> Unit) {
    val fresh = talk.unread
    val rules = app.library.words
    val preview = remember(ask, talk, rules) {
        mailbox(talk.folder, ask).preview(rules, talk.mine, talk.text) ?: "Message hidden by your word list"
    }
    Row(modifier.fillMaxWidth().combinedClickable(onLongClickLabel = "Chat options", onLongClick = options, role = Role.Button) { app.chat(talk, ask) }
        .semantics(mergeDescendants = true) { stateDescription = if (fresh) "Unread" else "Read" }.heightIn(min = 76.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Faces(talk.faces, 56.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(talk.title, Modifier.weight(1f, false), 16, colors.strong, if (fresh) FontWeight.Bold else FontWeight.Medium, 1, height = 22f)
                if (talk.muted) Icon(Icons.Mute, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Muted")
                if (talk.pinned) Icon(Icons.Pin, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Pinned")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label((doing?.doing ?: preview).ifEmpty { "Say hello" }.replace('\n', ' '), Modifier.weight(1f, false), 14, if (fresh) colors.strong else colors.quiet, if (fresh) FontWeight.Bold else FontWeight.Normal, 1, height = 20f)
                if (talk.at > 0) Label(" · " + ago(talk.at), size = 14, color = colors.quiet, lines = 1, height = 20f)
            }
        }
        if (fresh) Spacer(Modifier.size(10.dp).background(colors.action, CircleShape))
    }
}

@Composable
private fun ChatSearch(query: TextFieldState, hint: String) = Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
    .heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(colors.field)
    .padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Search, colors.quiet, size = 20.dp)
    Typing(query, hint, Modifier.padding(start = 10.dp).weight(1f))
    if (query.text.isNotEmpty()) Tap(Icons.Close, "Clear search") { query.clearText() }
}

/** Chats from people the reader does not know. Reading one here tells them nothing. */
@Stable
class AsksScreen : Screen {
    override val direct = true
    override val key = "asks"
    override val place = Site.asks
    private val scroll = LazyListState()
    private val query = TextFieldState()
    private var open by mutableStateOf(false)

    override fun back(): Boolean = query.text.isNotEmpty().also { if (it) query.clearText() }

    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val asks = live.feeds.live("asks")
        val hidden = live.feeds.live("hidden")
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val padding = PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val late = late(listing)
        val rules = app.library.words
        val term = query.text.trim().toString()
        val loaded = remember(asks.rows) { asks.rows.map(::Talk) }
        val filtered = remember(hidden.rows, open) { if (open) hidden.rows.map(::Talk) else emptyList() }
        fun matches(talk: Talk): Boolean = term.isEmpty() || matchesRequest(term,
            listOf(talk.title) + talk.mates.flatMap { listOf(it.name, it.who.handle) },
            rules.preview(talk.mine, talk.text))
        val rows = remember(loaded, rules, term) { loaded.filter(::matches) }
        // Instagram's own hidden folder stays closed even if a matching query is typed.
        val folded = remember(filtered, rules, term) { filtered.filter(::matches) }
        Ahead(live, listing, place) { term.isEmpty() && scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                    item("search") { ChatSearch(query, "Search loaded requests") }
                    items(rows, { it.key }) { TalkRow(app, it, ask = true) { app.reveal(place, "Requests") } }
                    if (hidden.rows.isNotEmpty()) item("hidden") { SheetRow(if (open) "Close Instagram’s hidden requests" else "Hidden by Instagram, ${hidden.rows.size}", Icons.EyeOff) { open = !open } }
                    if (open) items(folded, { "hidden ${it.key}" }) { TalkRow(app, it, ask = true) { app.reveal(place, "Requests") } }
                    if (rows.isEmpty() && folded.isEmpty() && (hidden.rows.isEmpty() || term.isNotEmpty())) item("blank") { when {
                        listing.problem.isNotEmpty() || late.value -> Blank("The requests didn’t load", problem(listing), action = "Try again") { late.value = false; pull.run() }
                        !listing.known -> Lines(face = 56.dp)
                        term.isNotEmpty() -> Blank("No matching requests", "Search skips hidden previews.", action = "Clear search") { query.clearText() }
                        else -> Blank("No requests", "Messages from people you don’t follow show here first. They don’t know you’ve read them until you accept.")
                    } }
                    if (listing.known && (listing.more || listing.problem.isNotEmpty()) && listing.rows.isNotEmpty()) {
                        if (term.isEmpty()) foot(live, listing, place) else loadMatches(live, listing, place)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Requests") }
        }
    }
}

/** Finds someone to write to. With [to] it looks for that person by itself and goes on to their chat. */
@Stable
class NewChatScreen(private val to: Author?) : Screen {
    override val direct = true
    override val key = "new chat ${to?.id.orEmpty()}"
    override val place = Site.writing
    private val words = TextFieldState(to?.handle.orEmpty())
    private val scroll = LazyListState()
    private var asked by mutableStateOf("")
    private var failed by mutableStateOf(false)
    private var tries by mutableIntStateOf(0)

    override fun close(live: Live) { if (asked.isNotEmpty()) live.feeds.forget("recipients:$asked") }

    private fun open(app: App, live: Live, row: Entry, swap: Boolean) {
        val who = row.person ?: return
        val known = live.feeds.live("inbox").rows.map(::Talk).find { talk -> !talk.group && talk.mates.any { it.who.id == who.id } }
        val fbid = row.data.optString("fbid")
        if (known == null && fbid.isEmpty()) return app.reveal(Site.profile(who.handle), who.handle)
        val seed = known ?: Talk(fbid, JSONObject().put("users", org.json.JSONArray().put(JSONObject(row.data.toString()).put("id", who.id))))
        val screen = ChatScreen(seed.key, seed)
        if (swap) { app.visits.swap(screen); close(live) } else app.open(screen)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val first = live.feeds.follow("recipients")
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (to == null) { delay(250); runCatching { focus.requestFocus() } } }
        LaunchedEffect(live, tries) {
            snapshotFlow { words.text.trim().toString().take(100) }.collectLatest { text ->
                failed = false
                if (text.isEmpty()) { asked = ""; return@collectLatest }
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
        val listing = if (asked.isEmpty()) first else live.feeds.follow("recipients:$asked")
        var kept by remember { mutableStateOf<List<Entry>>(emptyList()) }
        LaunchedEffect(listing.rows, listing.known) { if (listing.known) kept = listing.rows }
        LaunchedEffect(listing.known, asked) {
            if (to != null && asked == to.handle && listing.known) listing.rows.find { it.person?.id == to.id }?.let { open(app, live, it, true) } ?: run { failed = true }
        }
        val rows = if (listing.known) listing.rows else kept
        val chats = live.feeds.live("inbox")
        val known = remember(chats.rows, asked) { if (asked.isEmpty()) emptyList() else chats.rows.map(::Talk).filter { talk -> talk.group && talk.title.contains(asked, true) } }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, to?.let { "Message ${it.handle}" } ?: "New message")
            if (to != null) Box(Modifier.fillMaxSize(), Alignment.Center) {
                if (failed) Blank("Couldn’t open this chat", "Instagram didn’t offer ${to.handle} as someone to write to.", action = "Try on Instagram") { app.reveal(Site.profile(to.handle), to.handle) } else Ring()
                return@Column
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Search, colors.quiet, Modifier.padding(end = 10.dp), 20.dp)
                Typing(words, "Search people", Modifier.weight(1f), focus = focus)
                if (words.text.isNotEmpty()) Tap(Icons.Close, "Clear", size = 18.dp, tint = colors.quiet) { words.clearText() }
            }
            LazyColumn(Modifier.fillMaxSize().imePadding(), scroll, PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)) {
                if (asked.isEmpty()) item("group") { SheetRow("New group on Instagram", Icons.People) { app.reveal(place, "New group") } }
                items(known, { "chat ${it.key}" }) { TalkRow(app, it) {} }
                items(rows, { it.key }) { row -> row.person?.let { who ->
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open(app, live, row, false) }.heightIn(min = 68.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(who.avatar, 48.dp)
                        Column(Modifier.padding(start = 12.dp)) { Named(who, size = 16f); if (who.name.isNotEmpty()) Label(who.name, size = 14, color = colors.quiet, lines = 1) }
                    }
                } }
                if (rows.isEmpty() && known.isEmpty()) item("blank") { when {
                    failed -> Blank("The people didn’t load", "Check the connection, then try again.", action = "Try again") { tries++ }
                    !listing.known -> Lines(count = 5, face = 48.dp)
                    else -> Blank("Nobody found", "Try another name.")
                } }
            }
        }
    }
}

/** A note over the face of who shared it. */
@Composable
private fun NoteTile(face: String, name: String, text: String, empty: Boolean, close: Boolean, open: () -> Unit) =
    Column(Modifier.width(92.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = open).padding(horizontal = 4.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(96.dp)) {
            Avatar(face, 64.dp, Modifier.align(Alignment.BottomCenter))
            Box(Modifier.align(Alignment.TopCenter).widthIn(min = 40.dp).clip(RoundedCornerShape(14.dp)).background(colors.page).padding(2.dp).clip(RoundedCornerShape(12.dp)).background(if (close) colors.mark else colors.field).padding(horizontal = 8.dp, vertical = 5.dp), Alignment.Center) {
                Label(text, size = 12, color = if (close) colors.onMark else if (empty) colors.quiet else colors.text, lines = 2, align = TextAlign.Center, height = 15f)
            }
        }
        Label(name, Modifier.padding(top = 6.dp), 12, colors.quiet, lines = 1, align = TextAlign.Center)
    }
