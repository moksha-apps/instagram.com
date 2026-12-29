package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What lies behind a photo that does not fill the story. */
private val BACKS = listOf("Black" to 0xFF000000.toInt()) + inks.dropLast(1)

/** A photo that fills the screen, with words and a drawing on it. */
@Stable
class StoryEditor(app: App, draft: Draft) : Making(app, draft, true) {
    override val key = "story maker"
    override val dark = true
    override val tall = true
    private val item = draft.items[0]
    private val art = item.art
    // A draft that is opened again was made before, so only its first page says what it began with.
    init { if (draft.fresh == null) draft.fresh = draft.content() }
    private var drawing by mutableStateOf(false)
    private var typing by mutableStateOf(false)
    /** How often the words were opened here. */
    private var visit by mutableIntStateOf(0)
    private val field = TextFieldState(art.words)
    private var storing = false
    /** A copy of it is being made, which has to have everything. */
    private var sending by mutableStateOf(false)

    override fun back(): Boolean {
        when {
            sending -> Unit
            typing -> place()
            drawing -> drawing = false
            draft.unchanged -> return false
            else -> app.ask("Discard this story?", if (draft.saved == null) "What you changed will be lost." else "What you changed will be lost. The saved draft stays.", "Discard", no = "Keep editing") { discard() }
        }
        return true
    }

    private fun write() { field.edit { replace(0, length, art.words) }; visit++; typing = true }

    private fun place() { art.words = field.text.toString().trim(); typing = false }

    private fun share(live: Live) {
        if (sending || !app.fronted || app.visits.top !== this) return
        sending = true
        app.outbox.begin(live, draft, { sending = false }) { if (app.visits.top === this) app.visits.pop() }
    }

    private fun store(live: Live) {
        if (storing) return
        storing = true
        app.hide()
        app.tell("Saving the picture…")
        live.actions.scope.launch {
            val export = Export(app.context)
            val room = export.room()
            try {
                val file = export.photo(item, draft.ratio, draft.back, Export.STORY, room, art)
                app.tell(app.context.keepAll(listOf(file)))
            } catch (gone: CancellationException) { throw gone }
            catch (_: Exception) { app.warn("Couldn’t save the picture") }
            catch (_: OutOfMemoryError) { app.warn("There was not enough memory to save the picture") }
            finally { room.deleteRecursively(); storing = false }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Night {
        Box(Modifier.fillMaxSize().background(colors.page).inert { sending }) {
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
                    val wide = minOf(maxWidth, maxHeight * draft.ratio)
                    Frame(Modifier.size(wide, wide / draft.ratio))
                }
                Box(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding()) { if (drawing) Pens() else Send(live) }
            }
            Tools(live)
            AnimatedVisibility(typing, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) { Reach({ !typing }) { Words() } }
        }
    }

    @Composable
    private fun Frame(modifier: Modifier) {
        val context = LocalContext.current
        val haptic = LocalHapticFeedback.current
        var held by remember { mutableStateOf(false) }
        Sharp(app, item)
        val line = colors.action
        Spacer(modifier.clipToBounds()
            .then(if (drawing) Modifier.sketch(art) else Modifier.arrange(item, draft.ratio, { held = it }, { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }, ::write))
            .semantics {
                contentDescription = if (art.words.isEmpty()) "Story preview" else "Story preview. ${art.words}"
                if (art.words.isNotEmpty() && !sending) customActions = listOf(
                    CustomAccessibilityAction("Edit the text") { write(); true },
                    CustomAccessibilityAction("Move the text up") { art.position = (art.position - .08f).coerceAtLeast(.04f); true },
                    CustomAccessibilityAction("Move the text down") { art.position = (art.position + .08f).coerceAtMost(.96f); true },
                    CustomAccessibilityAction("Make the text larger") { art.size = (art.size * 1.2f).coerceAtMost(3f); true },
                    CustomAccessibilityAction("Make the text smaller") { art.size = (art.size / 1.2f).coerceAtLeast(.5f); true },
                    CustomAccessibilityAction("Remove the text") { art.words = ""; true })
            }
            .drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.still ?: item.thumb, item, draft.ratio, size.width, draft.back) } }
            .drawBehind {
                drawIntoCanvas { art.draw(it.nativeCanvas, size.width, size.height, context, !typing) }
                if (held && art.across == .5f) drawLine(line, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx())
            })
    }

    @Composable
    private fun Tools(live: Live) = Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xcc22100c), Color(0x0022100c)))).statusBarsPadding().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Close, "Close") { app.back() }
        Spacer(Modifier.weight(1f))
        Tap(Icons.Text, if (art.words.isEmpty()) "Add text" else "Edit the text") { drawing = false; write() }
        Tap(Icons.Edit, "Draw", tint = if (drawing) colors.action else colors.strong) { drawing = !drawing }
        Tap(Icons.Dots, "More options") { app.show { More(live) } }
    }

    @Composable
    private fun Send(live: Live) = Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
        fun give(near: Boolean) { if (!sending) { draft.near = near; share(live) } }
        Button(if (sending) "Saving…" else "Your story", Modifier.weight(1f), Kind.GOLD, enabled = !sending, wide = true) { give(false) }
        Button("Close friends", Modifier.weight(1f), Kind.LINE, Icons.Star, enabled = !sending, wide = true) { give(true) }
    }

    @Composable
    private fun Pens() = Column {
        Inks(art.pen) { art.pen = it }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Edit, "Pen", tint = if (art.marker) colors.strong else colors.action) { art.marker = false }
            Tap(Icons.Wand, "Marker", tint = if (art.marker) colors.action else colors.strong) { art.marker = true }
            Tap(Icons.Reply, "Undo", enabled = art.strokes.isNotEmpty()) { art.undo() }
            Label(if (art.full) "Undo to draw more" else "", Modifier.weight(1f).padding(horizontal = 8.dp), 13, colors.quiet, lines = 1)
            Button("Done", kind = Kind.GOLD, small = true) { drawing = false }
        }
    }

    /** The words while they are written, as they will look, over the dimmed picture. */
    @Composable
    private fun Words() = Column(Modifier.fillMaxSize().off { !typing }.background(Color(0x99140a0c)).statusBarsPadding().imePadding()) {
        Begin(field, visit = visit)
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.End) { Button("Done", kind = Kind.GOLD, small = true) { place() } }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), Alignment.Center) {
            val ink = Color(art.textColor)
            val family = when (art.hand) { Hand.MONO -> MokshaFonts.mono; Hand.HEAVY -> FontFamily.SansSerif; else -> MokshaFonts.body }
            val weight = when (art.hand) { Hand.MONO -> FontWeight.Normal; Hand.HEAVY -> FontWeight.Black; else -> FontWeight.Bold }
            val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 1.5.dp.toPx() }
            val plate = if (deep(art.textColor) && art.hand != Hand.OUTLINE) Modifier.clip(Control).background(Color(0xf2fbf7ef)) else Modifier
            BasicTextField(field, plate.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(min = 40.dp).typed(field).semantics { contentDescription = "Text on the story" },
                inputTransformation = rememberShut(field).maxLength(MAX_TEXT),
                textStyle = TextStyle(ink, 28.sp, weight, fontFamily = family, textAlign = TextAlign.Center, lineHeight = 36.sp, drawStyle = if (art.hand == Hand.OUTLINE) Stroke(edge) else null),
                cursorBrush = SolidColor(colors.note), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
        }
        Column(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding().padding(vertical = 4.dp)) {
            Chips { for (one in Hand.entries) Chip(one.label, art.hand == one) { art.hand = one } }
            Inks(art.textColor) { art.textColor = it }
        }
    }

    @Composable
    private fun Inks(now: Int, choose: (Int) -> Unit) = Swatches(inks, now, choose)

    @Composable
    private fun ColumnScope.More(live: Live) {
        if (android.os.Build.VERSION.SDK_INT >= 29) SheetRow("Save picture", Icons.Download) { store(live) }
        SheetRow(if (draft.closed) "Turn replies back on" else "Turn off replies", Icons.Reply) { draft.closed = !draft.closed; app.hide(); app.tell(if (draft.closed) "Noted. You switch replies off on Instagram." else "Replies stay on") }
        SheetRow(if (draft.ai) "Remove AI label" else "Add AI label", Icons.Robot) { draft.ai = !draft.ai; app.hide(); app.tell(if (draft.ai) "Noted. You switch the AI label on there." else "AI label removed") }
        SheetRow("Rotate the picture", Icons.Turn) { item.turn(); item.move(draft.ratio, 0f, 0f, 1f, .4f) }
        SheetRow("Story settings", Icons.Settings, note = OPENS) { app.reveal(Place("/accounts/hide_story_and_live/"), "Story settings", "Choose who can’t see your stories, then close this page.") }
        SheetRow("Save draft", Icons.Draft) { app.hide(); if (draft.unchanged) { leave(); app.tell("It is in your drafts", glyph = Icons.Check) } else save() }
        Label("Color behind the picture", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), 15, colors.strong, FontWeight.Medium)
        Swatches(BACKS, draft.back) { draft.back = it }
    }
}

@Composable
private fun Swatches(all: List<Pair<String, Int>>, now: Int, choose: (Int) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp)) {
    for ((name, ink) in all) {
        val on = ink == now
        Box(Modifier.size(48.dp).selectable(on, role = Role.RadioButton) { choose(ink) }.semantics { contentDescription = name }, Alignment.Center) {
            Box(Modifier.size(if (on) 32.dp else 26.dp).border(if (on) 2.dp else 1.dp, if (on) colors.action else colors.rim, Control).padding(if (on) 4.dp else 1.dp).background(Color(ink), RoundedCornerShape(2.dp)))
        }
    }
}
