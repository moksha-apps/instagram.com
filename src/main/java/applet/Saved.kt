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
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** The longest name Instagram takes. */
private const val NAME = 300
internal const val SHELVES = "shelves"

/** A collection of saved posts, as its card shows it. */
@Immutable
data class Folder(val id: String, val name: String, val count: Int, val covers: List<String>) {
    fun entry() = Entry(id, "shelf", null, null, JSONObject().put("id", id).put("name", name).put("count", count).put("covers", JSONArray(covers)))
}

internal val Entry.folder get() = Folder(data.optString("id"), data.optString("name"), data.optInt("count"), data.optJSONArray("covers").strings())

fun App.shelves() { live?.account?.self?.let { open(ShelvesScreen(it.handle)) } }
internal fun App.shelf(folder: Folder) { live?.account?.self?.let { open(ShelfScreen(it.handle, folder)) } }

/** Saves [post], or takes it out of everything saved. */
fun App.save(post: Post) {
    val live = live ?: return
    val mark = live.feeds.mark(post)
    val on = !mark.saved
    if (SAVED in mark.busy) return
    val go: () -> Unit = { live.actions.save(post, on) {
        if (it != Outcome.DONE) return@save
        if (!on) live.feeds.shelved(post.id).forEach { list -> live.feeds.unshelve(list, post) }
        else if (mark.saved) tell("Saved to All posts", "Add to collection") { collect(post) }
    } }
    if (!on && live.feeds.shelved(post.id).isNotEmpty()) ask("Remove from saved?", "It leaves your collections too.", "Remove", run = go) else go()
}

internal fun Feeds.unshelve(list: Listing, post: Post) {
    list.rows = list.rows.filter { it.post?.id != post.id }
    card(list.key.substringAfter(':')) { copy(count = (count - 1).coerceAtLeast(0), covers = covers - covers.filter { fileOf(it) == post.file }.toSet()) }
}

/** Changes a collection's card at once. The website shows its own old list until its page is loaded again. */
internal fun Feeds.card(id: String, change: Folder.() -> Folder) {
    val listing = follow(SHELVES)
    listing.rows = listing.rows.map { if (it.key == id) it.folder.change().entry() else it }
}

fun fileOf(url: String) = url.substringBefore('?').substringAfterLast('/')
internal val Post.file get() = fileOf(cover?.pics?.firstOrNull()?.url.orEmpty())
internal val Post.small get() = cover?.url(320).orEmpty()

/** Up to four pictures of what is in a collection. */
@Composable
internal fun Covers(covers: List<String>, width: Int, modifier: Modifier = Modifier) = Box(modifier.clip(Control).background(colors.field), Alignment.Center) {
    when {
        covers.isEmpty() -> Icon(Icons.Bookmark, colors.quiet)
        covers.size < 4 -> Picture(covers[0], width, Modifier.fillMaxSize())
        else -> Column(Modifier.fillMaxSize(), Arrangement.spacedBy(2.dp)) {
            for (row in covers.take(4).chunked(2)) Row(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { for (one in row) Picture(one, width / 2, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

internal fun size(count: Int) = if (count < 0) "Collection" else if (count == 1) "1 post" else "${"%,d".format(count)} posts"

internal fun matchesCollection(name: String, query: String) = name.contains(query.trim(), ignoreCase = true)

/** Asks for the name of a collection. */
internal fun App.named(title: String, yes: String, old: String = "", detail: String = "", done: (String) -> Unit) {
    val id = "$title:$old"
    val words = words(id, old)
    val visit = Any()
    fun name() = words.text.trim().toString()
    fun good() = name().let { it.isNotEmpty() && it.length <= NAME && it != old }
    ask(title, detail, yes, danger = false, ready = ::good, body = {
        Begin(words, 150, visit)
        Field(words, "Name", hint = "", action = ImeAction.Done) { if (good()) { val name = name(); answered(); done(name) } }
    }) { done(name()) }
    keeps(id)
}

/** Everything saved and all the reader's collections. */
@Stable
class ShelvesScreen(private val handle: String) : Screen {
    override val key = SHELVES
    /** The page underneath shows everything saved, while the second page reads the collections. */
    override val place = Site.profile(handle, "saved")
    private val shelves = Site.shelves(handle)
    private val scroll = LazyGridState()
    private val query = TextFieldState()

    override suspend fun top(app: App) = scroll.animateScrollToItem(0)
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(SHELVES)
        val saved = live.feeds.follow(place.list)
        Fetch(live, listing, shelves)
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, shelves) }
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() } / 2
        val term = query.text.trim().toString()
        val rows = remember(listing.rows, term) { if (term.isEmpty()) listing.rows else listing.rows.filter { matchesCollection(it.data.optString("name"), term) } }
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            TopBar(app, "Saved") { Tap(Icons.Plus, "New collection") { app.named("New collection", "Choose posts") { app.gather(null, it) } } }
            Pulled(pull) {
                val nothing = listing.known && !listing.needsRefresh && saved.known && listing.rows.isEmpty() && saved.rows.isEmpty() && app.library.sounds.isEmpty()
                if (nothing) Blank("Save posts for later", "Tap the bookmark on any post. Only you can see what you save.")
                else if ((!listing.known || listing.needsRefresh) && listing.rows.isEmpty() && listing.problem.isEmpty()) Bones()
                else {
                    Ahead(live, listing, shelves) { term.isEmpty() && listing.rows.size - scroll.firstVisibleItemIndex < 12 }
                    val grid = if (term.isEmpty()) scroll else remember(term) { LazyGridState() }
                    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), grid, PaddingValues(14.dp, 14.dp, 14.dp, bottom + 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        // Few people have so many collections that they need to look for one.
                        if (listing.rows.size > 8 || query.text.isNotEmpty()) whole("search") { SearchField(query, "Search collections", Modifier.fillMaxWidth()) }
                        if (term.isEmpty()) item("all") {
                            val covers = remember(saved.rows) { saved.rows.mapNotNull { it.post?.small?.ifEmpty { null } }.take(4) }
                            Card("All posts", if (!saved.known || saved.more) "Everything you saved" else if (saved.rows.isEmpty()) "Nothing yet" else size(saved.rows.count { it.post != null }), covers, width) { app.open(SavedScreen(handle)) }
                        }
                        if (term.isNotEmpty() && rows.isEmpty()) whole("none") { Blank(if (listing.more) "No matches loaded" else "No matching collections", action = "Clear search") { query.clearText() } }
                        items(rows, { it.key }, contentType = { "collection" }) { row ->
                            val folder = remember(row) { row.folder }
                            Card(folder.name, size(folder.count), folder.covers, width, moving(Modifier)) { app.shelf(folder) }
                        }
                        if (listing.problem.isNotEmpty()) whole("problem") {
                            Blank("Your collections didn’t load", problem(listing), action = AGAIN, small = true) {
                                if (listing.known && !listing.needsRefresh) live.actions.more(listing, shelves) else { listing.problem = ""; live.actions.scope.launch { if (!live.actions.again(shelves)) listing.problem = "failed" } }
                            }
                        } else if (listing.more) whole("more") {
                            if (term.isEmpty() || listing.loading) Box(Modifier.fillMaxWidth(), Alignment.Center) { Ring() }
                            else SheetRow("Load more collections", Icons.Down) { live.actions.more(listing, shelves) }
                        }
                        if (term.isEmpty()) whole("audio") {
                            val sounds = app.library.sounds.size
                            Go("Saved audio", note = if (sounds == 1) "1 sound" else "$sounds sounds", glyph = Icons.Music) { app.open(SavedAudioScreen()) }
                        }
                    }
                }
            }
        }
    }

    private fun androidx.compose.foundation.lazy.grid.LazyGridScope.whole(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }

    @Composable
    private fun Card(name: String, note: String, covers: List<String>, width: Int, modifier: Modifier = Modifier, open: () -> Unit) =
        Column(modifier.clickable(role = Role.Button, onClick = open).semantics(mergeDescendants = true) { }) {
            Covers(covers, width, Modifier.fillMaxWidth().aspectRatio(1.05f))
            Label(name, Modifier.padding(top = 8.dp), 15, colors.strong, FontWeight.Bold, 1)
            Label(note, size = 13, color = colors.quiet, lines = 1)
        }

    @Composable
    private fun Bones() = Placeholders(Modifier.padding(14.dp)) { fill ->
        repeat(3) {
            Row(Modifier.padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) {
                repeat(2) { Column(Modifier.weight(1f)) { Spacer(Modifier.fillMaxWidth().aspectRatio(1.05f).background(fill, Control)); Spacer(Modifier.padding(top = 11.dp).size(96.dp, 12.dp).background(fill, Control)); Spacer(Modifier.padding(top = 9.dp).size(60.dp, 10.dp).background(fill, Control)) } }
            }
        }
    }
}

/** A page of saved posts: all of them, or those in one collection. */
@Stable
abstract class Kept : Screen {
    private val scroll = LazyListState()
    private var part by mutableIntStateOf(0)
    protected var finding by mutableStateOf(false)
    abstract override val place: Place

    override suspend fun top(app: App) = glide(scroll)

    @Composable
    protected fun Posts(app: App, live: Live, listing: Listing, title: String, sub: String, empty: Pair<String, String>, act: String = "", run: () -> Unit = {}, end: @Composable RowScope.() -> Unit) {
        val full = listing.rows.isNotEmpty()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Headed({
            TopBar(app, title, sub, line = !full, end = end)
            if (full) Tabs(listOf("All", "Reels"), part, fit = true) { part = it }
        }) { above ->
            Pulled(pull, above) {
                Stated(live, listing, place, Modifier.padding(above.space()), empty, { Tiles() }, act, run) {
                    Mosaic(app, live, listing, scroll, place, above.space(bottom), title, reelsOnly = part == 1, find = finding)
                }
            }
        }
    }
}

/** Everything the reader saved, in and out of collections. */
@Stable
class SavedScreen(private val handle: String) : Kept() {
    override val place = Site.profile(handle, "saved")
    override val key = "all saved"

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        Posts(app, live, listing, "All posts", "", "Save posts for later" to "Tap the bookmark on any post. Only you can see what you save.") {
            if (listing.rows.isNotEmpty()) {
                Tap(Icons.Search, "Search saved posts") { finding = !finding }
                Word("Select") { app.select(null) }
            }
        }
    }
}

/** What is in one collection. */
@Stable
class ShelfScreen(private val handle: String, private val folder: Folder) : Kept() {
    override val key = "shelf:${folder.id}"
    override val place = Site.shelf(handle, folder.id)

    override fun close(live: Live) = live.feeds.forget(key)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(key)
        val now = live.feeds.follow(SHELVES).rows.find { it.key == folder.id }?.folder ?: folder
        Fetch(live, listing, place)
        val add = { app.gather(now) }
        // The grid can refresh before the Saved card after an edit.
        val total = if (listing.known && !listing.more && !listing.needsRefresh && listing.problem.isEmpty() &&
            listing.rows.isNotEmpty()) listing.rows.size else now.count
        val missing = total > 0 && listing.rows.isEmpty()
        val retry = { live.actions.scope.launch { live.actions.refresh(listing, place) }; Unit }
        Posts(app, live, listing, now.name, size(total),
            if (missing) "Posts unavailable" to "Instagram lists posts here but didn’t return them."
            else "Nothing here yet" to "Add posts you’ve already saved, or save new ones here.",
            if (missing) AGAIN else "Add from saved", if (missing) retry else add) {
            Tap(Icons.Dots, "Collection options") { app.show { Options(app, live, now, listing.rows.isNotEmpty(), add) } }
        }
    }

    @Composable
    private fun Options(app: App, live: Live, now: Folder, full: Boolean, add: () -> Unit) {
        SheetTitle(now.name)
        SheetRow("Rename", Icons.Edit) { app.hide(); app.named("Rename collection", "Save", now.name) { app.editFolder("rename", now, it) } }
        SheetRow("Add from saved", Icons.Plus) { add() }
        if (full) SheetRow("Select posts", Icons.Check) { app.select(now) }
        if (full) SheetRow("Search posts", Icons.Search) { app.hide(); finding = true }
        SheetRow("Invite people", Icons.People, note = OPENS) { app.shelve(place, "Open the menu of this collection to invite people.") }
        SheetRow("Delete collection", Icons.Trash, colors.danger) {
            app.ask("Delete “${now.name}”?", (if (now.count < 0) "Saved posts stay" else if (now.count == 1) "The post stays" else "The ${size(now.count)} stay") + " in All posts.", "Delete") { app.editFolder("delete", now) { app.back() } }
        }
    }
}

/** Brings the second page to a list it has not read yet. */
@Composable
fun Fetch(live: Live, listing: Listing, place: Place) {
    val front = LocalFront.current
    LaunchedEffect(live, listing, front, listing.known, listing.needsRefresh) {
        if (!front || listing.known && !listing.needsRefresh) return@LaunchedEffect
        val open = live.desk.use(place, keep = true, anew = listing.needsRefresh) {
            withTimeoutOrNull(30_000) {
                snapshotFlow { listing.known && !listing.needsRefresh }.first { it }
            } != null
        }
        if (open != true) listing.problem = "failed"
    }
}

/** Opens [place], a page of the reader's collections, and reads them again afterwards. */
internal fun App.shelve(place: Place, hint: String, text: String = "") = finish(Effect.COLLECTION, place, text, hint) {
    val live = live ?: return@finish
    // The website may still be committing the edit. Invalidate on return and
    // let the next visible list fetch once, without racing a background refresh.
    live.feeds.collectionsChanged()
}

/** Run one collection edit for the current account and screen. No automatic replay. */
internal fun App.editFolder(mode: String, folder: Folder? = null, name: String = "", posts: List<String> = emptyList(),
                            complete: () -> Unit = {}) {
    val reader = live ?: return
    val owner = reader.account.verifiedScope ?: return
    val handle = reader.account.self?.handle ?: return
    val screen = visits.top
    val destination = folder?.let { Site.shelf(handle, it.id) } ?: Site.shelves(handle)
    val actions = reader.actions
    fun current() = live === reader && reader.account.verifiedScope == owner && fronted && visits.top === screen
    if (!current() || actions.collecting) return
    if (mode == "new" && reader.feeds.follow(SHELVES).rows.any { it.folder.name.equals(name, true) })
        return warn("A collection with that name already exists")
    val args = JSONObject().put("name", name).put("mode", mode).put("folder", folder?.id.orEmpty()).put("posts", JSONArray(posts))
    val target = "collection $mode " + (folder?.id ?: java.util.UUID.nameUUIDFromBytes(name.toByteArray()).toString())
    hide()
    actions.collecting = true
    tell(if (mode == "new") "Creating collection…" else "Updating collection…")
    val progress = notice.takeIf { Blood.enabled }
    actions.scope.launch {
        val watcher = progress?.let { message ->
            launch {
                snapshotFlow { visits.top !== screen || live !== reader || notice !== message }.first { it }
                quiet(message)
            }
        }
        try {
            val result = actions.collection(destination, target, args, ::current)
            reader.feeds.collectionsChanged()
            if (!current()) return@launch
            when (result) {
                Outcome.DONE -> {
                    if (mode == "rename" && folder != null) reader.feeds.card(folder.id) { copy(name = name) }
                    complete()
                    tell(when (mode) {
                        "delete" -> "Collection deleted"
                        "rename" -> "Collection renamed"
                        "new" -> "Created “$name”"
                        else -> "Added to “${folder?.name}”"
                    }, "View Saved") { if (live === reader && reader.account.verifiedScope == owner) open(ShelvesScreen(handle)) }
                }
                Outcome.UNSURE -> warn("Instagram didn’t confirm this change. Check Saved before trying again.", "Saved") {
                    if (current()) open(ShelvesScreen(handle))
                }
                else -> warn("Couldn’t finish this collection change", "Check Saved") {
                    if (current()) open(ShelvesScreen(handle))
                }
            }
        } finally {
            watcher?.cancel()
            progress?.let(::quiet)
            actions.collecting = false
        }
    }
}

/** A bookmark binds the chooser to the saved post even if the feed reorders. */
internal fun App.collect(post: Post) {
    val reader = live ?: return
    val owner = reader.account.verifiedScope ?: return warn("Check your account before saving")
    val handle = reader.account.self?.handle ?: return
    val mark = reader.feeds.mark(post)
    val screen = visits.top
    fun current() = live === reader && visits.top === screen && reader.account.verifiedScope == owner && !reader.account.covered
    fun saved() = current() && mark.saved && SAVED !in mark.busy
    fun choose() {
        if (!saved()) return
        show(about = post, still = ::saved) {
            SheetTitle("Save to")
            ItemRow("Saved to All posts", Modifier, "Choose a collection or create a new one.", lead = {
                Picture(post.small, 160, Modifier.size(48.dp), shape = Control)
            })
            Destinations(reader, handle, SavedSelection(owner, null, listOf(post.id))) { folder ->
                if (saved()) ask("Add to “${folder.name}”?", "Anyone who shares this collection can see the post.", "Add", danger = false) {
                    if (saved()) editFolder("add", folder, posts = listOf(post.id))
                }
            }
            SheetRow("New collection", Icons.Plus) {
                hide()
                if (saved()) named("New collection", "Create and save") { name ->
                    if (saved()) editFolder("new", name = name, posts = listOf(post.id))
                }
            }
            SheetRow("Open Saved on Instagram", Icons.Bookmark) {
                if (saved()) shelve(Site.shelves(handle), "Choose a collection, then Add from saved.")
            }
        }
    }
    if (SAVED in mark.busy) return warn("Wait for Instagram to finish saving")
    if (mark.saved) return choose()
    hide()
    ask("Save to All posts?", "Save this post first, then choose a collection.", "Save and choose", danger = false) {
        if (current() && SAVED !in mark.busy) {
            if (mark.saved) choose()
            else reader.actions.save(post, true) { if (it == Outcome.DONE) choose() }
        }
    }
}
