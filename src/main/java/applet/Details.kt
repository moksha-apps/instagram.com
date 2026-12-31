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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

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
                Choices(app)
                Eyebrow("Next", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp))
                ItemRow("Share in Instagram’s app", sub = "Your ${if (draft.reel) "reel" else "post"} opens there with your edits. The caption is copied, ready to paste.", subLines = 3, lead = { Icon(Icons.Share, colors.quiet, size = 22.dp) })
                live.account.self?.let { ItemRow("Check the account", sub = "Share it as ${it.handle}. Instagram’s app can be signed in as someone else.", subLines = 3, lead = { Icon(Icons.Person, colors.quiet, size = 22.dp) }) }
                Note("A copy stays in Drafts until you say it was shared.")
            }
        }
    }

    /** Prepared here and set there. Nothing on this page says that Instagram has any of it. */
    @Composable
    private fun ColumnScope.Choices(app: App) {
        val photos = draft.items.filter { !it.film }
        val tagged = draft.items.sumOf { it.people.size }
        fun go(page: () -> Screen) { if (!storing) app.open(page()) }
        Eyebrow("To set on Instagram", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp))
        if (draft.reel) Step("Tag people", if (tagged == 0) "" else "$tagged", Icons.Person) { go { NamesScreen(app, draft.items[0].people, draft.private) } }
        else if (photos.isNotEmpty()) Step("Tag people", if (tagged == 0) "" else "$tagged", Icons.Person) { go { TagScreen(app, draft) } }
        Step("Add a place", draft.place?.name.orEmpty(), Icons.Location) { go { SpotScreen(app, draft.place, draft.private) { draft.place = it } } }
        if (draft.reel) Step("Rename audio", draft.title.ifEmpty { "Original audio" }, Icons.Music) { if (!storing) app.named("Rename audio", "Note it", draft.title, "You set this name on Instagram.") { draft.title = it } }
        else Step("Add music", draft.music, Icons.Music) { if (!storing) app.show { MusicSheet(app, draft) } }
        Step("Invite collaborators", draft.mates.joinToString { it.handle }, Icons.PersonAdd) { go { MatesScreen(app, draft.mates, direct = draft.private) } }
        if (photos.isNotEmpty()) Step("Alt text", photos.count { it.alt.text.isNotBlank() }.let { if (it == 0) "" else if (photos.size == 1) "Written" else "$it of ${photos.size}" }, Icons.Access) {
            go { AltScreen(app, photos.map { item -> Described(item.alt, draft.ratio) { Small(item, it, draft.ratio) } }, draft.private) }
        }
        Step("Plan a time", draft.at?.let(app::moment).orEmpty(), Icons.Calendar) { if (!storing) app.show { LaterSheet(app, draft.at, if (draft.at == null) null else "No planned time") { draft.at = it } } }
        if (!draft.reel) Step("Audience", if (draft.near) "Close friends" else "Everyone", Icons.People) { if (!storing) app.show { AudienceSheet(app, draft) } }
        Toggle("AI label", "Say if AI made or changed this", draft.ai, !storing) { draft.ai = it }
        Toggle("Hide like count", "Only you will see the likes and views", draft.quiet, !storing) { draft.quiet = it }
        Toggle("Turn off commenting", "", draft.closed, !storing) { draft.closed = it }
        if (draft.reel) Toggle("Captions", "Instagram writes down what is said", draft.captions, !storing) { draft.captions = it }
        if (draft.reel) {
            Toggle("Also show on your profile grid", "", draft.grid, !storing) { draft.grid = it }
            Toggle("Let others reuse this reel", "", draft.reuse, !storing) { draft.reuse = it }
        }
        Note("Instagram’s app takes your files and the caption. The rest becomes a list to follow there.")
    }
}

/** A song to add there. The ones saved here are offered, and any other goes by its name. */
@Composable
private fun MusicSheet(app: App, draft: Draft) {
    val sounds = app.library.sounds
    fun use(song: String) { draft.music = song; app.hide() }
    SheetTitle("Add music")
    if (draft.music.isNotEmpty()) SheetRow("Remove ${draft.music}", Icons.Close) { use("") }
    SheetRow("Write a song’s name", Icons.Edit) { app.hide(); app.named("Add music", "Note it", draft.music, "You look for it in Instagram’s app.") { draft.music = it } }
    if (!app.store.sound) Unread(app)
    else if (sounds.isEmpty()) Note("Audio you save here shows up in this list.")
    else {
        Eyebrow("Saved", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp))
        for (sound in sounds) {
            val song = listOf(sound.title, sound.artist).filter(String::isNotEmpty).joinToString(", ")
            ChoiceRow(sound.title, draft.music == song, note = sound.artist) { use(song) }
        }
    }
}

@Composable
private fun AudienceSheet(app: App, draft: Draft) {
    SheetTitle("Who can see this")
    ChoiceRow("Everyone", !draft.near) { draft.near = false; app.hide() }
    ChoiceRow("Close friends", draft.near) { draft.near = true; app.hide() }
    app.live?.account?.self?.let { self -> SheetRow("Change close friends", Icons.Star) { app.hide(); app.open(ChosenScreen(self, Tie.CLOSE)) } }
    Note("You choose the audience again on Instagram.")
}

/** Everything of a draft that Instagram's app can't be given. The reader sets it there from this list. */
internal fun Draft.dues(app: App): List<Due> = if (make == Make.STORY) buildList {
    if (near) add(Due("Share it with", "Close friends"))
    if (closed) add(Due("Switch off", "Replies"))
    if (ai) add(Due("Switch on", "AI label"))
} else buildList {
    if (near && !reel) add(Due("Audience", "Close friends"))
    if (music.isNotEmpty() && !reel) add(Due("Add music", music, music))
    if (title.isNotEmpty() && reel) add(Due("Rename audio", title, title))
    items.forEachIndexed { index, item ->
        val which = if (items.size == 1) "" else ", picture ${index + 1}"
        if (item.people.isNotEmpty()) add(Due("Tag people$which", item.people.joinToString("\n") { if (item.film) it.who.handle else "${it.who.handle}, ${it.where}" }))
        item.alt.text.trim().toString().takeIf(String::isNotEmpty)?.let { add(Due("Alt text$which", it, it)) }
    }
    place?.let { add(Due("Add a place", listOf(it.name, it.note).filter(String::isNotBlank).joinToString("\n"), it.name)) }
    if (mates.isNotEmpty()) add(Due("Invite collaborators", mates.joinToString("\n") { it.handle }))
    at?.let { add(Due("Time you planned", app.moment(it) + if (it * 1000 < System.currentTimeMillis()) ". This has passed." else ". Nothing shares it by itself.")) }
    listOfNotNull("AI label".takeIf { ai }, "Hide like count".takeIf { quiet }, "Turn off commenting".takeIf { closed }, "Captions".takeIf { captions }).takeIf { it.isNotEmpty() }?.let { add(Due("Switch on", it.joinToString("\n"))) }
    if (reel) listOfNotNull("Also show on your profile grid".takeIf { !grid }, "Let others reuse this reel".takeIf { !reuse }).takeIf { it.isNotEmpty() }?.let { add(Due("Switch off", it.joinToString("\n"))) }
}

/** Where someone stands on a picture, in words. */
private val Face.where: String get() {
    val down = if (y < .34f) "top" else if (y > .66f) "bottom" else "middle"
    val across = if (x < .34f) "left" else if (x > .66f) "right" else ""
    return if (across.isEmpty()) if (down == "middle") "in the middle" else "$down, in the middle" else if (down == "middle") "$across side" else "$down $across"
}

/** A row that leads to a page of its own, with what is chosen there now. */
@Composable
fun Step(title: String, value: String, glyph: Glyph, action: () -> Unit) {
    // Large text leaves no room for both beside each other.
    val large = LocalDensity.current.fontScale >= 1.5f
    Line(title, Modifier.clickable(role = Role.Button, onClick = action), if (large) value else "", glyph) { if (value.isNotEmpty() && !large) Label(value, Modifier.widthIn(max = 170.dp), 14, colors.quiet, lines = 1) }
}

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
    // Words that were here already may end in a name. Nobody is looked for until something is typed.
    val name by remember(words) { val first = words.text.toString(); derivedStateOf { if (words.text.contentEquals(first)) null else words.mention() } }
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

/** Where it was. The places are the ones Instagram's search finds, and one that it does not find can still be noted. */
@Stable
class SpotScreen(private val app: App, private val now: Venue?, override val direct: Boolean, private val choose: (Venue?) -> Unit) : Screen {
    override val key = "spot"
    override val place = Site.typing
    override val bare = true
    private val words = TextFieldState()
    /** The words that [found] answers. */
    private var asked by mutableStateOf("")
    private var found by mutableStateOf<List<Venue>?>(emptyList())
    private var tries by mutableIntStateOf(0)

    private fun use(one: Venue?) { if (app.visits.top === this) { choose(one); app.back() } }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Add a place", { if (now != null) Button("Remove", Modifier.padding(end = 8.dp), Kind.LINE, small = true) { use(null) } }, close = true) {
        val keys = LocalFocusManager.current
        val text by remember { derivedStateOf { words.text.trim().toString().take(80) } }
        Begin(words)
        LaunchedEffect(live) {
            snapshotFlow { text to tries }.collectLatest { (want) ->
                if (want.isEmpty()) { found = emptyList(); asked = ""; return@collectLatest }
                delay(400)
                val key = "search:$want"
                live.feeds.hold(key, this@SpotScreen)
                try {
                    val came = live.propose(want)
                    found = if (!came) null else live.feeds.follow("search:$want").rows.filter { it.kind == "place" }.map { Venue(it.data.optString("id"), it.data.optString("name"), it.data.optString("note"), want) }.distinctBy { it.id }
                    asked = want
                } finally {
                    live.feeds.release(key, this@SpotScreen)
                }
            }
        }
        SearchField(words, "Search places", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
        val rows = found
        LazyColumn(Modifier.weight(1f)) {
            if (text.isEmpty()) item("now") { now?.let { ItemRow(it.name, sub = it.note, lead = { Pin() }) { Icon(Icons.Check, colors.action, label = "Chosen") } } }
            else {
                if (asked != text) item("busy") { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Ring(size = 20.dp); Label("Searching", Modifier.padding(start = 12.dp), 14, colors.quiet) } }
                else if (rows == null) item("failed") { Blank("Couldn’t search", "Check your connection, then try again.", action = AGAIN, small = true) { tries++ } }
                else if (rows.isEmpty()) item("none") { Blank("No place found", "Note the name, then look for it on Instagram.", small = true) }
                items(rows.orEmpty(), { it.id }) { one ->
                    ItemRow(one.name, moving(Modifier).clickable(role = Role.Button) { keys.clearFocus(); use(one) }, one.note, lead = { Pin() })
                }
                item("own") { ItemRow("Note “$text”", moving(Modifier).clickable(role = Role.Button) { keys.clearFocus(); use(Venue("", text, "", text)) }, "To look for on Instagram", lead = { Box(Modifier.width(40.dp), Alignment.Center) { Icon(Icons.Plus, colors.quiet, size = 20.dp) } }) }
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
class AltScreen(private val app: App, private val photos: List<Described>, override val direct: Boolean = false) : Screen {
    override val key = "alt"
    override val place = null
    override val bare = true

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Alt text", { Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Note("Describe the picture for people who can’t see it. You paste this on Instagram. If you leave it empty, Instagram writes one.")
            photos.forEachIndexed { index, photo ->
                photo.picture(Modifier.padding(horizontal = 16.dp).heightIn(max = 340.dp).aspectRatio(photo.ratio))
                Field(photo.text, if (photos.size == 1) "Description" else "Picture ${index + 1}", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), "What is in the picture?", most = 1_000, lines = 6)
                Button("Copy", Modifier.padding(start = 16.dp, bottom = 24.dp), Kind.LINE, Icons.Copy, photo.text.text.isNotBlank(), small = true) { app.carry(photo.text.text.trim().toString()); app.tell("Copied", glyph = Icons.Check) }
            }
        }
    }
}
