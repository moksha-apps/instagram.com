package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One post, and under it the other posts of the same person. [seed] is the row it was opened from, so it is drawn at once. A post from a link is read first. */
@Stable
class PostScreen(private val code: String, private val seed: Post?, override val grant: Grant? = null,
                 private val sharing: Boolean = false, private val linked: CommentLink? = null) : Screen {
    override val direct get() = sharing
    /** The other posts are here because of the person's profile, whatever this one needed. */
    private var pass: (Post) -> Grant? = { null }
    override fun grants(post: Post) = if (post.code == code) grant else pass(post)
    override val key = if (linked == null) "post:$code" else "linked:${linked.place.path}"
    private val here = Site.post(code, seed == null || seed.scant)
    /** Where the person's other posts are, once the reader has asked for them. The website stays with this post until then. */
    private var next by mutableStateOf<Place?>(null)
    override val place get() = next ?: here
    internal val localDetail get() = next == null && seed?.scant == false && grant?.allowed != false
    private val scroll = postList()
    /** When the reader asked for the other posts. */
    private var asked = 0L

    override suspend fun top(app: App) = glide(scroll)

    override fun close(live: Live) = live.feeds.drop("whole:$code")

    private fun leave(live: Live, more: Place) {
        live.feeds.release(more.list, this)
        live.feeds.release(record(more), this)
    }

    /** The record of the person whose posts [more] has. */
    private fun record(more: Place) = "info profile:" + more.list.substringAfter(':')

    @Composable
    override fun Draw(app: App, live: Live) {
        // What is known of it in full counts everywhere on this page, since a card can come with less, or with an older name.
        val post = (seed ?: live.feeds.info("whole:$code").value?.let { json -> remember(json) { Read.post(json) } })?.let(live.feeds::now)
        if (sharing || linked != null) {
            val owners = LocalOwners.current
            val front = LocalFront.current && app.fronted
            LaunchedEffect(post, front, owners.matched) {
                if (!front || post == null || app.live !== live || app.visits.top !== this@PostScreen || sharing && !owners.holds()) return@LaunchedEffect
                if (post.code != code || sharing && post.noShare || live.feeds.mark(post).out != null) {
                    app.back()
                    app.warn(if (sharing) "This post can’t be shared right now." else "This discussion isn’t available.", paired = sharing)
                } else {
                    app.visits.swap(if (linked != null) CommentsScreen(post, grant = grant, linked = linked)
                        else ShareScreen(Shared(post), grant))
                    app.closed(this@PostScreen)
                }
            }
            var late by remember { mutableStateOf(false) }
            LaunchedEffect(front) { if (front) { delay(15_000); late = true } }
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                TopBar(app, if (sharing) "Share original" else "Comments", close = true)
                if (late) Blank("Couldn’t verify this post", "It may be unavailable or private.", action = "Go back",
                    site = linked?.let { target -> { app.reveal(target.place, "Comment") } }) { app.back() }
                else Bones(count = 1)
            }
            return
        }
        if (post?.kind == "reel" && post.film) {
            LaunchedEffect(post.id, app.visits.top) {
                if (app.visits.top === this@PostScreen) {
                    app.visits.swap(ReelsScreen(title = "Reels", start = post.id, first = post, grant = grant))
                    app.closed(this@PostScreen)
                }
            }
            return
        }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        Headed({ TopBar(app, if (next == null) "Post" else "Posts", post?.author?.handle.orEmpty()) }) { above ->
            if (seed?.scant == true) LaunchedEffect(live) { if (live.feeds.now(seed).scant) live.feeds.fill(seed) }
            val author = post?.author
            val from = author?.handle?.takeIf { !post.scant && Site.isName(it) }?.let { Site.profile(it) }
            // The post turned out to be somebody else's, or theirs under another name, so what was read under it doesn't belong here.
            LaunchedEffect(from) { next?.takeIf { it != from }?.let { leave(live, it); next = null } }
            val more = next?.takeIf { it == from }
            val listing = more?.let { live.feeds.follow(it.list) }
            if (more != null) SideEffect { live.feeds.hold(more.list, this@PostScreen); live.feeds.hold(record(more), this@PostScreen) }
            // The post itself says whose the others have to be, and whatever is opened from them asks the same.
            val access = remember(more, asked, live) { more?.let { Access(live.feeds, it.list.substringAfter(':'), asked) { (seed ?: live.feeds.info("whole:$code").value?.let(Read::post))?.let(live.feeds::now)?.author } } }
            SideEffect { pass = { other -> if (access == null || listing == null) null else Grant(access, other.id) { listOf(listing) } } }
            val shut = access?.shut == true
            val blocked = access?.bond?.blocking == true
            // Only their own posts and those they made with others, and only as far as their profile shows them.
            val fresh = access?.sight == Sight.OPEN || listing?.since(asked) == true
            // What Instagram sent for them after the reader asked is enough. Their record can come later, and then the rest may join.
            val open = author != null && !shut && fresh
            Asked(live, more, listing != null && listing.rows.isNotEmpty() && !shut && !fresh)
            val seen = listing?.let { access.rows(it) }.orEmpty()
            val rows = remember(seen, post?.id, author, open) {
                if (!open) emptyList() else seen.filter { row -> row.post?.let { other -> other.id != post.id && (same(other.author, author) || other.with.any { same(it, author) }) } == true }
            }
            val byKey = remember(rows) { rows.associate { it.key to it.post } }
            val viewer = autoPlay(app, live, scroll) { key -> if (key == "post") post else byKey[key]?.let(live.feeds::now)?.takeIf { live.feeds.mark(it).out == null } }
            if (listing != null && open) Ahead(live, listing, more, scroll) { rows.size - scroll.firstVisibleItemIndex < 8 }
            val front = LocalFront.current
            var late by remember { mutableStateOf(false) }
            LaunchedEffect(post == null, front) { late = false; if (front && post == null) { delay(20_000); late = true } }
            CompositionLocalProvider(LocalViewer provides viewer) { LazyColumn(Modifier.fillMaxSize(), scroll, above.space(bottom + 16.dp)) {
                item("post") {
                    if (post != null) PostRow(app, live, post, here, true)
                    else if (late) Blank("This post isn’t here", "It was deleted, or the account is private and you don’t follow it.", action = "Back to Home", broken = true, site = { app.reveal(here, "Post") }) { app.choose(Tab.HOME) }
                    else Bones(count = 1)
                }
                // They need a visit to the person's profile, so nothing goes there before the reader asks.
                if (more == null && from != null) item("more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Button("More posts from ${author.handle}", kind = Kind.LINE, small = true) { asked = System.currentTimeMillis(); next = from } }
                }
                else if (listing != null && shut) item("closed") {
                    Label(if (access.wrong) "The other posts can’t be shown, because Instagram answered with another account." else if (blocked) "You blocked ${author?.handle}, so their other posts aren’t shown." else "This account is private. Follow it to see the other posts.", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp), 15, colors.quiet)
                }
                else if (listing != null) {
                    posts(app, live, rows, more)
                    if (rows.isNotEmpty() || listing.problem.isNotEmpty()) foot(live, listing, more)
                    else if (!open || !listing.known || listing.more) item("coming") { Coming(live, more, listing) }
                }
            } }
        }
    }
}

/** Stands in for the other posts until the first of them comes. They may never come, and the post above is whole without them. */
@Composable
private fun Coming(live: Live, place: Place, listing: Listing) {
    var late by remember(listing) { mutableStateOf(false) }
    val front = LocalFront.current
    LaunchedEffect(listing, front, late) { if (!front) late = false else if (!late) { delay(20_000); late = true } }
    Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), Alignment.Center) {
        if (!late) Ring() else Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Label("More posts didn’t load", size = 15, color = colors.quiet)
            Button(AGAIN, Modifier.padding(top = 8.dp), Kind.LINE, small = true) { late = false; live.actions.scope.launch { live.web.again(place) } }
        }
    }
}
