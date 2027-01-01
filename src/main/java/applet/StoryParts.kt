package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*

/** What Instagram's page does itself, said under the choice that opens it. */
const val OPENS = "Opens the original page"

/** The bar under someone else's story: a place to answer, the heart and Send. Only a slide that Instagram can be opened at is [reached] by an answer. */
@Composable
internal fun AnswerBar(app: App, live: Live, reel: Reel, slide: Slide, place: Place, leave: Grant, reached: Boolean, write: () -> Unit) {
    // What the slide leads to without saying where on the picture.
    val lead = slide.stickers.firstOrNull { !it.placed && it.kind != "person" && it.kind != "place" }
    Column(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding()) {
        if (lead != null) Button(lead.label, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), kind = Kind.GOLD, glyph = lead.glyph, wide = true) { app.go(lead) }
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            if (slide.reply && reached) Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(Control).border(1.dp, colors.rim, Control).clickable(role = Role.Button, onClick = write).padding(horizontal = 14.dp, vertical = 10.dp), Alignment.CenterStart) {
                Label("Reply to ${reel.handle}", size = 15, color = colors.text, lines = 1)
            } else Label(if (slide.reply) "Only the first story here can be replied to" else "${reel.handle} doesn’t take replies", Modifier.weight(1f), 13.5f, colors.quiet)
            // A later slide of a highlight has no address, so its heart cannot be named.
            if (!reel.highlight) {
                Tap(if (slide.liked) Icons.HeartFill else Icons.Heart, if (slide.liked) "Unlike story" else "Like story", tint = if (slide.liked) colors.action else colors.text, size = 24.dp) { app.finish(Effect.STORY, place, hint = "Tap the heart under this story.") }
            }
            if (!slide.noShare) Tap(Icons.Plane, "Send story", tint = colors.text, size = 24.dp) { app.share(slide.id, reel, place, leave) }
        }
    }
}

/** Where a tapped sticker leads. */
@Composable
internal fun Pointer(mark: Sticker, modifier: Modifier, action: () -> Unit) =
    Row(modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(4.dp)).background(MokshaLight.card).clickable(role = Role.Button, onClick = action).padding(horizontal = 14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Icon(mark.glyph, MokshaLight.danger, size = 18.dp)
        Label(mark.label, Modifier.weight(1f, false), 15, MokshaLight.strong, FontWeight.Bold, 1)
    }

/** The bar under the reader's own story. */
@Composable
internal fun OwnBar(app: App, reel: Reel, slide: Slide, place: Place, leave: Grant, more: () -> Unit) =
    Row(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding().heightIn(min = 64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val one: @Composable RowScope.(String, Glyph, () -> Unit) -> Unit = { name, glyph, run ->
            Column(Modifier.weight(1f).clip(Control).clickable(role = Role.Button, onClick = run).padding(vertical = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Icon(glyph, colors.text, size = 22.dp)
                Tight { Label(name, size = 12, color = colors.text, lines = 1) }
            }
        }
        if (!reel.highlight) one("Viewers", Icons.Eye) { app.reveal(place, "Viewers", "Tap Seen by under this story to see who looked.") }
        one("Highlight", Icons.Star) { app.reveal(place, "Highlight", "Tap Highlight under this story, then choose where it goes.") }
        if (!slide.noShare) one("Send", Icons.Plane) { app.share(slide.id, reel, place, leave) }
        one("More", Icons.More, more)
    }

private class Quick(val name: String, val glyph: Glyph, val sends: String)
private val QUICK = listOf(Quick("Love", Icons.Heart, "😍"), Quick("Funny", Icons.Smile, "😂"), Quick("Wow", Icons.Spark, "😮"), Quick("Nice", Icons.Like, "👏"))

/** Choose how to answer before tapping a quick reaction or continuing with the typed words. */
@Composable
internal fun Reply(paper: Palette, open: Boolean, visit: Int, name: String, writing: Writing, canChat: Boolean,
                   close: () -> Unit, kept: @Composable () -> Unit, send: (reaction: String?, chat: Boolean) -> Unit) {
    val field = writing.field
    val part = remember { Animatable(0f) }
    var there by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) { there = true; part.animateTo(1f, Motion.rise()) } else if (there) { part.animateTo(0f, Motion.fall()); there = false }
    }
    if (!there) return
    val owners = LocalOwners.current
    var chat by remember(writing, visit) { mutableStateOf(canChat) }
    val ready = !chat || canChat && owners.matched
    val tooLong by remember(field) { derivedStateOf { field.text.trim().length > MESSAGE_MOST } }
    if (ready) Begin(field, visit = visit)
    val still by rememberUpdatedState(open)
    Box(Modifier.fillMaxSize().off { !still }.drawBehind { drawRect(Scrim, alpha = part.value) }.pointerInput(Unit) { detectTapGestures { close() } }.statusBarsPadding()) {
        Themed(paper) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { translationY = (1f - part.value) * size.height }.clip(SheetShape).background(colors.card)
                .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "Reply to $name" }.imePadding().navigationBarsPadding().padding(start = 12.dp, end = 4.dp, top = 14.dp, bottom = 12.dp)) {
                // With large text and the keyboard open there is little room. All but the field gives way and scrolls.
                Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
                    kept()
                    if (canChat || chat) Tabs(listOf("Chat message", "Story reply"), if (chat) 0 else 1, fit = true) { chat = it == 0 }
                    val detail = Modifier.padding(top = 6.dp, end = 8.dp, bottom = 10.dp)
                    if (!chat) Copying(true, detail)
                    else if (!canChat) Label("This author is no longer available.", detail, 13, colors.quiet)
                    else if (owners.failed) Word("Check account again") { owners.tries++ }
                    else Label(when {
                        !owners.matched -> "Checking your account…"
                        tooLong -> "Use up to $MESSAGE_MOST characters for a message."
                        else -> "Review in chat before sending. The story won’t be attached."
                    }, detail, 13, colors.quiet)
                    Label("Quick reactions", Modifier.padding(bottom = 8.dp), 13, colors.quiet)
                    val least = 72.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                    FlowRow(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                        for (one in QUICK) Row(Modifier.weight(1f).widthIn(min = least).heightIn(min = 48.dp).clip(Control).border(1.dp, colors.rim, Control).clickable(enabled = ready, role = Role.Button) { send(one.sends, chat) }.padding(horizontal = 8.dp, vertical = 6.dp),
                            Arrangement.Center, Alignment.CenterVertically) {
                            Icon(one.glyph, colors.strong, size = 17.dp)
                            Label(one.name, Modifier.padding(start = 6.dp), 13.5f, colors.strong, FontWeight.Bold)
                        }
                    }
                }
                val written by remember(field) { derivedStateOf { field.text.isNotBlank() } }
                val enabled = written && ready && (!chat || !tooLong)
                val go = { if (enabled) send(null, chat) }
                if (ready) Proven(writing) { Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(Control).background(colors.page).border(1.dp, colors.note, Control).padding(horizontal = 12.dp, vertical = 11.dp), Alignment.CenterStart) {
                        Reach({ !still }) { Typing(field, if (chat) "Message @$name" else "Reply to $name", Modifier.fillMaxWidth(), action = ImeAction.Go, send = go) }
                    }
                    Tap(Icons.Plane, if (chat) "Review message in chat" else "Continue on Instagram", enabled = enabled, tint = colors.action, action = go)
                } }
            }
        }
    }
}
