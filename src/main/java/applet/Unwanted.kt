package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** A post the reader did not want, with just enough to recognise it and take that back. */
@Immutable
internal data class Aside(val id: String, val code: String, val handle: String, val cover: String) {
    constructor(post: Post) : this(post.id, post.code, post.author.handle, post.small)

    fun encode() = "$id\n$code\n$handle\n$cover"

    companion object {
        fun decode(value: String): Aside? = value.split('\n', limit = 4).takeIf { it.size == 4 && it[0].isNotEmpty() }?.let { Aside(it[0], it[1], it[2], it[3]) }
    }
}

/** What stands in the feed for a post the reader did not want. It is gone here at once. Instagram hears of it only from the reader. */
@Composable
fun Unwanted(app: App, live: Live, post: Post) = Column(Modifier.fillMaxWidth().line().padding(horizontal = 16.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
    Label("Post hidden", size = 15, color = colors.strong, weight = FontWeight.Bold)
    Label("Only in this app. Instagram doesn’t know yet.", Modifier.padding(top = 2.dp), 13.5f, colors.quiet)
    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
        Button("Undo", kind = Kind.LINE, small = true) { app.unwanted(live, post, false) }
        Button("Tell Instagram", kind = Kind.LINE, small = true) { app.finish(Effect.HIDE, Site.post(post.code)) }
    }
    if (post.author.id.isNotEmpty() && post.author.id != live.account.self?.id) Word("Hide all from this account", modifier = Modifier.offset(x = (-10).dp)) { app.away(live, post.author, true) }
}

/** Hides [post] on this phone, or shows it again. */
internal fun App.unwanted(live: Live, post: Post, on: Boolean) {
    live.feeds.mark(post).out = if (on) "" else null
    live.account.verifiedScope?.let { library.aside(it, Aside(post), on) }
}

/** Keeps every post of [who] out of Home and Discover on this phone, or lets them back in. */
internal fun App.away(live: Live, who: Author, on: Boolean) {
    hide()
    val owner = live.account.verifiedScope ?: return
    if (!fronted) return
    if (library.away(owner, who, on)) tell(if (on) "Posts from ${who.handle} won’t show on Home or Discover" else "Posts from ${who.handle} show again", "Undo") {
        if (fronted && live.account.verifiedScope == owner) library.away(owner, who, !on)
    }
}

/** Whether [post] was hidden before and has no row of its own that says so. */
internal fun App.gone(live: Live, post: Post) = post.author.id in library.away || post.id in library.asides && live.feeds.mark(post).out == null

/** Everything the reader hid on this phone, to take back. */
internal class AsideScreen : Screen {
    override val key = "aside"
    private val scroll = LazyGridState()
    override suspend fun top(app: App) = scroll.animateScrollToItem(0)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Not interested") {
        val owner = live.account.verifiedScope ?: return@Page
        val posts = app.library.aside
        val people = app.library.away
        Unread(app)
        if (posts.isEmpty() && people.isEmpty()) return@Page if (!app.store.sound) Unit else Blank("Nothing hidden", "Choose Not interested in the menu of a post, and it is kept here so you can take it back.")
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f), scroll, PaddingValues(bottom = DockHeight + 24.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (people.isNotEmpty()) {
                item("people", { GridItemSpan(maxLineSpan) }) { Section("Accounts") }
                items(people.entries.sortedBy { it.value }, { "person ${it.key}" }, { GridItemSpan(maxLineSpan) }) { (id, handle) ->
                    ItemRow(handle.ifEmpty { "Account" }, moving(Modifier).clickable(role = Role.Button, onClickLabel = "Open profile") { app.person(handle) }, "Hidden from Home and Discover") {
                        Word("Show") { app.away(live, Author(id, handle, "", "", false, null, 0, "", null), false) }
                    }
                }
            }
            if (posts.isNotEmpty()) {
                item("posts", { GridItemSpan(maxLineSpan) }) { Column { if (people.isNotEmpty()) Section("Posts"); Note("Tap a post to take back “Not interested”. This is only on this phone.") } }
                items(posts, { "post ${it.id}" }, contentType = { "post" }) { one ->
                    Column(moving(Modifier).clickable(role = Role.Button, onClickLabel = "Take back") {
                        if (!app.fronted) return@clickable
                        if (!app.library.aside(owner, one, false)) return@clickable
                        live.feeds.post(one.id)?.let { live.feeds.mark(it).out = null }
                        app.tell("The post can show again", "Undo") { if (app.fronted && live.account.verifiedScope == owner) app.library.aside(owner, one, true) }
                    }.semantics(mergeDescendants = true) { contentDescription = "Post by ${one.handle}" }) {
                        Picture(one.cover, 320, Modifier.fillMaxWidth().aspectRatio(1f))
                        Label(one.handle, Modifier.padding(horizontal = 6.dp, vertical = 5.dp).clearAndSetSemantics { }, 12.5f, colors.quiet, lines = 1)
                    }
                }
            }
        }
    }
}
