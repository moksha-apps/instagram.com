package applet

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Everything else that can be done with a post. */
@Composable
fun ColumnScope.PostSheet(app: App, live: Live, post: Post, from: Place) {
    val mark = live.feeds.mark(post)
    val own = post.author.id == live.account.self?.id
    if (own && post.id.all(Char::isDigit) && post.id.length in 1..30) {
        SheetRow("Insights on Instagram", Icons.Eye) { app.reveal(Site.insights(post.id), "Post insights") }
    }
    if (own) SheetRow("Edit", Icons.Edit) { app.hide(); app.edit(post) }
    SheetRow(if (mark.saved) "Remove from saved" else "Save", if (mark.saved) Icons.BookmarkFill else Icons.Bookmark) { app.hide(); app.save(post, from) }
    SheetRow(COLLECT, Icons.Album) { app.collect(post, from) }
    if (post.offer == null && !app.hideCounts(post) && mark.likes > 0) SheetRow("See who liked it", Icons.Heart) { app.hide(); app.likers(post) }
    SheetRow("Copy link", Icons.Link) { app.copy(Site.address(Site.post(post.code))) }
    SheetRow("Share with another app", Icons.Share) { app.send(Site.post(post.code)) }
    if (own) {
        SheetRow(if (post.hidden) "Show like count to others" else "Hide like count from others", Icons.Heart) { app.hide(); live.actions.quiet(post, !post.hidden) }
        SheetRow(if (post.noComments) "Turn on commenting" else "Turn off commenting", Icons.Comment) { app.hide(); live.actions.closed(post, !post.noComments) }
    } else {
        val bond = live.feeds.bond(post.author)
        SheetRow("Open profile", Icons.Person) { app.hide(); app.person(post.author.handle) }
        if (bond.following || bond.requested) SheetRow("Following options", Icons.People) {
            app.show { FollowSheet(app, live, post.author, bond) }
        }
    }
    if (post.suggested && from == Site.home) {
        SheetRow("Not interested", Icons.EyeOff) { app.hide(); live.actions.unwanted(post, true, from) }
        SuggestionAction(app)
    }
    SheetRow(if (own) "More on Instagram" else "Report and more on Instagram", Icons.Globe) { app.reveal(Site.post(post.code), "Post") }
    if (own) SheetRow("Delete", Icons.Trash, colors.danger) { app.ask("Delete this ${if (post.film) "reel" else "post"}?", "Its likes and comments go with it.", "Delete") { live.actions.scope.launch { app.delete(live, post) } } }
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
