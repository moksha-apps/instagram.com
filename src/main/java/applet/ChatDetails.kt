package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Everything about one chat: who is in it, what was shared, and how it behaves. */
@Stable
class ChatDetailsScreen(private val chat: ChatScreen, private val seed: Talk) : Screen {
    override val direct = true
    override val key = "details ${chat.key}"
    override val place get() = chat.place
    override val bare = true
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) {
        val talk = chat.talk(live) ?: seed
        val lines = chat.lines(live)
        Page(app, if (talk.group) "Group" else "Details") {
            Column(Modifier.weight(1f).verticalScroll(scroll).navigationBarsPadding().padding(bottom = 24.dp)) {
                val other = talk.mates.singleOrNull()?.takeIf { !talk.group }
                Face(app, talk, other)
                if (talk.group) {
                    Section("${talk.mates.size + 1} people")
                    live.account.self?.let { self -> ItemRow(self.handle, sub = "You", lead = { Avatar(self.avatar, 44.dp) }) }
                    for (mate in talk.mates) key(mate.fbid) {
                        ItemRow(mate.name, Modifier.clickable(onClickLabel = "Options", role = Role.Button) { app.show { Member(app, talk, mate) } }, mate.who.handle.takeIf { it != mate.name }.orEmpty(), verified = mate.who.verified, lead = { Avatar(mate.who.avatar, 44.dp) }) { Icon(Icons.More, colors.quiet, size = 20.dp) }
                    }
                } else if (other != null) Go("Profile", glyph = Icons.Person) { app.person(other.who.handle) }
                if (!talk.group) Go("Create a group chat", note = OPENS, glyph = Icons.People) { app.reveal(Site.writing, "New group", "Choose everyone who should be in the group, then Chat.") }
                Go("Search in chat", glyph = Icons.Search) { app.open(ChatFindScreen(chat)) }
                Go("Photos, reels and links", glyph = Icons.Grid) { app.open(ChatSharedScreen(chat)) }
                Go("Call", note = "In Instagram’s app", glyph = Icons.Phone) { app.elsewhere("Call", "Calls need a microphone and a camera, and Instagram’s pages get neither here. Open the chat in Instagram’s app and tap the phone or the camera at the top.", place) }
                Go("Nicknames", glyph = Icons.Edit) { app.open(NicknamesScreen(chat.real)) }
                Toggle("Mute messages", "", talk.muted, glyph = Icons.BellOff) { on -> if (on) app.show { MuteFor(app) { chat.mute(live, it) } } else chat.mute(live, 0) }
                Go("Mute calls", note = "In Instagram’s app", glyph = Icons.Phone) { app.elsewhere("Mute calls", "Calls from this chat can be silenced in Instagram’s app. Open the chat there, tap the name at the top, then Mute.", place) }
                Go("Disappearing messages", note = "In Instagram’s app", glyph = Icons.Clock) { app.elsewhere("Disappearing messages",
                    "Messages can disappear a while after they are sent. Open the chat in Instagram’s app and tap the name at the top to choose how long. This changes the chat for ${if (talk.group) "everyone in it" else "both of you"}.", place) }
                Pinned(app, live, lines)
                PinRow(app, live, talk)
                if (talk.group) {
                    Section("Group")
                    // Instagram's page opens these from the i beside the name of the chat.
                    for ((label, glyph, words) in listOf(Triple("Change name", Icons.Edit, "Change beside the group’s name"), Triple("Change picture", Icons.Photo, "the group’s picture, if Instagram offers it"), Triple("Add people", Icons.PersonAdd, "Add people"),
                        Triple("Approve new members", Icons.PersonTab, "Approval required to join, if you run this group"), Triple("Invite link", Icons.Link, "Invite link")))
                        SheetRow(label, glyph, note = OPENS) { group(app, talk, label, words) }
                    SheetRow("Leave chat", Icons.Logout, colors.danger) {
                        app.ask("Leave ${talk.title}?", "You won’t get messages from it unless someone adds you back. You confirm it on Instagram.", "Leave") { group(app, talk, "Leave chat", "Leave chat") }
                    }
                }
                val self = live.account.self?.id
                if (other != null && other.who.id != self) {
                    TieRows(app, live, other.who)
                    SheetRow("Report", Icons.Flag, colors.danger, OPENS) { app.reveal(place, "Report", "Open the i beside the name, then Report. Instagram asks for the reason next.") }
                }
                // The chat itself is gone as well, so the reader is taken back to their inbox.
                DeleteRow(app, live, talk) { app.back(); if (app.visits.top === chat) app.back() }
            }
        }
    }

    @Composable
    private fun Face(app: App, talk: Talk, other: Mate?) = Column(Modifier.fillMaxWidth().line().padding(horizontal = 16.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Faces(talk.faces, 72.dp)
        Label(talk.title, Modifier.padding(top = 10.dp), 17, colors.strong, FontWeight.Bold, align = TextAlign.Center)
        if (other != null && other.who.handle != talk.title) Label(other.who.handle, Modifier.padding(top = 2.dp), 13.5f, colors.quiet, align = TextAlign.Center)
        if (talk.group) Word("Change name", 14f) { group(app, talk, "Change name", "Change beside the group’s name") }
    }

    private fun group(app: App, talk: Talk, title: String, words: String) = app.reveal(place, title, "Open the i beside “${talk.title}”, then choose $words.")

    @Composable
    private fun Pinned(app: App, live: Live, lines: List<Line>) {
        val rules = chat.mailbox(live).rules(app.library.words)
        val pinned = lines.filter { line -> line.pinned && with(chat) { !line.filtered(live, rules) } }
        for (line in pinned) SheetRow(line.brief.take(80).replace('\n', ' '), Icons.Pin, note = "Pinned message") { chat.jump(app, line.id) }
    }

    @Composable
    private fun Member(app: App, talk: Talk, mate: Mate) {
        SheetTitle(mate.name)
        SheetRow("View profile", Icons.Person) { app.hide(); app.person(mate.who.handle) }
        SheetRow("Message", Icons.Comment) { app.hide(); app.write(mate.who) }
        SheetRow("Make admin", Icons.Star, note = "If you run this group. $OPENS") { group(app, talk, "Make admin", "the dots beside ${mate.name}, then Make admin") }
        SheetRow("Remove from group", Icons.PersonOff, colors.danger, "If you run this group") {
            app.ask("Remove ${mate.name} from the group?", "They stop getting its messages. You confirm it on Instagram.", "Remove") { group(app, talk, "Remove from group", "the dots beside ${mate.name}, then Remove from group") }
        }
    }
}

/** What a search or a list of shared things says about how far back it reaches. */
private fun LazyListScope.further(live: Live, chat: ChatScreen, listing: Listing) {
    if (listing.known && listing.more) item("further") {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Label("This covers the messages that are loaded so far.", size = 13.5f, color = colors.quiet)
            Button(if (listing.loading) "Loading…" else "Look further back", Modifier.padding(top = 10.dp), Kind.LINE, enabled = !listing.loading, small = true) { listing.problem = ""; chat.older(live) }
        }
    }
}

/** Finds a word in the messages of one chat. */
@Stable
class ChatFindScreen(private val chat: ChatScreen) : Screen {
    override val direct = true
    override val key = "find ${chat.key}"
    override val place get() = chat.place
    override val bare = true
    private val words = TextFieldState()
    private val scroll = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Search in chat") {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (words.text.isEmpty()) { delay(300); runCatching { focus.requestFocus() } } }
        val term = words.text.trim().toString()
        val lines = chat.lines(live)
        val talk = chat.talk(live)
        val rules = chat.mailbox(live).rules(app.library.words)
        val found = remember(lines, term, rules) { if (term.isEmpty()) emptyList() else lines.filter { line -> line.kind != "system" && line.brief.contains(term, true) && with(chat) { line.id !in gone && !line.filtered(live, rules) } }.take(100) }
        SearchField(words, "Search messages", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), focus)
        LazyColumn(Modifier.weight(1f).imePadding(), scroll, PaddingValues(bottom = 24.dp)) {
            items(found, { it.id }) { line ->
                val mate = talk?.mates?.find { it.fbid == line.by }
                ItemRow(if (line.mine) "You" else mate?.name ?: talk?.title.orEmpty(), moving(Modifier.clickable(onClickLabel = "Go to that message", role = Role.Button) { chat.jump(app, line.id) }), line.brief.replace('\n', ' '), ago(line.at),
                    lead = { Avatar(if (line.mine) live.account.self?.avatar.orEmpty() else mate?.who?.avatar.orEmpty(), 40.dp) })
            }
            if (term.isNotEmpty() && found.isEmpty()) item("blank") { Blank("No messages with “$term”", "Try another word, or look further back in the chat.", small = true) }
            if (term.isNotEmpty()) further(live, chat, live.feeds.follow("chat:${chat.real}"))
        }
    }
}

/** The pictures, reels and links of one chat. */
@Stable
class ChatSharedScreen(private val chat: ChatScreen) : Screen {
    override val direct = true
    override val key = "shared ${chat.key}"
    override val place get() = chat.place
    override val bare = true
    private var part by mutableIntStateOf(0)
    private val scrolls = List(3) { LazyListState() }

    private class Piece(val key: String, val pic: String, val film: Boolean, val label: String, val open: (App) -> Unit)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Shared") {
        val rules = chat.mailbox(live).rules(app.library.words)
        val all = chat.lines(live)
        val lines = remember(all, rules) { all.filter { line -> with(chat) { line.id !in gone && !line.filtered(live, rules) } } }
        val shots = remember(lines) { lines.flatMap { line -> line.shots.mapIndexed { at, shot -> Piece("${line.id} $at", shot.url(480), shot.video.isNotEmpty(), if (shot.video.isEmpty()) "Photo" else "Video") { it.open(MediaScreen(asPost(line.id, line.shots), at, direct = true)) } } } }
        val reels = remember(lines) { lines.filter { it.card?.to?.contains("/reel") == true && it.card.pic.isNotEmpty() }.map { line -> Piece(line.id, line.card!!.pic, true, line.card.title.ifEmpty { "Reel" }) { it.link(line.card.to) } } }
        val links = remember(lines) { lines.mapNotNull { line ->
            val to = line.card?.to.orEmpty().ifEmpty { line.words.spans.firstOrNull { it.to.startsWith("http") }?.to.orEmpty() }
            if (to.isEmpty() || to.contains("/reel")) null else line to to
        } }
        Tabs(listOf("Photos and videos", "Reels", "Links"), part, fit = true) { part = it }
        val listing = live.feeds.follow("chat:${chat.real}")
        key(part) {
            LazyColumn(Modifier.weight(1f), scrolls[part], PaddingValues(bottom = 24.dp)) {
                val pieces = if (part == 0) shots else reels
                if (part < 2) items(pieces.chunked(3), { it[0].key }) { row -> Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), Arrangement.spacedBy(2.dp)) {
                    for (piece in row) Box(Modifier.weight(1f).aspectRatio(if (part == 0) 1f else .5625f).clickable(role = Role.Button) { piece.open(app) }, Alignment.Center) {
                        Picture(piece.pic, 320, Modifier.fillMaxSize(), label = piece.label)
                        if (piece.film) PlayTile(size = 32.dp)
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                } }
                else items(links, { it.first.id }) { (line, to) ->
                    ItemRow(line.card?.title.orEmpty().ifEmpty { to.removePrefix("https://").removePrefix("www.") }, Modifier.clickable(onClickLabel = "Open", role = Role.Button) { app.link(to) }, line.card?.about.orEmpty(), ago(line.at), subLines = 1,
                        lead = { if (line.card?.pic.isNullOrEmpty()) Sign(Icons.Link, size = 44.dp) else Picture(line.card!!.pic, 144, Modifier.size(44.dp).clip(Control)) })
                }
                if (if (part < 2) pieces.isEmpty() else links.isEmpty()) item("blank") {
                    if (!listing.known) { if (part < 2) Tiles(rows = 3) else Lines(count = 4) }
                    else Blank(listOf("No photos or videos yet", "No reels yet", "No links yet")[part], "What you send each other in this chat is kept here.", small = true)
                }
                further(live, chat, listing)
            }
        }
    }
}
