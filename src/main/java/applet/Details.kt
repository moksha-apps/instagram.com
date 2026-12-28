package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

const val WORDS = 2_200
private const val MATES = 5
private const val TAGS = 20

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
        app.visits.stack.removeAll { it is EditScreen }
        app.visits.pop()
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) { if (sending == null) sending = app.outbox.begin(live, draft) }
        val size by remember { derivedStateOf { draft.words.text.trim().length } }
        val failed = sending?.stage == Stage.FAILED
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            TopBar(app, if (draft.reel) "New reel" else "New post") { Button(if (draft.at == null) "Share" else "Schedule", Modifier.padding(end = 8.dp), enabled = size <= WORDS && !failed && sending != null, small = true) { share() } }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Box(Modifier.width(72.dp)) {
                        Thumb(draft.items[0], draft.ratio, 72.dp)
                        if (draft.items.size > 1) Label("${draft.items.size}", Modifier.align(Alignment.TopEnd).padding(4.dp).background(Color.Black.copy(alpha = .6f), CircleShape).padding(horizontal = 7.dp, vertical = 1.dp), 12, Color.White, FontWeight.Bold)
                    }
                    Typing(draft.words, "Write a caption", Modifier.weight(1f).padding(start = 12.dp, top = 4.dp).heightIn(min = 84.dp), lines = 9, top = true)
                }
                Label("A recovery copy stays on this phone until Instagram confirms your upload.", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), 13, colors.quiet)
                // In the line of the count, so the rows below stay where they are when it goes.
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp).heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (sending?.stage == Stage.PREPARING) {
                        Ring(size = 16.dp)
                        Label("Getting ${if (draft.items.size > 1) "the files" else if (draft.reel) "the video" else "the photo"} ready", Modifier.padding(start = 10.dp), 13, colors.quiet)
                    }
                    Spacer(Modifier.weight(1f))
                    Label("${WORDS - size}", Modifier, 13, if (size > WORDS) colors.danger else colors.quiet)
                }
                sending?.takeIf { it.stage == Stage.FAILED }?.let { now ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label(now.problem, Modifier.weight(1f), 15, colors.danger)
                        Button("Try again", kind = Kind.LINE, small = true) { now.start() }
                    }
                }
                Divider()
                val count = draft.items.sumOf { it.people.size }
                if (draft.reel) Step("Tag people", draft.items[0].people.joinToString { it.who.handle }, Icons.Person) { app.open(NamesScreen(app, draft.items[0].people)) }
                else if (draft.items.any { !it.film }) Step("Tag people", if (count == 0) "" else "$count", Icons.Person) { app.open(TagScreen(app, draft)) }
                Step(if (draft.place == null) "Add a location" else "Location", draft.place?.name.orEmpty(), Icons.Location) { app.open(SpotScreen(app, Spot(draft))) }
                Step("Invite others to share it", draft.mates.joinToString { it.handle }, Icons.PersonAdd) { app.open(MatesScreen(app, draft.mates)) }
                if (draft.items.any { !it.film }) Step("Describe the photos", draft.items.count { it.alt.text.isNotBlank() }.let { if (it == 0) "" else "$it of ${draft.items.size}" }, Icons.Eye) { app.open(AltScreen(app, draft.items.filter { !it.film }.map { item -> Described(item.alt) { Thumb(item, draft.ratio, 72.dp) } })) }
                Step("Share later", draft.at?.let(app::moment).orEmpty(), Icons.Clock) { app.open(WhenScreen(app, draft.at, if (draft.at == null) null else "Share it at once") { draft.at = it }) }
                Divider(Modifier.padding(vertical = 8.dp))
                Toggle("Label as made with AI", "Instagram asks for this on realistic pictures or sound made with AI", draft.ai) { draft.ai = it }
                Toggle("Hide like and view counts", "Only you will see them", draft.quiet) { draft.quiet = it }
                Toggle("Turn off commenting", "", draft.closed) { draft.closed = it }
                val upload by live.desk.upload.collectAsState()
                // Comes last, because it is known only once Instagram has the film.
                if (draft.reel && upload.optBoolean("speech")) Toggle("Captions made by Instagram", "It writes down what is said in the reel", draft.captions) { draft.captions = it }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    private inner class Spot(private val draft: Draft) : Placed {
        override var spot by draft::place
        override val waiting get() = sending?.stage == Stage.PREPARING
        override val excuse = "Getting your files ready first"
        override suspend fun places(words: String) = sending?.places(words)
    }
}

/** A row that leads to a page of its own, with what is chosen there now. */
@Composable
fun Step(title: String, value: String, glyph: Glyph, action: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action).heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, colors.strong)
        Label(title, Modifier.padding(start = 16.dp).weight(1f), 16, colors.text)
        if (value.isNotEmpty()) Label(value, Modifier.widthIn(max = 184.dp).padding(start = 12.dp), 15, colors.action, FontWeight.Medium, 1)
        Icon(Icons.Right, colors.quiet, Modifier.padding(start = 8.dp), 18.dp)
    }

@Composable
private fun Thumb(item: Item, ratio: Float, wide: Dp, modifier: Modifier = Modifier) =
    Spacer(modifier.size(wide, wide / ratio).clip(RoundedCornerShape(6.dp)).drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.face, item, ratio, size.width, 0) } })

/** Finds people while typing. The row says what a tap on it does. */
@Composable
private fun PeopleSearch(app: App, live: Live, words: TextFieldState, modifier: Modifier = Modifier, end: @Composable (Author) -> Unit = { }, choose: (Author) -> Unit) {
    val focus = remember { FocusRequester() }
    var asked by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
    LaunchedEffect(live) {
        snapshotFlow { words.text.trim().toString().trimStart('@').take(100) }.collectLatest { text ->
            failed = false
            if (text.isEmpty()) { asked = ""; return@collectLatest }
            delay(300)
            val before = asked
            asked = text
            val list = live.feeds.follow("search:$text")
            if (list.known) return@collectLatest
            val came = live.web.at(Site.typing) { live.actions.view("search", "more search:$text", JSONObject().put("query", text)) } == true
            if (came) withTimeoutOrNull(2_000) { while (!list.known) delay(30) }
            failed = !came
            if (before.isNotEmpty() && before != text) live.feeds.forget("search:$before")
        }
    }
    Column(modifier) {
        SearchField(words, "Search people", focus)
        val shown = if (asked.isEmpty()) null else live.feeds.follow("search:$asked")
        var kept by remember { mutableStateOf<List<Entry>>(emptyList()) }
        LaunchedEffect(shown?.rows, shown?.known) { if (shown == null) kept = emptyList() else if (shown.known) kept = shown.rows }
        val rows = (if (shown != null && !shown.known) kept else shown?.rows.orEmpty()).filter { it.person != null }
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows, { it.key }) { row ->
                val who = row.person ?: return@items
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { choose(who) }.heightIn(min = 64.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(who.avatar, 44.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Named(who, size = 16f); if (who.name.isNotEmpty()) Label(who.name, size = 14, color = colors.quiet, lines = 1) }
                    end(who)
                }
            }
            when {
                failed -> item { Blank("Search didn’t answer", "Check the connection, then type again.") }
                shown != null && !shown.known && rows.isEmpty() -> item { Lines(count = 6) }
                shown?.known == true && rows.isEmpty() -> item { Blank("Nobody found", "Try another name.") }
            }
        }
    }
}

@Composable
private fun SearchField(words: TextFieldState, hint: String, focus: FocusRequester) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Search, colors.quiet, Modifier.padding(end = 10.dp), 20.dp)
        Typing(words, hint, Modifier.weight(1f), focus = focus)
    }

@Composable
fun Page(app: App, title: String, end: @Composable RowScope.() -> Unit = {}, close: Boolean = false, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) { TopBar(app, title, close = close, end = end); content() }

/** Others who are asked to put the post on their own page too. [held] are already on it. */
@Stable
class MatesScreen(private val app: App, private val mates: SnapshotStateList<Author>, private val held: List<Author> = emptyList()) : Screen {
    override val key = "mates"
    override val place = Site.typing
    override val bare = true
    private val words = TextFieldState()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Invite others", { if (mates.isNotEmpty()) Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }) {
        Label("When they accept, the post is on their page too. You can invite $MATES people.", Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
        Chosen(mates) { mates.remove(it) }
        PeopleSearch(app, live, words, Modifier.weight(1f), { who -> if ((held + mates).any { it.id == who.id }) Icon(Icons.Check, colors.action, label = "Invited") }) { who ->
            val old = mates.find { it.id == who.id }
            when { old != null -> mates.remove(old); held.any { it.id == who.id } -> Unit; who.id == live.account.self?.id -> app.tell("This is your own post already"); mates.size + held.size >= MATES -> app.tell("You can invite $MATES people"); else -> mates.add(who) }
        }
    }
}

/** Everyone who is chosen, each with a cross. */
@Composable
private fun Chosen(people: List<Author>, remove: (Author) -> Unit) {
    if (people.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        for (who in people) Row(Modifier.padding(top = 8.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).clickable(onClickLabel = "Remove") { remove(who) }.padding(start = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(who.avatar, 28.dp); Label(who.handle, Modifier.padding(horizontal = 8.dp), 15, colors.strong, FontWeight.Medium); Icon(Icons.Close, colors.quiet, size = 14.dp)
        }
    }
}

/** Who is in a reel. It has no point on a picture for them, so this is only a list. */
@Stable
private class NamesScreen(private val app: App, private val people: SnapshotStateList<Face>) : Screen {
    override val key = "names"
    override val place = Site.typing
    override val bare = true
    private val words = TextFieldState()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Tag people", { if (people.isNotEmpty()) Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }) {
        Label("Their names are listed on the reel, and they hear about it.", Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
        Chosen(people.map { it.who }) { who -> people.removeAll { it.who.id == who.id } }
        PeopleSearch(app, live, words, Modifier.weight(1f), { who -> if (people.any { it.who.id == who.id }) Icon(Icons.Check, colors.action, label = "Tagged") }) { who ->
            when { people.removeAll { it.who.id == who.id } -> Unit; people.size >= TAGS -> app.tell("You can tag $TAGS people in one reel"); else -> people.add(Face(who, .5f, .5f)) }
        }
    }
}

/** Names on the photos. A tap on the photo asks who is there. */
@Stable
class TagScreen(private val app: App, private val draft: Draft) : Screen {
    override val key = "tags"
    override val place = Site.typing
    override val bare = true
    private var item by mutableStateOf(draft.items.first { !it.film })
    private var spot by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    private var words = TextFieldState()

    override fun back(): Boolean = (spot != null).also { spot = null }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Tag people", { Button("Done", Modifier.padding(end = 8.dp), small = true) { spot = null; app.back() } }) {
        val at = spot
        if (at != null) {
            PeopleSearch(app, live, words, Modifier.weight(1f)) { who ->
                item.people.removeAll { it.who.id == who.id }
                item.people.add(Face(who, at.x, at.y))
                spot = null
            }
            return@Page
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Alignment.Center) {
            val wide = minOf(maxWidth, maxHeight * draft.ratio)
            Box(Modifier.size(wide, wide / draft.ratio).pointerInput(item) { detectTapGestures {
                if (draft.items.sumOf { one -> one.people.size } >= TAGS) app.tell("You can tag $TAGS people in one post")
                else { words = TextFieldState(); spot = androidx.compose.ui.geometry.Offset(it.x / size.width, it.y / size.height) }
            } }.semantics { contentDescription = "Photo. Tap where someone is."; onClick("Tag someone in the middle") { spot = androidx.compose.ui.geometry.Offset(.5f, .5f); true } }) {
                Spacer(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)).drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.still ?: item.thumb, item, draft.ratio, size.width, 0) } })
                for (one in item.people) Row(Modifier.align(BiasAlignment(one.x * 2 - 1, one.y * 2 - 1)).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = .75f)).clickable(onClickLabel = "Remove") { item.people.remove(one) }.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(one.who.handle, size = 14, color = Color.White, weight = FontWeight.Medium, lines = 1)
                    Icon(Icons.Close, Color.White, Modifier.padding(start = 6.dp), 12.dp)
                }
            }
            LaunchedEffect(item) {
                try { item.still = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { try { photo(app.context.contentResolver, item.uri, 1_080).first } catch (_: Exception) { null } }; kotlinx.coroutines.awaitCancellation() }
                finally { item.still = null }
            }
        }
        Label(if (item.people.isEmpty()) "Tap the photo where someone is." else "Tap a name to take it off.", Modifier.align(Alignment.CenterHorizontally), 14, colors.quiet)
        val photos = draft.items.filter { !it.film }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            if (photos.size > 1) for (one in photos) Thumb(one, 1f, 56.dp, Modifier.then(if (one === item) Modifier.border(3.dp, colors.action, RoundedCornerShape(6.dp)) else Modifier).clickable { item = one })
        }
    }
}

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
    override fun Draw(app: App, live: Live) = Page(app, if (post.spot == null) "Add a location" else "Location", { if (post.spot != null) Button("Remove", Modifier.padding(end = 8.dp), kind = Kind.LINE, small = true) { post.spot = null; app.back() } }) {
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
        SearchField(words, "Search places", focus)
        val rows = found
        LazyColumn(Modifier.weight(1f)) {
            if (busy) item { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Ring(size = 20.dp); Label(if (post.waiting) post.excuse else "Searching", Modifier.padding(start = 12.dp), 15, colors.quiet) } }
            else if (rows == null) item { Blank("Search didn’t answer", "Check the connection, then type again.") }
            else if (rows.isEmpty() && words.text.isNotBlank()) item { Blank("No place found", "Try another name.") }
            items(rows.orEmpty(), { it.id }) { one ->
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { keys.clearFocus(); post.spot = one; app.back() }.heightIn(min = 60.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Location, colors.quiet)
                    Column(Modifier.padding(start = 16.dp)) { Label(one.name, size = 16, color = colors.strong, lines = 1); if (one.note.isNotEmpty()) Label(one.note, size = 13, color = colors.quiet, lines = 1) }
                }
            }
        }
    }
}

class Described(val text: TextFieldState, val picture: @Composable () -> Unit)

/** Words for people who don't see the photos. */
@Stable
class AltScreen(private val app: App, private val photos: List<Described>) : Screen {
    override val key = "alt"
    override val place = null
    override val bare = true

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Describe the photos", { Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Label("These words are read aloud to people who can’t see the photos. Leave one empty and Instagram describes it by itself.", Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
            for (photo in photos) Row(Modifier.fillMaxWidth().padding(16.dp)) {
                photo.picture()
                Box(Modifier.weight(1f).padding(start = 12.dp).heightIn(min = 72.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).padding(12.dp)) { Typing(photo.text, "What is in the photo?", Modifier.fillMaxWidth(), lines = 5) }
            }
        }
    }
}
