package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

const val WORDS = 2_200

/** The words that go with the pictures. Instagram's own app takes both, and everything else is chosen there. */
@Stable
class DetailsScreen(private val app: App, val draft: Draft) : Screen {
    override val key = "details"
    override val place = null
    override val bare = true
    override val direct = draft.private
    private var storing by mutableStateOf(false)

    /** Until the copy is made nothing may be changed that it would not have. */
    override fun back() = storing

    private fun share(live: Live) {
        if (storing || !app.fronted || app.visits.top !== this) return
        storing = true
        app.rest()
        app.outbox.begin(live, draft, { storing = false }) {
            // The editor below is done too. Going back from here leads to where the reader started.
            if (app.visits.top === this) { app.visits.stack.removeAll { it is Making }; app.visits.pop() }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val long by remember { derivedStateOf { draft.words.text.trim().length > WORDS } }
        Page(app, if (draft.reel) "New reel" else "New post", { Button(if (storing) "Saving…" else "Continue", Modifier.padding(end = 8.dp), enabled = !long && !storing, small = true) { share(live) } }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                val finding = CaptionBox(live, draft.words, !storing) {
                    val item = draft.items[0]
                    Box {
                        Small(item, if (draft.reel) Modifier.size(72.dp, 110.dp) else Modifier.size(72.dp), if (draft.reel) 72f / 110 else 1f)
                        if (draft.items.size > 1) Plated("${draft.items.size}", Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                }
                if (finding) return@Column
                Eyebrow("Next", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp))
                ItemRow("Share in Instagram’s app", sub = "Your ${if (draft.reel) "reel" else "post"} opens there with your edits. The caption is copied, ready to paste.", subLines = 3, lead = { Icon(Icons.Share, colors.quiet, size = 22.dp) })
                live.account.self?.let { ItemRow("Check the account", sub = "Share it as ${it.handle}. Instagram’s app can be signed in as someone else.", subLines = 3, lead = { Icon(Icons.Person, colors.quiet, size = 22.dp) }) }
                ItemRow("Tags, place and time", sub = "Add people, a place, collaborators, alt text or a schedule there.", subLines = 3, lead = { Icon(Icons.Location, colors.quiet, size = 22.dp) })
                val older = draft.beyond()
                if (older.isNotEmpty()) {
                    Eyebrow("From your older draft", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp))
                    for ((title, value) in older) ItemRow(title, sub = value, subLines = 6)
                    Note("These don’t travel with the pictures. Set them again on Instagram.")
                }
                Note("A copy stays in Drafts until you say it was shared.")
            }
        }
    }
}

/** What an older draft holds that Instagram's app can't be given. It is shown, so that nothing written is lost without a word. */
private fun Draft.beyond(): List<Pair<String, String>> = buildList {
    items.flatMap { it.people }.map { it.who.handle }.distinct().takeIf { it.isNotEmpty() }?.let { add("Tagged people" to it.joinToString()) }
    place?.let { add("Place" to it.name) }
    if (mates.isNotEmpty()) add("Collaborators" to mates.joinToString { it.handle })
    items.forEachIndexed { index, item -> item.alt.text.trim().toString().takeIf(String::isNotEmpty)?.let { add((if (items.size == 1) "Alt text" else "Alt text ${index + 1}") to it) } }
    listOfNotNull("AI label".takeIf { ai }, "Hide like count".takeIf { quiet }, "Turn off commenting".takeIf { closed }, "Captions".takeIf { captions }).takeIf { it.isNotEmpty() }?.let { add("Switched on" to it.joinToString()) }
}

/** A row that leads to a page of its own, with what is chosen there now. */
@Composable
fun Step(title: String, value: String, glyph: Glyph, action: () -> Unit) =
    Line(title, Modifier.clickable(role = Role.Button, onClick = action), glyph = glyph) { if (value.isNotEmpty()) Label(value, Modifier.widthIn(max = 170.dp), 14, colors.quiet, lines = 1) }

/** The small picture of what is being shared. */
@Composable
private fun Small(item: Item, modifier: Modifier, ratio: Float) {
    val ground = colors.fog
    Spacer(modifier.clip(Control).drawBehind { drawRect(ground); drawIntoCanvas { item.small(it.nativeCanvas, ratio, size.width) } })
}

/** The caption beside its picture. Says whether people are being offered for a name that is typed, which then take the place of what follows. */
@Composable
fun ColumnScope.CaptionBox(live: Live, words: TextFieldState, enabled: Boolean = true, picture: @Composable () -> Unit): Boolean {
    val size by remember(words) { derivedStateOf { words.text.trim().length } }
    val name by remember(words) { derivedStateOf { words.mention() } }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), Arrangement.spacedBy(12.dp)) {
        picture()
        Typing(words, "Write a caption", Modifier.weight(1f).padding(top = 2.dp).heightIn(min = 72.dp), lines = 9, enabled = enabled, top = true)
    }
    Label("%,d/%,d".format(size, WORDS), Modifier.fillMaxWidth().line().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp), 12, if (size > WORDS) colors.danger else colors.quiet, align = androidx.compose.ui.text.style.TextAlign.End, mono = true)
    val people = rememberPeople(live) { name.orEmpty() }
    if (name == null || !enabled) return false
    People(people, 8) { words.name(it.handle) }
    return true
}

/** The name being typed after an @, when the cursor stands right behind it. */
private fun TextFieldState.mention(): String? {
    if (!selection.collapsed) return null
    val before = text.subSequence(0, selection.start).toString()
    val at = before.lastIndexOf('@')
    if (at < 0 || at > 0 && !before[at - 1].isWhitespace()) return null
    return before.substring(at + 1).takeIf { it.length in 1..30 && it.all { one -> one.isLetterOrDigit() || one == '.' || one == '_' } }
}

private fun TextFieldState.name(handle: String) = edit {
    val at = asCharSequence().subSequence(0, selection.start).lastIndexOf('@')
    if (at >= 0) { val end = selection.start; replace(at, end, "@$handle "); placeCursorBeforeCharAt(at + handle.length + 2) }
}

@Composable
fun Page(app: App, title: String, end: @Composable RowScope.() -> Unit = {}, close: Boolean = false, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) { TopBar(app, title, close = close, end = end); content() }
