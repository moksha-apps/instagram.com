package applet

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.json.JSONObject

/** One chat. [address] is any number Instagram opens it by. */
@Stable
class ChatScreen(private val address: String, private val seed: Talk?, private val ask: Boolean = false) : Screen {
    override val direct = true
    override val key = "chat:$address"
    internal var real by mutableStateOf(address)
    override val place get() = Site.chat(address).copy(list = "chat:$real")
    override val bare = true
    internal val scroll = LazyListState()
    internal var to by mutableStateOf<Line?>(null)
    internal var editing by mutableStateOf<Line?>(null)
    internal val unsent = mutableStateListOf<Unsent>()
    /** What the reader changed and Instagram has not confirmed: their reaction, their new words, and what they took back. */
    internal val felt = mutableStateMapOf<String, String>()
    internal val reworded = mutableStateMapOf<String, String>()
    internal val gone = mutableStateMapOf<String, Boolean>()
    internal var draft = TextFieldState()
    private var count = 0
    private lateinit var context: Context
    private lateinit var net: Net
    /** Which of the reader's own messages came back as which line, so that one takes the other's place without moving. */
    private val claims = HashMap<String, String>()
    private var closed = false
    internal var lit by mutableStateOf("")

    override fun back(): Boolean = when {
        editing != null -> { settle(); true }
        to != null -> { to = null; true }
        else -> false
    }

    override fun close(live: Live) {
        closed = true
        leave()
        packet(live.app)?.takeIf { it.stage == Stage.PREPARING }?.let { finish(live.app, it) }
        if (editing != null) settle()
        live.feeds.mute("chat:$real")
        live.feeds.forget("chat:$real")
        live.feeds.drop("chat:$real")
        if (real != address) live.feeds.drop("chat:$address")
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

    internal fun send(live: Live) {
        val text = draft.text.trim().toString()
        if (text.isEmpty() || text.length > MESSAGE_MOST) return
        val edit = editing
        if (edit != null) { settle(); if (text != edit.text) reword(live, edit, text); return }
        if (!Effect.MESSAGE.on) return hand(live, text)
        draft.clearText()
        add(live, Unsent("sending ${count++}", text, to).also { it.before = held(live).keys.toSet() })
    }

    /** Instagram sends it. The words stay in the box until they are in the chat as the reader's own message. */
    private fun hand(live: Live, text: String) {
        val answered = to
        offered = Offer(text, held(live).keys.toSet())
        live.app.finish(Effect.MESSAGE, place, text, if (answered == null) Effect.MESSAGE.hint
            else "Your reply is copied. Hold ${said(answered.brief)}, choose Reply, then paste it.")
    }

    /** What went to Instagram's page to be sent, and the messages that were here before. */
    private class Offer(val text: String, val before: Set<String>)
    private var offered: Offer? = null

    private fun taken(lines: List<Line>) {
        val gone = offered ?: return
        if (lines.none { it.mine && it.id !in gone.before && it.text.trim() == gone.text }) return
        offered = null
        to = null
        if (draft.text.trim().toString() == gone.text) draft.clearText()
    }

    internal fun add(live: Live, item: Unsent) {
        to = null
        unsent += item
        push(live, item)
    }

    /** Files chosen for this chat. Nothing sends them but the reader, and each stays until they remove it or say it was sent. */
    internal var staged = mutableStateListOf<Staged>()

    internal fun attach(app: App, live: Live) = live.actions.scope.launch {
        val room = MOST - staged.size
        if (room <= 0) return@launch app.tell("A chat takes $MOST files at a time")
        val items = app.items(Make.POST, room)
        if (items.isNotEmpty() && live.actions.same()) staged += items.map { Staged(it, null) }
    }

    /** A new picture keeps its own file, in this chat's own folder, until the reader sends or discards it. */
    internal fun snap(app: App, live: Live) = live.actions.scope.launch {
        if (staged.size >= MOST) return@launch app.tell("A chat takes $MOST files at a time")
        val folder = app.shots(real) ?: return@launch
        val file = app.picker.take(folder) ?: return@launch
        val item = readItem(context, android.net.Uri.fromFile(file), false) ?: return@launch app.tell("That picture couldn’t be read. It is kept on this phone.")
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
        app.ask("Send ${if (files.size == 1) "it" else "these ${files.size}"} in Instagram’s app?", "For the chat with ${talk?.title ?: "this person"}, from ${self.handle}. Choose that account and that chat there. " +
            "Instagram’s app decides where ${if (files.size == 1) "it goes" else "they go"}.", "Open Instagram’s app", "Not now", danger = false) {
            if (app.live === live && live.account.verifiedScope == scope && staged.toList() == files) hand(app, live, Packet(files, scope)) else app.tell("Something changed. Try again.")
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
            finally { if (!done) { finish(app, packet); if (why.isNotEmpty()) app.tell(why) } }
        }
    }

    internal fun gallery(app: App, live: Live, packet: Packet) = live.actions.scope.launch {
        if (live.pair(packet.scope) != null && packet(app) === packet) app.toGallery(packet.made)
    }

    /** GIFs, stickers and songs are chosen with Instagram's own tools, which its wide page has. */
    internal fun tool(app: App, hint: String) = app.finish(Effect.MESSAGE_FILE, Place(place.path, desk = true), "", hint)

    internal fun discard(item: Unsent) { unsent -= item }

    internal fun push(live: Live, item: Unsent) {
        item.state = Outcome.CHANGED
        live.actions.scope.launch {
            // Before the first message only the reader’s choice says whose chat this is.
            val args = JSONObject().put("chat", real).put("text", item.text).put("who", seed?.mates?.singleOrNull()?.who?.handle.orEmpty())
            item.to?.let { args.put("reply", it.id) }
            val target = "message $real"
            // Without a connection nothing has been tried yet, so it can wait for one.
            if (!net.on) { item.stage = "Waiting for a connection"; snapshotFlow { net.on }.first { it }; item.stage = item.first }
            val result = live.web.at(place) { if (item.to == null || show(live, item.to)) live.actions.submit("sendMessage", target, args) else Outcome.FAILED } ?: Outcome.FAILED
            item.state = result
            if (result == Outcome.DONE) { withTimeoutOrNull(4_000) { while (!arrived(live, item)) delay(50) }?.let { discard(item) } }
            if (result != Outcome.DONE && closed) {
                if (result == Outcome.FAILED && draft.text.isEmpty() && item.text.isNotEmpty()) draft.setTextAndPlaceCursorAtEnd(item.text)
                live.actions.tell(if (result == Outcome.FAILED) "Your message wasn’t sent. It’s kept in the chat." else "A message was not confirmed by Instagram", null) {}
            }
        }
    }

    internal fun arrived(live: Live, item: Unsent): Boolean {
        val before = item.before ?: return false
        val found = held(live).values.filter { it.mine && it.id !in before && it.text.trim() == item.text }
            .firstOrNull { claims[it.id].let { claim -> claim == null || claim == item.key } } ?: return false
        claims[found.id] = item.key
        return true
    }

    /** What the list knows [line] by. */
    private fun name(line: Line) = claims[line.id] ?: line.id

    /** The website keeps only the messages near its own scroll, so it is brought to this one before it is touched. */
    private suspend fun show(live: Live, line: Line) = live.actions.view("showMessage", "show ${line.id}", JSONObject().put("chat", real).put("id", line.id))

    /**
     * Changes one message. Its menu is opened first, which changes nothing, and the change is made only if the website itself
     * says that this menu is about this message. Otherwise the reader can finish it on Instagram.
     */
    internal fun act(live: Live, line: Line, command: String, word: String, args: JSONObject.() -> Unit = {}, done: (Outcome) -> Unit) {
        if (!Effect.MESSAGE_CHANGE.on) { live.app.changeMessage(this, line, word); return done(Outcome.CHANGED) }
        live.actions.scope.launch {
            fun all() = JSONObject().put("chat", real).put("id", line.id).apply(args)
            val result = live.web.at(place) {
                if (show(live, line) && live.actions.view("messageMenu", "menu ${line.id}", all().put("change", when (command) { "setReaction" -> "react"; else -> word }))) live.actions.submit(command, "$word ${line.id}", all())
                else Outcome.FAILED
            } ?: Outcome.FAILED
            // A menu may still be open there.
            if (result != Outcome.DONE) live.web.outdate(place)
            done(result)
            if (result == Outcome.FAILED) live.app.changeMessage(this@ChatScreen, line, word)
            else if (result == Outcome.UNSURE) live.actions.tell("Not confirmed by Instagram", "Check on Instagram") { live.app.reveal(place, "Chat") }
        }
    }

    private fun reword(live: Live, line: Line, text: String) {
        reworded[line.id] = text
        act(live, line, "editMessage", "edit", { put("text", text) }) {
            reworded.remove(line.id)
            // What was written stays at hand when it did not get through.
            if (it == Outcome.FAILED && !closed && editing == null && draft.text.isEmpty()) { edit(line); draft.setTextAndPlaceCursorAtEnd(text) }
        }
    }

    internal fun unsend(live: Live, line: Line) {
        gone[line.id] = true
        act(live, line, "unsendMessage", "unsend") { if (it != Outcome.DONE) gone.remove(line.id) }
    }

    internal fun feel(live: Live, line: Line, emoji: String) {
        if (line.id in felt) return
        val on = line.reactions.none { it.second == me && sameFace(it.first, emoji) }
        felt[line.id] = if (on) emoji else ""
        act(live, line, "setReaction", "react to", { put("emoji", emoji).put("on", on) }) { felt.remove(line.id) }
    }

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

    internal fun mute(live: Live, seconds: Int) {
        if (!Effect.CHAT.on) return live.app.finish(Effect.CHAT, place) { live.web.again(place) }
        live.actions.scope.launch { quiet(live, seconds) }
    }

    private suspend fun quiet(live: Live, seconds: Int) {
        val result = live.actions.write("muteChat", "mute $real", JSONObject().put("chat", real).put("seconds", seconds), place)
        live.actions.tell(when (result) { Outcome.DONE -> if (seconds == 0) "Unmuted" else "Muted"; Outcome.FAILED -> "Couldn’t change this chat"; else -> "Not confirmed by Instagram" }, null) {}
    }

    /** The number the site gives the reader, which tells their own reactions from others'. */
    internal var me by mutableStateOf("")

    @Composable
    override fun Draw(app: App, live: Live) {
        context = app.context.applicationContext
        net = app.net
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
        val older = live.feeds.follow("chat:$real")
        val lines = lines(live)
        LaunchedEffect(lines) { taken(lines) }
        val mailbox = mailbox(live)
        val request = mailbox == Mailbox.REQUEST
        val left = gone.keys.toSet()
        val spots = remember(lines, left) { arrange(lines.filter { it.id !in left }) }
        val waiting = unsent.filter { it.state == Outcome.FAILED || !arrived(live, it) }.asReversed()
        val focus = remember { FocusRequester() }
        val scope = rememberCoroutineScope()
        val answer = { line: Line -> settle(); to = line; runCatching { focus.requestFocus() }; Unit }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (request) TopBar(app, talk?.title ?: "Request")
            else TopBar(app, talk?.title.orEmpty(), talk?.let { if (it.group) "${it.mates.size + 1} people" else it.mates.firstOrNull()?.who?.handle }.orEmpty(),
                lead = { Faces(talk?.faces.orEmpty(), 34.dp) }, press = talk?.let { { app.open(ChatDetailsScreen(this@ChatScreen, it)) } }) {
                if (talk?.muted == true) Icon(Icons.BellOff, colors.quiet, Modifier.padding(horizontal = 8.dp), 16.dp, "Muted")
                if (talk != null) {
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Older(live, older)
                // The reader stays with the newest message while they are near it, and always goes to their own.
                val newest = spots.firstOrNull()?.line
                LaunchedEffect(newest?.id) { if (newest != null && (newest.mine || scroll.firstVisibleItemIndex < 3)) scroll.animateScrollToItem(0) }
                LaunchedEffect(unsent.size) { if (unsent.isNotEmpty()) scroll.animateScrollToItem(0) }
                val late = late(older)
                when {
                    spots.isNotEmpty() || waiting.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(vertical = 10.dp), reverseLayout = true) {
                        items(waiting, { it.key }, { "unsent" }) { Waiting(app, live, it, talk, moving()) }
                        val read = newest?.takeIf { it.mine && it.kind != "system" && waiting.isEmpty() }?.let { talk?.saw(it) } ?: 0
                        if (read > 0) item("seen") { Label(if (talk?.group == true) "Seen by $read" else "Seen", moving(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)), 12.5f, colors.quiet, align = TextAlign.End) }
                        items(spots, { name(it.line) }, { if (it.line.kind == "system") "system" else "line" }) { spot ->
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
            if (request) Asked(app, talk) else Composer(app, live, talk, focus, lines.any { it.kind != "system" })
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
            for (row in older.rows) if (row.key !in held) held[row.key] = Line(row)
            for (row in fresh.rows) held[row.key] = Line(row)
            held.values.filter { !it.gone }.sortedByDescending { it.at }
        }
    }

    /** Goes from a page about this chat back to one of its messages. */
    internal fun jump(app: App, id: String) {
        val live = app.live ?: return
        while (app.visits.top !== this && app.visits.stack.size > 1) app.back()
        app.scope.launch { jump(app, arrange(held(live).values.filter { !it.gone && it.id !in gone }.sortedByDescending { it.at }), id) }
    }

    private suspend fun jump(app: App, spots: List<Held>, id: String) {
        val at = spots.indexOfFirst { it.line.id == id }
        if (at < 0) return app.tell("That message is further back in the chat")
        val index = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == name(spots[at].line) }?.index
            ?: scroll.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { item ->
                val near = spots.indexOfFirst { name(it.line) == item.key }
                if (near < 0) null else item.index - near + at
            } ?: at
        scroll.animateScrollToItem(index.coerceAtLeast(0))
        lit = id
        delay(900)
        if (lit == id) lit = ""
    }

    internal fun older(live: Live) = live.actions.more(live.feeds.follow("chat:$real"), place, "loadOlder") { JSONObject().put("chat", real) }

    @Composable
    private fun Older(live: Live, listing: Listing) {
        val close by remember { derivedStateOf { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 6 } } }
        val wanted by live.web.wants.collectAsState()
        val front = LocalFront.current && wanted.path == place.path
        LaunchedEffect(listing, front, close, listing.held, listing.known, listing.loading, listing.problem, live.account.covered) {
            if (front && close && listing.known && listing.more && !listing.loading && listing.problem.isEmpty()) older(live)
        }
    }

    /** The reactions of [line] as the reader has just left them. */
    internal fun feelings(line: Line): List<Pair<String, String>> {
        val mine = felt[line.id] ?: return line.reactions
        return line.reactions.filter { it.second != me } + if (mine.isEmpty()) emptyList() else listOf(mine to me)
    }

    /** What was being written when an older message was opened for changes. It comes back afterwards. */
    private var aside = ""

    /** The older message is let go of. */
    private fun settle() {
        if (editing == null) return
        editing = null
        draft.setTextAndPlaceCursorAtEnd(aside)
        aside = ""
    }

    internal fun edit(line: Line) { if (editing == null) aside = draft.text.toString(); to = null; editing = line; draft.setTextAndPlaceCursorAtEnd(line.text) }
}

@Composable
fun MuteFor(app: App, mute: (Int) -> Unit) {
    var chosen by remember { mutableIntStateOf(28_800) }
    SheetTitle("Mute messages")
    for ((label, seconds) in listOf("1 hour" to 3_600, "8 hours" to 28_800, "24 hours" to 86_400, "Until I turn it back on" to -1)) ChoiceRow(label, chosen == seconds) { chosen = seconds }
    Button("Mute", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), wide = true) { app.hide(); mute(chosen) }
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
