package applet

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*

/** What can be set for a person besides following them. */
enum class Tie(val word: String) { CLOSE("close"), FAVORITE("favorite"), POSTS("posts"), STORIES("stories"), RESTRICT("restrict"), BLOCK("block") }

/** Opens the profile of [who] on Instagram, where the reader sets [tie] themselves, and reads afterwards what it is now. */
fun App.tie(live: Live, who: Author, tie: Tie, on: Boolean) {
    if (tie == Tie.FAVORITE && on && live.feeds.knownFavorites >= 50)
        return warn("Remove someone from your 50 favorites before adding another.")
    val place = Site.profile(who.handle)
    val hint = when (tie) {
        Tie.CLOSE -> if (on) "Tap Following, then Add to close friends list." else "Tap Following, then Close friend."
        Tie.FAVORITE -> if (on) "Tap Following, then Add to favorites." else "Tap Following, then Remove from favorites."
        Tie.POSTS, Tie.STORIES -> "Tap Following, then Mute."
        Tie.RESTRICT -> if (on) "Open the three dots, then Restrict." else "Open the three dots, then Unrestrict."
        Tie.BLOCK -> if (on) "Open the three dots, then Block." else "Tap Unblock at the top."
    }
    // The menu may already say the opposite when Instagram never told how this is set.
    val fact = when (tie) { Tie.CLOSE -> "close"; Tie.FAVORITE -> "favorite"; Tie.POSTS -> "muted"; Tie.STORIES -> "mutedStories"; Tie.RESTRICT -> "restricted"; Tie.BLOCK -> "blocking" }
    val unsure = if (live.feeds.bond(who).knows(fact)) "" else " The menu there says if it’s already set."
    finish(Effect.TIE, place, hint = hint + unsure) { live.web.at(place) { } }
}

fun App.unblock(live: Live, who: Author) = ask("Unblock ${who.handle}?", "They’ll be able to see your posts and write to you again. You unblock them on Instagram.", OPEN, danger = false) { tie(live, who, Tie.BLOCK, false) }

/** What can be muted, in the order Instagram lists it. */
private enum class Quiet(val label: String) { POSTS("Posts"), STORIES("Stories"), NOTES("Notes"), REPOSTS("Reposts") }

/** What to mute is chosen here and set on Instagram. [stories] ticks those first, from a story. */
fun App.mute(live: Live, who: Author, stories: Boolean = false) = show {
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    val now = remember { buildSet { if (bond.muted) add(Quiet.POSTS); if (bond.mutedStories) add(Quiet.STORIES) } }
    var picked by remember { mutableStateOf(now + if (stories) Quiet.STORIES else Quiet.POSTS) }
    SheetTitle("Mute ${who.handle}?")
    for (one in Quiet.entries) CheckRow(one.label, one in picked) { on -> picked = if (on) picked + one else picked - one }
    Note("They aren’t told. Unmute from their profile." + if (bond.knows("muted") && bond.knows("mutedStories")) "" else " Instagram hasn’t said what is muted now, and its page shows it.")
    Button(OPEN, Modifier.fillMaxWidth().padding(horizontal = 16.dp), wide = true, enabled = picked != now) {
        val on = (picked - now).joinToString { it.label }
        val off = (now - picked).joinToString { it.label }
        val hint = "Tap Following, then Mute." + (if (on.isEmpty()) "" else " Turn on $on.") + if (off.isEmpty()) "" else " Turn off $off."
        finish(Effect.TIE, Site.profile(who.handle), hint = hint) { live.web.at(Site.profile(who.handle)) { } }
    }
}

/** Instagram's website has no bell on a profile, but its app does. So what to choose is said here, and the app opens there. */
internal fun App.bell(live: Live, who: Author) = show {
    val bond = live.feeds.bond(who)
    SheetTitle("Notify me about ${who.handle}")
    if (!bond.following) {
        Note(if (bond.requested) "Notifications start after ${who.handle} accepts your request." else "Notifications start after you follow ${who.handle}.")
        if (!bond.requested) FollowButton(this@bell, live, who, Modifier.fillMaxWidth().padding(horizontal = 16.dp), wide = true)
        return@show
    }
    Note("Instagram’s website can’t set this, but Instagram’s app can. Open the profile there and tap the bell at the top. It lists posts, stories, reels and live videos.")
    Button("Open Instagram’s app", Modifier.fillMaxWidth().padding(horizontal = 16.dp), glyph = Icons.Open, wide = true) { outside(Site.profile(who.handle)) }
    SheetRow("Notifications of this applet", Icons.Settings) { hide(); open(OwnScreen("Notifications") { app, owner -> AlertPage(app, owner) }) }
}

/** What a restriction does, before it is set. */
fun App.restrict(live: Live, who: Author) = show {
    SheetTitle("Restrict ${who.handle}?")
    for ((glyph, words) in listOf(Icons.Comment to "Their comments wait for your OK", Icons.Chat to "Their messages go to Requests", Icons.EyeOff to "They can’t see when you’re active or have read a message"))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(glyph, colors.strong, size = 21.dp); Label(words, Modifier.weight(1f), 15) }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
        Button(OPEN, wide = true) { tie(live, who, Tie.RESTRICT, true) }
        Button("Cancel", kind = Kind.LINE, wide = true) { hide() }
    }
}

/** What a block does, before it is set. */
fun App.block(live: Live, who: Author) = show {
    var all by remember { mutableStateOf(true) }
    SheetTitle("Block ${who.handle}?")
    Note("They won’t be able to find your profile, posts or story. Their likes and comments on your posts are removed.")
    ChoiceRow("Block ${who.handle} and any new accounts they make", all) { all = true }
    ChoiceRow("Block only this account", !all) { all = false }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
        Button(OPEN, kind = Kind.DANGER, wide = true) {
            finish(Effect.TIE, Site.profile(who.handle), hint = "Open the three dots, then Block. If Instagram asks, choose ${if (all) "to block new accounts as well" else "only this account"}.") { live.web.at(Site.profile(who.handle)) { } }
        }
        Button("Cancel", kind = Kind.LINE, wide = true) { hide() }
    }
}

@Composable
fun TieRows(app: App, live: Live, who: Author) {
    val bond = remember(who.id, live) { live.feeds.bond(who) }
    if (!bond.blocking) SheetRow(if (bond.restricted) "Unrestrict" else "Restrict", Icons.Mute) {
        if (bond.restricted) { app.tie(live, who, Tie.RESTRICT, false) } else app.restrict(live, who)
    }
    if (bond.blocking) SheetRow("Unblock", Icons.Block) { app.unblock(live, who) }
    else SheetRow("Block", Icons.Block, colors.danger) { app.block(live, who) }
}
