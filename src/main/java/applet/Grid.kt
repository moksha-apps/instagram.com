package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** One line of a grid: up to three tiles, or a tall tile beside four small ones. [tall] is its side, or -1 without one. */
@Immutable
class Block(val key: String, val tiles: List<Entry>, val tall: Int)

/** Lines are cut from the start, so the ones already on screen stay the same while more arrive. */
fun blocks(rows: List<Entry>): List<Block> {
    val posts = rows.filter { it.post?.cover != null }
    val lines = ArrayList<Block>()
    var at = 0
    var side = 1
    while (at < posts.size) {
        val tall = posts[at].post!!.tall && at + 5 <= posts.size
        val tiles = posts.subList(at, minOf(at + if (tall) 5 else 3, posts.size)).toList()
        lines += Block(tiles[0].key, tiles, if (tall) side else -1)
        if (tall) side = 1 - side
        at += tiles.size
    }
    return lines
}

/** Posts as pictures, three to a line. [films] opens a video among the other videos of the list instead of among its posts. */
@Composable
fun Mosaic(app: App, live: Live, listing: Listing, scroll: LazyListState, place: Place, padding: PaddingValues, title: String, ratio: Float = 1f, films: Boolean = false, pins: Boolean = false, reelsOnly: Boolean = false, head: LazyListScope.() -> Unit = {}) {
    // A post that is no longer saved leaves the grid, and comes back when it is saved again.
    val saved = listing.key == "saved" || listing.key.startsWith("shelf:")
    val query = remember(listing) { TextFieldState() }
    val term = query.text.trim().toString()
    val source = if (!saved) listing.rows else remember(live, listing.rows) { derivedStateOf { listing.rows.filter { row -> row.post?.let { live.feeds.mark(it).saved } != false } } }.value
    val rows = remember(source, term, reelsOnly) {
        when {
            reelsOnly -> source.filter { it.post?.film == true }
            term.isEmpty() -> source
            else -> source.filter { row -> row.post?.let { post ->
                matchesPost(term, post.author.handle, post.caption, post.place, post.sound?.title.orEmpty())
            } == true }
        }
    }
    val lines = remember(rows) { blocks(rows) }
    val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() } / 3
    val filtered = term.isNotEmpty() || reelsOnly
    Ahead(live, listing, place) { !filtered && scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
    LaunchedEffect(scroll, lines, width) {
        val places = HashMap<Any, Int>(lines.size * 2).apply { lines.forEachIndexed { at, line -> put(line.key, at) } }
        snapshotFlow { scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.key }.collectLatest { last ->
            val at = (last?.let(places::get) ?: -1) + 1
            for (line in lines.subList(at, minOf(at + 4, lines.size))) for (tile in line.tiles) tile.post?.cover?.let { app.images.soon(it.url(width), width) }
        }
    }
    val open = { post: Post -> if ((films || post.kind == "reel") && post.film) app.open(ReelsScreen(listing.key, place, title, post.id)) else app.open(PostsScreen(title, listing.key, place, post.id)) }
    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
        head()
        if (saved) item("saved-search") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Search, colors.quiet)
                Typing(query, "Search loaded posts", Modifier.weight(1f).padding(start = 8.dp))
                if (query.text.isNotEmpty()) Tap(Icons.Close, "Clear search") { query.clearText() }
            }
        }
        if (filtered && lines.isEmpty()) item("empty-filter") {
            Label(if (reelsOnly) "No reels in these results." else "No matching posts loaded.", Modifier.padding(16.dp), 15, colors.quiet)
        }
        items(lines, { it.key }, { if (it.tall < 0) "line" else "block" }) { line -> Line(app, live, line, width, ratio, pins, open) }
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
private fun Line(app: App, live: Live, line: Block, width: Int, ratio: Float, pins: Boolean, open: (Post) -> Unit) = Row(Modifier.fillMaxWidth().padding(bottom = Gap), Arrangement.spacedBy(Gap)) {
    if (line.tall < 0) {
        for (tile in line.tiles) tile.post?.let { Tile(app, live, it, width, Modifier.weight(1f).aspectRatio(ratio), pins, open) }
        repeat(3 - line.tiles.size) { Spacer(Modifier.weight(1f)) }
        return@Row
    }
    // The tall tile covers two small ones and the gap between them.
    val small = @Composable {
        for (column in 0..1) Column(Modifier.weight(1f), Arrangement.spacedBy(Gap)) {
            for (row in 0..1) line.tiles[1 + column + row * 2].post?.let { Tile(app, live, it, width, Modifier.fillMaxWidth().aspectRatio(ratio), pins, open) }
        }
    }
    val side: Dp = (LocalConfiguration.current.screenWidthDp.dp - Gap * 2) / 3
    val tall = @Composable { line.tiles[0].post?.let { Tile(app, live, it, width * 2, Modifier.weight(1f).height(side / ratio * 2 + Gap), pins, open) } }
    if (line.tall == 0) { tall(); small() } else { small(); tall() }
}

@Composable
private fun Tile(app: App, live: Live, post: Post, width: Int, modifier: Modifier, pins: Boolean, open: (Post) -> Unit) {
    val cover = post.cover ?: return
    val hidden = app.hideCounts(post)
    val alt = remember(cover.alt, hidden) { mediaDescription(cover.alt, hidden) }
    val label = remember(post, alt) { (if (post.moving) "Video" else if (post.shots.size > 1) "Album" else "Photo") + " by " + post.author.handle + if (alt.isNotEmpty()) ". " + alt else "" }
    val preview = {
        app.show {
            SheetTitle(post.author.handle)
            Picture(cover.url(width * 3), width * 3, Modifier.fillMaxWidth().heightIn(max = 400.dp)
                .aspectRatio(cover.ratio.coerceIn(.8f, 1.91f)).clickable { open(post) }, label = label, fit = true)
            if (post.caption.isNotBlank()) Label(post.caption, Modifier.padding(16.dp), 15, lines = 3)
            SheetRow("Open post", Icons.Photo) { open(post) }
            SheetRow("Post options", Icons.Dots) { app.options(post, Site.post(post.code)) }
        }
    }
    Box(modifier.combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClickLabel = "Preview post", onLongClick = preview) { open(post) }
        .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { open(post); true }; onLongClick("Preview post") { preview(); true } }) {
        Picture(cover.url(width), width, Modifier.fillMaxSize())
        val mark = when { pins && post.pinned -> Icons.Pin; post.moving -> Icons.Reels; post.shots.size > 1 -> Icons.Album; else -> null }
        if (mark != null) Icon(mark, Color.White, Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.Black.copy(.45f), CircleShape).padding(4.dp), 15.dp)
        if (post.film && post.plays > 0 && !hidden) Row(Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(.55f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Play, Color.White, size = 11.dp)
            Label(short(post.plays), Modifier.padding(start = 4.dp), 12, Color.White, FontWeight.Medium, 1)
        }
    }
}

/** The posts of a grid, one under the other, from the one that was tapped. */
@Stable
class PostsScreen(private val title: String, private val list: String, private val from: Place, private val start: String) : Screen {
    override val key = "posts:$list:$start"
    private val filler = Filler(from)
    override val place get() = filler.place
    private var scroll: LazyListState? = null
    private var moved = false

    override suspend fun top(app: App) { scroll?.let { glide(it) } }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(list)
        val scroll = scroll ?: LazyListState(listing.rows.indexOfFirst { it.key == start }.coerceAtLeast(0)).also { scroll = it }
        // Fresh rows can replace the stored ones a few at a time. The tapped post stays in place until the reader scrolls.
        LaunchedEffect(listing) {
            if (moved) return@LaunchedEffect
            val hold = launch { snapshotFlow { listing.rows.indexOfFirst { it.key == start } }.drop(1).collect { if (it >= 0) scroll.requestScrollToItem(it) } }
            snapshotFlow { scroll.isScrollInProgress }.first { it }
            moved = true
            hold.cancel()
        }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        Box(Modifier.fillMaxSize()) {
            filler.Fill(live, scroll) { listing.rows.getOrNull(scroll.firstVisibleItemIndex)?.post }
            Timeline(app, live, listing, scroll, from, PaddingValues(top = top, bottom = bottom))
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, title) }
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

/** Turns true when a list has had its time to [wait] and still no answer. Set it to false to wait again. */
@Composable
fun late(listing: Listing, wait: Long = 25_000): MutableState<Boolean> {
    val late = remember(listing) { mutableStateOf(false) }
    LaunchedEffect(listing, listing.known, late.value) { if (listing.known) late.value = false else if (!late.value) { delay(wait); late.value = true } }
    return late
}

/** A list in each of its states. [bones] is drawn while the first answer is awaited, and [rows] once there are some. */
@Composable
fun Stated(live: Live, listing: Listing, place: Place, modifier: Modifier, empty: Pair<String, String>, bones: @Composable () -> Unit, act: String = "", run: () -> Unit = {}, rows: @Composable () -> Unit) {
    // The second page has to be opened first.
    val late = late(listing, if (place.desk) 45_000 else 25_000)
    when {
        listing.rows.isNotEmpty() -> rows()
        listing.problem.isNotEmpty() || late.value -> Blank("This didn’t load", problem(listing), modifier, "Try again") { late.value = false; listing.problem = ""; listing.known = false; live.actions.scope.launch { live.actions.again(place) } }
        !listing.known -> Box(modifier) { bones() }
        else -> Blank(empty.first, empty.second, modifier, act, run = run)
    }
}
