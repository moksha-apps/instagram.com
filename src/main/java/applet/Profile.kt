package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*

private enum class Part(val label: String, val glyph: Glyph, val path: String, val ratio: Float, val badge: Glyph?) {
    POSTS("Posts", Icons.Grid, "", 1f, null),
    REELS("Reels", Icons.Reels, "reels", .62f, null),
    REPOSTS("Reposts", Icons.Repost, "reposts", 1f, Icons.Repost),
    TAGGED("Tagged", Icons.PersonTab, "tagged", 1f, Icons.Person)
}

/** How far the header has gone up. 0 is open, and at [range] only the bar and the tabs are left. */
@Stable
private class Fold {
    var shift by mutableFloatStateOf(0f)
    var range = 0f
        private set

    /** The header grows as its facts arrive. A closed one stays closed. */
    fun resize(to: Float) {
        if (to == range) return
        val closed = range > 0f && shift >= range
        range = to
        if (closed || shift > to) shift = to
    }
}

/** The header goes up before the list moves, and comes back once the list is at its top. */
private class FoldScroll(private val fold: Fold) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (available.y < 0f) move(available.y) else Offset.Zero
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0f) move(available.y) else Offset.Zero
    private fun move(by: Float): Offset {
        val to = (fold.shift - by).coerceIn(0f, fold.range)
        return Offset(0f, fold.shift - to).also { fold.shift = to }
    }
}

/** Whether this reader may see somebody's posts. [SHUT]: the reader blocked the account, or it is private and Instagram said that they don't follow it. [UNSURE]: Instagram has not said. */
internal enum class Sight { OPEN, SHUT, UNSURE }

/**
 * Decides for [who], as their own profile says it, or null while that wasn't read. A no counts from wherever Instagram said it. That the reader follows
 * them opens nothing before the profile was read. Unless it is [Sight.OPEN], posts read before stay away until Instagram shows them again.
 */
internal fun sight(who: Author?, own: Boolean, bond: Bond?): Sight {
    val locked = if (bond == null) who?.locked else bond.locks(who)
    return when {
        !own && bond?.blocking == true -> Sight.SHUT
        own || who != null && (bond?.following == true || locked == false) -> Sight.OPEN
        // Saying nothing about following is no refusal.
        locked == true && bond?.denied == true -> Sight.SHUT
        else -> Sight.UNSURE
    }
}

/**
 * What the reader may see of the posts under the name [handle] now. The profile and every page opened from it ask the same one, and it
 * decides anew whenever Instagram says something, also while the page that made it is not drawn. [since] is when the reader came,
 * and what Instagram sent from then on may be shown before that is sure.
 * [whose] is who the name was when the reader asked, for what is only about that person.
 */
@Stable
class Access internal constructor(private val feeds: Feeds, internal val handle: String, private val since: () -> Long, private val whose: (() -> Author?)? = null) {
    internal constructor(feeds: Feeds, handle: String, opened: Long, whose: (() -> Author?)? = null) : this(feeds, handle, { opened }, whose)

    /** The name turned out to be somebody else's, so nothing under it belongs here. */
    internal val wrong by derivedStateOf { whose?.invoke()?.let { one -> feeds.named(handle)?.let { !same(it, one) } } == true }
    internal val sight by derivedStateOf { if (wrong) Sight.SHUT else feeds.sight(handle, whose?.invoke()) }
    val shut get() = sight == Sight.SHUT
    val bond get() = feeds.tie(handle, whose?.invoke())

    /** Until it is sure that the reader may see them, only what came since they opened the page. */
    internal fun of(listing: Listing) = if (shut) emptyList() else listing.shown(sight == Sight.OPEN, since())
}

/**
 * The leave to see one post, for whatever was opened from it: a page, a sheet, a menu or a closer look. It is decided anew whenever
 * [access] is, and lasts while the reader may see all of the person's posts, or this [post] is among the ones they may see in [lists].
 * A story is in no list. Its leave lasts until Instagram says that the reader may not see that person, and until it is sure, only the
 * slides that Instagram sent in this visit are shown. What else has to be [among] what the reader may see says so itself.
 */
@Stable
class Grant internal constructor(internal val access: Access, private val among: (() -> Boolean)? = null) {
    internal constructor(access: Access, post: String, lists: () -> List<Listing>) : this(access, { lists().any { list -> access.of(list).any { it.post?.id == post } } })
    val allowed by derivedStateOf { access.sight == Sight.OPEN || !access.shut && among?.invoke() != false }
    internal val stands = { allowed }
}

/** The rows the reader may see now. Those of a list that belongs to nobody in particular are all theirs to see. */
internal fun Access?.rows(listing: Listing) = if (this == null) listing.rows else of(listing)

/** Why nothing is shown of somebody whose posts the reader may not see: a sign, a title and a line under it. */
internal fun closed(bond: Bond?, handle: String) = when {
    bond?.blocking == true -> Triple(Icons.Block, "You blocked this account", "They can’t see your posts or write to you.")
    bond?.requested == true -> Triple(Icons.Clock, "Waiting for $handle", "You’ll see their posts here once they accept.")
    else -> Triple(Icons.Lock, "This account is private", "Follow to ask to see their posts.")
}

internal fun closed(access: Access) = when {
    access.wrong -> Triple(Icons.Lock, "This can’t be shown", "Instagram answered with another account.")
    // Nobody said that it is private, only not that the reader may see it.
    !access.shut -> Triple(Icons.Lock, "This can’t be shown now", "Instagram hasn’t said whether you can see it.")
    else -> closed(access.bond, access.handle)
}

/** The number decides who it is. A name can go to somebody else, so it counts only where one of them has no number. */
internal fun same(one: Author, other: Author) = if (one.id.isNotEmpty() && other.id.isNotEmpty()) one.id == other.id else one.handle.isNotEmpty() && one.handle.equals(other.handle, true)

/** Takes the place of posts that were open when it turned out that the reader may not see them. */
@Composable
internal fun Closed(access: Access, modifier: Modifier = Modifier) = closed(access).let { (_, title, detail) -> Blank(title, detail, modifier) }

/** Takes the place of a page whose post the reader may not see any more. The page keeps what was typed there. */
@Composable
internal fun ClosedPage(app: App, page: Screen) = Themed(if (page.dark) colors.night else colors) {
    // A page that lets the one below through covers it here.
    Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "", close = page.rises)
        page.grant?.let { Closed(it.access) }
    }
}

/** Rows that are kept back until Instagram answers for [place] get one more visit by themselves, since the website may have drawn them from memory. */
@Composable
internal fun Asked(live: Live, place: Place?, kept: Boolean) {
    val front = LocalFront.current
    var done by remember(place) { mutableStateOf(false) }
    LaunchedEffect(place, kept, front, live.account.covered) {
        if (place == null || !kept || !front || done || live.account.covered) return@LaunchedEffect
        delay(10_000)
        done = true
        live.actions.scope.launch { live.web.again(place) }
    }
}

/** Anyone's profile. Without a [given] name it is the reader's own, as the first page of its tab. */
@Stable
class ProfileScreen(private val given: String = "") : Screen {
    private var handle by mutableStateOf(given)
    private val name get() = handle.lowercase()
    override val key = "profile:${given.lowercase()}"
    override val tall = true
    private val parts = Part.entries
    private val pager = PagerState { parts.size }
    private val lists = Part.entries.associateWith { LazyListState() }
    private val fold = Fold()
    private val opened = System.currentTimeMillis()
    private var pass: (Post) -> Grant? = { null }
    override fun grants(post: Post) = pass(post)
    override val place get() = if (handle.isEmpty()) null else place(parts[pager.settledPage.coerceAtMost(parts.lastIndex)])

    private fun place(part: Part) = Site.profile(handle, part.path)

    override suspend fun top(app: App) {
        val list = lists.getValue(parts[pager.currentPage])
        glide(list)
        androidx.compose.animation.core.animate(fold.shift, 0f, animationSpec = Motion.page()) { now, _ -> fold.shift = now }
    }

    /** All that is read here. The page holds it until it is gone. */
    private fun reads() = parts.map { place(it).list } + listOf("highlights:$name", "similar:$name", "info profile:$name")

    @Composable
    override fun Draw(app: App, live: Live) {
        val self = live.account.self
        // The reader may have taken another name since.
        if (given.isEmpty()) LaunchedEffect(self?.handle) {
            val now = self?.handle.orEmpty()
            if (now.isNotEmpty() && now != handle) { if (handle.isNotEmpty()) for (key in reads()) live.feeds.release(key, this@ProfileScreen); handle = now }
        }
        if (handle.isEmpty()) return
        val scope = rememberCoroutineScope()
        val info = live.feeds.info("profile:$name")
        val profile = remember(info.value) { info.value?.let(::Profile) }
        val own = self != null && (profile?.who?.let { it.id == self.id } ?: self.handle.equals(handle, true))
        val who = profile?.who ?: remember(live) { live.feeds.person(handle) } ?: self?.takeIf { own }?.let { Author(it.id, it.handle, it.name, it.avatar, false, null, 0, "", null) }
        val bond = who?.let { remember(it.id, live) { live.feeds.bond(it) } }
        live.feeds.follow(place(Part.POSTS).list)
        SideEffect { for (key in reads()) live.feeds.hold(key, this) }
        var late by remember { mutableStateOf(false) }
        val front = LocalFront.current
        // The header and each of the lists come by themselves. One list this visit brought is enough to keep the page, whichever is chosen.
        val chosen = parts[pager.settledPage]
        live.feeds.follow(place(chosen).list)
        LaunchedEffect(profile == null, front, late, chosen) { if (!front) late = false else if (profile == null && !late) { delay(20_000); late = true } }
        val missing = profile == null && late && parts.none { live.feeds.since(place(it).list, if (own) 0 else opened) }
        val again = { late = false; scope.launch { live.web.again(place(chosen)) }; Unit }
        val access = remember(live, handle) { Access(live.feeds, handle, opened) }
        SideEffect { pass = { post -> Grant(access, post.id) { parts.map { live.feeds.follow(place(it).list) } } } }
        val sight = access.sight
        val shut = sight == Sight.SHUT
        val blocked = bond?.blocking == true
        val open = !missing && !shut
        val link = remember { FoldScroll(fold) }
        var over by remember { mutableIntStateOf(0) }
        val pull = rememberPull(live) { place?.let { live.actions.refresh(live.feeds.follow(it.list), it) } }
        // A list can only be further down while the header is closed.
        LaunchedEffect(open) {
            snapshotFlow { fold.shift < fold.range }.collect { opened -> for (part in parts) if (opened && !(open && part == parts[pager.currentPage])) lists.getValue(part).requestScrollToItem(0) }
        }
        val drag = Modifier.scrollable(rememberScrollableState { by -> if (open) -lists.getValue(parts[pager.currentPage]).dispatchRawDelta(-by) else 0f }, Orientation.Vertical)
        Layout({
            Box {
                when {
                    missing && (!app.net.on || parts.any { live.feeds.since(place(it).list, 0) }) -> Blank("This profile didn’t load", if (app.net.on) "Instagram hasn’t shown it again yet." else "Check the connection and try again.", action = AGAIN, site = { app.reveal(place(chosen), handle) }, run = again)
                    missing -> Blank("This page isn’t available", "The link may be wrong, or the account was removed.", action = "Search", site = { app.reveal(place(Part.POSTS), handle) }) { app.seek() }
                    shut -> closed(bond, handle).let { (glyph, title, detail) -> Closed(glyph, title, detail) }
                    else -> HorizontalPager(pager, Modifier.fillMaxSize(), verticalAlignment = Alignment.Top, key = { parts[it].name }) { page -> Shelf(app, live, access, parts[page], own, sight == Sight.UNSURE, page == pager.settledPage) }
                }
            }
            if (missing) Spacer(Modifier) else ProfileHead(app, live, access, who, bond, profile, own, open, drag)
            if (open) Tabs(parts.map { it.label }, pager.currentPage, Modifier.background(colors.page).line(top = true).then(drag), fit = true, glyphs = parts.map { it.glyph }, at = { pager.currentPage + pager.currentPageOffsetFraction }) { to ->
                if (to == pager.currentPage) scope.launch { top(app) } else scope.launch { pager.animateScrollToPage(to, animationSpec = Motion.page()) }
            } else Spacer(Modifier)
            Column(Modifier.background(colors.page).statusBarsPadding()) {
                Strip(app, live, if (missing) null else who, own, missing)
                if (who != null && !blocked) AnimatedVisibility(bond?.restricted == true, enter = Motion.open, exit = Motion.shut) { Banner("You restricted this account.", Icons.Info, action = "Undo") { app.tie(live, who, Tie.RESTRICT, false) } }
            }
        }, Modifier.fillMaxSize().nestedScroll(pull).nestedScroll(link)) { found, limits ->
            val wide = Constraints.fixedWidth(limits.maxWidth)
            val head = found[1].measure(wide)
            val tabs = found[2].measure(wide)
            val strip = found[3].measure(wide)
            over = strip.height
            fold.resize(head.height.toFloat())
            val body = found[0].measure(Constraints.fixed(limits.maxWidth, (limits.maxHeight - strip.height - tabs.height).coerceAtLeast(0)))
            layout(limits.maxWidth, limits.maxHeight) {
                val top = strip.height - fold.shift.roundToInt()
                body.placeWithLayer(0, top + head.height + tabs.height)
                head.placeWithLayer(0, top)
                tabs.placeWithLayer(0, top + head.height)
                strip.place(0, 0)
            }
        }
        val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
        if (pulled) Box(Modifier.fillMaxWidth().offset { IntOffset(0, over + 4.dp.roundToPx()) }.graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }, Alignment.TopCenter) { Ring(Modifier.background(colors.page, CircleShape).padding(6.dp)) }
    }

    @Composable
    private fun Shelf(app: App, live: Live, access: Access, part: Part, own: Boolean, unsure: Boolean, shown: Boolean) {
        val place = remember(part, handle) { place(part) }
        val listing = live.feeds.follow(place.list)
        val padding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val kept = unsure && listing.rows.isNotEmpty() && !listing.since(opened)
        Asked(live, place, kept && shown)
        if (kept) return Kept(app, live, place, part)
        // Without knowing whether the account is private, an empty list may only mean that this reader can't see it.
        val empty = if (unsure) "Nothing to see here" to "There may be none, or $handle shows them to followers only." else when (part) {
            Part.POSTS -> if (own) "Share your first picture" to "Pictures and reels you post show up here." else "No posts yet" to "When $handle posts, it shows up here."
            Part.REELS -> "No reels yet" to if (own) "Reels you post show up here." else "When $handle posts a reel, it shows up here."
            Part.REPOSTS -> "No reposts yet" to if (own) "Posts you repost show up here." else "Posts $handle reposts show up here."
            Part.TAGGED -> "No tagged posts" to if (own) "Posts that others tag you in show up here." else "Posts that others tag $handle in show up here."
        }
        if (listing.known && listing.rows.isEmpty() && listing.problem.isEmpty()) return Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 24.dp, vertical = 40.dp), Arrangement.spacedBy(8.dp)) {
            Label(empty.first, Modifier.semantics { heading() }, 21, colors.strong, FontWeight.Bold)
            Label(empty.second, size = 15, color = colors.quiet)
            if (own && part == Part.POSTS) Button("New post", Modifier.padding(top = 10.dp), glyph = Icons.Plus) { app.make(Make.POST) }
        }
        Stated(live, listing, place, Modifier.verticalScroll(rememberScrollState()), empty, { Tiles(ratio = part.ratio) }) {
            Mosaic(app, live, listing, lists.getValue(part), place, padding, if (part == Part.REPOSTS) part.label else handle, part.ratio, part == Part.REELS, part == Part.POSTS, badge = part.badge, access = access)
        }
    }

    /** Posts read before are here, but not whether this reader may still see them. */
    @Composable
    private fun Kept(app: App, live: Live, place: Place, part: Part) {
        var late by remember(place) { mutableStateOf(false) }
        val front = LocalFront.current
        LaunchedEffect(place, front, late) { if (!front) late = false else if (!late) { delay(25_000); late = true } }
        val modifier = Modifier.verticalScroll(rememberScrollState())
        if (late) Blank("This didn’t load", "Instagram hasn’t said whether you can see these posts.", modifier, AGAIN, site = { app.reveal(place, handle) }) { late = false; live.actions.scope.launch { live.web.again(place) } }
        else Box(modifier) { Tiles(ratio = part.ratio) }
    }

    /** Why there is nothing to see here, under a header that still shows who it is. */
    @Composable
    private fun Closed(glyph: Glyph, title: String, detail: String) = Column(Modifier.fillMaxSize().background(colors.page).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 26.dp), Arrangement.spacedBy(6.dp)) {
        Icon(glyph, colors.action, Modifier.padding(bottom = 10.dp), 28.dp)
        Label(title, Modifier.semantics { heading() }, 19, colors.strong, FontWeight.Bold)
        Label(detail, size = 15, color = colors.quiet)
    }

    @Composable
    private fun Strip(app: App, live: Live, who: Author?, own: Boolean, missing: Boolean) = Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).line().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (given.isNotEmpty()) Tap(Icons.Back, "Back") { app.back() } else Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f).then(if (own) Modifier.clickable(role = Role.Button, onClickLabel = "Switch account") { app.accountsMenu() } else Modifier).heightIn(min = 44.dp).padding(horizontal = if (given.isNotEmpty()) 8.dp else 0.dp).semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (own) who?.let { live.feeds.bond(it).locks(it) }?.let { Icon(if (it) Icons.Lock else Icons.Globe, colors.quiet, size = 16.dp, label = if (it) "Private" else "Public") }
            Label(if (missing) "Profile" else who?.handle ?: handle, Modifier.weight(1f, false), if (own) 19 else 18, colors.strong, FontWeight.Bold, 1)
            if (who?.verified == true) Icon(Icons.Seal, colors.action, size = 17.dp, label = "Verified")
            if (own) Icon(Icons.Down, colors.strong, size = 18.dp)
        }
        if (own) { Tap(Icons.Plus, "New") { app.create() }; Tap(Icons.Menu, "Menu") { app.show { MineSheet(app, who) } } }
        else if (!missing) {
            if (who != null && live.feeds.bond(who).following) Tap(Icons.Bell, "Notifications from ${who.handle}") { app.bell(who) }
            Tap(Icons.Dots, "More") { app.show { ProfileSheet(app, live, handle, who) } }
        }
    }
}
