package applet

import androidx.compose.foundation.layout.padding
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
fun Actions.tie(who: Author, tie: Tie, on: Boolean) {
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
    }) { result, held ->
        bond.recent.drop(tie.names)
        bond[tie] = held
        tell(if (result == Outcome.FAILED) "Couldn’t ${tie.failed} for ${who.handle}" else "Not confirmed by Instagram. Open the profile to check.", null) {}
    }
}

fun App.unblock(live: Live, who: Author) = ask("Unblock ${who.handle}?", "They can see your posts and follow you again. Instagram doesn’t tell them.", "Unblock") { live.actions.tie(who, Tie.BLOCK, false) }

/** Asks what of [who] to leave out. Nothing changes before Done. */
fun App.mute(live: Live, who: Author, stories: Boolean = false) {
    val bond = live.feeds.bond(who)
    show {
        var posts by remember { mutableStateOf(bond.muted || !stories && !bond.mutedStories) }
        var slides by remember { mutableStateOf(bond.mutedStories || stories) }
        SheetTitle("Mute ${who.handle}?")
        Note("They aren’t told. Unmute from their profile.")
        Toggle("Mute stories", "", slides) { slides = it }
        Toggle("Mute posts", "", posts) { posts = it }
        Button("Done", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), wide = true) {
            hide()
            val before = bond.muted to bond.mutedStories
            val set = { to: Pair<Boolean, Boolean> -> if (to.first != bond.muted) live.actions.tie(who, Tie.POSTS, to.first); if (to.second != bond.mutedStories) live.actions.tie(who, Tie.STORIES, to.second) }
            if (before == posts to slides) return@Button
            set(posts to slides)
            tell(if (posts || slides) "${who.handle} is muted" else "${who.handle} is no longer muted", "Undo") { set(before) }
        }
    }
}

/** Everything that is on or off for someone the reader follows. */
@Composable
fun Ties(live: Live, who: Author, bond: Bond) {
    val set = { tie: Tie -> { on: Boolean -> live.actions.tie(who, tie, on) } }
    Toggle("Close friend", "Sees what you share with close friends only", bond.close, change = set(Tie.CLOSE))
    Toggle("Favorite", "Their posts come first in your feed", bond.favorite, change = set(Tie.FAVORITE))
    Toggle("Mute posts", "", bond.muted, change = set(Tie.POSTS))
    Toggle("Mute stories", "", bond.mutedStories, change = set(Tie.STORIES))
}

@Composable
fun TieRows(app: App, live: Live, who: Author) {
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    if (!bond.blocking) SheetRow(if (bond.restricted) "Unrestrict" else "Restrict", Icons.Shield) {
        if (bond.restricted) { app.hide(); live.actions.tie(who, Tie.RESTRICT, false) }
        else app.ask("Restrict ${who.handle}?", "Only you and they will see their new comments on your posts. Their messages go to your requests, and they don’t see when you read them. Instagram doesn’t tell them.", "Restrict") { live.actions.tie(who, Tie.RESTRICT, true) }
    }
    if (bond.blocking) SheetRow("Unblock", Icons.Block) { app.unblock(live, who) }
    else SheetRow("Block", Icons.Block, colors.danger) {
        app.ask("Block ${who.handle}?", "They won’t be able to find your profile, posts or stories on Instagram. Instagram doesn’t tell them.", "Block") { live.actions.tie(who, Tie.BLOCK, true) }
    }
}
