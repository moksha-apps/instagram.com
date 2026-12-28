package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** A message has one square corner, on the side of whoever wrote it. */
private val Mine = RoundedCornerShape(10.dp, 10.dp, 2.dp, 10.dp)
private val Theirs = RoundedCornerShape(10.dp, 10.dp, 10.dp, 2.dp)
/** Messages leave this much of the row to the other side. */
private const val WIDE = .76f

/** One message in its place, with the time, the quote and the reactions that belong to it. */
@Composable
internal fun ChatScreen.Message(app: App, live: Live, talk: Talk?, spot: Held, request: Boolean, answer: (Line) -> Unit, jump: (String) -> Unit, modifier: Modifier = Modifier) {
    val line = spot.line
    Column(modifier.fillMaxWidth()) {
        if (spot.time.isNotEmpty()) Label(spot.time, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), 12.5f, colors.quiet, align = TextAlign.Center)
        if (line.kind == "system") { Label(line.text, Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 6.dp), 12.5f, colors.quiet, align = TextAlign.Center); return@Column }
        val haptic = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        val slide = remember { Animatable(0f) }
        val by = if (line.mine) null else talk?.mates?.find { it.fbid == line.by }
        val glow = colors.cream
        val shine = animateFloatAsState(if (lit == line.id) 1f else 0f, Motion.page(), label = "found")
        Box(Modifier.fillMaxWidth().drawBehind { if (shine.value > 0f) drawRect(glow, alpha = shine.value) }.pointerInput(line.id, request) {
            if (request) return@pointerInput
            val far = 56.dp.toPx()
            detectHorizontalDragGestures(onDragEnd = { if (slide.value >= far) answer(line); scope.launch { slide.animateTo(0f, Motion.settle()) } }, onDragCancel = { scope.launch { slide.animateTo(0f, Motion.settle()) } }) { change, by ->
                val next = (slide.value + by * .6f).coerceIn(0f, far * 1.3f)
                if (slide.value < far && next >= far) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                if (next > 0f) change.consume()
                scope.launch { slide.snapTo(next) }
            }
        }.padding(horizontal = 14.dp, vertical = 3.dp)) {
            Icon(Icons.Reply, colors.action, Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = (slide.value / 56.dp.toPx()).coerceIn(0f, 1f); scaleX = .7f + .3f * alpha; scaleY = scaleX }, 20.dp)
            Column(Modifier.align(if (line.mine) Alignment.CenterEnd else Alignment.CenterStart).fillMaxWidth(WIDE).graphicsLayer { translationX = slide.value }, horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
                if (spot.first && talk?.group == true && by != null) Label(by.name, Modifier.clickable(onClickLabel = "Open profile", role = Role.Button) { app.person(by.who.handle) }.padding(bottom = 3.dp, end = 12.dp), 12.5f, colors.quiet, lines = 1)
                val marks = listOfNotNull("Pinned".takeIf { line.pinned }, "Forwarded".takeIf { line.forwarded })
                if (marks.isNotEmpty()) Label(marks.joinToString(" · "), Modifier.padding(bottom = 3.dp), 12.5f, colors.quiet)
                if (line.replyTo.isNotEmpty()) Quote(line.replyBy, line.replyText.ifEmpty { held(live)[line.replyTo]?.brief.orEmpty() }, talk) { jump(line.replyTo) }
                val menu = { if (!request) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); app.show { Options(app, live, talk, line, answer) } } }
                Bubble(app, line) { tap -> Modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "Message options", onLongClick = menu,
                    onDoubleClick = { if (!request) { haptic.performHapticFeedback(HapticFeedbackType.Confirm); feel(live, line, FACES[0]) } }) { tap?.invoke() ?: line.card?.to?.takeIf(String::isNotEmpty)?.let(app::link) ?: if (line.kind == "other") app.reveal(place, talk?.title ?: "Chat") else Unit } }
                Felt(app, talk, line)
                val version = version(live, line)
                Column(Modifier.animateContentSize(Motion.quick()), horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
                    if (version.shown) version.text?.let { Label(it, Modifier.padding(top = 3.dp).clip(Control).border(1.dp, colors.divider, Control).padding(horizontal = 13.dp, vertical = 9.dp), 15.5f, colors.text) }
                    val note = when { line.id in reworded -> "Saving…"; version.busy -> "Translating…"; version.shown -> "Translated by Instagram"; line.edited -> "Edited"; else -> "" }
                    if (note.isNotEmpty()) Label(note, Modifier.padding(top = 3.dp), 12.5f, colors.quiet)
                }
            }
        }
    }
}

@Composable
private fun ChatScreen.Bubble(app: App, line: Line, touching: @Composable ((() -> Unit)?) -> Modifier) {
    val touch = touching(null)
    val shape = if (line.mine) Mine else Theirs
    val fill = if (line.mine) colors.action else colors.field
    val text = reworded[line.id] ?: line.text
    val card = line.card
    val pic = line.files?.optString("u").orEmpty()
    when {
        line.shots.isNotEmpty() -> Shots(app, line, shape) { at -> touching { app.open(MediaScreen(asPost(line.id, line.shots), at)) } }
        line.spoken != null -> SpokenRow(app.speaker, line.id, line.spoken, if (line.mine) colors.onAction else colors.strong, Modifier.width(200.dp).clip(shape).background(fill).then(touch))
        line.moving != null -> MovingPicture(line.moving.url, 480, Modifier.width(if (line.moving.sticker) 140.dp else 194.dp).aspectRatio(line.moving.ratio).then(touch), if (line.moving.sticker) RectangleShape else shape, line.moving.alt.ifEmpty { line.brief })
        line.song != null -> SongRow(app.speaker, line.id, line.song, Modifier.width(250.dp).clip(shape).background(colors.field).then(touch).padding(start = 10.dp, top = 8.dp, bottom = 8.dp))
        card != null -> Column(horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
            Column(Modifier.width(194.dp).clip(shape).background(colors.field).then(touch)) {
                // Instagram empties the card once its post is deleted or hidden.
                if (card.blank) Label("This can’t be shown. It may be deleted, or only some people can see it.", Modifier.padding(horizontal = 12.dp, vertical = 10.dp), 13.5f, colors.quiet, lines = 3)
                if (card.pic.isNotEmpty()) Picture(card.pic, 640, Modifier.fillMaxWidth().aspectRatio(if (card.width > 0 && card.height > 0) (card.width.toFloat() / card.height).coerceIn(.6f, 1.91f) else 1f), label = card.title)
                val about = listOf(card.label, card.about).filter(String::isNotEmpty).joinToString(" ")
                if (card.title.isNotEmpty() || about.isNotEmpty()) Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    if (card.icon.isNotEmpty() && card.pic.isEmpty()) Avatar(card.icon, 32.dp)
                    Column {
                        if (card.title.isNotEmpty()) Label(card.title, size = 12.5f, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                        if (about.isNotEmpty()) Label(about, size = 12.5f, color = colors.quiet, lines = if (card.pic.isEmpty()) 3 else 1)
                    }
                }
            }
            if (text.isNotEmpty()) Label(text, Modifier.padding(top = 3.dp).clip(shape).background(fill).padding(horizontal = 13.dp, vertical = 9.dp), 15.5f, if (line.mine) colors.onAction else colors.text)
        }
        pic.isNotEmpty() -> Box(Modifier.width(160.dp).clip(shape).then(touch), Alignment.Center) {
            val wide = line.files!!.optInt("w"); val high = line.files.optInt("h")
            Picture(pic, 640, Modifier.fillMaxWidth().aspectRatio(if (wide > 0 && high > 0) (wide.toFloat() / high).coerceIn(.6f, 1.91f) else 1f), label = text.ifEmpty { "Photo" })
            if (line.files.has("video")) PlayTile(size = 48.dp)
        }
        big(text) -> Label(text, touch.padding(vertical = 2.dp), 40)
        else -> Box(Modifier.clip(shape).background(fill).then(touch).padding(horizontal = 13.dp, vertical = 9.dp)) {
            if (line.mine) Label(text.ifEmpty { "Open this message on Instagram" }, size = 15.5f, color = colors.onAction, height = 22f)
            else Linked(if (text == line.text && text.isNotEmpty()) line.words else Words.of(text.ifEmpty { "Open this message on Instagram" }), 15.5f, 22f) { app.link(it) }
        }
    }
}

/** One photo keeps its own shape. Several stand in rows of two, and the fourth says how many more there are. */
@Composable
private fun Shots(app: App, line: Line, shape: RoundedCornerShape, touch: @Composable (Int) -> Modifier) {
    val all = line.shots
    val single = all.size == 1
    Column(Modifier.width(if (single && all[0].ratio <= 1f) 160.dp else 220.dp).clip(shape), Arrangement.spacedBy(2.dp)) {
        for (row in all.take(4).chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (shot in row) {
                val at = all.indexOf(shot)
                val more = if (at == 3) all.size + line.left - 4 else 0
                Box(touch(at).origin(app, "shot:${shot.id}").weight(1f).aspectRatio(if (single) shot.ratio.coerceIn(.6f, 1.91f) else row.size.toFloat()), Alignment.Center) {
                    Picture(shot.url(640), 640, Modifier.fillMaxSize(), label = (if (shot.video.isEmpty()) "Photo" else "Video") + if (single) "" else ", ${at + 1} of ${all.size + line.left}")
                    if (more > 0) Box(Modifier.fillMaxSize().background(Plate.copy(.6f)), Alignment.Center) { Label("+$more", size = 24, color = OnPlate, weight = FontWeight.Bold) }
                    else if (shot.video.isNotEmpty()) PlayTile(size = if (single) 48.dp else 36.dp)
                }
            }
        }
    }
}

@Composable
private fun ChatScreen.Quote(by: String, text: String, talk: Talk?, open: () -> Unit) {
    val whose = if (by == me) "You" else talk?.mates?.find { it.fbid == by }?.name.orEmpty()
    Label((if (whose.isEmpty()) "" else "$whose: ") + text.ifEmpty { "A message" }.replace('\n', ' '),
        Modifier.padding(bottom = 3.dp).clip(Control).border(1.dp, colors.divider, Control).clickable(onClickLabel = "Go to that message", role = Role.Button, onClick = open).padding(horizontal = 10.dp, vertical = 6.dp), 12.5f, colors.quiet, lines = 2)
}

/** The reactions, over the lower edge of their message. */
@Composable
private fun ChatScreen.Felt(app: App, talk: Talk?, line: Line) {
    val all = feelings(line)
    var last by remember { mutableStateOf(all) }
    if (all.isNotEmpty()) last = all
    AnimatedVisibility(all.isNotEmpty(), enter = Motion.show + Motion.open, exit = Motion.hide + Motion.shut) {
        Row(Modifier.offset(y = (-6).dp).clip(Control).background(colors.card).border(1.dp, colors.edge, Control)
            .clickable(onClickLabel = "Who reacted", role = Role.Button) { app.show { Reacted(talk, last) } }.padding(horizontal = 7.dp, vertical = 2.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Label(last.map { it.first }.distinct().take(3).joinToString(""), size = 12.5f)
            Label(last.size.toString(), size = 12.5f, color = colors.strong, weight = FontWeight.Bold)
        }
    }
}

/** The reader's own message until Instagram has it. One that was not sent goes again when it is tapped. */
@Composable
internal fun ChatScreen.Waiting(app: App, live: Live, item: Unsent, talk: Talk?, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp)) {
    val failed = item.state == Outcome.FAILED
    val soft by animateFloatAsState(if (item.state == Outcome.CHANGED) .7f else 1f, Motion.quick(), label = "sending")
    val touch = Modifier.combinedClickable(remember { MutableInteractionSource() }, null, enabled = failed || item.state == Outcome.UNSURE, onLongClickLabel = "More", onLongClick = { app.show { Unsaid(app, live, item) } }) {
        if (failed) push(live, item) else app.show { Unsaid(app, live, item) }
    }
    Column(Modifier.align(Alignment.CenterEnd).fillMaxWidth(WIDE).then(touch), horizontalAlignment = Alignment.End) {
        item.to?.let { Quote(it.by, it.brief, talk) {} }
        val base = Modifier.graphicsLayer { alpha = soft }
        when {
            item.item != null -> Box(base.width(if (item.item.width <= item.item.height) 160.dp else 220.dp).aspectRatio((item.item.width.toFloat() / item.item.height.coerceAtLeast(1)).coerceIn(.6f, 1.91f)).clip(Mine), Alignment.Center) {
                Image(remember(item) { item.item.thumb.asImageBitmap() }, "Your ${if (item.item.film) "video" else "photo"}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (item.item.film) PlayTile(size = 48.dp)
            }
            item.spoken != null -> SpokenRow(app.speaker, item.key, item.spoken.first, colors.onAction, base.width(200.dp).clip(Mine).background(colors.action))
            item.tile?.song != null -> SongRow(app.speaker, item.key, item.tile.song, base.width(250.dp).clip(Mine).background(colors.field).padding(start = 10.dp, top = 8.dp, bottom = 8.dp))
            item.tile?.kind == Shelfful.GIF -> Flicker(item.tile.url, 240, base.width(194.dp).aspectRatio(item.tile.ratio).clip(Mine), item.tile.alt.ifEmpty { "GIF" })
            item.tile != null -> Picture(item.tile.url, 224, base.width(140.dp).aspectRatio(item.tile.ratio), label = item.tile.alt.ifEmpty { "Sticker" }, back = Color.Transparent, fit = true)
            big(item.text) -> Label(item.text, base.padding(vertical = 2.dp), 40)
            else -> Box(base.clip(Mine).background(colors.action).padding(horizontal = 13.dp, vertical = 9.dp)) { Label(item.text, size = 15.5f, color = colors.onAction, height = 22f) }
        }
        val note = when (item.state) { Outcome.CHANGED -> item.stage; Outcome.DONE -> "Sent"; Outcome.UNSURE -> "Not confirmed. Check the chat before you send it again."; Outcome.FAILED -> "Not sent. Tap to try again." }
        Label(note, Modifier.padding(top = 4.dp), 12.5f, if (failed) colors.note else colors.quiet, if (failed) FontWeight.Bold else FontWeight.Normal, align = TextAlign.End)
    }
}

/** A chat nobody has written in yet. */
@Composable
internal fun Hello(talk: Talk?) = Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Faces(talk?.faces.orEmpty(), 66.dp)
    Label(talk?.title ?: "New chat", Modifier.padding(top = 10.dp), 16, colors.strong, FontWeight.Bold, align = TextAlign.Center)
    Label("No messages yet. Say hello.", Modifier.padding(top = 3.dp), 13.5f, colors.quiet, align = TextAlign.Center)
}

/** Who asks to write, above their first message. */
@Composable
internal fun Asker(app: App, talk: Talk?) = Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val who = talk?.mates?.singleOrNull()?.who
    Column(Modifier.clip(Control).clickable(enabled = who != null, onClickLabel = "Open profile", role = Role.Button) { app.person(who!!.handle) }.padding(horizontal = 16.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Faces(talk?.faces.orEmpty(), 66.dp)
        Label(talk?.title.orEmpty(), Modifier.padding(top = 10.dp), 16, colors.strong, FontWeight.Bold, align = TextAlign.Center)
        val name = who?.name.orEmpty()
        if (name.isNotEmpty() && name != talk?.title) Label(name, Modifier.padding(top = 3.dp), 13.5f, colors.quiet, align = TextAlign.Center)
        else if (who != null && who.handle != talk.title) Label(who.handle, Modifier.padding(top = 3.dp), 13.5f, colors.quiet, align = TextAlign.Center)
    }
}

/** The answer to a request. Instagram takes it only on its own page. */
@Composable
internal fun ChatScreen.Asked(app: App, talk: Talk?) = Foot {
    val who = talk?.title ?: "This person"
    Label("$who wants to write to you", Modifier.fillMaxWidth(), 14, colors.strong, FontWeight.Bold, align = TextAlign.Center)
    Label("They won’t know you’ve read this until you accept. Accept, delete or block on the original page.", Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), 13, colors.quiet, align = TextAlign.Center)
    Button("Answer on Instagram", Modifier.fillMaxWidth(), wide = true) { app.reveal(place, talk?.title ?: "Request") }
}
