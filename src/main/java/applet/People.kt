package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A follow can become a request. Only the site's answer distinguishes them. */
fun App.follow(live: Live, who: Author, on: Boolean) {
    if (!who.identifiable() || who.id == live.account.self?.id) return
    val place = Site.profile(who.handle)
    val bond = live.feeds.bond(who)
    if (live.actions.earlier(Effect.FOLLOW, "follow ${who.id}") != null) return checkFollow(live, who, bond)
    if (!on && bond.requested) return finish(Effect.FOLLOW, place, hint = "Tap Requested at the top of ${who.handle}’s profile.")
    if (bond.sendingFollow || bond.blocking || bond.following == on || bond.requested) return
    val args = JSONObject().put("id", who.id).put("handle", who.handle).put("on", on)
    val origin = visits.top
    val since = live.account.sure
    fun here() = this.live === live && fronted && visits.top === origin && origin.facing?.allowed != false &&
        since != 0L && live.account.sure == since && !bond.blocking
    fun current() = here() && bond.following != on && !bond.requested
    if (!current()) return
    bond.sendingFollow = true
    live.actions.scope.launch {
        val outcome = try {
            val result = live.actions.change(place, Effect.FOLLOW, "follow ${who.id}", args, ::current)
            // The receipt and the relationship feed arrive separately. A request is not a follow.
            if (result == Outcome.DONE && on && here()) withTimeoutOrNull(2_000) {
                snapshotFlow { !here() || bond.following || bond.requested }.first { it }
            }
            result
        } finally { bond.sendingFollow = false }
        if (on && outcome == Outcome.DONE && here()) {
            val change = bond.followedAt
            if (change != null) tell("Following", "Undo", paired = origin.direct) {
                if (here() && !bond.sendingFollow && bond.followedAt == change) unfollow(live, who, bond)
                else if (fronted && this@follow.live === live) warn("Check the profile before unfollowing.")
            }
            else if (bond.requested) tell("Request sent", paired = origin.direct)
        }
        if (outcome == Outcome.FAILED && current()) warn(if (on) "Couldn’t follow ${who.handle}" else "Couldn’t unfollow ${who.handle}", "Open profile") {
            if (current()) finish(Effect.FOLLOW, place)
        }
    }
}

internal fun Author.identifiable() = Site.isName(handle) && id.length in 1..30 && id.all { it in '0'..'9' }

/** Checking a row never presses Follow. Leaving the sheet ends the check. */
internal fun App.checkFollow(live: Live, who: Author, bond: Bond) {
    val origin = visits.top
    val since = live.account.sure
    fun here() = this.live === live && visits.top === origin && since != 0L && live.account.sure == since
    if (!here() || !fronted || !who.identifiable() || who.id == live.account.self?.id) return
    val previous = live.actions.earlier(Effect.FOLLOW, "follow ${who.id}")
    show(still = ::here) {
        val opened = remember { sheet }
        fun current() = here() && fronted && sheet === opened && opened != null && !barred(opened)
        var checked by remember { mutableStateOf(false) }
        var following by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(Unit) {
            following = live.actions.following(who, ::current)
            checked = true
        }
        SheetTitle(who.handle)
        when {
            !checked -> Note("Checking whether you follow @${who.handle}…")
            previous != null -> {
                Note("Your earlier change wasn’t confirmed. Nothing was sent again.")
                when (following) {
                    true -> Note("The profile now shows Following.")
                    false -> Note("The profile now offers Follow.")
                    null -> Note("Couldn’t check the current setting.")
                }
                if (following != null) SheetRow("Reviewed", note = "Clear the earlier reminder") {
                    if (current()) { hide(); live.actions.acknowledge(previous) }
                }
                SheetRow("Check on Instagram", Icons.Open) { if (current()) finish(Effect.FOLLOW, Site.profile(who.handle)) }
            }
            bond.blocking -> SheetRow("Unblock", Icons.PersonAdd) { if (current()) unblock(live, who) }
            bond.following || bond.requested -> SheetRow(if (bond.requested) "Requested" else "Following", Icons.Person) {
                if (current()) show { FollowSheet(this@checkFollow, live, who, bond) }
            }
            following == false -> {
                Note("If the account is private, Instagram will send a follow request.")
                SheetRow(if (bond.follower) "Follow back" else "Follow", Icons.PersonAdd) {
                    if (!current() || bond.following || bond.requested || bond.blocking) return@SheetRow
                    hide()
                    follow(live, who, true)
                }
            }
            else -> {
                Note(if (following == true) "Instagram shows you follow @${who.handle}." else "Couldn’t check whether you follow @${who.handle}.")
                if (origin.key != "profile:${who.handle.lowercase()}") SheetRow("Open profile", Icons.Person) {
                    if (current()) { hide(); person(who.handle) }
                }
                SheetRow("Check on Instagram", Icons.Open) { if (current()) finish(Effect.FOLLOW, Site.profile(who.handle)) }
            }
        }
    }
}

/** Follow, Following or Requested. Nothing for the reader's own name. */
@Composable
fun FollowButton(app: App, live: Live, who: Author, modifier: Modifier = Modifier, wide: Boolean = false, plain: Boolean = false,
                 tall: Boolean = false, current: () -> Boolean = { true }) {
    if (who.id == live.account.self?.id || !who.identifiable()) return
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    val held = bond.following || bond.requested
    val checking = !held && !bond.blocking && !bond.canFollow(who)
    if (checking || live.actions.earlier(Effect.FOLLOW, "follow ${who.id}") != null)
        return Button(if (bond.sendingFollow) "Sending…" else "Check", modifier, Kind.LINE, enabled = !bond.sendingFollow, small = true, wide = wide, tall = tall) { if (current()) app.checkFollow(live, who, bond) }
    Button(if (bond.sendingFollow) "Sending…" else if (bond.blocking) "Unblock" else if (bond.following) "Following" else if (bond.requested) "Requested" else if (bond.follower) "Follow back" else "Follow", modifier, if (held || bond.blocking || plain) Kind.LINE else Kind.WINE, enabled = !bond.sendingFollow, small = true, wide = wide, tall = tall) {
        if (!current()) return@Button
        if (bond.blocking) app.unblock(live, who) else if (held) app.show { FollowSheet(app, live, who, bond) } else app.follow(live, who, true)
    }
}

@Composable
internal fun FollowSheet(app: App, live: Live, who: Author, bond: Bond) {
    SheetTitle(who.handle)
    if (bond.requested) {
        SheetRow("Cancel request", Icons.PersonOff, colors.danger) { app.unfollow(live, who, bond) }
        return
    }
    val tie = { tie: Tie -> { on: Boolean -> app.tie(live, who, tie, on) } }
    // A switch would say off, and that is only for what Instagram did say.
    val check = { app.finish(Effect.TIE, Site.profile(who.handle), hint = "Tap Following to see what is set for ${who.handle}.") }
    if (bond.knows("close")) Toggle("Close friend", "Sees your close-friends stories", bond.close, change = tie(Tie.CLOSE)) else SheetRow("Close friend", note = "Sees your close-friends stories", value = "Check", action = check)
    if (bond.knows("favorite")) Toggle("Favorite", "Posts show higher in your feed", bond.favorite, change = tie(Tie.FAVORITE)) else SheetRow("Favorite", note = "Posts show higher in your feed", value = "Check", action = check)
    SheetRow("Mute", Icons.Mute, value = if (bond.muted && bond.mutedStories) "Posts and stories" else if (bond.muted) "Posts" else if (bond.mutedStories) "Stories" else if (bond.knows("muted") && bond.knows("mutedStories")) "Off" else "Check") { app.mute(live, who) }
    if (!bond.restricted) SheetRow("Restrict", Icons.Block) { app.restrict(live, who) }
    SheetRow("Unfollow", Icons.PersonOff, colors.danger) { app.unfollow(live, who, bond) }
}

private const val FOLLOWS = "Follows you"
/** The fact that somebody follows the reader, unless [note] already says it. Nothing while Instagram has not said so. */
private fun follows(bond: Bond, note: String) = if (bond.follower && !note.contains(FOLLOWS, true)) FOLLOWS else ""

/** Someone in a list, with why they are there. Without [tie] the list itself already says that they follow the reader. */
@Composable
fun PersonRow(app: App, live: Live, who: Author, note: String = who.note, tie: Boolean = true, end: @Composable RowScope.() -> Unit = { FollowButton(app, live, who) }) {
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    Row(Modifier.fillMaxWidth().line().clickable(onClickLabel = "Open profile") { app.person(who.handle) }.heightIn(min = 66.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Avatar(who.avatar, 46.dp)
        Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
            Named(who)
            val under = listOf(who.name, note, if (tie) follows(bond, note) else "").filter(String::isNotEmpty).distinct().joinToString(" · ")
            if (under.isNotEmpty()) Label(under, size = 13.5f, color = colors.quiet, lines = 2, height = 19f)
        }
        end()
    }
}

/** Someone in a row of cards. The words always take the room of two lines, so all cards are equally high. */
@Composable
fun PersonCard(app: App, live: Live, who: Author) {
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    Column(Modifier.width(150.dp).clip(Control).background(colors.card).border(1.dp, colors.edge, Control).clickable(onClickLabel = "Open profile") { app.person(who.handle) }.padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(who.avatar, 50.dp)
        Named(who, Modifier.padding(top = 9.dp), 14.5f)
        Label(listOf(who.note.ifEmpty { who.name }, follows(bond, who.note)).filter(String::isNotEmpty).joinToString("\n"), Modifier.padding(top = 1.dp, bottom = 6.dp).heightIn(min = with(LocalDensity.current) { 36.sp.toDp() }), 12.5f, colors.quiet, lines = 2, align = TextAlign.Center, height = 18f)
        FollowButton(app, live, who, Modifier.fillMaxWidth(), true)
    }
}

fun LazyListScope.people(app: App, live: Live, rows: List<Entry>, end: @Composable RowScope.(Author) -> Unit = { FollowButton(app, live, it) }) =
    items(rows, { it.key }, { "person" }) { row ->
        row.person?.let { who -> PersonRow(app, live, who) { end(who) } }
    }

/** Any list of people: followers, who liked a post, or suggestions. */
@Stable
open class PeopleScreen(private val title: String, override val place: Place, private val empty: String, private val detail: String = "", private val total: String = "", private val search: Boolean = false, override val grant: Grant? = null) : Screen {
    override val key = "people:${place.list}"
    private val words = TextFieldState()
    private val scroll = LazyListState()

    override suspend fun top(app: App) = glide(scroll)
    override fun close(live: Live) = live.feeds.forget(place.list)

    /** What can be done with each person, at the end of their row. */
    @Composable
    protected open fun RowScope.End(app: App, live: Live, who: Author) = FollowButton(app, live, who)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Headed({ TopBar(app, title) }) { above ->
            val padding = above.space(bottom)
            Pulled(pull, above) {
                Stated(live, listing, place, Modifier.padding(padding), empty to detail, { Lines(face = 48.dp) }) {
                    val asked = words.text.toString()
                    val rows = remember(listing.rows, asked) { matching(listing.rows, asked) }
                    Ahead(live, listing, place, scroll) { asked.isBlank() && listing.rows.size - scroll.firstVisibleItemIndex < 24 }
                    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                        if (search) item("search") { SearchField(words, "Search people", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) }
                        if (total.isNotEmpty()) item("total") { Label(total, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp), 13, colors.quiet) }
                        if (rows.isEmpty()) item("none") { Note("Nobody by that name in the ${"%,d".format(listing.rows.size)} loaded so far.") }
                        people(app, live, rows) { End(app, live, it) }
                        if (asked.isBlank()) foot(live, listing, place) else loadMatches(live, listing, place)
                    }
                }
            }
        }
    }
}

/** Everyone the reader follows, with a mark for those chosen as [tie]. [feed] shows the posts that depend on the choice. */
@Stable
class ChosenScreen(self: Self, private val tie: Tie, private val feed: Place? = null) : PeopleScreen(if (tie == Tie.CLOSE) "Close friends" else "Favorites", Site.follows(self.handle, self.id, "following"), "You don’t follow anyone yet",
    if (tie == Tie.CLOSE) "People you follow show up here, so you can pick who sees your close-friends stories." else "People you follow show up here, so you can pick your favorites.",
    if (tie == Tie.CLOSE) "Share stories and notes with only these people. They aren’t told when you add or remove them." else "Their posts show higher in your feed, and on their own in Favorites. Up to 50. They aren’t told.", true) {
    override val key = "chosen:${tie.word}"
    private var changed = false

    override fun end(live: Live) {
        if (!changed || feed == null) return
        changed = false
        live.actions.scope.launch { live.actions.renew(live.feeds.follow(feed.list), feed) }
    }

    @Composable
    override fun RowScope.End(app: App, live: Live, who: Author) {
        val bond = remember(who.id, live) { live.feeds.bond(who) }
        val on = if (tie == Tie.CLOSE) bond.close else bond.favorite
        Button(if (on) "Remove" else "Add", kind = if (on) Kind.LINE else Kind.WINE, small = true) {
            changed = true
            app.tie(live, who, tie, !on)
        }
    }
}
