package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Everything else that can be done with a post. */
@Composable
fun ColumnScope.PostSheet(app: App, live: Live, post: Post, from: Place, reel: Boolean = false) {
    val mark = live.feeds.mark(post)
    val who = post.author
    val own = who.id == live.account.self?.id
    val bond = live.feeds.bond(who)
    val copy = { app.hide(); app.copy(Site.address(Site.post(post.code))) }
    val away = post.offer != null || post.suggested
    if (!own && !away && !reel) Row(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
        Button(if (mark.saved) "Saved" else "Save", Modifier.weight(1f), Kind.LINE, if (mark.saved) Icons.BookmarkFill else Icons.Bookmark, wide = true) { app.hide(); app.save(post, from) }
        Button("Copy link", Modifier.weight(1f), Kind.LINE, Icons.Link, wide = true, action = copy)
    }
    if (own) {
        SheetRow("Edit", Icons.Edit) { app.hide(); app.edit(post) }
        if (post.id.all(Char::isDigit) && post.id.length in 1..30) SheetRow("View insights", Icons.Stats) { app.reveal(Site.insights(post.id), "Post insights") }
        SheetRow(if (post.hidden) "Show like count" else "Hide like count", Icons.Heart) { app.own(live, post, if (post.hidden) "Unhide like count to others" else "Hide like count to others") }
        SheetRow(if (post.noComments) "Turn on commenting" else "Turn off commenting", Icons.Comment) { app.own(live, post, if (post.noComments) "Turn on commenting" else "Turn off commenting") }
        SheetRow("Pin or archive on Instagram", Icons.Archive) { app.reveal(Site.post(post.code), "Post") }
        SheetRow("Copy link", Icons.Link, action = copy)
    } else if (away) {
        if (from == Site.home || post.offer != null) SheetRow(if (post.offer != null) "Hide this ad" else "Not interested", Icons.EyeOff) { app.hide(); live.actions.unwanted(post, true) }
        if (post.suggested && from == Site.home) SuggestionAction(app)
        if (post.suggested) SheetRow("Content preferences", Icons.Sliders) { app.hide(); app.open(SettingScreen(Topic.CONTENT)) }
        if (post.offer == null) SheetRow("Copy link", Icons.Link, action = copy)
    } else {
        if (bond.following) SheetRow(if (bond.favorite) "Remove from favorites" else "Add to favorites", if (bond.favorite) Icons.StarFill else Icons.Star) {
            val on = !bond.favorite
            app.tie(live, who, Tie.FAVORITE, on)
        }
        if (bond.following || bond.requested) SheetRow(if (bond.requested) "Cancel request" else "Unfollow ${who.handle}", Icons.PersonOff) { app.unfollow(live, who, bond) }
        // Only these lists draw the note that stands for a hidden post, with its Undo.
        if (!reel && (from == Site.home || from == Site.following || from == Site.favorites)) SheetRow("Not interested", Icons.EyeOff) { app.hide(); live.actions.unwanted(post, true) }
    }
    if (reel && !own && !away) SheetRow("Copy link", Icons.Link, action = copy)
    SheetRow("Add to collection", Icons.Folder) { app.collect(post) }
    if (post.offer == null && post.likers.isEmpty() && !app.hideCounts(post) && mark.likes > 0) SheetRow("See who liked it", Icons.Heart) { app.hide(); app.likers(post) }
    if (app.visits.top.key != "post:${post.code}" && post.offer == null) SheetRow("Go to post", Icons.Photo) { app.hide(); app.post(post) }
    if (!own && post.offer == null && who.locked == false) SheetRow("Embed", Icons.Code) { app.show { EmbedSheet(app, post) } }
    if (!own) SheetRow("About this account", Icons.Info, note = OPENS) { app.reveal(Site.profile(who.handle), who.handle) }
    if (!own) SheetRow(if (post.offer != null) "Report ad" else "Report", Icons.Flag, colors.danger, note = OPENS) { app.reveal(Site.post(post.code), "Report") }
    if (own) SheetRow("Delete", Icons.Trash, colors.danger) {
        app.ask("Delete this ${if (post.film) "reel" else "post"}?", "You can restore it from Recently deleted on Instagram for 30 days.", OPEN) { app.own(live, post, "Delete", Site.profile(post.author.handle)) }
    }
}

/** Asks first, since someone with a private account has to be asked again. */
fun App.unfollow(live: Live, who: Author, bond: Bond) =
    if (bond.requested) ask("Cancel your request?", "You can ask again later.", "Cancel request", no = "Keep it") { follow(live, who, false) }
    else ask("Unfollow ${who.handle}?", "They aren’t told. If the account is private, you’d need to ask again.", "Unfollow") { follow(live, who, false) }

/** What a web page needs to show the post. It is written here, from the post's own address. */
@Composable
private fun EmbedSheet(app: App, post: Post) {
    var words by remember { mutableStateOf(true) }
    val code = "<blockquote class=\"instagram-media\"${if (words) " data-instgrm-captioned" else ""} data-instgrm-permalink=\"${Site.address(Site.post(post.code))}\" data-instgrm-version=\"14\"></blockquote><script async src=\"https://www.instagram.com/embed.js\"></script>"
    SheetTitle("Embed this post")
    Label(code, Modifier.padding(16.dp).fillMaxWidth().background(colors.track, Control).padding(12.dp), 12, colors.soft, lines = 6, mono = true, height = 18f)
    CheckRow("Include the caption", words) { words = it }
    Button("Copy code", Modifier.fillMaxWidth().padding(16.dp), wide = true) { app.hide(); app.copy(code) }
}

/** A repost is seen by others, so it is confirmed once. Taking it back is not. */
fun App.repost(live: Live, post: Post, from: Place) {
    if (live.feeds.mark(post).reposted) return live.actions.repost(post, from)
    show {
        SheetTitle("Repost")
        ItemRow(post.author.handle, sub = post.caption.ifEmpty { if (post.film) "Video" else "Photo" }, lead = { Picture(post.cover?.url(160).orEmpty(), 160, Modifier.size(52.dp), Control) })
        Note("Your followers may see this in their feed. It’s also kept in your Reposts tab.")
        Button(if (Effect.REPOST.on) "Repost" else OPEN, Modifier.fillMaxWidth().padding(horizontal = 16.dp), glyph = Icons.Repost, wide = true) {
            hide()
            live.actions.repost(post, from) { if (it == Outcome.DONE && live.feeds.mark(post).reposted) tell("Reposted", "Undo") { if (live.feeds.mark(post).reposted) live.actions.repost(post, from) } }
        }
    }
}

/** What the reader changes on their own post, from the menu Instagram shows beside it. [also] shows the change too. */
internal fun App.own(live: Live, post: Post, choice: String, also: Place? = null) {
    val place = Site.post(post.code)
    finish(Effect.OWN_POST, place, hint = "Open the three dots on this post, then $choice.") {
        also?.let { live.actions.renew(live.feeds.follow(it.list), it) }
        live.actions.again(Site.post(post.code, true))
    }
}
