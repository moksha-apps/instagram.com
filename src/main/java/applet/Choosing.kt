package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Chooses among everything saved, for [folder] or for a new one called [name]. */
@Stable
internal class ChooseScreen(app: App, private val handle: String, private val folder: Folder?, private val name: String = "") : Shelving(app) {
    override val key = if (folder == null) "shelf new" else "shelf add ${folder.id}"
    override val place = Site.profile(handle, "saved")
    override val rises = true
    private val chosen = mutableStateListOf<Post>()
    private val scroll = LazyGridState()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Add to ${folder?.name ?: name}", {
        if (folder == null) Send(if (chosen.isEmpty()) "Create" else "Add ${chosen.size}", true) {
            var made: Folder? = null
            send(live, "Collection created", after = { made?.let { app.shelf(it) } }) { made = Shelver(live, handle).make(name, chosen.toList()) }
        } else Send(if (chosen.isEmpty()) "Add" else "Add ${chosen.size}", chosen.isNotEmpty()) {
            send(live, "Added ${size(chosen.size)}") { Shelver(live, handle).add(folder.id, chosen.toList()) }
        }
    }, close = true) {
        // The second page takes longest to open, so it starts while the reader still chooses.
        LaunchedEffect(live) { live.desk.use(if (folder == null) Site.shelves(handle) else Site.shelf(handle, folder.id), keep = true) { } }
        Problem()
        val listing = live.feeds.follow(place.list)
        val held = folder?.let { live.feeds.follow("shelf:${it.id}").rows }.orEmpty()
        val posts = remember(listing.rows, held) { val inside = held.mapTo(HashSet()) { it.key }; listing.rows.mapNotNull { it.post }.filter { it.cover != null && it.id !in inside } }
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() } / 3
        Box(Modifier.weight(1f)) {
            Stated(live, listing, place, Modifier, "Save posts for later" to "Tap the bookmark on any post, then add it here.", { Tiles() }) {
                Ahead(live, listing, place) { posts.size - scroll.firstVisibleItemIndex < 24 }
                if (posts.isEmpty() && !listing.more) Blank("Everything you saved is in here already")
                else LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), scroll, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(posts, { it.id }) { post -> Pick(post, width, post in chosen) { if (!busy) { if (post in chosen) chosen -= post else chosen += post } } }
                }
            }
        }
    }
}

@Composable
private fun Line(folder: Folder, open: () -> Unit) =
    ItemRow(folder.name, Modifier.clickable(onClick = open), size(folder.count), lead = { Covers(folder.covers, 160, Modifier.size(48.dp)) })

@Composable
private fun Pick(post: Post, width: Int, on: Boolean, press: () -> Unit) =
    Box(Modifier.aspectRatio(1f).clickable(onClick = press).clearAndSetSemantics { contentDescription = "Post by ${post.author.handle}"; toggleableState = androidx.compose.ui.state.ToggleableState(on); role = Role.Checkbox; onClick { press(); true } }) {
        Picture(post.cover?.url(width).orEmpty(), width, Modifier.fillMaxSize())
        Chosen(on, modifier = Modifier.padding(6.dp))
    }

/** Collection controls only exist in the desktop layout. Never translate a move into a global unsave. */
internal fun App.reviewCollection(live: Live, place: Place, screen: Screen, clear: () -> Unit = {}) {
    val owner = live.account.verifiedScope ?: return
    fun current() = this.live === live && visits.top === screen && fronted && owner == live.account.verifiedScope
    if (!current() || live.desk.visiting) return
    playback.stop()
    scope.launch {
        val shown = live.desk.visit(place, website("Collection on Instagram"), ::current)
        if (!shown) {
            if (current()) tell("Couldn’t open Instagram")
            return@launch
        }
        if (live.account.prove() && current()) {
            clear()
            live.actions.refresh(live.feeds.follow(place.list), place)
            if (current()) live.actions.refresh(live.feeds.follow(SHELVES), Site.shelves(live.account.self?.handle ?: return@launch))
        }
    }
}

/** Keep only IDs during selection. Re-read the source and destination when the reader confirms. */
@Stable
internal class ManageSaved(app: App, private val handle: String, private val owner: String, private val folder: Folder?) : Shelving(app) {
    override val place = if (folder == null) Site.profile(handle, "saved") else Site.shelf(handle, folder.id)
    override val key = "select ${place.list}"
    private val scroll = LazyGridState()
    private val selected = mutableStateListOf<String>()

    private fun current(live: Live) = app.live === live && app.fronted && app.visits.top === this &&
        owner.isNotBlank() && live.account.verifiedScope == owner && live.account.self?.handle == handle

    private fun available(live: Live, post: Post): Boolean {
        val mark = live.feeds.mark(post)
        return selectable(post.id, post.code, post.file, mark.saved, "setSaved" in mark.busy) && mark.out == null
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        if (live.account.verifiedScope != owner) return
        val listing = live.feeds.follow(place.list)
        val posts by remember(live, listing) {
            derivedStateOf { listing.rows.mapNotNull { it.post }.filter { available(live, it) }.distinctBy { it.id } }
        }
        LaunchedEffect(posts) { if (!busy) selected.retainAll(posts.mapTo(HashSet()) { it.id }) }
        fun chosen(open: @Composable (SavedSelection) -> Unit) {
            val selection = SavedSelection(owner, folder?.id, selected.toList())
            app.show { open(selection) }
        }
        Page(app, if (selected.isEmpty()) "Select posts" else "${selected.size} selected", { if (busy) Ring(Modifier.padding(end = 14.dp), 22.dp) }, close = true) {
            Problem()
            val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() } / 3
            Ahead(live, listing, place) { !busy && posts.size - scroll.firstVisibleItemIndex < 24 }
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f), scroll, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(posts, { it.id }) { post ->
                    Pick(post, width, post.id in selected) { if (!busy && !selected.remove(post.id)) selected.add(post.id) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    when {
                        listing.loading -> Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Ring() }
                        listing.problem.isNotEmpty() -> Blank("The rest didn’t load", action = AGAIN, small = true) { live.actions.more(listing, place) }
                        posts.isEmpty() && !busy -> Blank("No posts to choose from")
                    }
                }
            }
            Foot {
                val ready = selected.isNotEmpty() && !busy
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button("Add to…", Modifier.weight(1f), Kind.LINE, enabled = ready, wide = true) { chosen { Destinations(live, it) } }
                    if (folder == null) Button("Unsave", Modifier.weight(1f), Kind.DANGER, enabled = ready, wide = true) { unsave(live, SavedSelection(owner, null, selected.toList())) }
                    else Button("Remove", Modifier.weight(1f), Kind.DANGER, enabled = ready, wide = true) { chosen { Removing(live, it, folder) } }
                }
            }
        }
    }

    private fun resolve(live: Live, selection: SavedSelection): List<Post>? {
        if (!current(live) || selected.toList() != selection.ids) return null
        val posts = live.feeds.follow(place.list).rows.mapNotNull { it.post }.associateBy { it.id }
        if (!selection.current(live.account.verifiedScope, posts.keys)) return null
        return selection.ids.map { posts.getValue(it) }.takeIf { rows -> rows.all { available(live, it) } }
    }

    @Composable
    private fun Removing(live: Live, selection: SavedSelection, folder: Folder) {
        SheetTitle("Remove ${size(selection.ids.size)}")
        // Only the layout for computers can take a post out of one collection, so this never turns into an unsave.
        SheetRow("Only from ${folder.name}", Icons.Album, note = "Opens the original page. Choose the posts again there.") {
            app.hide()
            if (current(live)) app.reviewCollection(live, place, this@ManageSaved) { selected.clear() }
        }
        SheetRow("From everything saved", Icons.Bookmark, colors.danger) { unsave(live, selection) }
    }

    private fun unsave(live: Live, selection: SavedSelection) =
        app.ask("Unsave ${size(selection.ids.size)}?", "They leave All posts and every collection.", "Unsave") {
            val posts = resolve(live, selection)?.associateBy { it.id } ?: return@ask app.tell("Your selection changed. Choose the posts again.")
            send(live, "Unsaved ${size(posts.size)}") {
                selected.clear()
                val count = selection.unsave({ id ->
                    current(live) && available(live, posts.getValue(id)) &&
                        live.feeds.follow(place.list).rows.any { it.post?.id == id }
                }, { id ->
                    live.actions.unsaveSelected(posts.getValue(id)) {
                        current(live) && live.feeds.follow(place.list).rows.any { it.post?.id == id }
                    }
                }, { id ->
                    live.feeds.shelved(id).forEach { live.feeds.unshelve(it, posts.getValue(id)) }
                })
                if (count != posts.size) throw Stop("Instagram confirmed $count of ${posts.size}. Check All posts before you choose again.")
            }
        }

    private fun destinations(live: Live, selection: SavedSelection, listing: Listing): List<Folder> {
        val existing = selection.ids.flatMap { live.feeds.shelved(it) }.mapTo(HashSet()) { it.key.removePrefix("shelf:") }
        return listing.rows.map { it.folder }.filter {
            it.name.isNotBlank() && selection.destination(it.id, existing)
        }
    }

    @Composable
    private fun Destinations(live: Live, selection: SavedSelection) {
        val listing = live.feeds.follow(SHELVES)
        val page = Site.shelves(handle)
        Fetch(live, listing, page)
        val choices = destinations(live, selection, listing)
        SheetTitle("Add ${size(selection.ids.size)} to")
        for (target in choices) Line(target) {
            app.ask("Add ${size(selection.ids.size)} to “${target.name}”?", "The posts stay in Saved and their current collections.", "Add") {
                val posts = resolve(live, selection)
                if (posts == null || target !in destinations(live, selection, listing))
                    return@ask app.tell("Your selection or the collection changed. Check it again.")
                send(live, "Added ${size(posts.size)} to “${target.name.take(40)}”") {
                    selected.clear()
                    Shelver(live, handle).add(target.id, posts, anew = true) {
                        current(live) && target in destinations(live, selection, listing) &&
                            selection.current(live.account.verifiedScope, live.feeds.follow(place.list).rows.mapTo(HashSet()) { it.key })
                    }
                }
            }
        }
        when {
            listing.problem.isNotEmpty() -> SheetRow(AGAIN, Icons.Reload) { live.actions.scope.launch { live.actions.refresh(listing, page) } }
            !listing.known || listing.loading -> Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Ring() }
            listing.more -> SheetRow("Load more collections", Icons.Down) { live.actions.more(listing, page) }
            choices.isEmpty() -> Note("No other collection can take all of these posts.")
        }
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

/** Asks which collections a post goes into. */
fun App.collect(post: Post, from: Place) {
    val live = live ?: return
    val handle = live.account.self?.handle ?: return
    show {
        val listing = live.feeds.follow(SHELVES)
        val chosen = remember { mutableStateListOf<Folder>() }
        Fetch(live, listing, Site.shelves(handle))
        SheetTitle("Save to")
        val inside = live.feeds.shelved(post.id).map { it.key.removePrefix("shelf:") }
        for (row in listing.rows) {
            val folder = remember(row) { row.folder }
            val already = folder.id in inside
            val on = already || chosen.any { it.id == folder.id }
            ItemRow(folder.name, Modifier.toggleable(on, !already, Role.Checkbox) { if (it) chosen += folder else chosen.removeAll { one -> one.id == folder.id } },
                if (already) "Already in it" else size(folder.count), lead = { Covers(folder.covers, 160, Modifier.size(48.dp)) }) { Chosen(on, modifier = Modifier.graphicsLayer { alpha = if (already) .5f else 1f }) }
        }
        when {
            listing.problem.isNotEmpty() -> SheetRow("Your collections didn’t load", Icons.Warn, value = AGAIN) { listing.problem = ""; live.actions.scope.launch { if (!live.actions.again(Site.shelves(handle))) listing.problem = "failed" } }
            !listing.known -> Lines(count = 3, face = 48.dp)
            listing.more -> SheetRow("Load more collections", Icons.Down) { live.actions.more(listing, Site.shelves(handle)) }
        }
        SheetRow("New collection", Icons.Plus) { hide(); named("New collection", "Create and save") { name ->
            put(live, post, from, "“${name.take(40)}”") { fresh -> val made = Shelver(live, handle).make(name, listOf(post), fresh); { shelf(made) } }
        } }
        Button("Done", Modifier.padding(horizontal = 16.dp, vertical = 14.dp), enabled = chosen.isNotEmpty(), wide = true) {
            val folders = chosen.toList()
            hide()
            put(live, post, from, folders.singleOrNull()?.let { "“${it.name.take(40)}”" } ?: "${folders.size} collections") { fresh ->
                for ((at, folder) in folders.withIndex()) try { Shelver(live, handle).add(folder.id, listOf(post), fresh && at == 0) }
                    catch (stop: Stop) { throw if (folders.size == 1) stop else Stop("Added to $at of ${folders.size} collections. ${stop.message}") }
                { if (folders.size == 1) shelf(folders[0]) else shelves() }
            }
        }
    }
}

/** Saves [post] if it was not yet, and does [work] with it. What that gives back opens the result. */
private fun App.put(live: Live, post: Post, from: Place, where: String, work: suspend (Boolean) -> () -> Unit) {
    tell("Saving to $where…")
    live.actions.scope.launch {
        try { val open = work(keep(live, post, from)); tell("Saved to $where", "View", Icons.Check, open) }
        catch (stop: Stop) { tell("Not saved to $where. ${stop.message}") }
    }
}

const val COLLECT = "Add to a collection"
