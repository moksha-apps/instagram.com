package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** A quiet word under a comment. Its target reaches below it, so the words can stay close to the text. */
@Composable
private fun Act(text: String, color: Color = colors.quiet, action: () -> Unit) =
    Label(text, Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = action).heightIn(min = 40.dp).padding(top = 3.dp, end = 17.dp), 13, color, FontWeight.Bold, 1)

@Composable
internal fun Fold(text: String, open: Boolean, busy: Boolean, modifier: Modifier = Modifier, action: () -> Unit) =
    Row(modifier.padding(start = 62.dp).heightIn(min = 44.dp).clickable(enabled = !busy, role = Role.Button, onClick = action).padding(horizontal = 6.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        if (busy) Ring(size = 16.dp) else Icon(if (open) Icons.Up else Icons.Down, colors.action, size = 16.dp)
        Label(text, size = 13.5f, color = colors.action, weight = FontWeight.Bold)
    }

@Composable
internal fun CommentsScreen.CommentRow(app: App, live: Live, comment: Said, reply: (Said) -> Unit, modifier: Modifier = Modifier) {
    val rules = app.library.words
    val version = live.feeds.version(comment.id)
    val translated = version.text.takeIf { version.shown }
    val match = remember(rules, comment, translated, live.account.self?.id) {
        rules.comment(comment.by.id == live.account.self?.id, comment.text, translated)
    }
    Box(modifier) {
        if (match) key(comment, rules, translated) {
            Filtered(if (comment.thread.isEmpty()) "comment" else "reply",
                Modifier.padding(start = if (comment.thread.isEmpty()) 0.dp else 48.dp)) {
                CommentBody(app, live, comment, reply)
            }
        } else CommentBody(app, live, comment, reply)
    }
}

@Composable
private fun CommentsScreen.CommentBody(app: App, live: Live, comment: Said, reply: (Said) -> Unit) {
    val top = comment.thread.isEmpty()
    val likes = visibleCount(comment.likes, app.library.counts.hideComment(comment.by.id, live.account.self?.id))
    var shown by remember(comment) { mutableStateOf(!comment.covered) }
    var touched by remember(comment) { mutableStateOf(false) }
    val version = live.feeds.version(comment.id)
    val options = { app.show { CommentMenu(app, live, comment, reply) } }
    val person = { app.person(comment.by.handle) }
    Row(Modifier.fillMaxWidth().combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "Comment options", onLongClick = options.takeIf { shown }) { shown = true }
        .padding(start = if (top) 16.dp else 62.dp, top = 10.dp, end = 6.dp), verticalAlignment = Alignment.Top) {
        Avatar(comment.by.avatar, if (top) 36.dp else 28.dp, Modifier.clickable(onClickLabel = "Open profile", onClick = person))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            if (comment.pinned) Row(Modifier.padding(bottom = 1.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Icons.Pin, colors.quiet, size = 13.dp); Label("Pinned", size = 12.5f, color = colors.quiet) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Named(comment.by, Modifier.weight(1f, false).clickable(onClick = person), 13.5f)
                Label(" " + ago(comment.at * 1000) + (if (comment.by.id == post.author.id) " · Author" else "") + if (comment.edited) " · Edited" else "", size = 13.5f, color = colors.quiet, lines = 1)
            }
            if (!shown) Label("This comment may offend. Tap to read it.", Modifier.padding(top = 2.dp, bottom = 12.dp), 15, colors.quiet)
            else {
                if (comment.text.isNotEmpty()) Linked(version.words() ?: comment.words, 15, 22f, Modifier.padding(top = 2.dp)) { app.postLink(it, post, place) }
                if (comment.gif.isNotEmpty()) Picture(comment.gif, 320, Modifier.padding(vertical = 6.dp).size(128.dp), Control, "GIF", fit = true)
                if (version.shown) Label("Translated by Instagram", Modifier.padding(top = 3.dp), 13, colors.quiet)
                FlowRow {
                    if (notice(live) == null) Act("Reply") { reply(comment) }
                    if (comment.foreign && version.text != "") Act(if (version.busy) "Translating…" else if (version.shown) "See original" else "See translation", colors.action) { live.actions.translate(post, comment, place) }
                    Act("More", action = options)
                    if (comment.author && comment.by.id != post.author.id) Icon(Icons.HeartFill, colors.like, Modifier.padding(top = 6.dp), 12.dp, "Liked by ${post.author.handle}")
                }
            }
        }
        val source = remember { MutableInteractionSource() }
        Column(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).combinedClickable(source, null, role = Role.Button, onLongClickLabel = "See who liked it".takeIf { likes > 0 }, onLongClick = if (likes > 0) {{ app.hearts(post, comment) }} else null) { touched = true; like(live, comment) }
            .semantics(mergeDescendants = true) { contentDescription = countLabel(if (comment.liked) "Unlike comment" else "Like comment", likes) }.padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val ink = if (comment.liked) colors.like else colors.quiet
            Icon(if (comment.liked) Icons.HeartFill else Icons.Heart, ink, Modifier.give(source, .18f), 17.dp)
            Count(likes, ink, touched, Modifier.clearAndSetSemantics { }, 12.5f)
        }
    }
}

@Composable
private fun CommentsScreen.CommentMenu(app: App, live: Live, comment: Said, reply: (Said) -> Unit) {
    val self = live.account.self?.id
    val mine = comment.by.id == self
    val host = post.author.id == self
    SheetTitle(if (mine) "Your comment" else comment.by.handle)
    if (host && comment.thread.isEmpty()) SheetRow(if (comment.pinned) "Unpin comment" else "Pin comment", Icons.Pin, note = OPENS) { app.changeComment(post, comment, if (comment.pinned) "Unpin comment" else "Pin comment") }
    if (mine && comment.text.isNotBlank() && withinEditWindow(comment.at * 1000, System.currentTimeMillis()))
        SheetRow("Edit", Icons.Edit, note = "For 15 minutes after posting. $OPENS") { app.changeComment(post, comment, "Edit comment") }
    if (notice(live) == null && !mine) SheetRow("Reply", Icons.Reply) { app.hide(); reply(comment) }
    if (comment.text.isNotEmpty()) SheetRow("Copy text", Icons.Copy) { app.hide(); app.copy(comment.text, private = true) }
    if (!post.noShare && post.code.isNotEmpty() && comment.id.isNotEmpty() && comment.id.all(Char::isDigit)) {
        val link = Site.comment(post.code, comment.id, thread = comment.thread)
        SheetRow("Send link in Direct", Icons.Plane) { app.offerLink(link, "Comment link") }
        SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(link), "Link copied", private = true) }
        SheetRow("Share link", Icons.Share) { app.hide(); app.send(link) }
    }
    if (comment.likes > 0 && !app.library.counts.hideComment(comment.by.id, self)) SheetRow("See who liked it", Icons.Heart) { app.hide(); app.hearts(post, comment) }
    if (!mine) TieRows(app, live, comment.by)
    if (mine || host) SheetRow("Delete", Icons.Trash, colors.danger, note = if (comment.replies > 0) "Its replies are deleted too. $OPENS" else OPENS) { app.changeComment(post, comment, "Delete comment") }
    if (!mine) SheetRow("Report", Icons.Flag, colors.danger, note = OPENS) { app.revealComment(post, comment.id, "Report", "Look for the comment by ${comment.by.handle} from ${app.moment(comment.at)}. Press and hold it, then choose Report.", comment.thread) }
}

@Composable
internal fun CommentsScreen.CommentBar(app: App, live: Live, send: () -> Unit) {
    val ready by remember { derivedStateOf { !writing.bare(to) } }
    val previous = earlier(live)
    val check = previous != null || needsCheck()
    val owners = LocalOwners.current
    Begin(field, visit = to ?: Unit, on = to != null)
    Column(Modifier.fillMaxWidth().line(top = true)) { Proven(writing, Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) {
        // The field keeps its room. What stands over it scrolls when there is too little.
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            to?.let { Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Replying to ${it.by.handle}", Modifier.weight(1f), 13.5f, colors.quiet, lines = 1)
                Tap(Icons.Close, "Stop replying", size = 19.dp, tint = colors.quiet) { answer(null) }
            } }
            KeptWords(live, key, writing, Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp), { to },
                { if (it.to.isEmpty()) "" else find(live, it.to)?.id },
                { if (it == null) "You have an unsent reply. The comment it answers isn’t here." else if (it.isEmpty()) "You have an unsent comment" else "You have an unsent reply" },
                { if (it == null) "Use as a new comment" else "Use them" }) { words, under -> use(words, under?.let { find(live, it) }) }
            if (sending && owners.matched) {
                pendingText?.let { text ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                        Ring(size = 16.dp)
                        Label(text, Modifier.weight(1f).padding(start = 10.dp), 14, colors.quiet, lines = 2)
                    }
                }
            } else if (check && field.text.isNotBlank()) {
                Label("Check the earlier comment before sending another.",
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp), 13, colors.quiet)
            } else if (refused()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("Not posted. Your draft is here.", Modifier.weight(1f), 13, colors.quiet)
                    Word("Copy and open") {
                        if (app.visits.top === this@CommentBar && app.fronted && !sending && refused() &&
                            writing.free(owners) && earlier(live) == null) hand(live)
                    }
                }
            }
            if (manualReply) Copying(ready, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), "post")
        }
        Row(Modifier.padding(start = 16.dp, end = if (ready) 16.dp else 8.dp, top = if (to == null) 12.dp else 0.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Avatar(live.account.self?.avatar.orEmpty(), 32.dp)
            WriteField(field, "Add a comment", Modifier.weight(1f))
            if (sending || ready || previous != null) Button(when {
                sending -> "Posting…"
                check -> "Check"
                refused() -> "Retry"
                manualReply -> "Continue"
                else -> "Post"
            }, Modifier.widthIn(min = 98.dp), enabled = !sending) {
                if (previous != null) app.review(previous) else send()
            }
            else if (tools(live)?.optBoolean("gif") == true) Tap(Icons.Gif, "Comment with a GIF", tint = colors.action) {
                app.show {
                    SheetTitle("Choose a GIF")
                    val target = to
                    Note((if (target == null) "GIFs are chosen on the original page." else "GIFs are chosen on the original page. Find ${target.by.handle}’s comment there and tap Reply.") + " What you wrote here stays.")
                    Button("Open original page", Modifier.padding(horizontal = 16.dp), wide = true) {
                        if (app.live === live && app.fronted && app.visits.top === this@CommentBar && notice(live) == null) app.reveal(place, "Comments") else app.hide()
                    }
                }
            }
        }
    } }
}
