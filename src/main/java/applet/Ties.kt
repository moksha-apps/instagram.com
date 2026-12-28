package applet

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import org.json.JSONObject

/** What can be set for a person besides following them, by the website's word for it. */
enum class Tie(val word: String, val failed: String, vararg names: String) {
    CLOSE("close", "change your close friends", "close"),
    FAVORITE("favorite", "change your favorites", "favorite"),
    POSTS("posts", "change what is muted", "muted"),
    STORIES("stories", "change what is muted", "mutedStories"),
    RESTRICT("restrict", "change the restriction", "restricted"),
    BLOCK("block", "change the block", "blocking", "following", "requested", "follower", "favorite", "close");

    /** What it changes in a [Bond]. */
    val names = names.toList()
}

private operator fun Bond.set(tie: Tie, on: Boolean) = when (tie) {
    Tie.CLOSE -> close = on
    Tie.FAVORITE -> favorite = on
    Tie.POSTS -> muted = on
    Tie.STORIES -> mutedStories = on
    Tie.RESTRICT -> restricted = on
    Tie.BLOCK -> blocking = on
}

/**
 * Opens the panel of the profile on the page that has [word], and says what it is there: 0 when it is nowhere, then 1 for off and 2 for on.
 * A page that was just loaded shows its buttons before they work, and a panel can open after its own step gave up, so it tries again and
 * asks the page and not the step. Without [args] there is nothing to open and it only waits.
 */
suspend fun Actions.panel(word: String, who: Author, args: JSONObject?): Int {
    suspend fun state() = revision("look", "tie:$word:${who.id} ${who.handle}").toIntOrNull() ?: 0
    var state = state()
    for (turn in 1..6) {
        if (state > 0) break
        if (args == null) delay(700) else submit("openTie", "open $word ${who.id}", args)
        state = state()
    }
    return state
}

/** Sets one of them on the person's own profile, wherever the reader is. */
/** [said] tells about a changed favorite, where no button shows it. */
fun Actions.tie(who: Author, tie: Tie, on: Boolean, said: Boolean = false) {
    val bond = feeds.bond(who)
    if (tie == Tie.FAVORITE && on && !bond.favorite && feeds.knownFavorites >= 50)
        return tell("Remove someone from your 50 favorites before adding another.", null) {}
    val place = Site.profile(who.handle)
    val key = "${tie.word} ${who.id}"
    val args = { now: Boolean -> JSONObject().put("id", who.id).put("handle", who.handle).put("kind", tie.word).put("on", now) }
    wish(key, on, { bond.recent.set(tie.names, it) }, { bond[tie] = it }, { now ->
        // The handle may have passed to somebody else since, so the profile is loaded afresh and has to say whose it is.
        web.outdate(place)
        web.at(place) {
            // Only a button in place of Follow unblocks, so there is no panel to open.
            val result = when (if (tie == Tie.BLOCK && !now) panel("blocked", who, null) else panel(tie.word, who, args(now))) {
                0 -> Outcome.FAILED
                if (now) 2 else 1 -> Outcome.DONE
                else -> submit("setTie", key, args(now))
            }
            // The website leaves its panel open and some of its words as they were.
            web.outdate(place)
            // A block ends following in both directions, and an unblock does not bring it back.
            if (result == Outcome.DONE && tie == Tie.BLOCK && now) { bond.following = false; bond.requested = false; bond.follower = false; bond.favorite = false; bond.close = false }
            result
        } ?: Outcome.FAILED
    }, done = { result ->
        val words = when (tie) { Tie.RESTRICT -> if (on) "Restricted" else "No longer restricted"; Tie.BLOCK -> if (on) "Blocked ${who.handle}" else "Unblocked ${who.handle}"; Tie.FAVORITE -> if (!said) "" else if (on) "Added ${who.handle} to favorites" else "Removed ${who.handle} from favorites"; else -> "" }
        if (result == Outcome.DONE && words.isNotEmpty()) tell(words, if (tie == Tie.FAVORITE) "Undo" else null) { if (bond.favorite == on) tie(who, tie, !on, said) }
    }) { result, held ->
        bond.recent.drop(tie.names)
        bond[tie] = held
        tell(if (result == Outcome.FAILED) "Couldn’t ${tie.failed} for ${who.handle}" else "Not confirmed by Instagram. Open the profile to check.", null) {}
    }
}

fun App.unblock(live: Live, who: Author) = ask("Unblock ${who.handle}?", "They’ll be able to see your posts and write to you again.", "Unblock", danger = false) { live.actions.tie(who, Tie.BLOCK, false) }

/** Asks what of [who] to leave out. Nothing changes before Done. */
fun App.mute(live: Live, who: Author, stories: Boolean = false) {
    val bond = live.feeds.bond(who)
    show {
        var posts by remember { mutableStateOf(bond.muted) }
        var slides by remember { mutableStateOf(bond.mutedStories || stories) }
        SheetTitle("Mute ${who.handle}")
        Toggle("Posts", "", posts) { posts = it }
        Toggle("Stories", "", slides) { slides = it }
        Button("Done", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), wide = true) {
            hide()
            val before = bond.muted to bond.mutedStories
            val set = { to: Pair<Boolean, Boolean> -> if (to.first != bond.muted) live.actions.tie(who, Tie.POSTS, to.first); if (to.second != bond.mutedStories) live.actions.tie(who, Tie.STORIES, to.second) }
            if (before == posts to slides) return@Button
            set(posts to slides)
            tell(if (posts || slides) "Muted ${who.handle}" else "Unmuted ${who.handle}", "Undo") { set(before) }
        }
    }
}

/** What a restriction does, before it is set. */
fun App.restrict(live: Live, who: Author) = show {
    SheetTitle("Restrict ${who.handle}?")
    for ((glyph, words) in listOf(Icons.Comment to "Their comments wait for your OK", Icons.Chat to "Their messages go to Requests", Icons.EyeOff to "They can’t see when you’re active or have read a message"))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(glyph, colors.strong, size = 21.dp); Label(words, Modifier.weight(1f), 15) }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
        Button("Restrict", wide = true) { hide(); live.actions.tie(who, Tie.RESTRICT, true) }
        Button("Cancel", kind = Kind.LINE, wide = true) { hide() }
    }
}

/** What a block does, before it is set. */
fun App.block(live: Live, who: Author) = show {
    SheetTitle("Block ${who.handle}?")
    Note("They won’t be able to find your profile, posts or story. Their likes and comments on your posts are removed.")
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
        Button("Block", kind = Kind.DANGER, wide = true) { hide(); live.actions.tie(who, Tie.BLOCK, true) }
        Button("Cancel", kind = Kind.LINE, wide = true) { hide() }
    }
}

@Composable
fun TieRows(app: App, live: Live, who: Author) {
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    if (!bond.blocking) SheetRow(if (bond.restricted) "Unrestrict" else "Restrict", Icons.Mute) {
        if (bond.restricted) { app.hide(); live.actions.tie(who, Tie.RESTRICT, false) } else app.restrict(live, who)
    }
    if (bond.blocking) SheetRow("Unblock", Icons.Block) { app.unblock(live, who) }
    else SheetRow("Block", Icons.Block, colors.danger) { app.block(live, who) }
}
