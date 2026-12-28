package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private val FOLLOWING = listOf("following", "requested")

/** Follows or unfollows someone. The website does it on their own profile, wherever the reader is. */
fun Actions.follow(who: Author, on: Boolean, undoable: Boolean = true) {
    val bond = feeds.bond(who)
    val show = { now: Boolean ->
        bond.known = true
        bond.following = now && !who.locked
        bond.requested = now && who.locked
    }
    wish("follow ${who.id}", on, { bond.recent.set(FOLLOWING, it) }, show, { now ->
        web.at(Site.profile(who.handle)) {
            var state = 0
            for (turn in 0..90) { state = revision("look", "follow:${who.id} ${who.handle}").toIntOrNull() ?: 0; if (state > 0) break; delay(120) }
            when (state) {
                0 -> Outcome.FAILED
                if (now) 2 else 1 -> Outcome.DONE
                else -> {
                    val args = JSONObject().put("id", who.id).put("handle", who.handle).put("kind", "follow").put("on", now)
                    if (now) submit("setFollowed", "follow ${who.id}", args)
                    else if (panel("follow", who, args) == 0) Outcome.FAILED
                    else submit("setTie", "follow ${who.id}", args)
                }
            }
        } ?: Outcome.FAILED
    }, done = { result ->
        if (undoable && result == Outcome.DONE && !who.locked) {
            val owner = this
            tell(if (on) "Following @${who.handle}" else "Unfollowed @${who.handle}", "Undo") {
                if (bond.following == on && !bond.blocking) owner.follow(who, !on, undoable = false)
            }
        }
    }) { result, held ->
        bond.recent.drop(FOLLOWING)
        show(held)
        if (result == Outcome.FAILED) tell("Couldn’t ${if (held) "unfollow" else "follow"} ${who.handle}", null) {}
        else tell("Not confirmed by Instagram. Open the profile to check.", null) {}
    }
}

/** Follow, Following or Requested. Nothing for the reader's own name. */
@Composable
fun FollowButton(app: App, live: Live, who: Author, modifier: Modifier = Modifier, wide: Boolean = false) {
    if (who.id == live.account.self?.id) return
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    // Instagram says who is followed a moment after the list itself.
    val late by produceState(false, who.id) { delay(4_000); value = true }
    if (!bond.known && !late) return Pill("", modifier.width(96.dp), quiet = false, fill = colors.field, enabled = false, wide = true) {}
    val held = bond.following || bond.requested
    Pill(if (bond.blocking) "Unblock" else if (bond.following) "Following" else if (bond.requested) "Requested" else if (bond.follower) "Follow back" else "Follow", modifier, quiet = held || bond.blocking, wide = wide) {
        if (bond.blocking) app.unblock(live, who) else if (held) app.show { FollowSheet(app, live, who, bond) } else live.actions.follow(who, true)
    }
}

@Composable
internal fun FollowSheet(app: App, live: Live, who: Author, bond: Bond) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(who.avatar, 44.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Named(who)
            Label(if (bond.requested) "You asked to follow this account" else "You follow this account", size = 13, color = colors.quiet)
        }
    }
    if (bond.following) Ties(live, who, bond)
    SheetRow(if (bond.requested) "Cancel request" else "Unfollow", Icons.Close, colors.danger) {
        if (who.locked && bond.following) app.ask("Unfollow ${who.handle}?", "This account is private. To follow again, you have to ask again.", "Unfollow") { live.actions.follow(who, false) }
        else { app.hide(); live.actions.follow(who, false) }
    }
}

/** Someone in a list, with why they are there. */
@Composable
fun PersonRow(app: App, live: Live, who: Author, note: String = who.note, end: @Composable RowScope.() -> Unit = { FollowButton(app, live, who) }) =
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open profile") { app.person(who.handle) }.heightIn(min = 68.dp).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(who.avatar, 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Named(who, size = 16)
            if (who.name.isNotEmpty()) Label(who.name, size = 14, color = colors.quiet, lines = 1, height = 19f)
            if (note.isNotEmpty() && note != who.name) Label(note, size = 13, color = colors.quiet, lines = 1, height = 18f)
        }
        end()
    }

/** Someone in a row of cards. */
@Composable
fun PersonCard(app: App, live: Live, who: Author) =
    Column(Modifier.width(156.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, colors.divider, RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open profile") { app.person(who.handle) }.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(who.avatar, 84.dp)
        Named(who, Modifier.padding(top = 10.dp), 15)
        Label(who.note.ifEmpty { who.name }, Modifier.padding(top = 2.dp).height(36.dp), 13, colors.quiet, lines = 2, align = TextAlign.Center, height = 18f)
        FollowButton(app, live, who, Modifier.fillMaxWidth(), true)
    }

fun LazyListScope.people(app: App, live: Live, rows: List<Entry>, end: @Composable RowScope.(Author) -> Unit = { FollowButton(app, live, it) }) =
    items(rows, { it.key }, { "person" }) { row -> row.person?.let { who -> PersonRow(app, live, who) { end(who) } } }

/** Any list of people: followers, who liked a post, or suggestions. */
@Stable
open class PeopleScreen(private val title: String, override val place: Place, private val empty: String, private val detail: String = "") : Screen {
    override val key = "people:${place.list}"
    private val scroll = LazyListState()

    override suspend fun top(app: App) = glide(scroll)
    override fun close(live: Live) = live.feeds.forget(place.list)

    /** What can be done with each person, at the end of their row. */
    @Composable
    protected open fun RowScope.End(app: App, live: Live, who: Author) = FollowButton(app, live, who)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val padding = PaddingValues(top = top, bottom = bottom)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                Stated(live, listing, place, Modifier.padding(padding), empty to detail, { Lines(face = 48.dp) }) {
                    Ahead(live, listing, place) { listing.rows.size - scroll.firstVisibleItemIndex < 24 }
                    LazyColumn(Modifier.fillMaxSize(), scroll, padding) { people(app, live, listing.rows) { End(app, live, it) }; foot(live, listing, place) }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, title) }
        }
    }
}

/** Everyone the reader follows, with a star for those whose posts come first. [feed] shows those posts. */
@Stable
class FavoritesScreen(self: Self, private val feed: Place) : PeopleScreen("Choose favorites", Site.follows(self.handle, self.id, "following"), "You don’t follow anyone yet", "People you follow show up here, so you can pick your favorites.") {
    override val key = "favorites"
    private var changed = false

    override fun close(live: Live) {
        super.close(live)
        if (!changed) return
        changed = false
        // A star taken back while the first tap was on its way is a second change, and the posts are only right after the last one.
        live.actions.scope.launch { live.actions.settled(Tie.FAVORITE.word); live.actions.renew(live.feeds.follow(feed.list), feed) }
    }

    @Composable
    override fun RowScope.End(app: App, live: Live, who: Author) {
        val bond = remember(who.id, live) { live.feeds.bond(who) }
        val on = bond.favorite
        Tap(if (on) Icons.StarFill else Icons.Star, if (on) "Remove ${who.handle} from favorites" else "Add ${who.handle} to favorites", tint = if (on) colors.action else colors.quiet) {
            changed = true
            live.actions.tie(who, Tie.FAVORITE, !on)
        }
    }
}
