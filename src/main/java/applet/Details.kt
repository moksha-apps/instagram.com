package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

const val WORDS = 2_200

/** What goes with the pictures. The files are already on their way into Instagram's composer while this is filled in. */
@Stable
class DetailsScreen(private val app: App, val draft: Draft) : Screen {
    override val key = "details"
    override val place = null
    override val bare = true
    private var sending by mutableStateOf<Parcel?>(null)

    override fun close(live: Live) { app.outbox.drop() }

    private fun share() {
        val now = sending ?: return
        if (now.asked || !app.fronted || app.visits.top !== this) return
        if (draft.at?.let { it < soonest() } == true) return app.tell("That time is too close now. Choose a later one.")
        now.share()
        // The editor below is done too. Going back from here leads to where the reader started.
        app.visits.stack.removeAll { it is Making }
        app.visits.pop()
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) { if (sending == null) sending = app.outbox.begin(live, draft) }
        val long by remember { derivedStateOf { draft.words.text.trim().length > WORDS } }
        val failed = sending?.stage == Stage.FAILED
        Page(app, if (draft.reel) "New reel" else "New post", { Button(if (draft.at == null) "Share" else "Schedule", Modifier.padding(end = 8.dp), enabled = !long && !failed && sending != null, small = true) { share() } }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                val finding = CaptionBox(live, draft.words) {
                    val item = draft.items[0]
                    Box {
                        Small(item, if (draft.reel) Modifier.size(72.dp, 110.dp) else Modifier.size(72.dp), if (draft.reel) 72f / 110 else 1f)
                        if (draft.items.size > 1) Plated("${draft.items.size}", Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                }
                sending?.takeIf { it.stage == Stage.FAILED }?.let { now -> Failed(now.problem) { now.start() } }
                if (!finding) Choices(app, live)
            }
        }
    }

    @Composable
    private fun ColumnScope.Choices(app: App, live: Live) {
        val photos = draft.items.filter { !it.film }
        val tagged = draft.items.sumOf { it.people.size }
        if (draft.reel) Step("Tag people", if (tagged == 0) "" else "$tagged", Icons.Person) { app.open(NamesScreen(app, draft.items[0].people)) }
        else if (photos.isNotEmpty()) Step("Tag people", if (tagged == 0) "" else "$tagged", Icons.Person) { app.open(TagScreen(app, draft)) }
        Step("Add a place", draft.place?.name.orEmpty(), Icons.Location) { app.open(SpotScreen(app, Spot(draft))) }
        Step("Invite collaborators", draft.mates.joinToString { it.handle }, Icons.PersonAdd) { app.open(MatesScreen(app, draft.mates)) }
        if (photos.isNotEmpty()) Step("Alt text", photos.count { it.alt.text.isNotBlank() }.let { if (it == 0) "Automatic" else if (photos.size == 1) "Written" else "$it of ${photos.size}" }, Icons.Access) {
            app.open(AltScreen(app, photos.map { item -> Described(item.alt, draft.ratio) { Small(item, it, draft.ratio) } }))
        }
        Step("Schedule", draft.at?.let(app::moment).orEmpty(), Icons.Calendar) { app.show { LaterSheet(app, draft.at, if (draft.at == null) null else "Share it at once instead") { draft.at = it } } }
        Eyebrow("More", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp))
        Toggle("AI label", "Say if AI made or changed this", draft.ai) { draft.ai = it }
        Toggle("Hide like count", "Only you will see the likes and views", draft.quiet) { draft.quiet = it }
        Toggle("Turn off commenting", "", draft.closed) { draft.closed = it }
        val upload by live.desk.upload.collectAsState()
        // Comes last, because it is known only once Instagram has the film.
        if (draft.reel && upload.optBoolean("speech")) Toggle("Captions", "Instagram writes down what is said", draft.captions) { draft.captions = it }
        if (sending?.stage == Stage.PREPARING) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Ring(size = 16.dp)
            Label("Getting ${if (draft.items.size > 1) "the files" else if (draft.reel) "the video" else "the photo"} ready. You can share already.", size = 13, color = colors.quiet)
        }
        Note("A copy stays on this phone until Instagram confirms your ${draft.name}.")
    }

    private inner class Spot(private val draft: Draft) : Placed {
        override var spot by draft::place
        override val waiting get() = sending?.stage == Stage.PREPARING
        override val excuse = "Getting your files ready first"
        override suspend fun places(words: String) = sending?.places(words)
    }
}

/** What went wrong with a post, under its caption. */
@Composable
fun Failed(problem: String, again: () -> Unit) = Row(Modifier.fillMaxWidth().background(colors.cream).line().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
    Label(problem, Modifier.weight(1f), 14, colors.danger)
    Word(AGAIN, action = again)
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

/** A post whose place can be chosen. */
interface Placed {
    var spot: Venue?
    /** Instagram has to get ready before it can look for places. */
    val waiting: Boolean
    val excuse: String get() = "Opening Instagram’s editor"
    suspend fun places(words: String): List<Venue>?
}

/** Where it was. The places are the ones Instagram's own composer finds. */
@Stable
class SpotScreen(private val app: App, private val post: Placed) : Screen {
    override val key = "spot"
    override val place = null
    override val bare = true
    private val words = TextFieldState()
    private var found by mutableStateOf<List<Venue>?>(emptyList())
    private var busy by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Add a place", { if (post.spot != null) Button("Remove", Modifier.padding(end = 8.dp), Kind.LINE, small = true) { post.spot = null; app.back() } }, close = true) {
        val focus = remember { FocusRequester() }
        val keys = LocalFocusManager.current
        LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
        LaunchedEffect(live) {
            snapshotFlow { words.text.trim().toString().take(80) }.collectLatest { text ->
                if (text.isEmpty()) { found = emptyList(); busy = false; return@collectLatest }
                delay(400)
                busy = true
                found = post.places(text)
                busy = false
            }
        }
        SearchField(words, "Search places", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), focus)
        val rows = found
        LazyColumn(Modifier.weight(1f)) {
            if (busy) item { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Ring(size = 20.dp); Label(if (post.waiting) post.excuse else "Searching", Modifier.padding(start = 12.dp), 14, colors.quiet) } }
            else if (rows == null) item { Blank("Couldn’t search", "Check your connection, then type again.", small = true) }
            else if (rows.isEmpty() && words.text.isNotBlank()) item { Blank("No place found", "Try another name.", small = true) }
            else if (rows.isEmpty()) item { post.spot?.let { ItemRow(it.name, sub = it.note, lead = { Pin() }) { Icon(Icons.Check, colors.action, label = "Chosen") } } }
            items(rows.orEmpty(), { it.id }) { one ->
                ItemRow(one.name, moving(Modifier).clickable(role = Role.Button) { keys.clearFocus(); post.spot = one; app.back() }, one.note, lead = { Pin() })
            }
        }
    }

    @Composable
    private fun Pin() = Box(Modifier.size(40.dp).clip(Control).background(colors.track), Alignment.Center) { Icon(Icons.Location, colors.quiet, size = 20.dp) }
}

/** A picture and the words that stand for it. */
class Described(val text: TextFieldState, val ratio: Float, val picture: @Composable (Modifier) -> Unit)

/** Words for people who don't see the photos. */
@Stable
class AltScreen(private val app: App, private val photos: List<Described>) : Screen {
    override val key = "alt"
    override val place = null
    override val bare = true

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Alt text", { Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Note("Describe the picture for people who can’t see it. If you leave this empty, Instagram writes one.")
            photos.forEachIndexed { index, photo ->
                photo.picture(Modifier.padding(horizontal = 16.dp).heightIn(max = 340.dp).aspectRatio(photo.ratio))
                Field(photo.text, if (photos.size == 1) "Description" else "Description of picture ${index + 1}", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 24.dp), "What is in the picture?", most = 1_000, lines = 6)
            }
        }
    }
}
