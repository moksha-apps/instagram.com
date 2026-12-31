package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What the reader wants to do with the posts they chose. */
private sealed interface Errand {
    data class Add(val to: Folder) : Errand
    data class New(val name: String) : Errand
    data class Remove(val from: Folder) : Errand
    data object Unsave : Errand
}

/** Chooses among the posts of [folder], or among everything saved. */
internal fun App.select(folder: Folder?) = choosing { handle, owner -> SelectScreen(this, handle, owner, folder, null) }

/** Chooses saved posts for [folder], or for a new collection called [name]. */
internal fun App.gather(folder: Folder?, name: String = "") = choosing { handle, owner -> SelectScreen(this, handle, owner, null, if (folder == null) Errand.New(name) else Errand.Add(folder)) }

private fun App.choosing(page: (String, String) -> Screen) {
    val account = live?.account ?: return
    hide()
    val owner = account.verifiedScope ?: return warn("Couldn’t check whose posts these are. Try again in a moment.")
    account.self?.let { open(page(it.handle, owner)) }
}

/**
 * Posts are chosen here first and looked over together. Instagram's own page takes no selection from outside, so there the reader
 * chooses the same posts again, and this page says so before it opens and keeps the choice for when they come back.
 */
@Stable
private class SelectScreen(private val app: App, private val handle: String, private val owner: String, private val folder: Folder?, private val given: Errand?) : Screen {
    override val place = if (folder == null) Site.profile(handle, "saved") else Site.shelf(handle, folder.id)
    override val key = "select ${place.list} ${given ?: ""}"
    override val bare = true
    override val rises get() = given != null
    private val scroll = LazyGridState()
    private val chosen = mutableStateListOf<String>()
    /** The plan that is looked over now, or null while posts are chosen. */
    private var plan by mutableStateOf<Errand?>(null)
    override val inner get() = plan != null

    override fun back(): Boolean = (plan != null).also { plan = null }

    private fun available(live: Live, post: Post): Boolean {
        val mark = live.feeds.mark(post)
        return selectable(post.id, post.code, post.file, mark.saved, SAVED in mark.busy) && mark.out == null
    }

    private fun title() = when (val now = plan ?: given) {
        null, is Errand.Remove, Errand.Unsave -> if (chosen.isEmpty()) "Select posts" else "${chosen.size} selected"
        is Errand.Add -> "Add to ${now.to.name}"
        is Errand.New -> now.name
    }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, title(), close = true) {
        if (live.account.verifiedScope != owner) return@Page
        val listing = live.feeds.follow(place.list)
        if (folder != null) Fetch(live, listing, place)
        val target = (given as? Errand.Add)?.to
        val posts by remember(live, listing) {
            derivedStateOf {
                val inside = target?.let { to -> live.feeds.live("shelf:${to.id}").rows.mapTo(HashSet()) { it.key } }.orEmpty()
                listing.rows.mapNotNull { it.post }.filter { it.id !in inside && available(live, it) }.distinctBy { it.id }
            }
        }
        LaunchedEffect(posts, listing.known) { if (listing.known) { chosen.retainAll(posts.mapTo(HashSet()) { it.id }); if (chosen.isEmpty() && plan !is Errand.New) plan = null } }
        val now = plan
        AnimatedVisibility(now != null, enter = Motion.open, exit = Motion.shut) { now?.let { Note(story(it)) } }
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() } / 3
        Box(Modifier.weight(1f)) {
            if (now != null) Tiled(remember { LazyGridState() }) { items(posts.filter { it.id in chosen }, { it.id }) { post -> Picture(post.cover?.url(width).orEmpty(), width, Modifier.aspectRatio(1f).semantics { contentDescription = "Post by ${post.author.handle}" }) } }
            else Stated(live, listing, place, Modifier, "Save posts for later" to "Tap the bookmark on any post, then choose it here.", { Tiles() }) {
                Ahead(live, listing, place) { posts.size - scroll.firstVisibleItemIndex < 24 }
                if (posts.isEmpty() && !listing.more) Blank(if (target == null) "No posts to choose from" else "Everything you saved is in here already")
                else Tiled(scroll) {
                    items(posts, { it.id }) { post -> Pick(post, width, post.id in chosen) { if (!chosen.remove(post.id)) chosen.add(post.id) } }
                    item(span = { GridItemSpan(maxLineSpan) }) { when {
                        listing.problem.isNotEmpty() -> Blank("The rest didn’t load", action = AGAIN, small = true) { live.actions.more(listing, place) }
                        listing.loading -> Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Ring() }
                    } }
                }
            }
        }
        Foot { when {
            now != null -> Button(OPEN, Modifier.fillMaxWidth(), wide = true) { go(live, now) }
            given is Errand.New -> Button(if (chosen.isEmpty()) "Continue without posts" else "Review ${size(chosen.size)}", Modifier.fillMaxWidth(), if (chosen.isEmpty()) Kind.LINE else Kind.WINE, wide = true) { plan = given }
            given != null -> Button(if (chosen.isEmpty()) "Review" else "Review ${size(chosen.size)}", Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty(), wide = true) { plan = given }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Add to…", Modifier.weight(1f), Kind.LINE, enabled = chosen.isNotEmpty(), wide = true) { app.show { Targets(live) } }
                Button(if (folder == null) "Unsave" else "Remove", Modifier.weight(1f), Kind.DANGER, enabled = chosen.isNotEmpty(), wide = true) { if (folder == null) plan = Errand.Unsave else app.show { Removing(folder) } }
            }
        } }
    }

    /** What happens next, in words. Nothing has changed on Instagram before the reader does it there. */
    private fun story(plan: Errand): String {
        val many = size(chosen.size)
        val again = "Your selection doesn’t carry over, so choose the same ${if (chosen.size == 1) "post" else "posts"} there."
        return when (plan) {
            is Errand.Add -> "You add $many to “${plan.to.name}” on Instagram. $again"
            is Errand.New -> "You make “${plan.name}” on Instagram. Its name is copied when it opens. To share it with others, turn that on there." + if (chosen.isEmpty()) "" else " $again"
            is Errand.Remove -> "You take $many out of “${plan.from.name}” on Instagram. They stay in All posts. $again"
            Errand.Unsave -> "You unsave $many on Instagram. They leave All posts and every collection. $again"
        }
    }

    private fun go(live: Live, plan: Errand) {
        if (!app.fronted || app.visits.top !== this) return
        val known = live.feeds.follow(place.list).rows.mapNotNull { it.post }.filter { available(live, it) }.mapTo(HashSet()) { it.id }
        val holds = if (chosen.isEmpty()) plan is Errand.New && live.account.verifiedScope == owner else SavedSelection(owner, folder?.id, chosen.toList()).current(live.account.verifiedScope, known)
        if (!holds) return app.warn("Your selection changed. Choose the posts again.")
        when (plan) {
            is Errand.Add -> app.shelve(Site.shelf(handle, plan.to.id), "Open the menu of this collection and add the same posts.")
            is Errand.New -> app.shelve(Site.shelves(handle), "Make a collection here. Its name is copied." + if (chosen.isEmpty()) "" else " Then choose the same posts.", plan.name)
            is Errand.Remove -> app.shelve(Site.shelf(handle, plan.from.id), "Open the menu of this collection and choose the same posts to remove them.")
            Errand.Unsave -> app.shelve(Site.shelves(handle), "Open All posts and unsave the same posts.")
        }
    }

    @Composable
    private fun Removing(folder: Folder) {
        SheetTitle("Remove ${size(chosen.size)}")
        SheetRow("Only from ${folder.name}", Icons.Album) { app.hide(); plan = Errand.Remove(folder) }
        SheetRow("From everything saved", Icons.Bookmark, colors.danger) { app.hide(); plan = Errand.Unsave }
    }

    @Composable
    private fun Targets(live: Live) {
        SheetTitle("Add ${size(chosen.size)} to")
        Destinations(live, handle, SavedSelection(owner, folder?.id, chosen.toList())) { one ->
            app.hide()
            plan = Errand.Add(one)
        }
        SheetRow("New collection", Icons.Plus) { app.hide(); app.named("New collection", "Review") { plan = Errand.New(it) } }
    }

    @Composable
    private fun Tiled(state: LazyGridState, tiles: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) =
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), state, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp), content = tiles)
}

@Composable
private fun Pick(post: Post, width: Int, on: Boolean, press: () -> Unit) =
    Box(Modifier.aspectRatio(1f).clickable(onClick = press).clearAndSetSemantics { contentDescription = "Post by ${post.author.handle}"; toggleableState = ToggleableState(on); role = Role.Checkbox; onClick { press(); true } }) {
        Picture(post.cover?.url(width).orEmpty(), width, Modifier.fillMaxSize())
        Chosen(on, modifier = Modifier.padding(6.dp))
    }

/** Shared by the bookmark and bulk selection. Only show folders from this reader's desktop. */
@Composable
internal fun Destinations(live: Live, handle: String, selection: SavedSelection, choose: (Folder) -> Unit) {
    val listing = live.feeds.follow(SHELVES)
    val page = Site.shelves(handle)
    Fetch(live, listing, page)
    if (live.account.verifiedScope != selection.owner || live.account.covered) return
    val inside = selection.ids.flatMap { live.feeds.shelved(it) }.mapTo(HashSet()) { it.key.removePrefix("shelf:") }
    val rows = listing.rows.map { it.folder }.filter { it.name.isNotBlank() && selection.destination(it.id, inside) }
    for (one in rows) ItemRow(one.name, Modifier.clickable(role = Role.Button) {
        if (live.account.verifiedScope == selection.owner && !live.account.covered &&
            listing.rows.any { it.folder.id == one.id && it.folder.name == one.name }) choose(one)
    }, size(one.count), lead = { Covers(one.covers, 160, Modifier.size(48.dp)) })
    when {
        listing.problem.isNotEmpty() -> SheetRow("Your collections didn’t load", Icons.Warn, value = AGAIN) {
            listing.problem = ""
            live.actions.scope.launch { if (!live.actions.again(page)) listing.problem = "failed" }
        }
        !listing.known || listing.needsRefresh -> Lines(count = 3, face = 48.dp)
        listing.more -> SheetRow("Load more collections", Icons.Down) { live.actions.more(listing, page) }
        listing.rows.isEmpty() -> Note("Create your first collection to organize saved posts.")
        rows.isEmpty() -> Note("No other collection can take this selection.")
    }
}
