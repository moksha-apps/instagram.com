package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private const val MATES = 5
private const val TAGS = 20
private const val LISTED = "On your list"

/** The people Instagram finds for a name while it is typed. */
@Stable
class Finding {
    var rows by mutableStateOf<List<Author>>(emptyList())
    var failed by mutableStateOf(false)
    var waiting by mutableStateOf(false)
    var asked by mutableStateOf("")
    /** Goes up when the reader wants the same search once more. */
    var tries by mutableIntStateOf(0)
}

@Composable
fun rememberPeople(live: Live, direct: Boolean = false, words: () -> String): Finding {
    val found = remember(live, direct) { Finding() }
    val prefix = if (direct) "recipients" else "search"
    val place = if (direct) Site.writing else Site.typing
    val command = if (direct) "findPeople" else "search"
    val now by rememberUpdatedState(words)
    LaunchedEffect(live, found.tries) {
        snapshotFlow { now().trim().trimStart('@').take(100) }.collectLatest { text ->
            found.failed = false
            if (text.isEmpty()) { found.rows = emptyList(); found.asked = ""; found.waiting = false; return@collectLatest }
            found.waiting = true
            delay(300)
            val before = found.asked
            val list = live.feeds.follow("$prefix:$text")
            if (!list.known) {
                val came = live.web.at(place) { live.actions.view(command, "more $prefix:$text", JSONObject().put("query", text)) } == true
                if (came) withTimeoutOrNull(2_000) { snapshotFlow { list.known || list.problem.isNotEmpty() }.first { it } }
                found.failed = !list.known
            }
            // Publish the query with its own rows. Never label old matches with the next query.
            found.asked = text
            found.rows = list.rows.mapNotNull { it.person }.distinctBy { it.id }
            found.waiting = false
            if (before.isNotEmpty() && before != text) live.feeds.forget("$prefix:$before")
        }
    }
    return found
}

/** A person who can be chosen. */
@Composable
private fun PersonLine(who: Author, modifier: Modifier, sub: String = who.name, end: @Composable RowScope.() -> Unit = {}) =
    ItemRow(who.handle, modifier, sub, verified = who.verified, subLines = 1, lead = { Avatar(who.avatar, 44.dp) }, end = end)

@Composable
private fun Nobody(found: Finding) = when {
    found.failed -> Blank("Couldn’t search for “${found.asked}”", "Check the connection, then try again.", action = AGAIN, small = true) { found.tries++ }
    found.waiting && found.rows.isEmpty() -> Lines(count = 4, face = 44.dp)
    found.asked.isNotEmpty() && found.rows.isEmpty() -> Blank("Nobody found", "Try another name.", small = true)
    else -> Unit
}

/** The first [most] of them, on a page or a sheet that scrolls by itself. */
@Composable
fun People(found: Finding, most: Int, choose: (Author) -> Unit) = Column(Modifier.fillMaxWidth()) {
    for (who in found.rows.take(most)) key(who.id) { PersonLine(who, Modifier.alpha(if (found.waiting) .5f else 1f).clickable(!found.waiting, role = Role.Button) { choose(who) }) }
    Nobody(found)
}

/** Looks for people and keeps those who are [chosen] in sight while nothing is typed. */
@Composable
private fun ColumnScope.Choosing(live: Live, words: TextFieldState, chosen: List<Author>, held: List<Author>, said: (Author) -> String, toggle: (Author) -> Unit) {
    Begin(words)
    SearchField(words, "Search people", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
    val found = rememberPeople(live) { words.text.toString() }
    val rows = if (found.asked.isEmpty()) (held + chosen).distinctBy { it.id } else found.rows
    LazyColumn(Modifier.weight(1f)) {
        items(rows, { it.id }) { who ->
            val kept = held.any { it.id == who.id }
            val on = kept || chosen.any { it.id == who.id }
            val ready = on || found.asked.isEmpty() || !found.waiting
            PersonLine(who, moving(Modifier).alpha(if (ready) 1f else .5f).selectable(on, !kept && ready, Role.Checkbox) { toggle(who) }, if (kept) "Already on the post" else if (on) said(who) else who.name) { Chosen(on) }
        }
        item { Nobody(found) }
    }
}

/** Others who could have the post on their own page too. [held] are on it already, and [asked] were invited before. */
@Stable
class MatesScreen(private val app: App, private val mates: SnapshotStateList<Author>, private val held: List<Author> = emptyList(), private val asked: List<Author> = emptyList(), override val direct: Boolean = false) : Screen {
    override val key = "mates"
    override val place = Site.typing
    override val bare = true
    private val words = TextFieldState()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Collaborators", { Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }, close = true) {
        Note("You invite them on Instagram. If they accept, the post shows on both profiles. Up to $MATES.")
        Choosing(live, words, mates, held, { who -> if (asked.any { it.id == who.id }) "Invited" else LISTED }) { who -> when {
            mates.removeAll { it.id == who.id } -> Unit
            who.id == live.account.self?.id -> app.warn("This is your own post already")
            mates.size + held.size >= MATES -> app.warn("You can invite $MATES people")
            else -> mates.add(who)
        } }
    }
}

/** Who is in a reel. It has no point on a picture for them, so this is only a list. */
@Stable
class NamesScreen(private val app: App, private val people: SnapshotStateList<Face>, override val direct: Boolean) : Screen {
    override val key = "names"
    override val place = Site.typing
    override val bare = true
    private val words = TextFieldState()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Tag people", { Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }, close = true) {
        Note("You tag them in Instagram’s app. Your list goes with you. Up to $TAGS people.")
        Choosing(live, words, people.map { it.who }, emptyList(), { LISTED }) { who -> when {
            people.removeAll { it.who.id == who.id } -> Unit
            people.size >= TAGS -> app.warn("You can tag $TAGS people in one reel")
            else -> people.add(Face(who, .5f, .5f))
        } }
    }
}

/** Names on the photos. A tap on the photo asks who is there. */
@Stable
class TagScreen(private val app: App, private val draft: Draft) : Screen {
    override val key = "tags"
    override val direct = draft.private
    override val place = Site.typing
    override val bare = true
    private var item by mutableStateOf(draft.items.first { !it.film })

    private fun ask(live: Live, at: Offset) {
        if (draft.items.sumOf { it.people.size } >= TAGS) return app.warn("You can tag $TAGS people in one post")
        val photo = item
        val id = "tag:${photo.key}"
        val words = app.words(id)
        val visit = Any()
        app.show {
            Begin(words, visit = visit)
            SheetTitle("Who is this?")
            SearchField(words, "Search people", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
            Box(Modifier.heightIn(min = 240.dp)) { People(rememberPeople(live) { words.text.toString() }, 8) { who ->
                photo.people.removeAll { it.who.id == who.id }
                photo.people.add(Face(who, at.x, at.y))
                app.hide()
            } }
        }
        app.keeps(id)
    }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Tag people", { Button("Done", Modifier.padding(end = 8.dp), small = true) { app.back() } }, close = true) {
        Sharp(app, item)
        val photos = draft.items.filter { !it.film }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().aspectRatio(draft.ratio).pointerInput(item) { detectTapGestures { ask(live, Offset(it.x / size.width, it.y / size.height)) } }
                .semantics { contentDescription = "Photo. Tap where someone is."; onClick("Tag someone in the middle") { ask(live, Offset(.5f, .5f)); true } }) {
                Spacer(Modifier.fillMaxSize().drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.still ?: item.thumb, item, draft.ratio, size.width, 0) } })
                for (one in item.people) key(one.who.id) {
                    Box(Modifier.align(BiasAlignment(one.x * 2 - 1, one.y * 2 - 1)).heightIn(min = 44.dp).clickable(onClickLabel = "Remove") { item.people.remove(one) }.padding(2.dp), Alignment.Center) {
                        Row(Modifier.clip(Control).background(Plate).padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            Label(one.who.handle, size = 13.5f, color = OnPlate, weight = FontWeight.Bold, lines = 1)
                            Icon(Icons.Close, OnPlate, size = 13.dp)
                        }
                    }
                }
            }
            if (photos.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
                photos.forEachIndexed { index, one -> Spacer(Modifier.size(56.dp).clip(Control).then(if (one === item) Modifier.border(2.dp, colors.action, Control) else Modifier)
                    .selectable(one === item, role = Role.Tab) { item = one }.semantics { contentDescription = "Picture ${index + 1}" }.drawBehind { drawIntoCanvas { one.small(it.nativeCanvas, 1f, size.width) } }) }
            }
            Note("Tap the picture where someone is. You tag them in Instagram’s app, and your list says where. Up to $TAGS people.")
        }
    }
}
