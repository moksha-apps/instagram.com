package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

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
        SheetRow(if (post.hidden) "Show like count" else "Hide like count", Icons.Heart) { app.hide(); live.actions.quiet(post, !post.hidden) }
        SheetRow(if (post.noComments) "Turn on commenting" else "Turn off commenting", Icons.Comment) { app.hide(); live.actions.closed(post, !post.noComments) }
        SheetRow("Pin or archive on Instagram", Icons.Archive) { app.reveal(Site.post(post.code), "Post") }
        SheetRow("Copy link", Icons.Link, action = copy)
    } else if (away) {
        if (from == Site.home || post.offer != null) SheetRow(if (post.offer != null) "Hide this ad" else "Not interested", Icons.EyeOff) { app.hide(); live.actions.unwanted(post, true, from) }
        if (post.suggested && from == Site.home) SuggestionAction(app)
        if (post.offer == null) SheetRow("Copy link", Icons.Link, action = copy)
    } else {
        if (bond.following) SheetRow(if (bond.favorite) "Remove from favorites" else "Add to favorites", if (bond.favorite) Icons.StarFill else Icons.Star) {
            val on = !bond.favorite
            app.hide()
            live.actions.tie(who, Tie.FAVORITE, on, said = true)
        }
        if (bond.following || bond.requested) SheetRow(if (bond.requested) "Cancel request" else "Unfollow ${who.handle}", Icons.PersonOff) { app.unfollow(live, who, bond) }
    }
    if (reel && !own && !away) SheetRow("Copy link", Icons.Link, action = copy)
    SheetRow("Add to collection", Icons.Folder) { app.collect(post, from) }
    if (post.offer == null && post.likers.isEmpty() && !app.hideCounts(post) && mark.likes > 0) SheetRow("See who liked it", Icons.Heart) { app.hide(); app.likers(post) }
    if (app.visits.top.key != "post:${post.code}" && post.offer == null) SheetRow("Go to post", Icons.Photo) { app.hide(); app.post(post) }
    if (!own && post.offer == null && !who.locked) SheetRow("Embed", Icons.Code) { app.show { EmbedSheet(app, post) } }
    if (!own) SheetRow(if (post.offer != null) "Report ad" else "Report", Icons.Flag, colors.danger, note = OPENS) { app.reveal(Site.post(post.code), "Report") }
    if (own) SheetRow("Delete", Icons.Trash, colors.danger) {
        app.ask("Delete this ${if (post.film) "reel" else "post"}?", "You can restore it from Recently deleted on Instagram for 30 days.", "Delete") { live.actions.scope.launch { app.delete(live, post) } }
    }
}

/** Asks first, since someone with a private account has to be asked again. */
fun App.unfollow(live: Live, who: Author, bond: Bond) =
    if (bond.requested) ask("Cancel your request?", "You can ask again later.", "Cancel request", no = "Keep it") { live.actions.follow(who, false) }
    else ask("Unfollow ${who.handle}?", "They aren’t told. If the account is private, you’d need to ask again.", "Unfollow") { live.actions.follow(who, false) }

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
        Button("Repost", Modifier.fillMaxWidth().padding(horizontal = 16.dp), glyph = Icons.Repost, wide = true) {
            hide()
            live.actions.repost(post, from) { if (it == Outcome.DONE && live.feeds.mark(post).reposted) tell("Reposted", "Undo") { if (live.feeds.mark(post).reposted) live.actions.repost(post, from) } }
        }
    }
}

private fun Actions.quiet(post: Post, on: Boolean) = own(post, "ownQuiet", on) { copy(hidden = it) }
private fun Actions.closed(post: Post, on: Boolean) = own(post, "ownClosed", on) { copy(noComments = it) }

/** Shows the change at once, and takes it back when Instagram refuses. */
private fun Actions.own(post: Post, command: String, on: Boolean, change: Post.(Boolean) -> Post) =
    wish("$command ${post.id}", on, { }, { feeds.change(feeds.now(post).change(it)) }, { ask(post, command, it) }) { result, held ->
        if (result == Outcome.FAILED) { feeds.change(feeds.now(post).change(held)); tell("Couldn’t change this post", null) {} }
        else tell("Not confirmed by Instagram", null) {}
    }

/** A menu that did not open is tried again. */
private suspend fun Actions.ask(post: Post, command: String, on: Boolean): Outcome {
    var refused = false
    val send = suspend { write(command, "$command ${post.id}", JSONObject().put("id", post.id).put("code", post.code).put("on", on), Site.post(post.code)) { refused = true } }
    return send().takeIf { it != Outcome.FAILED || refused } ?: send()
}

private suspend fun App.delete(live: Live, post: Post) {
    val place = Site.post(post.code)
    if (!remove(live, "ownDelete", post.id, JSONObject().put("id", post.id).put("code", post.code), place) { reveal(place, "Post") }) return
    live.web.outdate(Site.profile(post.author.handle))
    if (visits.top.key == "post:${post.code}") visits.pop()
    live.web.returned()
}

/** Instagram leaves the page once something is deleted, so its own answer counts too, not only the end of the command. */
suspend fun App.remove(live: Live, command: String, id: String, args: JSONObject, place: Place, look: () -> Unit): Boolean {
    live.feeds.drop(GONE)
    val since = System.currentTimeMillis()
    tell("Deleting…")
    val result = live.actions.write(command, "$command $id", args, place)
    val gone = result == Outcome.DONE || withTimeoutOrNull(if (result == Outcome.FAILED) 1_500 else 15_000) {
        snapshotFlow { live.feeds.info(GONE).value }.first { it != null && it.optString("id") == id && it.optLong("at") >= since }
    }?.optBoolean("ok") == true
    if (gone) { live.feeds.erase(id); tell("Deleted", glyph = Icons.Check) }
    else if (result == Outcome.FAILED) tell("Couldn’t delete it")
    else tell("Instagram didn’t confirm that it is deleted", "Check on Instagram", run = look)
    return gone
}

private const val GONE = "gone"
