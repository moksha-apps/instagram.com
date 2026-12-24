package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Calendar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Someone in a chat. [fbid] is the number Direct knows them by. */
@Immutable
class Mate(json: JSONObject) {
    val who = Read.author(json)
    val fbid: String = json.optString("fbid")
    val name: String = json.optString("nick").ifEmpty { who.name.ifEmpty { who.handle } }
}

/** A chat as a list of chats shows it. */
@Immutable
class Talk(val key: String, json: JSONObject) {
    constructor(row: Entry) : this(row.key, row.data)
    val mates: List<Mate> = json.optJSONArray("users").items(::Mate)
    val group = json.optBoolean("group")
    val title: String = json.optString("title").takeIf { group && it.isNotEmpty() } ?: mates.joinToString { it.name }.ifEmpty { "Chat" }
    val faces: List<String> = json.optString("image").let { if (it.isNotEmpty()) listOf(it) else mates.take(2).map { mate -> mate.who.avatar } }
    val muted = json.optBoolean("muted")
    val pinned = json.optBoolean("pin")
    val unread = json.optBoolean("unread")
    val mine = json.optBoolean("mine")
    val at = json.optLong("at")
    val text: String = json.optString("text")
    /** Why Instagram did not take the last message, as its own number. */
    val refused = json.optInt("refused")
    val seen: JSONObject? = json.optJSONObject("seen")
}

@Immutable
class Card(json: JSONObject) {
    val pic: String = json.optString("u")
    val width = json.optInt("w")
    val height = json.optInt("h")
    val icon: String = json.optString("icon")
    val title: String = json.optString("title")
    val about: String = json.optString("about")
    val label: String = json.optString("label")
    val to: String = json.optString("to")
}

/** One message. */
@Immutable
class Line(row: Entry) {
    val id = row.key
    val at = row.data.optLong("at")
    val by: String = row.data.optString("by")
    val mine = row.data.optBoolean("mine")
    val kind: String = row.data.optString("kind")
    val text: String = row.data.optString("text")
    val words = Words.of(text)
    val card = row.data.optJSONObject("card")?.let(::Card)
    val files = row.data.optJSONObject("files")
    val reactions: List<Pair<String, String>> = row.data.optJSONArray("reactions").items { it.optString("e") to it.optString("by") }
    val forwarded = row.data.optBoolean("forwarded")
    val pinned = row.data.optBoolean("pinned")
    val edited = row.data.optBoolean("edited")
    val gone = row.data.optBoolean("gone")
    val replyTo: String = row.data.optJSONObject("reply")?.optString("id").orEmpty()
    val replyBy: String = row.data.optJSONObject("reply")?.optString("by").orEmpty()
    val replyText: String = row.data.optJSONObject("reply")?.optString("text").orEmpty()
    /** What a quote of it says. */
    val brief get() = text.ifEmpty { card?.title.orEmpty().ifEmpty { "Attachment" } }
}

/** Words on their way. [before] holds the messages that were there already, to tell the new one from them. */
private class Unsent(val key: String, val text: String, val to: Line?, val before: Set<String>) { var state by mutableStateOf(Outcome.CHANGED) }

/** A message in its place: whether it opens or ends a run by one person, and the time above it. */
private class Spot(val line: Line, val first: Boolean, val last: Boolean, val time: String)

private val FACES = listOf("❤️", "😂", "😮", "😢", "😡", "👍")
private const val LONGEST = 1_000
private const val HOUR = 3_600_000L

/** One chat. [address] is any number Instagram opens it by. */
@Stable
class ChatScreen(private val address: String, private val seed: Talk?, private val ask: Boolean = false) : Screen {
    override val key = "chat:$address"
    private var real by mutableStateOf(address)
    override val place get() = Site.chat(address).copy(list = "chat:$real")
    override val bare = true
    private val scroll = LazyListState()
    private var to by mutableStateOf<Line?>(null)
    private var editing by mutableStateOf<Line?>(null)
    private val unsent = mutableStateListOf<Unsent>()
    /** What the reader changed and Instagram has not confirmed: their reaction, their new words, and what they took back. */
    private val felt = mutableStateMapOf<String, String>()
    private val reworded = mutableStateMapOf<String, String>()
    private val gone = mutableStateMapOf<String, Boolean>()
    private var draft = TextFieldState()
    private var count = 0
    private var closed = false
    private var lit by mutableStateOf("")

    override fun back(): Boolean = when {
        editing != null -> { editing = null; draft.clearText(); true }
        to != null -> { to = null; true }
        else -> false
    }

    override fun close(live: Live) {
        closed = true
        if (editing != null) draft.clearText()
        live.feeds.mute("chat:$real")
        live.feeds.forget("chat:$real")
        live.feeds.drop("chat:$real")
        if (real != address) live.feeds.drop("chat:$address")
    }

    private fun held(live: Live) = live.feeds.lines.getOrPut(real) { HashMap() }

    private fun send(live: Live) {
        val text = draft.text.trim().toString()
        if (text.isEmpty() || text.length > LONGEST) return
        val edit = editing
        draft.clearText()
        if (edit != null) { editing = null; if (text != edit.text) reword(live, edit, text); return }
        val item = Unsent("sending ${count++}", text, to, held(live).keys.toSet())
        to = null
        unsent += item
        push(live, item)
    }

    private fun push(live: Live, item: Unsent) {
        item.state = Outcome.CHANGED
        live.actions.scope.launch {
            val args = JSONObject().put("chat", real).put("text", item.text)
            item.to?.let { args.put("reply", it.id) }
            val target = "message $real"
            val result = live.web.at(place) { if (item.to == null || show(live, item.to)) live.actions.submit("sendMessage", target, args) else Outcome.FAILED } ?: Outcome.FAILED
            item.state = result
            if (result == Outcome.DONE) { withTimeoutOrNull(4_000) { while (!arrived(live, item)) delay(50) }?.let { unsent -= item } }
            else if (closed) {
                if (result == Outcome.FAILED && draft.text.isEmpty()) draft.setTextAndPlaceCursorAtEnd(item.text)
                live.actions.tell(if (result == Outcome.FAILED) "Your message wasn’t sent. It’s kept in the chat." else "A message was not confirmed by Instagram", null) {}
            }
        }
    }

    private fun arrived(live: Live, item: Unsent) = held(live).values.any { it.mine && it.id !in item.before && it.text.trim() == item.text }

    /** The website keeps only the messages near its own scroll, so it is brought to this one before it is touched. */
    private suspend fun show(live: Live, line: Line) = live.actions.view("showMessage", "show ${line.id}", JSONObject().put("chat", real).put("id", line.id))

    private fun act(live: Live, line: Line, command: String, word: String, args: JSONObject.() -> Unit = {}, done: (Outcome) -> Unit) {
        live.actions.scope.launch {
            val all = JSONObject().put("chat", real).put("id", line.id).apply(args)
            val result = live.web.at(place) { if (show(live, line)) live.actions.submit(command, "$word ${line.id}", all) else Outcome.FAILED } ?: Outcome.FAILED
            done(result)
            if (result != Outcome.DONE) live.actions.tell(if (result == Outcome.FAILED) "Couldn’t $word this message" else "Not confirmed by Instagram", null) {}
        }
    }

    private fun reword(live: Live, line: Line, text: String) {
        reworded[line.id] = text
        act(live, line, "editMessage", "edit", { put("text", text) }) { reworded.remove(line.id) }
    }

    private fun unsend(live: Live, line: Line) {
        gone[line.id] = true
        act(live, line, "unsendMessage", "unsend") { if (it != Outcome.DONE) gone.remove(line.id) }
    }

    private fun feel(live: Live, line: Line, me: String, emoji: String) {
        if (line.id in felt) return
        val on = line.reactions.none { it.second == me && same(it.first, emoji) }
        felt[line.id] = if (on) emoji else ""
        act(live, line, "setReaction", "react", { put("emoji", emoji).put("on", on) }) { felt.remove(line.id) }
    }

    private fun mute(live: Live, seconds: Int) = live.actions.scope.launch {
        val result = live.actions.write("muteChat", "mute $real", JSONObject().put("chat", real).put("seconds", seconds), place)
        live.actions.tell(when (result) { Outcome.DONE -> if (seconds == 0) "Unmuted" else "Muted"; Outcome.FAILED -> "Couldn’t change this chat"; else -> "Not confirmed by Instagram" }, null) {}
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        remember { live.feeds.drafts.getOrPut(address) { draft }.also { draft = it } }
        val named = live.feeds.info("chat:$address").value
        LaunchedEffect(named) { named?.optString("key")?.takeIf { it.isNotEmpty() && it != real }?.let { live.feeds.forget("chat:$real"); real = it } }
        val head = if (real == address) named else live.feeds.info("chat:$real").value
        val talk = remember(head, seed) { head?.takeIf { it.has("users") }?.let { Talk(real, it) } ?: seed }
        val me = head?.optString("me").orEmpty()
        val older = live.feeds.follow("chat:$real")
        val live0 = live.feeds.live("chat:$real")
        val lines = remember(older.rows, live0.rows, real) {
            val held = held(live)
            for (row in older.rows) if (row.key !in held) held[row.key] = Line(row)
            for (row in live0.rows) held[row.key] = Line(row)
            held.values.filter { !it.gone }.sortedByDescending { it.at }
        }
        val left = gone.keys.toSet()
        val spots = remember(lines, left) { place(lines.filter { it.id !in left }) }
        val waiting = unsent.filter { it.state == Outcome.FAILED || !arrived(live, it) }.asReversed()
        val focus = remember { FocusRequester() }
        val scope = rememberCoroutineScope()
        val answer = { line: Line -> editing = null; to = line; runCatching { focus.requestFocus() }; Unit }
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
            Head(app, talk) { talk?.let { app.show { Details(app, live, it, lines.filter { line -> line.pinned }) { app, id -> scope.launchJump(app, id) } } } }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Older(live, older)
                // The reader stays with the newest message while they are near it, and always goes to their own.
                val newest = spots.firstOrNull()?.line
                LaunchedEffect(newest?.id) { if (newest != null && (newest.mine || scroll.firstVisibleItemIndex < 3)) scroll.animateScrollToItem(0) }
                LaunchedEffect(unsent.size) { if (unsent.isNotEmpty()) scroll.animateScrollToItem(0) }
                val late = late(older)
                when {
                    spots.isNotEmpty() || waiting.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(vertical = 12.dp), reverseLayout = true) {
                        items(waiting, { it.key }, { "unsent" }) { Waiting(live, it, talk, me) }
                        val read = spots.firstOrNull { it.line.mine && it.line.kind != "system" }?.line?.takeIf { it === newest && talk != null && !talk.group && saw(talk, it) }
                        if (read != null && waiting.isEmpty()) item("seen") { Label("Seen", Modifier.fillMaxWidth().padding(end = 18.dp, top = 2.dp), 12, colors.quiet, align = TextAlign.End) }
                        items(spots, { it.line.id }, { if (it.line.kind == "system") "system" else "line" }) { spot -> One(app, live, talk, spot, me, answer) { id -> scope.launch { jump(app, spots, id) } } }
                        if (older.loading || older.more && older.known) item("foot") { Box(Modifier.fillMaxWidth().height(56.dp), Alignment.Center) {
                            if (older.problem.isEmpty()) Ring(size = 20.dp) else Pill("Load older messages", quiet = true) { older(live, older) }
                        } }
                    }
                    older.problem.isNotEmpty() || late.value -> Blank("This chat didn’t load", problem(older), action = "Try again") { late.value = false; older.problem = ""; live.actions.scope.launch { live.web.again(place) } }
                    !older.known -> Bubbles()
                    else -> Hello(talk)
                }
                val away by remember { derivedStateOf { scroll.firstVisibleItemIndex > 6 } }
                if (away) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(colors.action).clickable(role = Role.Button) { scope.launch { glide(scroll) } }
                    .heightIn(min = 40.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.ArrowDown, colors.onAction, size = 16.dp)
                    Label("Latest", Modifier.padding(start = 8.dp), 14, colors.onAction, FontWeight.SemiBold)
                }
            }
            if (ask) Asked(app, talk) else Bar(live, talk, me, focus)
        }
    }

    private fun kotlinx.coroutines.CoroutineScope.launchJump(app: App, id: String) {
        app.hide()
        val live = app.live ?: return
        val left = gone.keys
        launch { jump(app, place(held(live).values.filter { !it.gone && it.id !in left }.sortedByDescending { it.at }), id) }
    }

    private suspend fun jump(app: App, spots: List<Spot>, id: String) {
        val at = spots.indexOfFirst { it.line.id == id }
        if (at < 0) return app.tell("That message is further back in the chat")
        scroll.animateScrollToItem(at)
        lit = id
        delay(900)
        if (lit == id) lit = ""
    }

    private fun older(live: Live, listing: Listing) = live.actions.more(listing, place, "loadOlder") { JSONObject().put("chat", real) }

    @Composable
    private fun Older(live: Live, listing: Listing) {
        val close by remember { derivedStateOf { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 6 } } }
        val wanted by live.web.wants.collectAsState()
        val front = LocalFront.current && wanted.path == place.path
        LaunchedEffect(listing, front, close, listing.held, listing.known, listing.loading, listing.problem, live.account.covered) {
            if (front && close && listing.known && listing.more && !listing.loading && listing.problem.isEmpty()) older(live, listing)
        }
    }

    @Composable
    private fun Head(app: App, talk: Talk?, open: () -> Unit) = Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Back, "Back") { app.back() }
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Chat details", role = Role.Button, onClick = open).heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Faces(talk?.faces.orEmpty(), 36.dp)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(talk?.title.orEmpty(), Modifier.weight(1f, false).semantics { heading() }, 17, colors.strong, FontWeight.SemiBold, 1, height = 22f)
                    if (talk?.muted == true) Icon(Icons.Mute, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Muted")
                }
                if (talk != null) Label(if (talk.group) "${talk.mates.size + 1} people" else talk.mates.firstOrNull()?.who?.handle.orEmpty(), size = 13, color = colors.quiet, lines = 1, height = 17f)
            }
        }
        if (talk != null) Tap(Icons.Info, "Chat details", action = open)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun One(app: App, live: Live, talk: Talk?, spot: Spot, me: String, answer: (Line) -> Unit, jump: (String) -> Unit) {
        val line = spot.line
        Column(Modifier.fillMaxWidth()) {
            if (spot.time.isNotEmpty()) Label(spot.time, Modifier.fillMaxWidth().padding(vertical = 14.dp), 12, colors.quiet, FontWeight.Medium, align = TextAlign.Center)
            if (line.kind == "system") { Label(line.text, Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 6.dp), 13, colors.quiet, align = TextAlign.Center); return@Column }
            val haptic = LocalHapticFeedback.current
            val scope = rememberCoroutineScope()
            val slide = remember { Animatable(0f) }
            val by = if (line.mine) null else talk?.mates?.find { it.fbid == line.by }
            val glow = colors.field
            Row(Modifier.fillMaxWidth().drawBehind { if (lit == line.id) drawRect(glow) }.pointerInput(line.id) {
                if (ask) return@pointerInput
                val far = 56.dp.toPx()
                detectHorizontalDragGestures(onDragEnd = { if (slide.value >= far) answer(line); scope.launch { slide.animateTo(0f, Motion.quick()) } }, onDragCancel = { scope.launch { slide.animateTo(0f, Motion.quick()) } }) { change, by ->
                    val next = (slide.value + by * .6f).coerceIn(0f, far * 1.3f)
                    if (slide.value < far && next >= far) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (next > 0f) change.consume()
                    scope.launch { slide.snapTo(next) }
                }
            }.padding(start = 12.dp, end = 12.dp, top = if (spot.first) 6.dp else 2.dp), if (line.mine) Arrangement.End else Arrangement.Start, Alignment.Bottom) {
                if (!line.mine) Box(Modifier.width(36.dp)) { if (spot.last && by != null) Avatar(by.who.avatar, 28.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Open profile") { app.person(by.who.handle) }) }
                Box(Modifier.weight(1f), if (line.mine) Alignment.CenterEnd else Alignment.CenterStart) {
                    Icon(Icons.Reply, colors.action, Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = (slide.value / 56.dp.toPx()).coerceIn(0f, 1f) }, 20.dp)
                    Column(Modifier.graphicsLayer { translationX = slide.value }.padding(start = if (line.mine) 48.dp else 0.dp, end = if (line.mine) 0.dp else 48.dp), horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
                        if (spot.first && talk?.group == true && by != null) Label(by.name, Modifier.padding(start = 12.dp, bottom = 2.dp), 12, colors.quiet, lines = 1)
                        val marks = listOfNotNull("Pinned".takeIf { line.pinned }, "Forwarded".takeIf { line.forwarded })
                        if (marks.isNotEmpty()) Label(marks.joinToString(" · "), Modifier.padding(horizontal = 12.dp, vertical = 2.dp), 12, colors.quiet)
                        if (line.replyTo.isNotEmpty()) Quote(line.replyBy, line.replyText, talk, me) { jump(line.replyTo) }
                        val menu = { if (!ask) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); app.show { Options(app, live, talk, line, me, answer) } } }
                        Bubble(app, line, spot, Modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "Message options", onLongClick = menu,
                            onDoubleClick = { if (!ask) feel(live, line, me, FACES[0]) }) { line.card?.to?.takeIf(String::isNotEmpty)?.let(app::link) ?: if (line.kind == "other") app.reveal(place, talk?.title ?: "Chat") else Unit })
                        Felt(app, talk, line, me)
                        val note = when (line.id) { in reworded -> "Saving…"; else -> if (line.edited) "Edited" else "" }
                        if (note.isNotEmpty()) Label(note, Modifier.padding(horizontal = 12.dp, vertical = 2.dp), 12, colors.quiet)
                    }
                }
            }
        }
    }

    @Composable
    private fun Bubble(app: App, line: Line, spot: Spot, touch: Modifier) {
        val shape = shape(line.mine, spot.first, spot.last)
        val fill = if (line.mine) colors.action else colors.field
        val text = reworded[line.id] ?: line.text
        val card = line.card
        val pic = line.files?.optString("u").orEmpty()
        when {
            card != null -> Column(horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
                Column(Modifier.width(240.dp).clip(shape).background(colors.field).then(touch)) {
                    if (card.title.isNotEmpty()) Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (card.icon.isNotEmpty()) Avatar(card.icon, 24.dp, Modifier.padding(end = 0.dp))
                        Label(card.title, Modifier.padding(start = if (card.icon.isNotEmpty()) 8.dp else 0.dp), 14, colors.strong, FontWeight.SemiBold, 1)
                    }
                    if (card.pic.isNotEmpty()) Picture(card.pic, 640, Modifier.fillMaxWidth().aspectRatio(if (card.width > 0 && card.height > 0) (card.width.toFloat() / card.height).coerceIn(.6f, 1.91f) else 1f), label = card.title)
                    if (card.label.isNotEmpty() || card.about.isNotEmpty()) Label(listOf(card.label, card.about).filter(String::isNotEmpty).joinToString(" "), Modifier.padding(horizontal = 12.dp, vertical = 10.dp), 14, colors.text, lines = 3)
                }
                if (text.isNotEmpty()) Label(text, Modifier.padding(top = 2.dp).clip(shape).background(fill).padding(horizontal = 14.dp, vertical = 9.dp), 16, if (line.mine) colors.onAction else colors.text)
            }
            pic.isNotEmpty() -> Box(Modifier.width(220.dp).clip(shape).then(touch), Alignment.Center) {
                val wide = line.files!!.optInt("w"); val high = line.files.optInt("h")
                Picture(pic, 640, Modifier.fillMaxWidth().aspectRatio(if (wide > 0 && high > 0) (wide.toFloat() / high).coerceIn(.6f, 1.91f) else 1f), label = text.ifEmpty { "Photo" })
                if (line.files.has("video")) Icon(Icons.Play, androidx.compose.ui.graphics.Color.White, Modifier.background(androidx.compose.ui.graphics.Color(0x66000000), CircleShape).padding(12.dp), 24.dp, "Video")
            }
            big(text) -> Label(text, touch.padding(horizontal = 4.dp, vertical = 2.dp), 40)
            else -> Box(Modifier.clip(shape).background(fill).then(touch).padding(horizontal = 14.dp, vertical = 9.dp)) {
                if (line.mine) Label(text.ifEmpty { "Open this message on Instagram" }, size = 16, color = colors.onAction, height = 22f)
                else Linked(if (text == line.text && text.isNotEmpty()) line.words else Words.of(text.ifEmpty { "Open this message on Instagram" }), 16, 22f) { app.link(it) }
            }
        }
    }

    @Composable
    private fun Quote(by: String, text: String, talk: Talk?, me: String, open: () -> Unit) {
        val whose = if (by == me) "you" else talk?.mates?.find { it.fbid == by }?.name.orEmpty()
        val edge = colors.divider
        Column(Modifier.padding(bottom = 3.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Go to that message", onClick = open).drawBehind { drawRect(edge, size = size.copy(width = 3.dp.toPx())) }.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)) {
            Label(if (whose.isEmpty()) "Reply" else "Reply to $whose", size = 12, color = colors.quiet, weight = FontWeight.SemiBold, lines = 1)
            Label(text.ifEmpty { "A message" }, size = 14, color = colors.quiet, lines = 2)
        }
    }

    private fun feelings(line: Line, me: String): List<Pair<String, String>> {
        val mine = felt[line.id] ?: return line.reactions
        return line.reactions.filter { it.second != me } + if (mine.isEmpty()) emptyList() else listOf(mine to me)
    }

    @Composable
    private fun Felt(app: App, talk: Talk?, line: Line, me: String) {
        val all = feelings(line, me)
        if (all.isEmpty()) return
        Row(Modifier.padding(horizontal = 8.dp).offset(y = (-6).dp).clip(CircleShape).background(colors.page).padding(2.dp).clip(CircleShape).background(colors.field)
            .clickable(onClickLabel = "Who reacted", role = Role.Button) { app.show { Reacted(talk, all, me) } }.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(all.map { it.first }.distinct().take(3).joinToString(""), size = 14)
            if (all.size > 1) Label(all.size.toString(), Modifier.padding(start = 4.dp), 12, colors.quiet)
        }
    }

    @Composable
    private fun Reacted(talk: Talk?, all: List<Pair<String, String>>, me: String) {
        SheetTitle("Reactions")
        for ((emoji, by) in all) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val mate = talk?.mates?.find { it.fbid == by }
            if (mate != null) Avatar(mate.who.avatar, 36.dp, Modifier)
            Label(if (by == me) "You" else mate?.name ?: "Someone", Modifier.weight(1f).padding(start = if (mate == null) 0.dp else 12.dp), 16, colors.strong)
            Label(emoji, size = 22)
        }
    }

    @Composable
    private fun Options(app: App, live: Live, talk: Talk?, line: Line, me: String, answer: (Line) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.SpaceBetween) {
            for (face in FACES) {
                val on = feelings(line, me).any { it.second == me && same(it.first, face) }
                Box(Modifier.size(52.dp).clip(CircleShape).background(if (on) colors.field else colors.card).selectable(on, role = Role.Button) { app.hide(); feel(live, line, me, face) }, Alignment.Center) { Label(face, size = 28) }
            }
        }
        SheetRow("Reply", Icons.Reply) { app.hide(); answer(line) }
        if (line.text.isNotEmpty()) SheetRow("Copy", Icons.Copy) { app.copy(line.text) }
        if (line.mine && line.kind == "text") SheetRow("Edit", Icons.Edit) { app.hide(); to = null; editing = line; draft.setTextAndPlaceCursorAtEnd(line.text) }
        SheetRow(if (line.pinned) "Unpin" else "Pin", Icons.Pin) { app.hide(); act(live, line, if (line.pinned) "unpinMessage" else "pinMessage", if (line.pinned) "unpin" else "pin") {} }
        if (line.mine) SheetRow("Unsend", Icons.Trash, colors.danger) { app.ask("Unsend this message?", "It’s removed for everyone in the chat. They may have read it already.", "Unsend") { unsend(live, line) } }
        else SheetRow("Report", Icons.Flag, colors.danger) { app.reveal(place, talk?.title ?: "Chat") }
        Label(date("dMMMjmm", line.at), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 13, colors.quiet)
    }

    @Composable
    private fun Details(app: App, live: Live, talk: Talk, pinned: List<Line>, jump: (App, String) -> Unit) {
        SheetTitle(talk.title)
        for (mate in talk.mates.take(20)) Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open profile") { app.person(mate.who.handle) }.heightIn(min = 60.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(mate.who.avatar, 44.dp)
            Column(Modifier.padding(start = 12.dp)) { Named(mate.who, size = 16); Label(mate.name, size = 13, color = colors.quiet, lines = 1) }
        }
        for (line in pinned) SheetRow("Pinned: " + line.brief.take(60), Icons.Pin) { jump(app, line.id) }
        if (talk.muted) SheetRow("Unmute", Icons.Bell) { app.hide(); mute(live, 0) }
        else SheetRow("Mute", Icons.Mute) { app.show { MuteFor(app) { mute(live, it) } } }
        SheetRow("More on Instagram", Icons.Globe) { app.reveal(place, talk.title) }
    }

    @Composable
    private fun Waiting(live: Live, item: Unsent, talk: Talk?, me: String) = Column(Modifier.fillMaxWidth().padding(start = 60.dp, end = 12.dp, top = 6.dp), horizontalAlignment = Alignment.End) {
        item.to?.let { Quote(it.by, it.brief, talk, me) {} }
        Box(Modifier.graphicsLayer { alpha = if (item.state == Outcome.CHANGED) .6f else 1f }.clip(shape(true, true, true)).background(colors.action).padding(horizontal = 14.dp, vertical = 9.dp)) { Label(item.text, size = 16, color = colors.onAction, height = 22f) }
        when (item.state) {
            Outcome.CHANGED -> Label("Sending…", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), 12, colors.quiet)
            Outcome.DONE -> Label("Sent", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), 12, colors.quiet)
            Outcome.UNSURE -> Label("Not confirmed. Check the chat before you send it again.", Modifier.clickable { unsent -= item }.padding(horizontal = 6.dp, vertical = 2.dp), 12, colors.quiet)
            Outcome.FAILED -> {
                Label("Not sent", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), 12, colors.danger)
                Row { Pill("Discard", quiet = true) { unsent -= item }; Pill("Send again", Modifier.padding(start = 8.dp)) { push(live, item) } }
            }
        }
    }

    @Composable
    private fun Hello(talk: Talk?) = Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Faces(talk?.faces.orEmpty(), 88.dp)
        Label(talk?.title ?: "New chat", Modifier.padding(top = 16.dp), 20, colors.strong, FontWeight.Bold, align = TextAlign.Center)
        Label("No messages yet. Say hello.", Modifier.padding(top = 6.dp), 15, colors.quiet, align = TextAlign.Center)
    }

    @Composable
    private fun Asked(app: App, talk: Talk?) = Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label("They don’t know that you’ve read this until you accept.", size = 14, color = colors.quiet, align = TextAlign.Center)
        Pill("Answer on Instagram", Modifier.padding(top = 8.dp).fillMaxWidth(), height = 44.dp, wide = true) { app.reveal(place, talk?.title ?: "Request") }
    }

    @Composable
    private fun Bar(live: Live, talk: Talk?, me: String, focus: FocusRequester) {
        val edge = colors.divider
        val size by remember { derivedStateOf { draft.text.trim().length } }
        LaunchedEffect(editing) { if (editing != null) { delay(220); runCatching { focus.requestFocus() } } }
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(edge, size = this.size.copy(height = 1f)) }.navigationBarsPadding().imePadding()) {
            if (talk != null && talk.refused != 0) Label(if (talk.refused == 1545121 || talk.refused == 1545037) "They have to accept your earlier message before you can send more." else "Instagram didn’t take your last message.", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), 13, colors.quiet)
            val strip = editing?.let { "Editing" to it.brief } ?: to?.let { (if (it.mine) "Replying to yourself" else "Replying to " + (talk?.mates?.find { mate -> mate.fbid == it.by }?.name ?: "them")) to it.brief }
            if (strip != null) Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (editing != null) Icons.Edit else Icons.Reply, colors.action, size = 18.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp, top = 6.dp)) {
                    Label(strip.first, size = 13, color = colors.strong, weight = FontWeight.SemiBold, lines = 1)
                    Label(strip.second, size = 13, color = colors.quiet, lines = 1)
                }
                Tap(Icons.Close, "Cancel", size = 16.dp, tint = colors.quiet) { back() }
            }
            Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(colors.field).heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp), Alignment.CenterStart) {
                    Typing(draft, "Message", Modifier.fillMaxWidth(), 5, focus = focus)
                }
                val ready = size in 1..LONGEST
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (size > LONGEST - 100) Label((LONGEST - size).toString(), size = 12, color = if (size > LONGEST) colors.danger else colors.quiet)
                    Tap(if (editing != null) Icons.Check else Icons.ArrowUp, if (editing != null) "Save message" else "Send message", Modifier.graphicsLayer { alpha = if (ready) 1f else .35f }, colors.action) { if (ready) send(live) }
                }
            }
        }
    }

    private companion object {
        fun same(one: String, other: String) = one.replace("\uFE0F", "") == other.replace("\uFE0F", "")

        fun saw(talk: Talk, line: Line) = talk.seen?.let { seen -> seen.keys().asSequence().any { seen.optLong(it) >= line.at } } == true

        /** One to three emoji alone are drawn large. */
        fun big(text: String) = text.isNotEmpty() && text.length <= 12 && text.codePoints().allMatch { it > 0x2190 && !Character.isLetterOrDigit(it) || it == 0x200D || it == 0xFE0F } && text.codePoints().filter { it > 0x2190 && it != 0xFE0F && it !in 0x1F3FB..0x1F3FF }.count() <= 3

        fun shape(mine: Boolean, first: Boolean, last: Boolean): RoundedCornerShape {
            val top = if (first) 20.dp else 6.dp
            val bottom = if (last) 20.dp else 6.dp
            return if (mine) RoundedCornerShape(20.dp, top, bottom, 20.dp) else RoundedCornerShape(top, 20.dp, 20.dp, bottom)
        }

        /** [lines] come newest first and stay so. */
        fun place(lines: List<Line>): List<Spot> = lines.mapIndexed { index, line ->
            val above = lines.getOrNull(index + 1)
            val below = lines.getOrNull(index - 1)
            val time = if (above == null || line.at - above.at > HOUR || day(line.at) != day(above.at)) stamp(line.at) else ""
            fun together(one: Line, other: Line) = one.by == other.by && one.kind != "system" && other.kind != "system" && other.at - one.at < HOUR / 12 && day(one.at) == day(other.at)
            Spot(line, above == null || !together(above, line), below == null || !together(line, below), time)
        }

        private fun day(at: Long): Int = Calendar.getInstance().run { timeInMillis = at; get(Calendar.YEAR) * 1_000 + get(Calendar.DAY_OF_YEAR) }

        private fun stamp(at: Long): String {
            val now = System.currentTimeMillis()
            return when {
                day(at) == day(now) -> date("jmm", at)
                day(at) == day(now - 24 * HOUR) -> "Yesterday " + date("jmm", at)
                now - at < 6 * 24 * HOUR -> date("EEEEjmm", at)
                else -> date(if (now - at < 300 * 24 * HOUR) "dMMMjmm" else "dMMMyyyyjmm", at)
            }
        }
    }
}

@Composable
private fun MuteFor(app: App, mute: (Int) -> Unit) {
    SheetTitle("Mute this chat")
    for ((label, seconds) in listOf("For 1 hour" to 3_600, "For 8 hours" to 28_800, "For 24 hours" to 86_400, "Until I change it" to -1)) SheetRow(label, Icons.Clock) { app.hide(); mute(seconds) }
}

/** The shape of a chat while it is read. */
@Composable
private fun Bubbles() {
    val fill = colors.field
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(150); shown = true }
    if (shown) Column(Modifier.fillMaxSize().padding(12.dp).clearAndSetSemantics { contentDescription = "Loading" }, Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
        for ((width, mine) in listOf(180 to false, 240 to false, 150 to true, 210 to false, 120 to true, 200 to true)) Spacer(Modifier.align(if (mine) Alignment.End else Alignment.Start).size(width.dp, 40.dp).background(fill, RoundedCornerShape(20.dp)))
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
