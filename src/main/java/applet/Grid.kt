package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** One line of a grid. Two lines with the same posts are equal, so more posts below build none of the lines above again. */
@Immutable
private data class Block(val key: String, val tiles: List<Entry>)

/** Lines are cut from the start, so the ones already on screen stay the same while more arrive. */
private fun blocks(rows: List<Entry>): List<Block> = rows.filter { it.post?.cover != null }.chunked(3).map { Block(it[0].key, it) }

/** Posts as pictures, three to a line. [access] says which of them the reader may see, here and on the pages they open. [films] opens a video among the other videos of the list instead of among its posts. */
@Composable
fun Mosaic(app: App, live: Live, listing: Listing, scroll: LazyListState, place: Place, padding: PaddingValues, title: String, ratio: Float = 1f, films: Boolean = false, pins: Boolean = false, reelsOnly: Boolean = false, find: Boolean = false, badge: Glyph? = null, access: Access? = null, head: LazyListScope.() -> Unit = {}) {
    // A post that is no longer saved, or that the reader did not want, leaves the grid. It comes back when that is undone.
    val saved = listing.key == "saved" || listing.key.startsWith("shelf:")
    val query = remember(listing) { TextFieldState() }
    val term = if (find) query.text.trim().toString() else ""
    val all by remember(listing, access) { derivedStateOf { access.rows(listing) } }
    val source = if (!saved && place != Site.explore) all else remember(live, all) { derivedStateOf { all.filter { row -> row.post?.let { val mark = live.feeds.mark(it); if (saved) mark.saved else mark.out == null && !app.gone(live, it) } != false } } }.value
    val rows = remember(source, term, reelsOnly) {
        if (!reelsOnly && term.isEmpty()) source
        else source.filter { row -> row.post?.let { post ->
            (!reelsOnly || post.film) && (term.isEmpty() || matchesPost(term, post.author.handle, post.caption, post.place, post.sound?.title.orEmpty()))
        } == true }
    }
    val lines = remember(rows) { blocks(rows) }
    val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() } / 3
    val filtered = term.isNotEmpty() || reelsOnly
    Ahead(live, listing, place, scroll) { !filtered && scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
    val away = LocalAway.current
    val early = rememberEarly(app)
    LaunchedEffect(scroll, lines, width) {
        val places = HashMap<Any, Int>(lines.size * 2).apply { lines.forEachIndexed { at, line -> put(line.key, at) } }
        snapshotFlow { if (away.value || scroll.isScrollInProgress) Unit else scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.key }.collectLatest { last ->
            if (last == Unit) return@collectLatest
            val at = (last?.let(places::get) ?: -1) + 1
            for (line in lines.subList(at, minOf(at + (if (app.net.wifi && app.images.shortage == 0) 2 else 1), lines.size))) for (tile in line.tiles) tile.post?.cover?.let { early.soon(it.url(width), width) }
        }
    }
    val open = { post: Post -> if ((films || post.kind == "reel") && post.film) app.open(ReelsScreen(listing.key, place, title, post.id, access = access)) else app.open(PostsScreen(title, listing.key, place, post.id, access)) }
    // The list can change while one of its posts is held.
    val there = { post: Post -> access.rows(listing).any { it.post?.id == post.id } }
    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
        head()
        if (find) item("find") {
            SearchField(query, "Search loaded posts", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (filtered && lines.isEmpty()) item("empty-filter") {
            Label(if (term.isEmpty()) "No reels loaded yet." else "No matches in what has loaded.", Modifier.padding(16.dp), 15, colors.quiet)
        }
        items(lines, { it.key }, { "line" }) { line -> Line(app, live, line, place, width, ratio, pins, badge, there, open) }
        if (filtered) loadMatches(live, listing, place) else foot(live, listing, place)
    }
}

fun LazyListScope.loadMatches(live: Live, listing: Listing, place: Place) {
    if (listing.more && !listing.loading && listing.problem.isEmpty()) item("load-matches") {
        SheetRow("Load more results", Icons.Down) { live.actions.more(listing, place) }
    } else foot(live, listing, place)
}

private val Gap = 2.dp

@Composable
private fun Line(app: App, live: Live, line: Block, place: Place, width: Int, ratio: Float, pins: Boolean, badge: Glyph?, there: (Post) -> Boolean, open: (Post) -> Unit) = Row(Modifier.fillMaxWidth().padding(bottom = Gap), Arrangement.spacedBy(Gap)) {
    for (tile in line.tiles) tile.post?.let { Tile(app, live, it, place, width, Modifier.weight(1f).aspectRatio(ratio), pins, badge, there, open) }
    repeat(3 - line.tiles.size) { Spacer(Modifier.weight(1f)) }
}

@Composable
private fun Tile(app: App, live: Live, post: Post, place: Place, width: Int, modifier: Modifier, pins: Boolean, badge: Glyph?, there: (Post) -> Boolean, open: (Post) -> Unit) {
    val cover = post.cover ?: return
    val hidden = app.hideCounts(post)
    val alt = remember(cover.alt, hidden) { mediaDescription(cover.alt, hidden) }
    val label = remember(post, alt) { (if (post.moving) "Video" else if (post.shots.size > 1) "Album" else "Photo") + " by " + post.author.handle + if (alt.isNotEmpty()) ". " + alt else "" }
    val source = remember { MutableInteractionSource() }
    val preview = { app.peek("shot:${cover.id}", post, { there(post) }) { Peek(app, live, post, cover, place, label, open) } }
    Box(modifier.origin(app, "shot:${cover.id}").combinedClickable(source, LocalIndication.current, role = Role.Button, onLongClickLabel = "Preview post", onLongClick = preview) { open(post) }
        .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { open(post); true }; onLongClick("Preview post") { preview(); true } }) {
        Picture(cover.url(width), width, Modifier.fillMaxSize())
        val mark = when { badge != null -> badge; pins && post.pinned -> Icons.Pin; post.moving -> Icons.Reels; post.shots.size > 1 -> Icons.Album; else -> null }
        if (mark != null) Icon(mark, OnPlate, Modifier.align(Alignment.TopEnd).padding(6.dp).background(Plate, RoundedCornerShape(2.dp)).padding(4.dp), 14.dp)
        if (post.film && post.plays > 0 && !hidden) Plated(short(post.plays), Modifier.align(Alignment.BottomStart).padding(6.dp), Icons.Play)
    }
}

/** A picture of a grid up close while it is held, with the few things one may want without opening it. */
@Composable
internal fun Peek(app: App, live: Live, post: Post, cover: Shot, place: Place, label: String, open: (Post) -> Unit) {
    val mark = live.feeds.mark(post)
    val own = post.author.id == live.account.self?.id
    if (post.author.handle.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Avatar(post.author.avatar, 30.dp)
        Label(post.author.handle, Modifier.weight(1f), 14.5f, colors.strong, FontWeight.Bold, 1)
    }
    Picture(cover.url(1080), 1080, Modifier.fillMaxWidth().aspectRatio(cover.ratio.coerceIn(.9f, 1.91f)).clickable { app.shut(); open(post) }, label = label)
    MenuRow(app, if (mark.liked) "Unlike" else "Like", if (mark.liked) Icons.HeartFill else Icons.Heart) { live.actions.like(post) }
    if (post.author.handle.isNotEmpty()) MenuRow(app, "See profile", Icons.Person) { app.person(post.author.handle) }
    if (!post.noShare) MenuRow(app, "Share", Icons.Plane) { app.share(post) }
    if (place == Site.explore && !own) MenuRow(app, "Not interested", Icons.EyeOff) {
        app.unwanted(live, post, true)
        app.undo("Post hidden on this phone") { app.unwanted(live, post, false) }
    }
}

/** The posts of a grid, one under the other, from the one that was tapped. [access] says which of them the reader may see. */
@Stable
class PostsScreen(private val title: String, private val list: String, private val from: Place, private val start: String, private val access: Access? = null) : Screen {
    override val key = "posts:$list:$start"
    private val filler = Filler(from)
    override val place get() = filler.place
    private var scroll: LazyListState? = null
    /** The post the reader is at, by its ID. */
    private var at = start
    private var moved = false
    private var ids = emptyMap<Any, String>()
    private var pass: (Post) -> Grant? = { null }
    override fun grants(post: Post) = pass(post)

    override suspend fun top(app: App) { scroll?.let { glide(it) } }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(list)
        SideEffect { pass = { post -> access?.let { Grant(it, post.id) { listOf(listing) } } } }
        val rows = remember(listing) { derivedStateOf { access.rows(listing) } }.value
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        // A newer list may move the post the reader is at, and never puts another one in its place.
        val spot = Snapshot.withoutReadObservation {
            val laid = scroll?.layoutInfo
            if (moved && laid != null) laid.visibleItemsInfo.lastOrNull { it.offset <= (laid.viewportStartOffset + laid.viewportEndOffset) / 2 && it.key in ids }?.let { at = ids.getValue(it.key) }
            val spot = rows.indexOfFirst { it.post?.id == at }
            val old = laid?.visibleItemsInfo?.firstOrNull { ids[it.key] == at }
            if (spot >= 0 && old != null && laid.visibleItemsInfo[0].let { old.index != spot || rows.getOrNull(it.index)?.key != it.key }) scroll?.requestScrollToItem(spot, -old.offset)
            spot
        }
        if (spot >= 0) ids = remember(rows) { rows.mapNotNull { row -> row.post?.let { row.key to it.id } }.toMap() }
        val scroll = if (spot < 0) null else scroll ?: postList(spot).also { scroll = it }
        if (scroll == null) return Headed({ TopBar(app, title) }) { above ->
            val room = Modifier.padding(above.space(bottom))
            val gone = "This post isn’t here any more" to "The list changed since you opened it. Go back to see what is in it now."
            if (access?.shut == true) Closed(access, room) else Stated(live, listing, from, room, gone, { Bones() }) { Blank(gone.first, gone.second, room) }
        }
        LaunchedEffect(scroll) { snapshotFlow { scroll.isScrollInProgress }.first { it }; moved = true }
        Headed({ TopBar(app, title) }) { above ->
            filler.Fill(live, scroll) { rows.getOrNull(scroll.firstVisibleItemIndex)?.post }
            if (access?.shut == true) Closed(access, Modifier.padding(above.space(bottom)))
            else Timeline(app, live, listing, scroll, from, above.space(bottom), rows)
        }
    }
}

/** Saved posts and collections come without their date and without what the reader did with them. The post that is read then brings its own page to the front, which has the rest. */
class Filler(private val from: Place) {
    private var post by mutableStateOf<Post?>(null)
    val place get() = post?.let { Site.post(it.code, true) } ?: from

    @Composable
    fun Fill(live: Live, state: ScrollableState, current: () -> Post?) {
        val front = LocalFront.current
        val latest by rememberUpdatedState(current)
        LaunchedEffect(front, live, state) {
            if (front) snapshotFlow { latest()?.takeIf { !state.isScrollInProgress && live.feeds.now(it).scant } }.collectLatest { found ->
                post = null
                if (found == null) return@collectLatest
                delay(400)
                post = found
                live.feeds.fill(found)
                post = null
            }
        }
    }
}

/** Turns true when a list has had its time to [wait] and still no answer. Set it to false to wait again. Out of sight no time runs, and it starts over. */
@Composable
fun late(listing: Listing, wait: Long = 25_000): MutableState<Boolean> {
    val late = remember(listing) { mutableStateOf(false) }
    val front = LocalFront.current
    LaunchedEffect(listing, listing.known, front, late.value) { if (listing.known || !front) late.value = false else if (!late.value) { delay(wait); late.value = true } }
    return late
}

/** A list in each of its states. [bones] is drawn while the first answer is awaited, and [rows] once there are some. */
@Composable
fun Stated(live: Live, listing: Listing, place: Place, modifier: Modifier, empty: Pair<String, String>, bones: @Composable () -> Unit, act: String = "", run: () -> Unit = {}, broken: Pair<String, String>? = null, rows: @Composable () -> Unit) {
    // The second page has to be opened first.
    val late = late(listing, if (place.desk) 45_000 else 25_000)
    when {
        listing.rows.isNotEmpty() -> rows()
        listing.problem.isNotEmpty() || late.value -> Blank(broken?.first ?: "This didn’t load", broken?.second?.takeIf { listing.problem != "limit" && listing.problem != "changed" } ?: problem(listing), modifier, AGAIN, site = { live.app.reveal(place, "Instagram") }) { late.value = false; listing.problem = ""; listing.known = false; live.actions.scope.launch { live.actions.again(place) } }
        !listing.known -> Box(modifier) { bones() }
        else -> Blank(empty.first, empty.second, modifier, act, run = run)
    }
}
