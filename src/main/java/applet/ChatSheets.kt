package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** What can be done with one message. */
@Composable
internal fun ChatScreen.Options(app: App, live: Live, talk: Talk?, line: Line, answer: (Line) -> Unit) {
    SheetTitle(line.brief.replace('\n', ' '), line = false)
    FlowRow(Modifier.fillMaxWidth().line().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for ((face, name) in FACES.zip(WORDED)) {
            val on = feelings(line).any { it.second == me && sameFace(it.first, face) }
            Box(Modifier.defaultMinSize(48.dp, 48.dp).clip(Control).background(if (on) colors.cream else colors.card).border(1.dp, if (on) colors.action else colors.edge, Control)
                .semantics(true) { contentDescription = if (on) "Take back $name" else "React with $name" }
                .selectable(on, role = Role.Button) { app.hide(); feel(live, line, face) }, Alignment.Center) { Label(face, Modifier.clearAndSetSemantics { }, 22) }
        }
    }
    SheetRow("Reply", Icons.Reply) { app.hide(); answer(line) }
    // Instagram takes changes for 15 minutes.
    if (line.mine && line.kind == "text" && withinEditWindow(line.at, System.currentTimeMillis())) SheetRow("Edit", Icons.Edit, note = "For 15 minutes") { app.hide(); if (Effect.MESSAGE_CHANGE.on) edit(line) else app.changeMessage(this, line, "edit") }
    SheetRow("Forward", Icons.Forward, note = OPENS) { app.changeMessage(this, line, "forward") }
    if (line.text.isNotEmpty()) SheetRow("Copy", Icons.Copy) { app.copy(line.text, private = true) }
    if (line.kind == "text" && !big(line.text)) SheetRow(if (version(live, line).shown) "Show the original" else "Translate", Icons.Translate) { app.hide(); translate(live, line) }
    SheetRow(if (line.pinned) "Unpin" else "Pin", Icons.Pin) { app.hide(); act(live, line, if (line.pinned) "unpinMessage" else "pinMessage", if (line.pinned) "unpin" else "pin") {} }
    if (line.mine) SheetRow("Unsend", Icons.Trash, colors.danger) { if (!Effect.MESSAGE_CHANGE.on) app.changeMessage(this, line, "unsend") else app.ask("Unsend this message?", "It’s removed for everyone. Some people may already have read it.", "Unsend") { unsend(live, line) } }
    SheetRow("Delete for you", Icons.Close, note = "In Instagram’s app") { app.elsewhere("Delete for you", "Instagram’s app can remove a message from your side only. Press and hold the message there. Everyone else still has it.", place) }
    if (!line.mine) SheetRow("Report", Icons.Flag, colors.danger, OPENS) { app.reveal(place, "Report", "Find the message from ${app.moment(line.at / 1000)}, press and hold it, then choose Report.") }
    Note(date("dMMMjmm", line.at))
}

/** Who reacted to a message, and how. */
@Composable
internal fun ChatScreen.Reacted(talk: Talk?, all: List<Pair<String, String>>) {
    SheetTitle("Reactions")
    for ((emoji, by) in all) {
        val mate = talk?.mates?.find { it.fbid == by }
        ItemRow(if (by == me) "You" else mate?.name ?: "Someone", lead = mate?.let { { Avatar(it.who.avatar, 40.dp) } }) { Label(emoji, size = 22) }
    }
}

/** What to do with a message that did not go out, or may not have. */
@Composable
internal fun ChatScreen.Unsaid(app: App, live: Live, item: Unsent) {
    SheetTitle(if (item.state == Outcome.FAILED) "Not sent" else "Not confirmed")
    if (item.state == Outcome.FAILED) SheetRow("Try again", Icons.Reload) { app.hide(); push(live, item) }
    if (item.text.isNotEmpty()) SheetRow("Copy", Icons.Copy) { app.copy(item.text, private = true) }
    SheetRow(if (item.state == Outcome.FAILED) "Delete" else "Remove from this list", Icons.Trash, colors.danger) { app.hide(); discard(item) }
}

/** Everything besides words that a chat takes. */
@Composable
internal fun ChatScreen.Extras(app: App, live: Live) {
    SheetTitle("Send")
    SheetRow("Photos and videos", Icons.Photo) { app.hide(); attach(app, live) }
    if (app.picker.camera) SheetRow("Camera", Icons.Camera) { app.hide(); snap(app, live) }
    SheetRow("GIF or sticker", Icons.Gif, note = OPENS) { app.hide(); tool(app, "Use the sticker button beside the message field.") }
    SheetRow("Song", Icons.Music, note = OPENS) { app.hide(); tool(app, "Choose a song with the buttons beside the message field.") }
    SheetRow("Poll, location or a later time", Icons.Poll) { app.elsewhere("Poll, location or a later time", "Polls, your location and messages for later are only in Instagram’s app. Open the chat there and tap the plus beside the message field.", place) }
}

/** The files that wait for the reader to send them, with whose chat they go to. Each can be taken away. */
@Composable
private fun ChatScreen.Tray(app: App, live: Live, talk: Talk?) = Column(Modifier.fillMaxWidth().background(colors.cream).line().padding(top = 10.dp, bottom = 12.dp)) {
    Label("To ${talk?.title ?: "this chat"}", Modifier.padding(horizontal = 16.dp), 13.5f, colors.strong, FontWeight.Bold, lines = 1)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(8.dp)) {
        staged.forEachIndexed { at, file -> key(file.item.key) {
            Box(Modifier.size(84.dp).clip(Control)) {
                Image(remember(file) { file.item.thumb.asImageBitmap() }, "${if (file.item.film) "Video" else "Photo"} ${at + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (file.item.film) PlayTile(size = 28.dp)
                Tap(Icons.Close, "Remove ${if (file.item.film) "video" else "photo"} ${at + 1}", Modifier.align(Alignment.TopEnd).drawBehind { val side = 28.dp.toPx(); drawRect(Plate.copy(.72f), Offset((size.width - side) / 2, (size.height - side) / 2), Size(side, side)) }, OnPlate, 18.dp) { remove(app, file) }
            }
        } }
    }
    val packet = packet(app)
    val inset = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    val count = packet?.files?.size ?: staged.size
    when {
        packet == null || packet.stage == Stage.PREPARING -> {
            Label("You send ${if (staged.size == 1) "it" else "these"} in Instagram’s app.", inset.padding(top = 8.dp), 13, colors.quiet)
            Button(if (packet != null) "Getting ${if (count == 1) "it" else "them"} ready…" else "Open Instagram’s app", inset.padding(top = 10.dp), enabled = packet == null, wide = true) { offer(app, live, talk) }
        }
        packet.refused -> {
            Label(REFUSED, inset.padding(top = 8.dp), 13, colors.quiet)
            FlowRow(inset.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                Button("Save ${items(count)} to gallery", small = true) { gallery(app, live, packet) }
                Button(AGAIN, kind = Kind.LINE, small = true) { offer(app, live, talk) }
            }
        }
        else -> {
            Label(if (count == 1) "Did you send it?" else "Did you send all $count?", inset.padding(top = 8.dp), 14.5f, colors.strong, FontWeight.Bold)
            Label("Instagram’s app doesn’t say what became of ${if (count == 1) "it" else "them"}.", inset.padding(top = 2.dp), 13, colors.quiet)
            FlowRow(inset.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                Button(if (count == 1) "Yes, remove it" else "Yes, remove them", small = true) { sent(app, packet) }
                Button("Not yet", kind = Kind.LINE, small = true) { finish(app, packet) }
            }
        }
    }
}

/** The message box, with what is being answered or edited above it. */
@Composable
internal fun ChatScreen.Composer(app: App, live: Live, talk: Talk?, focus: FocusRequester, begun: Boolean) {
    val size by remember { derivedStateOf { draft.text.trim().length } }
    LaunchedEffect(editing) { if (editing != null) { delay(220); runCatching { focus.requestFocus() } } }
    Column(Modifier.fillMaxWidth().background(colors.card).line(true).navigationBarsPadding().imePadding()) {
        if (talk != null && talk.refused != 0) Label(if (talk.refused == 1545121 || talk.refused == 1545037) "They have to accept your earlier message before you can send more." else "Instagram didn’t take your last message.", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), 13.5f, colors.quiet)
        val strip = editing?.let { "Editing message" to "" } ?: to?.let { (if (it.mine) "Replying to yourself" else "Replying to " + (talk?.mates?.find { mate -> mate.fbid == it.by }?.name ?: "them")) to it.brief }
        var shown by remember { mutableStateOf(strip) }
        if (strip != null) shown = strip
        AnimatedVisibility(strip != null, enter = Motion.open, exit = Motion.shut) {
            val (title, quote) = shown ?: return@AnimatedVisibility
            Row(Modifier.fillMaxWidth().background(colors.cream).line().heightIn(min = 46.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    if (quote.isEmpty()) Label(title, size = 14, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                    else { Label(title, size = 13, color = colors.quiet, lines = 1); Label(quote.replace('\n', ' '), size = 14, color = colors.text, lines = 1) }
                }
                Tap(Icons.Close, if (quote.isEmpty()) "Stop editing" else "Don’t reply to this", size = 18.dp, tint = colors.quiet) { back() }
            }
        }
        AnimatedVisibility(staged.isNotEmpty(), enter = Motion.open, exit = Motion.shut) { Tray(app, live, talk) }
        // The website takes files, stickers and songs only in a chat that has begun, and while Instagram takes messages at all.
        val rich = begun && editing == null && talk?.refused.let { it == null || it == 0 }
        if (editing == null) Copying(Effect.MESSAGE, size > 0, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        Row(Modifier.padding(start = if (rich) 4.dp else 14.dp, end = 4.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            if (rich) Tap(Icons.Plus, "Send something else", tint = colors.action) { app.show { Extras(app, live) } }
            WriteField(draft, "Message", Modifier.weight(1f), focus, 5)
            val ready = size in 1..MESSAGE_MOST
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (size > MESSAGE_MOST - 100) Label((MESSAGE_MOST - size).toString(), size = 12, color = if (size > MESSAGE_MOST) colors.danger else colors.quiet, mono = true)
                Tap(if (editing != null) Icons.Check else Icons.Plane, if (editing != null) "Save message" else "Send message", Modifier.graphicsLayer { alpha = if (ready) 1f else .35f }, colors.action) { if (ready) send(live) }
            }
        }
    }
}
