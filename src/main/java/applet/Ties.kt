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
        return tell("Remove someone from your 50 favorites before adding another.")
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

fun App.mute(live: Live, who: Author) = tie(live, who, Tie.POSTS, true)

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
    SheetTitle("Block ${who.handle}?")
    Note("They won’t be able to find your profile, posts or story. Their likes and comments on your posts are removed.")
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
        Button(OPEN, kind = Kind.DANGER, wide = true) { tie(live, who, Tie.BLOCK, true) }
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
