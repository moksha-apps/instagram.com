package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.launch

/** One of the lists behind the title. */
private class Shelf(val title: String, val label: String, val glyph: Glyph, val place: Place) { val scroll by lazy(LazyThreadSafetyMode.NONE) { postList() } }

/** A long way up is jumped, so it always takes the same short time. */
suspend fun glide(scroll: LazyListState) {
    if (scroll.firstVisibleItemIndex > 6) scroll.scrollToItem(6)
    scroll.animateScrollToItem(0)
}

/** Shows the posts that were waiting, and goes up to them. */
private suspend fun toNew(live: Live, place: Place, scroll: LazyListState) {
    val listing = live.feeds.follow(place.list)
    if (listing.waiting.isNotEmpty()) live.feeds.show(listing)
    glide(scroll)
}

@Stable
class HomeScreen : Screen {
    override val key = "home"
    private val shelves = listOf(
        Shelf("Instagram", "For you", Icons.Home, Site.home),
        Shelf("Following", "Following", Icons.People, Site.following),
    )
    private var chosen by mutableIntStateOf(0)
    private val shelf get() = shelves[chosen]
    private val stories = LazyListState()
    override val place get() = shelf.place
    override val inner get() = chosen != 0

    override fun back(): Boolean = (chosen != 0).also { chosen = 0 }

    override suspend fun top(app: App) { toNew(app.live ?: return, place, shelf.scroll) }

    @Composable
    override fun Draw(app: App, live: Live) {
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val shelf = shelf
        val listing = live.feeds.follow(shelf.place.list)
        val late = late(listing)
        val pull = rememberPull(live to shelf) { live.actions.refresh(listing, shelf.place) }
        val seen = remember(shelf) { Animatable(if (shelf === shelves[0]) 1f else 0f) }
        LaunchedEffect(shelf) { seen.animateTo(1f, Motion.tab()) }
        LaunchedEffect(live, listing, listing.rows.isNotEmpty()) {
            if (listing.rows.isNotEmpty() && shelf.place == Site.home) Journey.mark("homeRows")
        }
        if (!app.alerts.offered && listing.rows.isNotEmpty()) OfferAlerts(app)
        // Combine restored attempts and wait for a free notice slot. Never resize the feed.
        val batch = live.actions.reminders
        val available = LocalFront.current && app.fronted && app.sheet == null &&
            app.question == null && app.toast == null && app.visits.top === this
        val idle = available && shelf.place == Site.home && listing.rows.isNotEmpty() &&
            app.net.wifi && !shelf.scroll.isScrollInProgress && !stories.isScrollInProgress &&
            app.visits.still && app.menu == null && app.images.shortage == 0
        val proof by live.account.proof.collectAsState()
        LaunchedEffect(live, idle, proof, app.net.unmetered) {
            if (idle && proof != 0L) {
                kotlinx.coroutines.delay(1_500)
                live.discovery.prepare(live)
                if (app.fronted && app.visits.top === this@HomeScreen && app.net.wifi) live.desk.warm()
            }
        }
        LaunchedEffect(live, batch, available) {
            if (!available || batch.isEmpty()) return@LaunchedEffect
            kotlinx.coroutines.delay(500)
            val one = batch.singleOrNull()
            val message = if (one == null) "Instagram didn’t confirm ${batch.size} earlier changes"
                else "Instagram didn’t confirm your earlier ${one.word}"
            app.tell(message, "Check") {
                if (app.live === live && app.fronted) {
                    if (one != null && one in live.actions.outstanding) app.review(one)
                    else app.unconfirmed()
                }
            }
            live.actions.notified(batch)
        }
        // Under the clock the bar gives way to plain paper, so nothing is written over the time.
        Headed({
            Bar(app, live)
            AnimatedVisibility(!app.net.on, enter = Motion.open, exit = Motion.shut) { Banner(stale(listing), Icons.Offline) }
            Unread(app)
            Departing(app)
            when {
                live.actions.unavailable -> Unopened(live, Modifier)
                live.actions.damaged -> Damaged(live, Modifier)
            }
        }, Modifier.graphicsLayer { translationY = -app.bars.level * app.bars.travel }) { above ->
            val padding = above.space(bottom)
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = seen.value }) {
                key(shelf) {
                    Pulled(pull, above) {
                        when {
                            listing.rows.isNotEmpty() -> Timeline(app, live, listing, shelf.scroll, shelf.place, padding, gone = { app.bars.level * app.bars.travel }) {
                                if (shelf === shelves[0]) {
                                    item("tray", "tray") { Tray(app, live) }
                                }
                            }
                            listing.problem.isNotEmpty() || late.value -> Failed(app, listing, shelf.place, Modifier.padding(padding)) { late.value = false; pull.run() }
                            !listing.known -> Column(Modifier.padding(padding)) { if (shelf === shelves[0]) Tray(app, live); Bones() }
                            else -> Blank("Nothing here yet", "Follow a few people and their posts show up here.", Modifier.padding(padding), "Find people") { app.suggestions() }
                        }
                    }
                }
            }
            Waiting(app, live, shelf.place, shelf.scroll, above)
        }
    }

    @Composable
    private fun Bar(app: App, live: Live) = Row(Modifier.fillMaxWidth().onSizeChanged { app.bars.travel = it.height.toFloat() }.line().heightIn(min = BarHeight).padding(end = 6.dp).off(guard = false) { app.bars.gone }.graphicsLayer { alpha = (1f - app.bars.level * Bars.FADE).coerceAtLeast(0f) }, verticalAlignment = Alignment.CenterVertically) {
        val spot = remember { Spot() }
        Row(Modifier.weight(1f).padding(start = 8.dp)) {
            Row(Modifier.spot(spot).clip(Control).clickable(onClickLabel = "Choose a feed", role = Role.DropdownList) { app.menu(spot) { Feeds(app, live) } }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                AnimatedContent(shelf.title, Modifier.weight(1f, false), { Motion.swap() }, label = "feed") { Label(it, Modifier.semantics { heading() }, 24, colors.strong, FontWeight.Bold, 1, height = 28f, tracking = (-.02).em) }
                Icon(Icons.Down, colors.quiet, size = 18.dp)
            }
        }
        Tap(Icons.Plus, "New") { app.create() }
        val count = live.account.self?.activity ?: 0
        Box(contentAlignment = Alignment.Center) {
            Tap(Icons.Heart, if (count > 0) "Notifications, $count new" else "Notifications") { app.activity() }
            Badge(count, Modifier.offset(11.dp, (-10).dp).clearAndSetSemantics { })
        }
        val avatar = live.account.self?.avatar.orEmpty()
        val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Box(Modifier.size(48.dp).clickable(source, null, role = Role.Button, onClickLabel = "Switch account") { app.accountsMenu() }.give(source)
            .semantics { contentDescription = "Accounts" }, Alignment.Center) { if (avatar.isEmpty()) Icon(Icons.Person, colors.strong) else Avatar(avatar, 30.dp) }
    }

    @Composable
    private fun Feeds(app: App, live: Live) {
        shelves.forEachIndexed { index, shelf -> MenuRow(app, shelf.label, shelf.glyph, index == chosen) { chosen = index; app.bars.show() } }
        MenuRow(app, "Favorites", Icons.Star) { app.open(FavoritePostsScreen()) }
    }

    @Composable
    private fun Tray(app: App, live: Live) {
        val tray = live.feeds.follow("tray")
        val self = live.account.self
        if (tray.rows.isEmpty() && !tray.known) return TrayBones()
        LazyRow(Modifier.fillMaxWidth().line().padding(top = 4.dp, bottom = 8.dp), stories, PaddingValues(horizontal = 11.dp)) {
            val own = tray.rows.find { it.key == self?.id && !it.past }
            item("own") { Story(app, "own", "Your story", self?.avatar.orEmpty(), own != null && fresh(live, own), add = own == null) { if (own != null) app.story(tray, own) else app.make(Make.STORY) } }
            items(tray.rows.filter { it.key != self?.id && !it.past }, { it.key }) { row -> row.person?.let { who -> Story(app, row.key, who.handle, who.avatar, fresh(live, row), row.data.optBoolean("close")) { app.story(tray, row) } } }
        }
    }

    private fun fresh(live: Live, row: Entry) = row.data.optLong("latest") > maxOf(row.data.optLong("seen"), live.feeds.looked.seen[row.key] ?: 0)

    @Composable
    private fun Story(app: App, id: String, name: String, face: String, fresh: Boolean, close: Boolean = false, add: Boolean = false, open: () -> Unit) {
        val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Column(Modifier.width(78.dp).clickable(source, null, onClickLabel = if (add) "Add to your story" else "Open story", role = Role.Button, onClick = open)
            .semantics(mergeDescendants = true) { if (!add) stateDescription = if (fresh) "New story" else "Seen" }, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.give(source, .06f)) {
                Ringed(face, 68.dp, fresh, Modifier.origin(app, "story:$id"))
                if (add) Mark(Icons.Plus, colors.action, colors.onAction)
                else if (close) Mark(Icons.StarFill, colors.mark, colors.onMark, "Close friends")
            }
            Tight(1.2f) { Label(name, Modifier.padding(top = 4.dp).width(70.dp), 12.5f, if (fresh || add) colors.strong else colors.quiet, lines = 1, align = TextAlign.Center, height = 17f) }
        }
    }

    /** The small square at the lower edge of a face. */
    @Composable
    private fun BoxScope.Mark(glyph: Glyph, fill: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color, label: String? = null) =
        Icon(glyph, ink, Modifier.align(Alignment.BottomEnd).background(colors.page, Control).padding(2.dp).background(fill, Control).padding(2.dp), 14.dp, label)
}

/** The posts of the people the reader picked, newest first. */
@Stable
class FavoritePostsScreen : Screen {
    override val key = "favorite posts"
    override val place = Site.favorites
    private val scroll = postList()

    override suspend fun top(app: App) { toNew(app.live ?: return, place, scroll) }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val late = late(listing)
        val pull = rememberPull(live) { live.actions.refresh(listing, place) }
        val choose = { live.account.self?.let { app.open(ChosenScreen(it, Tie.FAVORITE, place)) }; Unit }
        val padding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
            TopBar(app, "Favorites") { Tap(Icons.Edit, "Choose favorites", action = choose) }
            Box(Modifier.weight(1f).clipToBounds()) {
                Pulled(pull) {
                    when {
                        listing.rows.isNotEmpty() -> Timeline(app, live, listing, scroll, place, padding) { item("why") { Context(Icons.Star, "From your favorites") } }
                        listing.problem.isNotEmpty() || late.value -> Failed(app, listing, place, Modifier.padding(padding)) { late.value = false; pull.run() }
                        !listing.known -> Bones(Modifier.padding(padding))
                        else -> Blank("No favorites yet", "Add people whose posts you never want to miss. They aren’t told.", Modifier.padding(padding), "Choose people", run = choose)
                    }
                }
                Waiting(app, live, place, scroll)
            }
        }
    }
}

/** New posts wait behind this button, so the page never moves by itself. */
@Composable
private fun BoxScope.Waiting(app: App, live: Live, place: Place, scroll: LazyListState, above: Above? = null) {
    val listing = live.feeds.follow(place.list)
    val shown = remember { Animatable(0f) }
    val visible = listing.waiting.isNotEmpty()
    val away = LocalAway.current
    LaunchedEffect(visible) { if (away.value) shown.snapTo(if (visible) 1f else 0f) else if (visible || shown.value > 0f) shown.animateTo(if (visible) 1f else 0f, if (visible) Motion.rise() else Motion.fall()) }
    if (shown.value == 0f && !visible) return
    val scope = rememberCoroutineScope()
    Button("New posts", Modifier.align(Alignment.TopCenter).then(if (above == null) Modifier else Modifier.padding(above.space())).padding(top = 4.dp).graphicsLayer {
        translationY = -(1f - shown.value) * 40.dp.toPx() - (if (above == null) 0f else app.bars.level * app.bars.travel)
        alpha = shown.value
    }, glyph = Icons.ArrowUp, small = true) { scope.launch { app.bars.show(); toNew(live, place, scroll) } }
}

/** What to say when a list could not be read. */
fun problem(listing: Listing) = when (listing.problem) {
    "limit" -> "Instagram is limiting how much you can read for now. Try again later."
    "changed" -> "This version can’t read them yet. An update usually follows within a day."
    else -> "Check the connection, then try again."
}

/** A feed that did not arrive, and the page it should have come from. */
@Composable
private fun Failed(app: App, listing: Listing, place: Place, modifier: Modifier, again: () -> Unit) = Blank(
    when { listing.problem == "changed" -> "Instagram changed its pages"; !app.net.on -> "You’re offline"; else -> "Your feed didn’t load" },
    problem(listing), modifier, AGAIN, site = { app.reveal(place, "Instagram") }, run = again)

private fun stale(listing: Listing): String {
    val past = if (listing.at > 0) ago(listing.at) else ""
    return when { past.isEmpty() -> "You’re offline."; past == "now" -> "You’re offline. Showing the posts from a moment ago."; else -> "You’re offline. Showing posts from ${spoken(past)} ago." }
}

/** "20m" as it is said. */
private fun spoken(past: String): String {
    val unit = when (past.last()) { 'm' -> "minute"; 'h' -> "hour"; 'd' -> "day"; else -> return past }
    val count = past.dropLast(1).toIntOrNull() ?: return past
    return "$count $unit" + if (count == 1) "" else "s"
}

@Composable
fun TrayBones() {
    val fill = colors.fog
    Spacer(Modifier.fillMaxWidth().line().height(TRAY.dp).drawBehind {
        drawIntoCanvas { drawStoryPlaces(it.nativeCanvas, size.width, density, fill.argb()) }
    })
}
