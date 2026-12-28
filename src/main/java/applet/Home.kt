package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One of the three lists behind the title. */
private class Shelf(val label: String, val note: String, val glyph: Glyph, val place: Place) { val scroll by lazy(LazyThreadSafetyMode.NONE) { LazyListState() } }

/** A long way up is jumped, so it always takes the same short time. */
suspend fun glide(scroll: LazyListState) {
    if (scroll.firstVisibleItemIndex > 6) scroll.scrollToItem(6)
    scroll.animateScrollToItem(0)
}

@Stable
class HomeScreen : Screen {
    override val key = "home"
    private val shelves = listOf(
        Shelf("Home", "What Instagram picks for you", Icons.Home, Site.home),
        Shelf("Following", "Newest first, from people you follow", Icons.People, Site.following),
        Shelf("Favorites", "Newest first, from your favorites", Icons.Star, Site.favorites),
    )
    private var chosen by mutableIntStateOf(0)
    private val shelf get() = shelves[chosen]
    private val stories = LazyListState()
    override val place get() = shelf.place

    override fun back(): Boolean = (chosen != 0).also { chosen = 0 }

    override suspend fun top(app: App) {
        val live = app.live ?: return
        val listing = live.feeds.follow(place.list)
        if (listing.waiting.isNotEmpty()) live.feeds.show(listing)
        glide(shelf.scroll)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val shelf = shelf
        val listing = live.feeds.follow(shelf.place.list)
        val padding = PaddingValues(top = status + BarHeight, bottom = bottom)
        val late = late(listing)
        val pull = rememberPull(live to shelf) { live.actions.refresh(listing, shelf.place) }
        Box(Modifier.fillMaxSize()) {
            key(shelf) {
                Pulled(pull, status + BarHeight) {
                    when {
                        listing.rows.isNotEmpty() -> Timeline(app, live, listing, shelf.scroll, shelf.place, padding) {
                            if (shelf === shelves[0]) {
                                item("tray", "tray") { Tray(app, live) }
                                if (!app.alerts.offered) item("alerts") { OfferAlerts(app) }
                            }
                        }
                        listing.problem.isNotEmpty() || late.value -> Blank("Couldn’t load your posts", problem(listing), Modifier.padding(padding), "Try again") { late.value = false; pull.run() }
                        !listing.known -> Column(Modifier.padding(padding)) { if (shelf === shelves[0]) Tray(app, live); Bones() }
                        shelf === shelves[2] -> Blank("No favorites yet", "Add people to your favorites to see their newest posts here.", Modifier.padding(padding), "Choose favorites") { favorites(app, live) }
                        else -> Blank("Nothing here yet", "Follow a few people to fill this page.", Modifier.padding(padding), "Find people") { app.suggestions() }
                    }
                }
            }
            Bar(app, live)
            Waiting(app, live, status)
        }
    }

    @Composable
    private fun Bar(app: App, live: Live) = Box(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * BarHeight.toPx() }.background(colors.page).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Choose a list", role = Role.DropdownList) { app.show { Choose(app, live) } }.heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Label(shelf.label, Modifier.semantics { heading() }, 24, colors.strong, FontWeight.Bold, 1, height = 30f)
                Icon(Icons.Down, colors.quiet, Modifier.padding(start = 4.dp, top = 2.dp), 18.dp)
            }
            Spacer(Modifier.weight(1f))
            val avatar = live.account.self?.avatar.orEmpty()
            Box(Modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = "Switch account") { app.accountsMenu() }
                .semantics { contentDescription = "Accounts" }, Alignment.Center) {
                if (avatar.isEmpty()) Icon(Icons.Person, colors.strong) else Avatar(avatar, 28.dp)
            }
            Tap(Icons.Create, "Create") { app.create() }
            Box(contentAlignment = Alignment.Center) {
                val count = live.account.self?.activity ?: 0
                Tap(Icons.Heart, if (count > 0) "Activity, $count new" else "Activity") { app.activity() }
                Badge(count, Modifier.offset(10.dp, (-9).dp).clearAndSetSemantics { })
            }
        }
    }

    @Composable
    private fun Choose(app: App, live: Live) {
        Shelves(app)
        SheetRow("Choose favorites", Icons.Star) { favorites(app, live) }
        SuggestionAction(app)
    }

    private fun favorites(app: App, live: Live) {
        app.open(FavoritesScreen(live.account.self ?: return, shelves[2].place))
    }

    @Composable
    private fun Shelves(app: App) = shelves.forEachIndexed { index, shelf ->
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).selectable(index == chosen, role = Role.RadioButton) { chosen = index; app.bars.show(); app.hide() }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(shelf.glyph, if (index == chosen) colors.action else colors.strong)
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Label(shelf.label, size = 17, color = colors.strong, weight = FontWeight.SemiBold)
                Label(shelf.note, size = 13, color = colors.quiet)
            }
            if (index == chosen) Icon(Icons.Check, colors.action)
        }
    }

    @Composable
    private fun Tray(app: App, live: Live) {
        val tray = live.feeds.follow("tray")
        val self = live.account.self
        if (tray.rows.isEmpty() && !tray.known) return TrayBones()
        LazyRow(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), stories, PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val own = tray.rows.find { it.key == self?.id }
            item("own") {
                Box {
                    Story("Your story", self?.avatar.orEmpty(), own != null && fresh(live, own)) { if (own != null) app.story(tray, own) else app.make(Make.STORY) }
                    if (own == null) Icon(Icons.Plus, colors.onAction, Modifier.align(Alignment.TopCenter).offset(24.dp, 52.dp).background(colors.page, CircleShape).padding(2.dp).background(colors.action, CircleShape).padding(4.dp), 14.dp)
                }
            }
            items(tray.rows.filter { it !== own }, { it.key }) { row -> row.person?.let { who -> Story(who.handle, who.avatar, fresh(live, row), row.data.optBoolean("close")) { app.story(tray, row) } } }
        }
    }

    private fun fresh(live: Live, row: Entry) = row.data.optLong("latest") > maxOf(row.data.optLong("seen"), live.feeds.looked.seen[row.key] ?: 0)

    @Composable
    private fun Story(name: String, face: String, fresh: Boolean, close: Boolean = false, open: () -> Unit) =
        Column(Modifier.width(80.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open story", role = Role.Button, onClick = open)
            .semantics(mergeDescendants = true) { stateDescription = if (fresh) "New story" else "Seen" }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Ringed(face, 72.dp, fresh)
                if (close) Icon(Icons.StarFill, colors.onMark, Modifier.align(Alignment.BottomEnd).background(colors.mark, CircleShape).padding(4.dp), 12.dp, "Close friends")
            }
            Label(name, Modifier.padding(top = 4.dp).fillMaxWidth(), 12, if (fresh) colors.strong else colors.quiet, lines = 1, align = TextAlign.Center)
        }

    /** New posts wait behind this pill, so the page never moves by itself. */
    @Composable
    private fun BoxScope.Waiting(app: App, live: Live, status: Dp) {
        val shelf = shelf
        val listing = live.feeds.follow(shelf.place.list)
        val shown = remember { Animatable(0f) }
        val visible = listing.waiting.isNotEmpty()
        LaunchedEffect(visible) { if (visible || shown.value > 0f) shown.animateTo(if (visible) 1f else 0f, Motion.rise()) }
        if (shown.value == 0f && !visible) return
        val scope = rememberCoroutineScope()
        val faces = remember(listing.waiting) { listing.waiting.mapNotNull { it.post?.author?.avatar }.distinct().take(3) }
        Row(Modifier.align(Alignment.TopCenter).padding(top = status + 8.dp).graphicsLayer {
            // At the top of the page it waits below the stories instead of covering them.
            val stories = shelf.scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "tray" }?.let { maxOf(0, it.offset + it.size) } ?: 0
            translationY = stories + (1f - app.bars.level) * BarHeight.toPx() - (1f - shown.value) * 80.dp.toPx()
            alpha = shown.value
        }.shadow(6.dp, CircleShape).clip(CircleShape).background(colors.action).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Show new posts", role = Role.Button) {
            scope.launch { live.feeds.show(listing); app.bars.show(); glide(shelf.scroll) }
        }.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) { for (face in faces) Avatar(face, 26.dp, Modifier.border(1.5.dp, colors.action, CircleShape)) }
            Label("New posts", Modifier.padding(start = 8.dp), 14, colors.onAction, FontWeight.SemiBold, 1)
            Icon(Icons.ArrowUp, colors.onAction, Modifier.padding(start = 6.dp), 16.dp)
        }
    }
}

/** What to say when a list could not be read. */
fun problem(listing: Listing) = when (listing.problem) {
    "limit" -> "Instagram is limiting how much you can read for now. Try again later."
    "changed" -> "Instagram answered in a way this app does not understand."
    else -> "Check the connection, then try again."
}

@Composable
fun TrayBones() {
    val fill = colors.field
    Spacer(Modifier.fillMaxWidth().height(116.dp).drawBehind {
        drawIntoCanvas { drawStoryPlaces(it.nativeCanvas, size.width, density, fill.argb()) }
    })
}
