package applet

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import applet.android.R
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.json.JSONObject

/** The bundled drawing stays still when the list scrolls or the keyboard opens. */
@Composable
private fun BoxScope.ChatWallpaper(app: App) {
    val drawing = app.chatWallpaper
    Box(Modifier.matchParentSize().background(colors.cream)) {
        if (drawing == null) {
            LaunchedEffect(app) {
                app.chatWallpaper = withContext(Dispatchers.Default) {
                    BitmapFactory.decodeResource(app.context.resources, R.drawable.lotus_pond)
                        ?.apply { prepareToDraw() }?.asImageBitmap()
                }
            }
        } else {
            Image(drawing, null, Modifier.matchParentSize(), alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop, alpha = .55f)
        }
    }
}

/** One chat. [address] is any number Instagram opens it by. */
@Stable
class ChatScreen(private val address: String, private val seed: Talk?, private val ask: Boolean = false, private val recipient: Author? = null,
                 focus: String? = null) : Screen {
    override val direct = true
    override val key = "chat:$address"
    internal var real by mutableStateOf(address)
    override val place get() = Site.chat(address).copy(list = "chat:$real")
    override val bare = true
    internal val scroll = LazyListState()
    internal var to by mutableStateOf<Line?>(null)
    internal var draft = TextFieldState()
    internal var offer by mutableStateOf<MessageOffer?>(null)
    private lateinit var context: Context
    internal var lit by mutableStateOf("")
    private var requested = focus

    override fun back(): Boolean = (to != null).also { to = null }

    override fun end(live: Live) = leave()

    override fun close(live: Live) {
        packet(live.app)?.takeIf { it.stage == Stage.PREPARING }?.let { finish(live.app, it) }
        live.feeds.mute("chat:$real")
        live.feeds.forget("chat:$real")
        live.feeds.drop("chat:$real")
        live.feeds.drop("sent:$real")
        if (real != address) {
            live.feeds.drop("sent:$address")
            live.feeds.drop("chat:$address")
        }
    }

    private var leave: () -> Unit = {}

    internal fun held(live: Live) = live.feeds.lines.getOrPut(real) { HashMap() }

    // Read the resolved thread's existing header. Opening a link must not
    // subscribe to other people's request previews to identify this thread.
    internal fun mailbox(live: Live): Mailbox {
        val folder = live.feeds.info("chat:$real").value?.optString("folder")
        return mailbox(folder?.ifEmpty { null } ?: seed?.folder, ask)
    }

    internal fun Line.filtered(live: Live, rules: PersonalWords?): Boolean {
        if (rules == null) return false
        val translated = version(live, this).let { if (it.shown) it.text else null }
        val quote = replyText.ifEmpty { held(live)[replyTo]?.brief.orEmpty() }
        return rules.request(false, quote) || rules.request(mine, text, translated, card?.title, card?.label, card?.about,
            moving?.alt, song?.title, song?.by)
    }

    private val reacting = mutableSetOf<String>()
    internal fun react(live: Live, line: Line, emoji: String, on: Boolean) {
        val app = live.app
        val thread = real
        fun current() = app.live === live && app.visits.top === this && app.fronted && real == thread &&
            mailbox(live) == Mailbox.INBOX && held(live)[line.id]?.let { row ->
                !row.gone && row.reactions.any { it.second == me && sameFace(it.first, emoji) } != on
            } == true
        if (!current()) return
        live.actions.earlier(Effect.REACTION, "reaction $thread ${line.id}")?.let { return app.review(it) }
        if (!reacting.add(line.id)) return
        val args = JSONObject().put("chat", thread).put("id", line.id).put("emoji", emoji).put("on", on)
        live.actions.scope.launch {
            val outcome = try { live.actions.change(place, Effect.REACTION, "reaction $thread ${line.id}", args, ::current) }
                finally { reacting.remove(line.id) }
            if (current() && outcome == Outcome.FAILED) app.warn("Couldn’t react here", "Open chat") {
                if (current()) app.changeMessage(this@ChatScreen, line, "react to")
            } else if (current() && outcome != Outcome.DONE) app.warn("Check the reaction in this chat")
        }
    }

    internal var sending by mutableStateOf(false)
        private set
    private var lastSend = ""
    private data class Outgoing(val tag: String, val thread: String, val owner: String, val text: String, val accepted: Boolean = false)
    private var outgoing by mutableStateOf<Outgoing?>(null)
    private var uncertain: Pair<String, String?>? = null

    /** The original person must still be the sole participant after Instagram resolves a new address. */
    private fun matchesRecipient(live: Live): Boolean {
        val who = recipient ?: return true
        val head = live.feeds.info("chat:$real").value ?: return true
        val group = head.optBoolean("group")
        val users = head.optJSONArray("users") ?: return !group
        val match = if (users.length() == 1) users.optJSONObject(0) else null
        return who.matchesPeer(group, match?.optString("id"), match?.optString("handle"))
    }

    internal fun canWrite(live: Live) = matchesRecipient(live) && when (mailbox(live)) {
        Mailbox.REQUEST -> false
        Mailbox.INBOX -> true
        Mailbox.UNKNOWN -> recipient != null
    }

    internal fun send(live: Live) {
        val text = draft.text.trim().toString()
        if (text.isEmpty() || text.length > MESSAGE_MOST) return
        if (sending || offer != null || !canWrite(live)) return
        val app = live.app
        val thread = real
        val reply = to?.id
        val key = text to reply
        val owner = live.account.self?.id ?: return
        fun current() = app.live === live && app.visits.top === this && app.fronted && live.account.self?.id == owner &&
            real == thread && canWrite(live) && draft.text.trim().toString() == text && to?.id == reply
        if (!current()) return
        live.actions.earlier(Effect.MESSAGE, "message $thread")?.let { return app.review(it) }
        if (uncertain == key) {
            app.warn("Check this chat before sending again", "Open chat") { if (current()) app.reveal(place, "Chat") }
            return
        }
        val tag = UUID.randomUUID().toString()
        lastSend = tag
        outgoing = Outgoing(tag, thread, owner, text)
        val args = JSONObject().put("chat", thread).put("text", text).put("reply", reply).put("tag", tag)
        recipient?.let { args.put("handle", it.handle).put("person", it.id) }
        sending = true
        live.actions.scope.launch {
            val result = try { live.actions.change(place, Effect.MESSAGE, "message $thread", args, ::current) }
                finally { sending = false; if (outgoing?.tag == tag) outgoing = null }
            if (app.live !== live || live.account.self?.id != owner) return@launch
            when (result) {
                Outcome.DONE -> {
                    if (draft.text.trim().toString() == text && to?.id == reply) { draft.clearText(); to = null }
                    if (app.visits.top === this@ChatScreen) {
                        outgoing = Outgoing(tag, thread, owner, text, accepted = true)
                        checkArrival(live, owner, thread, tag)
                    }
                }
                Outcome.FAILED -> if (current()) app.warn("Couldn’t send here", "Copy and open") { if (current()) hand(live, text) }
                else -> {
                    if (live.actions.earlier(Effect.MESSAGE, "message $thread") == null) uncertain = key
                    if (current()) app.warn("Check this chat before sending again", "Open chat") { if (current()) app.reveal(place, "Chat") }
                }
            }
        }
    }

    /** A first socket packet can arrive before the site knows the new thread.
     * Check the receipt's exact ID. Only reread the page, never repeat Send. */
    private suspend fun checkArrival(live: Live, owner: String, thread: String, tag: String) {
        val receipt = live.feeds.info("sent:$thread")
        delay(2_000)
        fun missing(): Boolean {
            if (lastSend != tag || live.app.live !== live || live.account.self?.id != owner ||
                live.app.visits.top !== this || !live.app.fronted) return false
            val sent = receipt.value?.takeIf { it.optString("tag") == tag } ?: return false
            val id = sent.optString("message")
            return id.isNotEmpty() && id !in held(live) && live.feeds.live("chat:$real").rows.none { it.key == id }
        }
        if (missing()) live.web.retryMissing(place, ::missing)
    }

    /** Manual fallback. Matching words in the chat could be an older message. */
    private fun hand(live: Live, text: String) {
        val answered = to
        live.app.finish(Effect.MESSAGE, place, text, if (answered == null) Effect.MESSAGE.hint
            else "Your reply is copied. Hold the message from ${live.app.moment(answered.at / 1000)}, choose Reply, then paste it.") {
            live.app.release(this, "message", { draft.text.trim().toString() == text && to?.id == answered?.id }) { draft.clearText(); to = null }
        }
    }

    /** Files chosen for this chat. Nothing sends them but the reader, and each stays until they remove it or say it was sent. */
    internal var staged = mutableStateListOf<Staged>()

    internal fun attach(app: App, live: Live) = live.actions.scope.launch {
        val room = MOST - staged.size
        if (room <= 0) return@launch app.warn("A chat takes $MOST files at a time")
        val items = app.items(Make.POST, room)
        if (items.isNotEmpty() && live.actions.same()) staged += items.map { Staged(it, null) }
    }

    /** A new picture keeps its own file, in this chat's own folder, until the reader sends or discards it. */
    internal fun snap(app: App, live: Live) = live.actions.scope.launch {
        if (staged.size >= MOST) return@launch app.warn("A chat takes $MOST files at a time")
        val folder = app.shots(real) ?: return@launch
        val file = app.picker.take(folder) ?: return@launch
        val item = readItem(context, android.net.Uri.fromFile(file), false) ?: return@launch app.warn("That picture couldn’t be read. It is kept on this phone.")
        if (live.actions.same() && staged.none { it.shot == file }) staged += Staged(item, file)
    }

    /** Camera pictures that were still waiting here when the applet was closed. */
    private suspend fun restore(app: App) {
        val folder = app.shots(real) ?: return
        for (file in taken(folder)) {
            if (staged.size >= MOST) return
            val item = readItem(context, android.net.Uri.fromFile(file), false) ?: continue
            if (staged.none { it.shot == file }) staged += Staged(item, file)
        }
    }

    internal fun remove(app: App, file: Staged) {
        packet(app)?.takeIf { file in it.files }?.let { finish(app, it) }
        staged -= file
        file.shot?.let(app.picker::drop)
    }

    internal fun packet(app: App) = app.live?.feeds?.packets?.get(address)

    /** Ends [which]. Its files were copies, and what the reader chose stays in the chat. */
    internal fun finish(app: App, which: Packet) {
        which.end(app.picker)
        app.live?.feeds?.packets?.let { if (it[address] === which) it.remove(address) }
    }

    internal fun sent(app: App, which: Packet) { finish(app, which); which.files.forEach { remove(app, it) } }

    /** Instagram's page can't open the phone's files here, so its app gets them. It says first whose they are and where they belong. */
    internal fun offer(app: App, live: Live, talk: Talk?) {
        val files = staged.toList()
        val scope = live.account.verifiedScope ?: return
        val self = live.account.self ?: return
        if (files.isEmpty() || packet(app)?.stage == Stage.PREPARING) return
        val chat = talk?.title.orEmpty().ifBlank { return app.warn("This chat hasn’t loaded yet, so there is no name to look for. Try again in a moment.") }
        app.ask("Send ${if (files.size == 1) "it" else "these ${files.size}"} in Instagram’s app?", "For the chat with $chat, from ${self.handle}. Choose that account and that chat there. " +
            "Instagram’s app decides where ${if (files.size == 1) "it goes" else "they go"}.", "Open Instagram’s app", "Not now", danger = false) {
            if (app.live === live && live.account.verifiedScope == scope && staged.toList() == files) hand(app, live, Packet(files, scope)) else app.warn("Something changed. Try again.")
        }
    }

    private fun hand(app: App, live: Live, packet: Packet) {
        packet(app)?.let { if (it.stage == Stage.PREPARING) return; finish(app, it) }
        live.feeds.packets[address] = packet
        packet.job = live.actions.scope.launch {
            var why = "A file couldn’t be read. Remove it and choose it again."
            var done = false
            try {
                val folder = app.picker.folder().also { packet.folder = it }
                val export = Export(context)
                packet.made = packet.files.map { (item) ->
                    if (item.film) withContext(Dispatchers.IO) { File(folder, "${item.key}.mp4").also { to -> requireNotNull(context.contentResolver.openInputStream(item.uri)).use { from -> to.outputStream().use { from.copyMedia(it) } } } }
                    else export.photo(item, item.width.toFloat() / item.height.coerceAtLeast(1), 0, Export.POST, folder)
                }
                val proof = live.pair(packet.scope)
                yield()
                // Nothing waits between this look and the handoff.
                why = "Something changed before they were handed over. Try again."
                if (proof == null || !live.holds(proof, packet.scope) || !app.fronted || app.visits.top !== this@ChatScreen || packet(app) !== packet || !staged.containsAll(packet.files)) return@launch
                packet.refused = !app.give(packet.made)
                packet.stage = Stage.GIVEN
                done = true
            } catch (gone: CancellationException) { why = ""; throw gone }
            catch (_: Exception) { }
            catch (_: OutOfMemoryError) { why = "There was not enough memory for these files" }
            finally { if (!done) { finish(app, packet); if (why.isNotEmpty()) app.warn(why) } }
        }
    }

    internal fun gallery(app: App, live: Live, packet: Packet): Job = live.actions.scope.launch {
        if (live.pair(packet.scope) == null) return@launch app.warn("Couldn’t check whose files these are. Nothing was saved.", AGAIN) { if (packet(app) === packet) gallery(app, live, packet) }
        if (packet(app) === packet) app.toGallery(packet.made)
    }

    /** GIFs, stickers and songs are chosen with Instagram's own tools, which its wide page has. */
    internal fun tool(app: App, hint: String) = app.finish(Effect.MESSAGE_FILE, Place(place.path, desk = true), "", hint)

    /** The website keeps only the messages near its own scroll, so it is brought to this one first. */
    private suspend fun show(live: Live, line: Line) = live.actions.view("showMessage", "show ${line.id}", JSONObject().put("chat", real).put("id", line.id))

    /** A message can be changed after it was sent, and then has a translation of its own. */
    internal fun version(live: Live, line: Line) = live.feeds.version("${line.id} ${line.text}")

    internal fun translate(live: Live, line: Line) = live.actions.translate(line.id, version(live, line), line.text) {
        suspend fun ask() = live.web.at(place) { show(live, line) && live.actions.view("translateMessage", "translate ${line.id}", JSONObject().put("chat", real).put("id", line.id)) } == true
        // Of a message that was changed, the website only gives the translation it has, until its page is loaded anew.
        if (ask()) true
        else if (!line.edited || !live.web.again(place)) false
        // Its messages come a moment after the page itself.
        else withTimeoutOrNull(12_000) { while (!ask()) delay(500); true } == true
    }

    internal fun mute(live: Live) = live.app.finish(Effect.CHAT, place, hint = "Open the details at the top of this chat, then Mute messages. Close to come back.") { live.web.again(place) }

    /** The number the site gives the reader, which tells their own reactions from others'. */
    internal var me by mutableStateOf("")

    @Composable
    override fun Draw(app: App, live: Live) {
        context = app.context.applicationContext
        leave = app.speaker::stop
        val front = LocalFront.current && app.fronted
        LaunchedEffect(front) { if (!front) app.speaker.pause() }
        remember { live.feeds.drafts.getOrPut(address) { draft }.also { draft = it } }
        remember { live.feeds.staged.getOrPut(address) { staged }.also { staged = it } }
        val named = live.feeds.info("chat:$address").value
        LaunchedEffect(named) {
            named?.optString("key")?.takeIf { it.isNotEmpty() && it != real }?.let {
                live.feeds.forget("chat:$real")
                live.feeds.mute("chat:$real")
                real = it
            }
        }
        LaunchedEffect(real) { restore(app) }
        val talk = talk(live)
        if (!matchesRecipient(live)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                TopBar(app, "Messages")
                Blank("Couldn’t verify this chat", "The conversation no longer matches the person you chose. Go back to Messages to choose again.")
            }
            return
        }
        val older = live.feeds.follow("chat:$real")
        val lines = lines(live)
        val mailbox = mailbox(live)
        val request = mailbox == Mailbox.REQUEST
        val spots = remember(lines) { arrange(lines) }
        val keys = LocalKeys.current
        val scope = rememberCoroutineScope()
        val answer = { line: Line -> to = line; keys.want(draft); Unit }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (request) TopBar(app, talk?.title ?: "Request")
            else TopBar(app, talk?.title.orEmpty(), talk?.let { if (it.group) "${it.mates.size + 1} people" else it.mates.firstOrNull()?.who?.handle }.orEmpty(),
                lead = { Faces(talk?.faces.orEmpty(), 34.dp) }, press = talk?.let { { app.open(ChatDetailsScreen(this@ChatScreen, it)) } }) {
                if (talk?.muted == true) Icon(Icons.BellOff, colors.quiet, Modifier.padding(horizontal = 8.dp), 16.dp, "Muted")
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (colors === MokshaLight) ChatWallpaper(app)
                Older(live, older)
                // The reader stays with the newest message while they are near it, and always goes to their own.
                val newest = spots.firstOrNull()?.line
                LaunchedEffect(newest?.id) {
                    if (requested == null && newest != null && (newest.mine || scroll.firstVisibleItemIndex < 3))
                        scroll.animateScrollToItem(0)
                }
                LaunchedEffect(front, spots) {
                    val id = requested ?: return@LaunchedEffect
                    if (!front || request || spots.isEmpty()) return@LaunchedEffect
                    requested = null
                    jump(app, spots, id)
                }
                val late = late(older)
                when {
                    spots.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(vertical = 10.dp), reverseLayout = true) {
                        val read = newest?.takeIf { it.mine && it.kind != "system" }?.let { talk?.saw(it) } ?: 0
                        if (read > 0) item("seen") { Label(if (talk?.group == true) "Seen by $read" else "Seen", moving(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)), 12.5f, colors.quiet, align = TextAlign.End) }
                        items(spots, { it.line.id }, { if (it.line.kind == "system") "system" else "line" }) { spot ->
                            val rules = mailbox.rules(app.library.words)
                            val line = spot.line
                            val hidden = line.filtered(live, rules)
                            val open = { id: String -> scope.launch { jump(app, spots, id) }; Unit }
                            if (hidden && mailbox == Mailbox.UNKNOWN) {
                                Label("Message hidden by your word list until Instagram identifies this chat.",
                                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13.5f, colors.quiet)
                            } else if (hidden) key(line, rules) {
                                Filtered("message") { Message(app, live, talk, spot, request, answer, open) }
                            } else Message(app, live, talk, spot, request, answer, open, moving())
                        }
                        if (older.loading || older.more && older.known) item("foot") { Box(Modifier.fillMaxWidth().height(56.dp), Alignment.Center) {
                            if (older.problem.isEmpty()) Ring(size = 20.dp) else Button("Load older messages", kind = Kind.LINE, small = true) { older(live) }
                        } }
                        else if (request) item("who") { Asker(app, talk) }
                    }
                    older.problem.isNotEmpty() || late.value -> Blank("This chat didn’t load", problem(older), action = AGAIN) { late.value = false; older.problem = ""; live.actions.scope.launch { live.web.again(place) } }
                    !older.known -> Lines(count = 5)
                    else -> Hello(talk)
                }
                val away by remember { derivedStateOf { scroll.firstVisibleItemIndex > 6 } }
                androidx.compose.animation.AnimatedVisibility(away, Modifier.align(Alignment.BottomEnd).padding(14.dp), Motion.show, Motion.hide) {
                    Tap(Icons.ArrowDown, "Go to the latest message", Modifier.background(colors.card, Control).border(1.dp, colors.edge, Control), colors.action) { scope.launch { glide(scroll) } }
                }
            }
            if (!request) Delivery(live, lines)
            if (request) Asked(app, talk) else Composer(app, live, talk, lines.any { it.kind != "system" })
        }
    }

    /** Keep the acknowledgement local to this conversation until the exact
     * receipt appears in the list. Identical words cannot identify a send. */
    @Composable
    private fun Delivery(live: Live, lines: List<Line>) {
        val pending = outgoing ?: return
        if (pending.thread != real || pending.owner != live.account.self?.id || !LocalOwners.current.matched) return
        val receipt = live.feeds.info("sent:$real").value
        val id = receipt?.takeIf { it.optString("tag") == pending.tag }?.optString("message")
        val arrived = !id.isNullOrEmpty() && lines.any { it.id == id && it.mine }
        LaunchedEffect(pending, arrived) {
            if (!arrived && !pending.accepted) return@LaunchedEffect
            if (!arrived) delay(8_000)
            if (outgoing == pending) outgoing = null
        }
        if (arrived) return
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.End) {
            // Until the receipt arrives the editable draft still carries the text.
            if (pending.accepted && !id.isNullOrEmpty()) Label(pending.text,
                Modifier.widthIn(max = 280.dp).background(colors.action, Control).padding(12.dp),
                15, colors.onAction, lines = 3)
            Label(if (pending.accepted) "Sent · Updating chat…" else "Sending…",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(top = 3.dp),
                12, colors.quiet)
        }
    }

    /** Who is in this chat, as the site last said or as the list that led here did. */
    @Composable
    internal fun talk(live: Live): Talk? {
        val head = live.feeds.info("chat:$real").value
        LaunchedEffect(head) { head?.optString("me")?.takeIf(String::isNotEmpty)?.let { me = it } }
        return remember(head, seed) { head?.takeIf { it.has("users") }?.let { Talk(real, it) } ?: seed }
    }

    /** Every message read so far, the newest first. */
    @Composable
    internal fun lines(live: Live): List<Line> {
        val older = live.feeds.follow("chat:$real")
        val fresh = live.feeds.live("chat:$real")
        return remember(older.rows, fresh.rows, real) {
            val held = held(live)
            for (row in older.rows) row.message?.let { held.putIfAbsent(it.id, it) }
            for (row in fresh.rows) row.message?.let { held[it.id] = it }
            held.values.filter { !it.gone }.sortedByDescending { it.at }
        }
    }

    /** Goes from a page about this chat back to one of its messages. */
    internal fun jump(app: App, id: String) {
        val live = app.live ?: return
        while (app.visits.top !== this && app.visits.stack.size > 1) app.back()
        app.scope.launch { jump(app, arrange(held(live).values.filter { !it.gone }.sortedByDescending { it.at }), id) }
    }

    private suspend fun jump(app: App, spots: List<Held>, id: String) {
        val at = spots.indexOfFirst { it.line.id == id }
        if (at < 0) return app.warn("That message is further back in the chat")
        val index = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == spots[at].line.id }?.index
            ?: scroll.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { item ->
                val near = spots.indexOfFirst { it.line.id == item.key }
                if (near < 0) null else item.index - near + at
            } ?: at
        scroll.animateScrollToItem(index.coerceAtLeast(0))
        lit = id
        try { delay(900) } finally { if (lit == id) lit = "" }
    }

    internal fun older(live: Live) = live.actions.more(live.feeds.follow("chat:$real"), place, "loadOlder") { JSONObject().put("chat", real) }

    @Composable
    private fun Older(live: Live, listing: Listing) {
        val close by remember { derivedStateOf { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 6 } } }
        val wanted by live.web.visible.collectAsState()
        val front = LocalFront.current && wanted?.path == place.path && live.app.fronted
        LaunchedEffect(listing, front, close, listing.held, listing.known, listing.loading, listing.problem, live.account.covered) {
            if (front && close && listing.known && listing.more && !listing.loading && listing.problem.isEmpty()) older(live)
        }
    }
}

/** One face, or two that overlap for a group. */
@Composable
fun Faces(faces: List<String>, size: Dp) = Box(Modifier.size(size)) {
    if (faces.size < 2) Avatar(faces.firstOrNull().orEmpty(), size)
    else {
        Avatar(faces[1], size * .68f, Modifier.align(Alignment.TopEnd))
        Avatar(faces[0], size * .72f, Modifier.align(Alignment.BottomStart).border(2.dp, colors.page, CircleShape))
    }
}
