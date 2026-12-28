package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

const val COLLECT = "Add to a collection"
/** The longest name Instagram takes. */
private const val NAME = 300
private const val SHELVES = "shelves"

/** A collection of saved posts, as its card shows it. */
@Immutable
data class Folder(val id: String, val name: String, val count: Int, val covers: List<String>) {
    fun entry() = Entry(id, "shelf", null, null, JSONObject().put("id", id).put("name", name).put("count", count).put("covers", JSONArray(covers)))
}

private val Entry.folder get() = Folder(data.optString("id"), data.optString("name"), data.optInt("count"), data.optJSONArray("covers").strings())

fun App.shelves() { live?.account?.self?.let { open(ShelvesScreen(it.handle)) } }
private fun App.shelf(folder: Folder) { live?.account?.self?.let { open(ShelfScreen(it.handle, folder)) } }

/** Saves [post], or takes it out of everything saved. */
fun App.save(post: Post, from: Place) {
    val live = live ?: return
    val saved = live.feeds.mark(post).saved
    val go = { live.actions.save(post, !saved, from) { if (saved && it == Outcome.DONE) live.feeds.shelved(post.id).forEach { list -> live.feeds.unshelve(list, post) } } }
    if (saved && live.feeds.shelved(post.id).isNotEmpty()) ask("Remove from saved?", "It leaves your collections too.", "Remove", go) else go()
}

private fun Feeds.unshelve(list: Listing, post: Post) {
    list.rows = list.rows.filter { it.post?.id != post.id }
    card(list.key.substringAfter(':')) { copy(count = (count - 1).coerceAtLeast(0), covers = covers - covers.filter { fileOf(it) == post.file }.toSet()) }
}

/** Changes a collection's card at once. The website shows its own old list until its page is loaded again. */
private fun Feeds.card(id: String, change: Folder.() -> Folder) {
    val listing = follow(SHELVES)
    listing.rows = listing.rows.map { if (it.key == id) it.folder.change().entry() else it }
}

fun fileOf(url: String) = url.substringBefore('?').substringAfterLast('/')
private val Post.file get() = fileOf(cover?.pics?.firstOrNull()?.url.orEmpty())
private val Post.small get() = cover?.url(320).orEmpty()

/** Makes changes on a page of [what] that only the second page has. */
abstract class Changer(protected val live: Live, private val what: String) {
    protected val composer = Composer(live)
    protected suspend fun <T> on(place: Place, anew: Boolean = false, work: suspend () -> T): T = live.desk.use(place, keep = true, anew = anew, work = work) ?: throw Stop("Couldn’t reach $what")

    protected suspend fun answer(turn: String, wait: Long, good: (JSONObject) -> Boolean) = withTimeoutOrNull(wait) {
        live.desk.upload.map { it.optJSONObject("shelf") }.first { it != null && it.optString("turn") == turn && good(it) }
    }

    /** Sends one change once. The page may move before its command can end, so only Instagram's answer counts. */
    protected suspend fun finish(command: String, did: String, args: JSONObject = JSONObject(), good: (JSONObject) -> Boolean = { true }): JSONObject {
        if (!live.desk.prove(40_000)) throw Stop("Couldn’t reach your account")
        val turn = UUID.randomUUID().toString()
        if (live.actions.submit(command, "desk", args.put("turn", turn), DESK) == Outcome.FAILED) throw Stop("That didn’t go through")
        val found = answer(turn, 20_000) { it.optString("did") == "failed" || it.optString("did") == did && good(it) } ?: throw Stop("Instagram didn’t confirm it")
        if (found.optString("did") == "failed") throw Stop("Instagram refused it")
        return found
    }
}

/** Changes the reader's collections, on the second page. Each part ends with Instagram's own answer, or throws a [Stop]. */
private class Shelver(live: Live, private val handle: String) : Changer(live, "your collections") {
    /** Ticks [posts] in the list of everything saved, going down it as far as needed. Returns how many were not found. */
    private suspend fun tick(posts: List<Post>): Int {
        var left = posts.size
        var tiles = 0
        var still = 0
        while (left > 0 && still < 2) {
            val turn = UUID.randomUUID().toString()
            if (!composer.step("shelfTick", JSONObject().put("turn", turn).put("files", JSONArray(posts.map { it.file })))) throw Stop("Couldn’t choose the posts")
            val now = answer(turn, 5_000) { true } ?: throw Stop("Couldn’t choose the posts")
            if (now.optInt("left") == left && now.optInt("tiles") == tiles) still++ else still = 0
            left = now.optInt("left")
            tiles = now.optInt("tiles")
        }
        return left
    }

    /** Puts saved [posts] into a collection. [anew] is for posts saved a moment ago, which the page does not list yet. */
    suspend fun add(id: String, posts: List<Post>, anew: Boolean = false) = on(Site.shelf(handle, id), anew) {
        if (!composer.step("shelfPick")) throw Stop("Couldn’t open your saved posts")
        val added = posts.size - tick(posts)
        if (added == 0) throw Stop("Couldn’t find it among your saved posts")
        finish("shelfDone", "add") { it.optInt("added") >= added }
        val known = live.feeds.follow("shelf:$id")
        if (known.known) known.rows = posts.map { Entry(it.id, "post", it, null, JSONObject()) }.let { fresh -> fresh + known.rows.filter { old -> fresh.none { it.key == old.key } } }
        live.feeds.card(id) { copy(count = count + added, covers = (posts.map { it.small } + covers).take(4)) }
        if (added < posts.size) throw Stop("Added $added of ${posts.size}. The others weren’t found among your saved posts.")
    }

    suspend fun make(name: String, posts: List<Post>, anew: Boolean = false): Folder = on(Site.shelves(handle), anew) {
        if (!composer.step("shelfNew", JSONObject().put("name", name))) throw Stop("Couldn’t name the collection")
        val count = posts.size - tick(posts)
        live.desk.moves()
        val made = Folder(finish("shelfDone", "new").optString("id"), name, count, posts.take(4).map { it.small })
        live.feeds.follow(SHELVES).let { if (it.known) it.rows = listOf(made.entry()) + it.rows.filter { row -> row.key != made.id } }
        made
    }

    suspend fun rename(id: String, wanted: String) = on(Site.shelf(handle, id)) {
        live.desk.moves()
        finish("shelfRename", "rename", JSONObject().put("name", wanted))
        live.feeds.card(id) { copy(name = wanted) }
    }

    suspend fun remove(id: String) = on(Site.shelf(handle, id)) {
        live.desk.moves()
        finish("shelfDelete", "delete")
        live.feeds.erase(id)
    }
}

/** Brings the second page to a list it has not read yet. */
@Composable
fun Fetch(live: Live, listing: Listing, place: Place) = LaunchedEffect(live, listing, listing.known) {
    if (listing.known) return@LaunchedEffect
    val open = live.desk.use(place, keep = true) { withTimeoutOrNull(30_000) { snapshotFlow { listing.known }.first { it } }; true }
    if (open == null) listing.problem = "failed"
}

/** The way from everything saved to the collections. */
@Composable
fun ShelvesRow(app: App) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { app.shelves() }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Album, colors.strong)
    Label("Collections", Modifier.weight(1f).padding(horizontal = 16.dp), 16, colors.strong, FontWeight.Medium)
    Icon(Icons.Right, colors.quiet, size = 18.dp)
}

/** Up to four pictures of what is in a collection. */
@Composable
private fun Covers(folder: Folder, side: Dp, modifier: Modifier = Modifier) = Box(modifier.size(side).clip(RoundedCornerShape(12.dp)).background(colors.field), Alignment.Center) {
    val width = with(LocalDensity.current) { side.roundToPx() }
    val covers = folder.covers
    when {
        covers.isEmpty() -> Icon(Icons.Bookmark, colors.quiet, size = side / 4)
        covers.size < 4 -> Picture(covers[0], width, Modifier.fillMaxSize())
        else -> Column(Modifier.fillMaxSize(), Arrangement.spacedBy(2.dp)) {
            for (row in covers.chunked(2)) Row(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { for (one in row) Picture(one, width / 2, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

private fun size(count: Int) = if (count == 1) "1 post" else "$count posts"

internal fun matchesCollection(name: String, query: String) = name.contains(query.trim(), ignoreCase = true)

/** All the reader's collections. */
@Stable
class ShelvesScreen(private val handle: String) : Screen {
    override val key = SHELVES
    override val place = Site.shelves(handle)
    private val scroll = LazyGridState()
    private val query = TextFieldState()

    override suspend fun top(app: App) = scroll.animateScrollToItem(0)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(SHELVES)
        Fetch(live, listing, place)
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val side = (LocalConfiguration.current.screenWidthDp.dp - 48.dp) / 2
        val make = { app.open(ChooseScreen(app, handle, null)) }
        val term = query.text.toString().trim()
        val rows = remember(listing.rows, term) {
            if (term.isEmpty()) listing.rows else listing.rows.filter { matchesCollection(it.data.optString("name"), term) }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            TopBar(app, "Collections") { Tap(Icons.Plus, "New collection", action = make) }
            Step("Saved audio", "", Icons.Music) { app.open(SavedAudioScreen()) }
            if (listing.rows.isNotEmpty() || query.text.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Search, colors.quiet)
                    Typing(query, "Search collection names", Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 8.dp))
                    if (query.text.isNotEmpty()) Tap(Icons.Close, "Clear search") { query.clearText() }
                }
            }
            Pulled(pull, 0.dp) {
                Stated(live, listing, place, Modifier, "No collections yet" to "Put saved posts together under a name. Only you can see them.", { Bones(side) }, "New collection", make) {
                    Ahead(live, listing, place) { term.isEmpty() && listing.rows.size - scroll.firstVisibleItemIndex < 12 }
                    val grid = if (term.isEmpty()) scroll else remember(term) { LazyGridState() }
                    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), grid, PaddingValues(16.dp, 8.dp, 16.dp, bottom + 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (rows.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                            Blank(if (listing.more) "No matches loaded" else "No matching collections", action = "Clear search") { query.clearText() }
                        }
                        items(rows, { it.key }) { row ->
                            val folder = remember(row) { row.folder }
                            Column(Modifier.animateItem().clickable(role = Role.Button) { app.shelf(folder) }.semantics(mergeDescendants = true) { }) {
                                Covers(folder, side)
                                Label(folder.name, Modifier.padding(top = 8.dp), 16, colors.strong, FontWeight.SemiBold, 1)
                                Label(size(folder.count), size = 13, color = colors.quiet)
                            }
                        }
                        if (listing.more || listing.problem.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                            when {
                                listing.loading -> Box(Modifier.fillMaxWidth(), Alignment.Center) { Ring() }
                                listing.problem.isNotEmpty() -> Blank("Couldn’t load more collections", problem(listing), action = "Try again") { live.actions.more(listing, place) }
                                term.isNotEmpty() -> SheetRow("Load more collections", Icons.Down) { live.actions.more(listing, place) }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Bones(side: Dp) = Placeholders(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { fill ->
        repeat(3) {
            Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
                repeat(2) { Column { Spacer(Modifier.size(side).background(fill, RoundedCornerShape(12.dp))); Spacer(Modifier.padding(top = 10.dp).size(96.dp, 14.dp).background(fill, CircleShape)) } }
            }
        }
    }
}

/** What is in one collection. */
@Stable
class ShelfScreen(private val handle: String, private val folder: Folder) : Screen {
    override val key = "shelf:${folder.id}"
    override val place = Site.shelf(handle, folder.id)
    private val scroll = LazyListState()

    override suspend fun top(app: App) = glide(scroll)
    override fun close(live: Live) = live.feeds.forget(key)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(key)
        val now = live.feeds.follow(SHELVES).rows.find { it.key == folder.id }?.folder ?: folder
        Fetch(live, listing, place)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val add = { app.open(ChooseScreen(app, handle, now)) }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                Stated(live, listing, place, Modifier.padding(top = top), "Nothing in here yet" to "Add posts you have saved.", { Tiles(ratio = .8f) }, "Add from saved", add) {
                    Mosaic(app, live, listing, scroll, place, PaddingValues(top = top, bottom = bottom), now.name, .8f)
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) {
                TopBar(app, now.name) {
                    Tap(Icons.Dots, "Collection options") {
                        app.show {
                            SheetRow("Add from saved", Icons.Plus) { app.hide(); add() }
                            SheetRow("Rename", Icons.Edit) { app.hide(); app.open(RenameScreen(app, handle, now)) }
                            SheetRow("Delete", Icons.Trash, colors.danger) { app.ask("Delete “${now.name.take(60)}”?", "The posts in it stay saved.", "Delete") { delete(app, live, now) } }
                        }
                    }
                }
            }
        }
    }

    private fun delete(app: App, live: Live, now: Folder) {
        app.tell("Deleting…")
        live.actions.scope.launch {
            try { Shelver(live, handle).remove(now.id) } catch (stop: Stop) { return@launch app.tell("Not deleted. ${stop.message}", "Try again") { delete(app, live, now) } }
            if (app.visits.top === this@ShelfScreen) app.back()
            app.tell("Deleted", glyph = Icons.Check)
        }
    }
}

/** One change that is written on its own page. The page stays while Instagram works on it, and it goes on when the reader leaves. */
@Stable
abstract class Shelving(protected val app: App) : Screen {
    final override val bare = true
    protected var busy by mutableStateOf(false)
        private set
    private var problem by mutableStateOf("")

    protected fun send(live: Live, done: String, action: String? = null, open: () -> Unit = {}, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = ""
        live.actions.scope.launch {
            try {
                work()
                if (app.visits.top === this@Shelving) app.visits.pop()
                app.tell(done, action, Icons.Check, open)
            } catch (stop: Stop) {
                problem = stop.message.orEmpty()
                if (app.visits.top !== this@Shelving) app.tell(problem, "Open") { app.open(this@Shelving) }
            } finally { busy = false }
        }
    }

    @Composable
    protected fun Send(text: String, enabled: Boolean, run: () -> Unit) =
        if (busy) Ring(Modifier.padding(end = 24.dp), 22.dp) else Pill(text, Modifier.padding(end = 8.dp), enabled = enabled, action = run)

    @Composable
    protected fun Problem() { if (problem.isNotEmpty()) Label(problem, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 15, colors.danger) }

    @Composable
    protected fun Name(name: TextFieldState) {
        val size = name.text.length
        Typing(name, "Name", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), enabled = !busy)
        if (size > NAME - 50) Label("${NAME - size}", Modifier.padding(horizontal = 16.dp), 13, if (size > NAME) colors.danger else colors.quiet)
    }

    protected fun good(name: TextFieldState) = name.text.isNotBlank() && name.text.length <= NAME
}

@Stable
private class RenameScreen(app: App, private val handle: String, private val folder: Folder) : Shelving(app) {
    override val key = "rename:${folder.id}"
    private val name = TextFieldState(folder.name)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Rename", {
        Send("Save", good(name) && name.text.trim().toString() != folder.name) {
            val name = name.text.trim().toString()
            send(live, "Renamed") { Shelver(live, handle).rename(folder.id, name) }
        }
    }) { Name(name); Problem() }
}

/** Chooses among everything saved, for [folder] or for a new one. With [given], the new one starts with that post alone. */
@Stable
private class ChooseScreen(app: App, private val handle: String, private val folder: Folder?, private val given: Post? = null, private val from: Place? = null) : Shelving(app) {
    override val key = if (folder == null) "shelf new" else "shelf add ${folder.id}"
    override val place = if (given == null) Site.profile(handle, "saved") else null
    override val rises = folder == null
    private val name = TextFieldState()
    private val chosen = mutableStateListOf<Post>().apply { given?.let(::add) }
    private val scroll = LazyGridState()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, folder?.name ?: "New collection", {
        if (folder == null) Send("Create", good(name)) {
            val name = name.text.trim().toString()
            var made: Folder? = null
            send(live, "Created “${name.take(40)}”", "Open", { made?.let { app.shelf(it) } }) {
                val fresh = given != null && app.keep(live, given, from ?: Site.post(given.code))
                made = Shelver(live, handle).make(name, chosen.toList(), fresh)
            }
        } else Send(if (chosen.isEmpty()) "Add" else "Add ${chosen.size}", chosen.isNotEmpty()) {
            send(live, if (chosen.size == 1) "Added" else "Added ${size(chosen.size)}") { Shelver(live, handle).add(folder.id, chosen.toList()) }
        }
    }) {
        // The second page takes longest to open, so it starts while the reader still chooses.
        LaunchedEffect(live) { live.desk.use(if (folder == null) Site.shelves(handle) else Site.shelf(handle, folder.id), keep = true) { } }
        if (folder == null) Name(name)
        Problem()
        if (given == null) Saved(live)
        else Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Picture(given.small, 220, Modifier.size(72.dp, 90.dp), RoundedCornerShape(6.dp))
            Label("This post is the first in it.", Modifier.padding(start = 16.dp), 15, colors.quiet)
        }
    }

    @Composable
    private fun ColumnScope.Saved(live: Live) {
        val place = place ?: return
        val listing = live.feeds.follow(place.list)
        val held = folder?.let { live.feeds.follow("shelf:${it.id}").rows }.orEmpty()
        val posts = remember(listing.rows, held) { val inside = held.mapTo(HashSet()) { it.key }; listing.rows.mapNotNull { it.post }.filter { it.cover != null && it.id !in inside } }
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() } / 3
        if (folder == null) Label("Choose what goes in it, or add posts later.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet)
        Box(Modifier.weight(1f)) {
            Stated(live, listing, place, Modifier, "Nothing saved yet" to "Tap the bookmark on a post, then add it here.", { Tiles(ratio = .8f) }) {
                Ahead(live, listing, place) { posts.size - scroll.firstVisibleItemIndex < 24 }
                if (posts.isEmpty() && !listing.more) Blank("Everything saved is in here already")
                else LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), scroll, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(posts, { it.id }) { post -> Pick(post, width, post in chosen) { if (!busy) { if (post in chosen) chosen -= post else chosen += post } } }
                }
            }
        }
    }

    @Composable
    private fun Pick(post: Post, width: Int, on: Boolean, press: () -> Unit) =
        Box(Modifier.aspectRatio(.8f).clickable(onClick = press).clearAndSetSemantics { contentDescription = "Post by ${post.author.handle}"; selected = on; role = Role.Checkbox; onClick { press(); true } }) {
            Picture(post.cover?.url(width).orEmpty(), width, Modifier.fillMaxSize())
            if (on) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)))
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).background(if (on) colors.action else Color.Black.copy(alpha = .35f), CircleShape), Alignment.Center) { if (on) Icon(Icons.Check, colors.onAction, size = 16.dp) }
        }
}

/** Saves [post] unless it is already saved. True when it was saved only now. */
private suspend fun App.keep(live: Live, post: Post, from: Place): Boolean {
    if (live.feeds.mark(post).saved) return false
    val done = kotlinx.coroutines.CompletableDeferred<Outcome>()
    live.actions.save(post, true, from) { done.complete(it) }
    if (done.await() != Outcome.DONE) throw Stop("Couldn’t save the post first")
    return true
}

/** Asks which collection a post goes into. */
fun App.collect(post: Post, from: Place) {
    val live = live ?: return
    val handle = live.account.self?.handle ?: return
    show {
        val listing = live.feeds.follow(SHELVES)
        Fetch(live, listing, Site.shelves(handle))
        SheetTitle(COLLECT)
        Line("New collection", "", { Box(Modifier.size(48.dp).background(colors.field, RoundedCornerShape(12.dp)), Alignment.Center) { Icon(Icons.Plus, colors.strong) } }) {
            hide()
            open(ChooseScreen(this@collect, handle, null, post, from))
        }
        for (row in listing.rows) {
            val folder = remember(row) { row.folder }
            Line(folder.name, size(folder.count), { Covers(folder, 48.dp) }) { hide(); put(live, handle, post, folder, from) }
        }
        when {
            listing.problem.isNotEmpty() -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Your collections didn’t load", Modifier.weight(1f), 15, colors.quiet)
                Pill("Try again", quiet = true) { listing.problem = ""; live.actions.scope.launch { if (!live.actions.again(Site.shelves(handle))) listing.problem = "failed" } }
            }
            !listing.known -> Box(Modifier.fillMaxWidth().height(72.dp), Alignment.Center) { Ring() }
        }
    }
}

@Composable
private fun Line(name: String, note: String, face: @Composable () -> Unit, action: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = action).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    face()
    Column(Modifier.padding(start = 16.dp)) {
        Label(name, size = 16, color = colors.strong, weight = FontWeight.Medium, lines = 1)
        if (note.isNotEmpty()) Label(note, size = 13, color = colors.quiet)
    }
}

private fun App.put(live: Live, handle: String, post: Post, folder: Folder, from: Place) {
    tell("Adding to “${folder.name.take(40)}”")
    live.actions.scope.launch {
        try {
            val fresh = keep(live, post, from)
            Shelver(live, handle).add(folder.id, listOf(post), fresh)
            tell("Added to “${folder.name.take(40)}”", "Open") { shelf(folder) }
        } catch (stop: Stop) { tell(stop.message.orEmpty(), "Try again") { put(live, handle, post, folder, from) } }
    }
}
