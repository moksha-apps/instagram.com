package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import org.json.JSONObject

private enum class Part(val label: String, val glyph: Glyph, val path: String, val ratio: Float) {
    POSTS("Posts", Icons.Grid, "", .8f),
    REELS("Reels", Icons.Reels, "reels", .5625f),
    REPOSTS("Reposts", Icons.Repost, "reposts", .8f),
    TAGGED("Tagged", Icons.Tag, "tagged", .8f),
    SAVED("Saved", Icons.Bookmark, "saved", .8f)
}

private class Address(val title: String, val url: String)

/** What a profile says at its top. */
@Immutable
private class Profile(json: JSONObject) {
    val who = Read.author(json.getJSONObject("who"))
    val bio = Words.of(json.optString("bio"))
    val category: String = json.optString("category")
    val pronouns: String = json.optString("pronouns")
    val posts = json.optLong("posts")
    val followers = json.optLong("followers")
    val following = json.optLong("following")
    val links = json.optJSONArray("links").items { Address(it.optString("title"), it.optString("url")) }
    val mutual = json.optLong("mutual")
    val known = json.optJSONArray("known").strings().filter(String::isNotEmpty)
    val faces = json.optJSONArray("faces").strings().filter(String::isNotEmpty)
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

/** Anyone's profile. Without a [given] name it is the reader's own, as the first page of its tab. */
@Stable
class ProfileScreen(private val given: String = "") : Screen {
    private var handle by mutableStateOf(given)
    private val name get() = handle.lowercase()
    override val key = "profile:${given.lowercase()}"
    override val tall = true
    private var parts by mutableStateOf(Part.entries - Part.SAVED)
    private val pager = PagerState { parts.size }
    private val lists = Part.entries.associateWith { LazyListState() }
    private val fold = Fold()
    override val place get() = if (handle.isEmpty()) null else place(parts[pager.settledPage.coerceAtMost(parts.lastIndex)])

    private fun place(part: Part) = Site.profile(handle, part.path)

    override suspend fun top(app: App) {
        val list = lists.getValue(parts[pager.currentPage])
        glide(list)
        androidx.compose.animation.core.animate(fold.shift, 0f, animationSpec = Motion.page()) { now, _ -> fold.shift = now }
    }

    override fun close(live: Live) {
        for (part in parts) live.feeds.forget(place(part).list)
        for (list in listOf("highlights", "similar")) live.feeds.forget("$list:$name")
        live.feeds.drop("profile:$name")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val self = live.account.self
        // The reader may have taken another name since.
        if (given.isEmpty()) LaunchedEffect(self?.handle) {
            val now = self?.handle.orEmpty()
            if (now.isNotEmpty() && now != handle) { if (handle.isNotEmpty()) close(live); handle = now }
        }
        if (handle.isEmpty()) return
        val scope = rememberCoroutineScope()
        val info = live.feeds.info("profile:$name")
        val profile = remember(info.value) { info.value?.let(::Profile) }
        val own = self != null && (profile?.who?.let { it.id == self.id } ?: self.handle.equals(handle, true))
        LaunchedEffect(own) { parts = if (own) Part.entries else Part.entries - Part.SAVED }
        val who = profile?.who ?: remember(live) { live.feeds.person(handle) } ?: self?.takeIf { own }?.let { Author(it.id, it.handle, it.name, it.avatar, false, false, 0, "", null) }
        val bond = who?.let { remember(it.id, live) { live.feeds.bond(it) } }
        val first = live.feeds.follow(place(Part.POSTS).list)
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(profile == null, late) { if (profile == null && !late) { delay(20_000); late = true } }
        val missing = profile == null && late && first.rows.isEmpty()
        val shut = profile?.who?.locked == true && !own && bond?.following != true
        val blocked = bond?.blocking == true
        val open = !missing && !shut && !blocked
        val link = remember { FoldScroll(fold) }
        val pull = rememberPull(live) { place?.let { live.actions.refresh(live.feeds.follow(it.list), it) } }
        // A list can only be further down while the header is closed.
        LaunchedEffect(open) {
            snapshotFlow { fold.shift < fold.range }.collect { opened -> for (part in parts) if (opened && !(open && part == parts[pager.currentPage])) lists.getValue(part).requestScrollToItem(0) }
        }
        val drag = Modifier.scrollable(rememberScrollableState { by -> if (open) -lists.getValue(parts[pager.currentPage]).dispatchRawDelta(-by) else 0f }, Orientation.Vertical)
        Layout({
            Box {
                when {
                    missing -> Blank("This profile didn’t load", if (own) "Check the connection and try again." else "The name may have changed, or the account may be gone.", action = "Try again") { late = false; scope.launch { live.web.again(place(Part.POSTS)) } }
                    blocked -> Blank("You blocked $handle", "They can’t find your profile, posts or stories. You don’t see theirs.", action = "Unblock") { who?.let { app.unblock(live, it) } }
                    shut -> Blank("This account is private", "Follow it to see its photos and videos.")
                    else -> HorizontalPager(pager, Modifier.fillMaxSize(), key = { parts[it].name }) { page -> Shelf(app, live, parts[page], own) }
                }
            }
            Head(app, live, who, bond, profile, own, Modifier.then(drag))
            if (open) Tabs(scope, drag) else Spacer(Modifier)
            Strip(app, live, who, own)
        }, Modifier.fillMaxSize().nestedScroll(pull).nestedScroll(link)) { found, limits ->
            val wide = Constraints.fixedWidth(limits.maxWidth)
            val head = found[1].measure(wide)
            val tabs = found[2].measure(wide)
            val strip = found[3].measure(wide)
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
        if (pulled) Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = BarHeight + 4.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }, Alignment.TopCenter) { Ring(Modifier.background(colors.page, CircleShape).padding(6.dp)) }
    }

    @Composable
    private fun Shelf(app: App, live: Live, part: Part, own: Boolean) {
        val place = remember(part, handle) { place(part) }
        val listing = live.feeds.follow(place.list)
        val padding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val empty = when (part) {
            Part.POSTS -> "No posts yet" to if (own) "Your photos and videos will show here." else ""
            Part.REELS -> "No reels yet" to ""
            Part.REPOSTS -> "No reposts yet" to if (own) "Posts you repost will show here." else ""
            Part.TAGGED -> "No tagged posts" to if (own) "Posts that others tag you in will show here." else ""
            Part.SAVED -> "Nothing saved yet" to "Tap the bookmark on a post to keep it here. Only you can see it."
        }
        // Someone with an empty list may still have collections.
        val first = part == Part.POSTS && live.account.self?.handle == handle
        val none = when {
            first -> "Create your first post"
            part == Part.SAVED -> "Collections"
            else -> ""
        }
        Stated(live, listing, place, Modifier.verticalScroll(rememberScrollState()), empty, { Tiles(ratio = part.ratio) }, none, { if (first) app.make(Make.POST) else app.shelves() }) {
            Mosaic(app, live, listing, lists.getValue(part), place, padding, if (part == Part.SAVED || part == Part.REPOSTS) part.label else handle, part.ratio, part == Part.REELS, part == Part.POSTS) { if (part == Part.SAVED) item("shelves", "shelves") { ShelvesRow(app) } }
        }
    }

    @Composable
    private fun Strip(app: App, live: Live, who: Author?, own: Boolean) = Row(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (given.isNotEmpty()) Tap(Icons.Back, "Back") { app.back() } else Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f).then(if (own) Modifier.clickable(role = Role.Button, onClickLabel = "Switch account") { app.accountsMenu() } else Modifier).padding(horizontal = if (given.isNotEmpty()) 8.dp else 0.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
            if (who?.locked == true) Icon(Icons.Lock, colors.strong, Modifier.padding(end = 6.dp), 17.dp, "Private")
            Label(who?.handle ?: handle, Modifier.weight(1f, false), if (given.isEmpty()) 24 else 20, colors.strong, FontWeight.Bold, 1)
            if (who?.verified == true) Icon(Icons.Seal, colors.action, Modifier.padding(start = 6.dp), 18.dp, "Verified")
        }
        if (own) { Tap(Icons.Create, "Create") { app.create() }; Tap(Icons.Settings, "Settings") { app.show { MineSheet(app) } } }
        else Tap(Icons.Dots, "More") { app.show { MoreSheet(app, live, who) } }
    }

    @Composable
    private fun MineSheet(app: App) {
        SheetRow("Accounts", Icons.People) { app.accountsMenu() }
        SheetRow("Settings", Icons.Settings) { app.settings() }
        SheetRow("Appearance", Icons.Eye) { app.show { LookSheet(app) } }
        SheetRow("Activity", Icons.Heart) { app.activity() }
        SheetRow("Planned posts", Icons.Clock) { app.planned() }
        SheetRow("Find people", Icons.PersonAdd) { app.suggestions() }
    }

    @Composable
    private fun MoreSheet(app: App, live: Live, who: Author?) {
        SheetRow("Share profile", Icons.Share) { app.send(place(Part.POSTS)) }
        SheetRow("Copy link", Icons.Link) { app.copy(Site.address(place(Part.POSTS)), "Link copied") }
        if (who != null) TieRows(app, live, who)
        SheetRow("Report on Instagram", Icons.Flag, colors.danger) { app.reveal(place(Part.POSTS), handle) }
    }

    @Composable
    private fun Head(app: App, live: Live, who: Author?, bond: Bond?, profile: Profile?, own: Boolean, drag: Modifier) {
        var alike by remember { mutableStateOf(false) }
        val similar = live.feeds.follow("similar:$name")
        val shelf = live.feeds.follow("highlights:$name")
        Column(Modifier.fillMaxWidth().background(colors.page).then(drag).padding(top = 4.dp, bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val told = (who?.story ?: 0) > 0
                Box(Modifier.clip(CircleShape).clickable(enabled = who != null, onClickLabel = if (told) "Open story" else null) { if (told) who?.let { app.stories(it) } }) {
                    if (told) Ringed(who?.avatar.orEmpty(), 92.dp, (who?.story ?: 0) > (live.feeds.looked.seen[who?.id] ?: 0)) else Avatar(who?.avatar.orEmpty(), 84.dp)
                }
                Row(Modifier.weight(1f).padding(start = 12.dp)) {
                    val id = profile?.who?.id.orEmpty()
                    val shown = own || profile?.who?.locked != true || bond?.following == true
                    Fact(profile?.posts, "posts")
                    Fact(profile?.followers, "followers", if (shown && id.isNotEmpty()) ({ app.follows(handle, id, "followers") }) else null)
                    Fact(profile?.following, "following", if (shown && id.isNotEmpty()) ({ app.follows(handle, id, "following") }) else null)
                }
            }
            val title = who?.name.orEmpty()
            Row(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (title.isNotEmpty()) Label(title, Modifier.weight(1f, false), 17, colors.strong, FontWeight.Bold, height = 23f)
                if (!profile?.pronouns.isNullOrEmpty()) Label(profile?.pronouns.orEmpty(), Modifier.padding(start = 8.dp), 13, colors.quiet)
            }
            if (profile == null) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                for (width in listOf(240.dp, 180.dp)) Spacer(Modifier.size(width, 12.dp).background(colors.field, RoundedCornerShape(4.dp)))
            } else {
                if (profile.category.isNotEmpty()) Label(profile.category, Modifier.padding(horizontal = 16.dp), 14, colors.quiet, height = 20f)
                if (profile.bio.text.isNotEmpty()) Linked(profile.bio, 15, 21f, Modifier.padding(horizontal = 16.dp).padding(top = 2.dp)) { app.link(it) }
                if (profile.links.isNotEmpty()) Row(Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { if (profile.links.size == 1) app.link(profile.links[0].url) else app.show { LinksSheet(app, profile) } }
                    .heightIn(min = 40.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Link, colors.link, size = 16.dp)
                    Label(plain(profile.links[0].url), Modifier.padding(start = 6.dp).weight(1f, false), 15, colors.link, FontWeight.Medium, 1)
                    if (profile.links.size > 1) Label(" and ${profile.links.size - 1} more", size = 15, color = colors.link)
                }
                if (profile.known.isNotEmpty() && !own) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.padding(end = 8.dp), Arrangement.spacedBy((-8).dp)) { for (face in profile.faces) Avatar(face, 24.dp, Modifier.border(1.5.dp, colors.page, CircleShape)) }
                    val rest = profile.mutual - profile.known.size
                    Linked(remember(profile) { Words.of("Followed by " + profile.known.joinToString { "@$it" } + if (rest > 0) " and $rest more" else "") }, 13, 18f) { app.link(it) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (own) {
                    Button("Edit profile", Modifier.weight(1f), kind = Kind.LINE, wide = true, small = true) { app.editProfile() }
                    Button("Share profile", Modifier.weight(1f), kind = Kind.LINE, wide = true, small = true) { app.send(place(Part.POSTS)) }
                } else if (who != null && profile != null) {
                    FollowButton(app, live, who, Modifier.weight(1f), true)
                    if (!live.feeds.bond(who).blocking) Button("Message", Modifier.weight(1f), kind = Kind.LINE, wide = true, small = true) { app.message(who) }
                    if (similar.rows.isNotEmpty()) Tap(if (alike) Icons.PersonFill else Icons.PersonAdd, if (alike) "Hide similar accounts" else "Show similar accounts") { alike = !alike }
                } else Spacer(Modifier.height(48.dp))
            }
            Column(Modifier.animateContentSize(Motion.quick())) {
                if (alike) {
                    Label("Similar accounts", Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() }, 15, colors.strong, FontWeight.Bold)
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(similar.rows, { it.key }) { row -> row.person?.let { PersonCard(app, live, it) } } }
                }
            }
            if (shelf.rows.isNotEmpty()) LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                items(shelf.rows, { it.key }) { row ->
                    Column(Modifier.width(78.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open highlight") { app.highlight(shelf, row, handle) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Ringed(row.data.optString("cover"), 66.dp, false)
                        Label(row.data.optString("title"), Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp).fillMaxWidth(), 12, colors.text, lines = 1, align = TextAlign.Center)
                    }
                }
            }
        }
    }

    @Composable
    private fun LinksSheet(app: App, profile: Profile) {
        SheetTitle("Links")
        for (link in profile.links) Row(Modifier.fillMaxWidth().clickable { app.hide(); app.link(link.url) }.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Link, colors.strong)
            Column(Modifier.padding(start = 16.dp)) {
                if (link.title.isNotEmpty()) Label(link.title, size = 16, color = colors.strong, weight = FontWeight.Medium, lines = 1)
                Label(plain(link.url), size = 14, color = colors.quiet, lines = 1)
            }
        }
    }

    @Composable
    private fun RowScope.Fact(count: Long?, label: String, open: (() -> Unit)? = null) =
        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(open != null, role = Role.Button) { open?.invoke() }.heightIn(min = 48.dp).semantics(mergeDescendants = true) { }, Arrangement.Center, Alignment.CenterHorizontally) {
            Label(count?.let(::short) ?: "–", size = 18, color = colors.strong, weight = FontWeight.Bold, lines = 1, height = 24f)
            Label(label, size = 13, color = colors.quiet, lines = 1, height = 18f)
        }

    @Composable
    private fun Tabs(scope: CoroutineScope, drag: Modifier) {
        val line = colors.action
        val edge = colors.divider
        Row(Modifier.fillMaxWidth().background(colors.page).then(drag).height(48.dp).selectableGroup().drawBehind {
            drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f))
            val width = size.width / parts.size
            val thick = 2.5.dp.toPx()
            drawRoundRect(line, Offset((pager.currentPage + pager.currentPageOffsetFraction) * width + width * .25f, size.height - thick), Size(width * .5f, thick), androidx.compose.ui.geometry.CornerRadius(thick))
        }) {
            parts.forEachIndexed { index, part ->
                val chosen = pager.currentPage == index
                Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { scope.launch { pager.animateScrollToPage(index) } }
                    .clearAndSetSemantics { contentDescription = part.label; selected = chosen; role = Role.Tab; onClick { scope.launch { pager.animateScrollToPage(index) }; true } }, Alignment.Center) {
                    Icon(part.glyph, if (chosen) colors.action else colors.quiet, size = 24.dp)
                }
            }
        }
    }
}
