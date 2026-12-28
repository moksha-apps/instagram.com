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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*

/** What Instagram's page does itself, said under the choice that opens it. */
const val OPENS = "Opens the original page"

/** The bar under someone else's story: a place to answer, the heart and Send. */
@Composable
internal fun AnswerBar(app: App, live: Live, reel: Reel, slide: Slide, place: Place, write: () -> Unit) {
    // What the slide leads to without saying where on the picture.
    val lead = slide.stickers.firstOrNull { !it.placed && it.kind != "person" && it.kind != "place" }
    Column(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding()) {
        if (lead != null) Button(lead.label, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), kind = Kind.GOLD, glyph = lead.glyph, wide = true) { app.go(lead) }
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            if (slide.reply) Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(Control).border(1.dp, colors.rim, Control).clickable(role = Role.Button, onClick = write).padding(horizontal = 14.dp, vertical = 10.dp), Alignment.CenterStart) {
                Label("Reply to ${reel.handle}", size = 15, color = colors.text, lines = 1)
            } else Label("${reel.handle} doesn’t take replies", Modifier.weight(1f), 13.5f, colors.quiet)
            // A later slide of a highlight has no address, so its heart cannot be named.
            if (!reel.highlight) {
                val liked = live.feeds.looked.hearts[slide.id] ?: slide.liked
                val level = remember(slide.id) { Animatable(1f) }
                LaunchedEffect(liked) { if (liked && level.targetValue == 1f && level.value == 1f && live.feeds.looked.hearts[slide.id] != null) { level.snapTo(.7f); level.animateTo(1f, Motion.pop()) } }
                Tap(if (liked) Icons.HeartFill else Icons.Heart, if (liked) "Unlike story" else "Like story", Modifier.graphicsLayer { scaleX = level.value; scaleY = level.value }, if (liked) colors.action else colors.text, 24.dp) { live.actions.heart(slide.id, !liked, place) }
            }
            if (!slide.noShare) Tap(Icons.Plane, "Send story", tint = colors.text, size = 24.dp) { app.share(slide.id, reel, place) }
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
internal fun OwnBar(app: App, reel: Reel, slide: Slide, place: Place, more: () -> Unit) =
    Row(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding().heightIn(min = 64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val one: @Composable RowScope.(String, Glyph, () -> Unit) -> Unit = { name, glyph, run ->
            Column(Modifier.weight(1f).clip(Control).clickable(role = Role.Button, onClick = run).padding(vertical = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Icon(glyph, colors.text, size = 22.dp)
                Label(name, size = 12, color = colors.text, lines = 1)
            }
        }
        if (!reel.highlight) one("Viewers", Icons.Eye) { app.reveal(place, "Your story") }
        one("Highlight", Icons.Star) { app.reveal(place, "Your story") }
        if (!slide.noShare) one("Send", Icons.Plane) { app.share(slide.id, reel, place) }
        one("More", Icons.More, more)
    }

private class Quick(val name: String, val glyph: Glyph, val sends: String)
private val QUICK = listOf(Quick("Love", Icons.Heart, "😍"), Quick("Funny", Icons.Smile, "😂"), Quick("Wow", Icons.Spark, "😮"), Quick("Nice", Icons.Like, "👏"))

/** The card to answer with. It comes up over the keyboard, and what was typed stays with the slide it was meant for. */
@Composable
internal fun Reply(paper: Palette, open: Boolean, name: String, field: TextFieldState, close: () -> Unit, send: (String, Boolean) -> Unit) {
    val part = remember { Animatable(0f) }
    var there by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(open) {
        if (open) { there = true; part.animateTo(1f, Motion.rise()) } else if (there) { part.animateTo(0f, Motion.fall()); there = false }
    }
    if (!there) return
    LaunchedEffect(Unit) { withFrameNanos { }; focus.requestFocus() }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Scrim, alpha = part.value) }.pointerInput(Unit) { detectTapGestures { close() } }) {
        Themed(paper) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { translationY = (1f - part.value) * size.height }.clip(SheetShape).background(colors.card)
                .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "Reply to $name" }.imePadding().navigationBarsPadding().padding(start = 12.dp, end = 4.dp, top = 14.dp, bottom = 12.dp)) {
                Label("Quick reactions", Modifier.padding(bottom = 8.dp), 13, colors.quiet)
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.spacedBy(8.dp)) {
                    for (one in QUICK) Column(Modifier.weight(1f).clip(Control).border(1.dp, colors.rim, Control).clickable(role = Role.Button) { send(one.sends, true) }.heightIn(min = 46.dp).padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(one.glyph, colors.strong, size = 17.dp)
                            Label(one.name, Modifier.padding(start = 6.dp), 13.5f, colors.strong, FontWeight.Bold, 1)
                        }
                    }
                }
                val written by remember(field) { derivedStateOf { field.text.isNotBlank() } }
                val go = { if (written) send(field.text.trim().toString(), false) }
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).heightIn(min = 46.dp).clip(Control).background(colors.page).border(1.dp, colors.note, Control).padding(horizontal = 12.dp, vertical = 11.dp), Alignment.CenterStart) {
                        Typing(field, "Reply to $name", Modifier.fillMaxWidth(), action = ImeAction.Send, focus = focus, send = go)
                    }
                    Tap(Icons.Plane, "Send", enabled = written, tint = colors.action, action = go)
                }
            }
        }
    }
}
