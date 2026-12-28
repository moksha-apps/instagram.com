package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** One comment or reply. [thread] is the comment it answers, or "" at the top level. */
@Immutable
class Said(json: JSONObject, val thread: String) {
    val id: String = json.optString("id")
    val by = Read.author(json.getJSONObject("by"))
    val text: String = json.optString("text")
    val words = Words.of(text)
    /** In seconds, as the website tells comments apart by it. */
    val at = json.optLong("at")
    val gif: String = json.optString("gif")
    val replies = json.optInt("replies")
    val edited = json.optBoolean("edited")
    /** Instagram folds it away because it may offend. */
    val covered = json.optBoolean("covered")
    val author = json.optBoolean("author")
    /** Instagram has it in the reader's language too. */
    val foreign = json.optBoolean("foreign")
    /** It was pinned when the website's page was drawn. */
    val lead = json.optBoolean("pinned")
    var pinned by mutableStateOf(lead)
    var liked by mutableStateOf(json.optBoolean("liked"))
    var likes by mutableLongStateOf(json.optLong("likes"))
    var busy by mutableStateOf(false)

    /** What tells it apart on the website, where most comments do not show their number. */
    fun args(): JSONObject = JSONObject().put("id", id).put("handle", by.handle).put("at", at).put("text", text)
}

/** What the reader wrote and Instagram has not shown yet. */
private class Sending(val key: String, val text: String, val to: Said?) { var state by mutableStateOf(Outcome.CHANGED) }

internal fun commentNotice(off: Boolean, limited: Boolean, disabled: Boolean, notice: String): String? = when {
    off -> "Comments are turned off for this post."
    notice.isNotBlank() -> notice
    limited -> "Instagram limits who can comment on this post. You can still read the conversation."
    disabled -> "Commenting is unavailable right now."
    else -> null
}

/** The comments of a post, over the page they were opened from. */
@Stable
class CommentsScreen(private val post: Post) : Screen {
    override val key = "comments:${post.id}"
    override val place = Site.comments(post.code, post.id)
    override val bare = true
    override val rises = true
    override val clear = true
    private val scroll = LazyListState()
    private var order by mutableStateOf(CommentOrder.PERSONAL)
    private val panel = Panel()
    private val field = TextFieldState()
    private var to by mutableStateOf<Said?>(null)
    private val made = HashMap<String, Said>()
    private val opened = mutableStateListOf<String>()
    private val asking = mutableStateMapOf<String, Boolean>()
    private val gone = mutableStateMapOf<String, Boolean>()
    private val sending = mutableStateListOf<Sending>()
    private var count = 0
    private var replied = false

    override fun back(): Boolean = (to != null).also { if (it) answer(null) }

    override fun close(live: Live) {
        live.feeds.forget(place.list)
        for (id in opened) live.feeds.forget("thread:$id")
        live.feeds.drop("said")
        live.feeds.drop("commentTools")
        // The page still counts the replies it had when it was read.
        if (replied) live.web.outdate(place)
    }

    private fun said(row: Entry, thread: String): Said {
        val old = made[row.key]
        if (old != null && old.text == row.data.optString("text") && old.covered == row.data.optBoolean("covered")) return old
        return Said(row.data, thread).also { made[row.key] = it }
    }

    private fun answer(who: Said?) {
        val old = to?.let { "@${it.by.handle} " }
        to = who
        if (who != null) field.setTextAndPlaceCursorAtEnd("@${who.by.handle} ")
        else if (old != null && field.text.toString() == old) field.clearText()
    }

    private fun open(live: Live, comment: Said) {
        val list = "thread:${comment.id}"
        if (comment.id !in opened) opened += comment.id
        val listing = live.feeds.follow(list)
        if (listing.known && !listing.more || asking[comment.id] == true) return
        asking[comment.id] = true
        live.actions.scope.launch {
            val came = (if (apart(live, comment)) live.desk.use(Site.wide(post.code), keep = true) {
                    withTimeoutOrNull(20_000) { while (!live.actions.view("deskReplies", "more $list", comment.args().put("list", list), DESK)) delay(500); true }
                }
                else live.web.at(place) { live.actions.view("openReplies", "more $list", comment.args().put("list", list)) }) == true
            if (came) withTimeoutOrNull(2_000) { while (!listing.known) delay(30) }
            asking.remove(comment.id)
            if (!came) { if (!listing.known) opened -= comment.id; live.actions.tell("The replies didn’t load", null) {} }
        }
    }

    private fun tools(live: Live) = live.feeds.info("commentTools").value?.takeIf { it.optString("code") == post.code }

    private fun notice(live: Live): String? {
        val tools = tools(live)
        return commentNotice(post.noComments, post.viewerLimited, tools?.optBoolean("disabled") == true, tools?.optString("notice").orEmpty())
    }

    private fun send(live: Live) {
        if (notice(live) != null) return
        val text = field.text.trim().toString()
        if (text.isEmpty()) return
        val item = Sending("sending ${count++}", text, to)
        field.clearText()
        to = null
        sending += item
        push(live, item)
    }

    private fun push(live: Live, item: Sending) {
        if (notice(live) != null) return
        item.state = Outcome.CHANGED
        live.actions.scope.launch {
            val args = JSONObject().put("text", item.text).put("post", post.id)
            val top = item.to
            if (top != null) args.put("to", top.args().put("thread", top.thread.ifEmpty { top.id }))
            val info = live.feeds.info("said")
            val result = press(live, top, "addComment", "deskSay", args, "say ${post.id}")
            if (result == Outcome.DONE) {
                live.feeds.mark(post).comments++
                // Instagram's own copy, with its number, takes the place of the reader's.
                val copy = withTimeoutOrNull(3_000) { while (info.value?.optString("text")?.trim() != item.text) delay(30); info.value }
                if (copy != null) {
                    val row = Entry(copy.getString("id"), "comment", null, null, copy)
                    val root = top?.run { thread.ifEmpty { id } }
                    // Instagram rounds the number of the comment it answers. When that changes it, the reply becomes an ordinary comment.
                    val lost = top != null && copy.optString("to").let { it.isNotEmpty() && it != top.id && it != root }
                    val inside = root != null && !lost
                    val list = live.feeds.follow(if (inside) "thread:$root" else place.list)
                    val folded = inside && root !in opened
                    if (folded) opened += root!!
                    if (list.rows.none { it.key == row.key }) list.rows = if (inside) list.rows + row else listOf(row) + list.rows
                    list.known = true
                    if (inside && top!!.replies == 0) list.more = false
                    if (top != null) replied = true
                    if (lost) live.web.outdate(place)
                    // The website folds a first reply away, and nothing can be done with it there until it shows.
                    if (folded) live.web.at(place) { live.actions.view("openReplies", "more ${list.key}", top!!.args().put("list", list.key)) }
                    sending -= item
                    return@launch
                }
            }
            item.state = result
        }
    }

    /** The website's phone layout leaves out a comment that was pinned on the reader's own post. Its desktop layout has them all. */
    private fun apart(live: Live, comment: Said?) = comment?.lead == true && post.author.id == live.account.self?.id

    private suspend fun press(live: Live, comment: Said?, command: String, other: String, args: JSONObject, target: String = "comment ${comment?.id}"): Outcome =
        if (!apart(live, comment)) live.actions.write(command, target, args, place)
        else live.desk.use(Site.wide(post.code)) { live.actions.submit(other, target, args, DESK, patience = 12_000) } ?: Outcome.FAILED

    private fun like(live: Live, comment: Said, on: Boolean) {
        val actions = live.actions
        actions.wish("comment ${comment.id}", on, { comment.busy = it }, { now ->
            if (comment.liked != now) { comment.liked = now; comment.likes = (comment.likes + if (now) 1 else -1).coerceAtLeast(0) }
        }, { now -> press(live, comment, "setCommentLiked", "deskHeart", comment.args().put("on", now)) }) { result, held ->
            if (held == comment.liked) return@wish
            comment.liked = held
            comment.likes = (comment.likes + if (held) 1 else -1).coerceAtLeast(0)
            actions.tell(if (result == Outcome.FAILED) "Couldn’t like this comment" else "Not confirmed by Instagram", null) {}
        }
    }

    private fun delete(live: Live, comment: Said) {
        gone[comment.id] = true
        live.actions.scope.launch {
            val result = press(live, comment, "deleteComment", "deskGone", comment.args())
            if (result == Outcome.DONE) { live.feeds.mark(post).let { it.comments = (it.comments - 1 - comment.replies).coerceAtLeast(0) }; return@launch }
            gone.remove(comment.id)
            live.actions.tell(if (result == Outcome.FAILED) "Couldn’t delete the comment" else "Not confirmed by Instagram", null) {}
        }
    }

    private fun pin(live: Live, comment: Said, on: Boolean) = live.actions.wish("pin ${comment.id}", on, {}, { comment.pinned = it },
        { press(live, comment, "setPinned", "deskPin", comment.args().put("on", it)) }) { result, held ->
        comment.pinned = held
        live.actions.tell(if (result == Outcome.UNSURE) "Not confirmed by Instagram" else if (on) "Couldn’t pin the comment" else "Couldn’t unpin the comment", null) {}
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        live.feeds.info("said")
        val focus = remember { FocusRequester() }
        val keys = LocalFocusManager.current
        val reason = notice(live)
        val reply = { comment: Said -> if (notice(live) == null) { answer(comment); focus.requestFocus() }; Unit }
        val ordered by remember(listing.rows, order) {
            val comments = listing.rows.map { said(it, "") }
            val bonds = if (order == CommentOrder.FOLLOWING)
                comments.associateWith { live.feeds.bond(it.by) } else emptyMap()
            derivedStateOf {
                val pinned = compareByDescending<Said> { it.pinned }
                comments.sortedWith(when (order) {
                    CommentOrder.PERSONAL -> pinned
                    CommentOrder.RECENT -> pinned.thenByDescending { it.at }
                    CommentOrder.VERIFIED -> pinned.thenByDescending { it.by.verified }
                    CommentOrder.FOLLOWING -> pinned.thenByDescending { bonds.getValue(it).following }
                })
            }
        }
        Panel(app, this, panel, "Comments", {
            if (reason == null) Bar(app, live, focus) { keys.clearFocus(); send(live) }
            else Label(reason, Modifier.padding(16.dp), 15, colors.quiet)
        }) {
            Ahead(live, listing, place) { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
            var late by remember { mutableStateOf(false) }
            LaunchedEffect(listing.known, late) { if (!listing.known && !late) { delay(25_000); late = true } }
            LaunchedEffect(sending.size) { if (sending.lastOrNull()?.to == null && sending.isNotEmpty()) scroll.animateScrollToItem(0) }
            // The part of the panel below the screen's edge has to be reachable too.
            val rest = with(androidx.compose.ui.platform.LocalDensity.current) { panel.rest.toDp() }
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = 96.dp + (if (panel.shift > 0f) rest else 0.dp) + WindowInsets.ime.asPaddingValues().calculateBottomPadding())) {
                if (post.caption.isNotEmpty()) item("caption") { Written(app, live, post) }
                items(sending.filter { it.to == null }, { it.key }) { Waiting(app, live, it, 0) }
                if (ordered.size > 1) item("order") {
                    SheetRow(order.label, Icons.Down) {
                        app.show {
                            SheetTitle("Order comments")
                            for (choice in CommentOrder.entries) ChoiceRow(choice.label, choice == order) {
                                order = choice
                                app.hide()
                            }
                        }
                    }
                }
                for (comment in ordered) {
                    if (comment.id in gone) continue
                    item(comment.id, "comment") { Box(Modifier.animateItem(null, fadeOutSpec = null)) { One(app, live, comment, reply) } }
                    val answers = sending.filter { it.to?.let { to -> to.thread.ifEmpty { to.id } } == comment.id }
                    val below = if (comment.id in opened) live.feeds.follow("thread:${comment.id}") else null
                    val rows = below?.rows.orEmpty().filter { it.key !in gone }
                    items(rows, { "${comment.id} ${it.key}" }, { "comment" }) { One(app, live, said(it, comment.id), reply) }
                    items(answers, { it.key }) { Waiting(app, live, it, 44) }
                    val left = comment.replies - rows.size
                    if (asking[comment.id] == true) item("wait ${comment.id}") { Box(Modifier.padding(start = 64.dp).height(40.dp), Alignment.CenterStart) { Ring(size = 18.dp) } }
                    else if (comment.replies > 0 && (below == null || below.known && below.more && left > 0)) item("more ${comment.id}") {
                        Box(Modifier.padding(start = 56.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open(live, comment) }.padding(start = 8.dp, top = 4.dp, end = 8.dp), Alignment.TopStart) {
                            Label(if (below == null) "View $left ${if (left == 1) "reply" else "replies"}" else "View $left more", size = 14, color = colors.action, weight = FontWeight.Bold)
                        }
                    }
                }
                when {
                    listing.rows.isNotEmpty() -> foot(live, listing, place)
                    listing.problem.isNotEmpty() || late && !listing.known -> item { Blank("The comments didn’t load", problem(listing), action = "Try again") { late = false; listing.problem = ""; live.actions.scope.launch { live.web.again(place) } } }
                    !listing.known -> item { Lines(count = 5, face = 36.dp) }
                    sending.isEmpty() -> item { Blank("No comments yet", if (reason == null) "Be the first to say something." else "") }
                }
            }
        }
    }

    /** The caption, cut to three lines so that a long one does not push every comment off the panel. */
    @Composable
    private fun Written(app: App, live: Live, post: Post) {
        val foreign = post.captionId.takeIf { post.foreign } ?: live.feeds.info("foreign:${post.id}").value?.optString("captionId").orEmpty()
        val version = live.feeds.version(foreign)
        val edge = colors.divider
        var open by rememberSaveable { mutableStateOf(false) }
        var more by remember { mutableStateOf(post.caption.length > 130) }
        Row(Modifier.fillMaxWidth().drawBehind { drawRect(edge, androidx.compose.ui.geometry.Offset(0f, size.height - 1f), size.copy(height = 1f)) }.padding(16.dp)) {
            Avatar(post.author.avatar, 36.dp, Modifier.clickable { app.person(post.author.handle) })
            Column(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, enabled = !open && more, onClickLabel = "Read more") { open = true }.padding(start = 12.dp)) {
                Linked(version.words(post.author.handle) ?: post.words, 15, 21f, lines = if (open) Int.MAX_VALUE else 3, cut = { if (!open) more = it }) { app.postLink(it, post, place) }
                Label(ago(post.at) + if (!open && more) " · more" else "", Modifier.padding(top = 4.dp), 13, colors.quiet)
                if (foreign.isNotEmpty()) Translate(version) { live.actions.translate(post, place, foreign) }
            }
        }
    }

    @Composable
    private fun One(app: App, live: Live, comment: Said, reply: (Said) -> Unit) {
        val rules = app.library.words
        val version = live.feeds.version(comment.id)
        val translated = version.text.takeIf { version.shown }
        val match = remember(rules, comment, translated, live.account.self?.id) {
            rules.comment(comment.by.id == live.account.self?.id, comment.text, translated)
        }
        if (match) key(comment, rules, translated) {
            Filtered(if (comment.thread.isEmpty()) "comment" else "reply",
                Modifier.padding(start = if (comment.thread.isEmpty()) 0.dp else 48.dp)) {
                CommentBody(app, live, comment, reply)
            }
        } else CommentBody(app, live, comment, reply)
    }

    @Composable
    private fun CommentBody(app: App, live: Live, comment: Said, reply: (Said) -> Unit) {
        val likes = visibleCount(comment.likes, app.library.counts.hideComment(comment.by.id, live.account.self?.id))
        var shown by remember(comment) { mutableStateOf(!comment.covered) }
        val version = live.feeds.version(comment.id)
        Row(Modifier.fillMaxWidth().combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "Comment options", onLongClick = if (shown) {{ app.show { Options(app, live, comment, reply) } }} else null) { shown = true }
            .padding(start = if (comment.thread.isEmpty()) 16.dp else 64.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Avatar(comment.by.avatar, if (comment.thread.isEmpty()) 36.dp else 28.dp, Modifier.padding(top = 2.dp).clickable(onClickLabel = "Open profile") { app.person(comment.by.handle) })
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Named(comment.by, Modifier.weight(1f, false).clickable { app.person(comment.by.handle) }, 13.5f)
                    Label("  " + ago(comment.at * 1000) + (if (comment.edited) " · Edited" else "") + (if (comment.by.id == post.author.id) " · Author" else "") + if (comment.pinned) " · Pinned" else "", size = 13, color = colors.quiet, lines = 1)
                }
                if (!shown) Label("This comment may offend. Tap to read it.", size = 15, color = colors.quiet)
                else {
                    if (comment.text.isNotEmpty()) Linked(version.words() ?: comment.words, 15, 21f) { app.postLink(it, post, place) }
                    if (comment.gif.isNotEmpty()) Picture(comment.gif, 320, Modifier.padding(vertical = 4.dp).size(128.dp), RoundedCornerShape(12.dp), "GIF", fit = true)
                }
                Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (notice(live) == null) Label("Reply", Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { reply(comment) }.padding(vertical = 8.dp).padding(end = 16.dp), 13, colors.quiet, FontWeight.Bold)
                    if (comment.foreign && shown) Translate(version, Modifier.padding(end = 16.dp)) { live.actions.translate(post, comment, place) }
                    if (comment.author && comment.by.id != post.author.id) { Icon(Icons.HeartFill, colors.like, size = 12.dp); Label("by ${post.author.handle}", Modifier.padding(start = 4.dp), 13, colors.quiet, lines = 1) }
                }
            }
            Column(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClickLabel = "See who liked it".takeIf { likes > 0 }, onLongClick = if (likes > 0) {{ app.hearts(post, comment) }} else null) { like(live, comment, !comment.liked) }
                .semantics(mergeDescendants = true) { contentDescription = countLabel(if (comment.liked) "Unlike comment" else "Like comment", likes) }.padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (comment.liked) Icons.HeartFill else Icons.Heart, if (comment.liked) colors.like else colors.quiet, size = 17.dp)
                if (likes > 0) Label(short(likes), Modifier.clearAndSetSemantics { }, 12, colors.quiet)
            }
        }
    }

    @Composable
    private fun Options(app: App, live: Live, comment: Said, reply: (Said) -> Unit) {
        val self = live.account.self?.id
        if (notice(live) == null) SheetRow("Reply", Icons.Reply) { app.hide(); reply(comment) }
        if (comment.text.isNotEmpty()) SheetRow("Copy", Icons.Copy) { app.copy(comment.text) }
        if (comment.likes > 0 && !app.library.counts.hideComment(comment.by.id, self)) SheetRow("See who liked it", Icons.Heart) { app.hide(); app.hearts(post, comment) }
        if (comment.by.id == self && comment.text.isNotBlank() && withinEditWindow(comment.at * 1000, System.currentTimeMillis())) {
            SheetRow("Editing options on Instagram", Icons.Edit) { app.reveal(place, "Comments on Instagram") }
        }
        if (post.author.id == self && comment.thread.isEmpty()) SheetRow(if (comment.pinned) "Unpin" else "Pin to the top", Icons.Pin) {
            app.hide()
            if (!comment.pinned && made.values.count { it.pinned && it.thread.isEmpty() && it.id !in gone } >= 3)
                app.tell("Unpin a comment before pinning another.")
            else pin(live, comment, !comment.pinned)
        }
        if (comment.by.id == self || post.author.id == self) SheetRow("Delete", Icons.Trash, colors.danger) { app.ask("Delete this comment?", if (comment.replies > 0) "Its replies are deleted too." else "It can’t be brought back.", "Delete") { delete(live, comment) } }
        if (comment.by.id != self) {
            TieRows(app, live, comment.by)
            SheetRow("Report on Instagram", Icons.Flag, colors.danger) { app.reveal(place, "Comments") }
        }
    }

    /** The reader's own words, until Instagram has them. */
    @Composable
    private fun Waiting(app: App, live: Live, item: Sending, inset: Int) {
        val self = live.account.self
        val failed = item.state == Outcome.FAILED
        Row(Modifier.fillMaxWidth().padding(start = (16 + inset).dp, top = 8.dp, end = 16.dp, bottom = 8.dp)) {
            Avatar(self?.avatar.orEmpty(), if (inset == 0) 36.dp else 28.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Label(self?.handle.orEmpty(), size = 14, color = colors.strong, weight = FontWeight.Bold)
                Label(item.text, Modifier.graphicsLayer { alpha = if (item.state == Outcome.CHANGED) .6f else 1f }, 15)
                when (item.state) {
                    Outcome.CHANGED -> Label("Sending…", size = 13, color = colors.quiet)
                    Outcome.DONE -> Label("now", size = 13, color = colors.quiet)
                    Outcome.UNSURE -> Label("Not confirmed. Refresh to see if it was sent.", size = 13, color = colors.quiet)
                    Outcome.FAILED -> Row {
                        if (notice(live) == null) Button("Send again", small = true) { push(live, item) }
                        Button("Discard", Modifier.padding(start = 8.dp), kind = Kind.LINE, small = true) { sending -= item }
                    }
                }
            }
            if (failed) Icon(Icons.Info, colors.danger, size = 18.dp, label = "Not sent")
        }
    }

    @Composable
    private fun Bar(app: App, live: Live, focus: FocusRequester, send: () -> Unit) {
        val edge = colors.divider
        val ready by remember { derivedStateOf { field.text.isNotBlank() && field.text.trim().toString() != to?.let { "@${it.by.handle}" } } }
        LaunchedEffect(to) { if (to != null) runCatching { focus.requestFocus() } }
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(edge, size = size.copy(height = 1f)) }) {
            to?.let { Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Replying to ${it.by.handle}", Modifier.weight(1f), 13, colors.quiet, lines = 1)
                Tap(Icons.Close, "Stop replying", size = 16.dp, tint = colors.quiet) { answer(null) }
            } }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                Avatar(live.account.self?.avatar.orEmpty(), 36.dp, Modifier.padding(bottom = 4.dp))
                Box(Modifier.padding(horizontal = 8.dp).weight(1f).clip(RoundedCornerShape(12.dp)).background(colors.field).heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 10.dp), Alignment.CenterStart) {
                    Typing(field, "Add a comment", Modifier.fillMaxWidth(), 5, focus = focus)
                }
                if (!ready) {
                    val gif = tools(live)?.optBoolean("gif") == true
                    Tap(if (gif) Icons.Smile else Icons.Dots, if (gif) "GIF on Instagram" else "More comment options") {
                        app.show {
                            SheetTitle(if (gif) "GIF on Instagram" else "Comment options on Instagram")
                            val target = to
                            val hint = if (target == null) "Choose a GIF there if available." else "Find @${target.by.handle}’s comment and tap Reply there. Choose a GIF if available."
                            Label("$hint Your text stays here.", Modifier.padding(16.dp), 15, colors.quiet)
                            SheetRow("Open comments on Instagram", Icons.Comment) {
                                if (app.live === live && app.fronted && app.visits.top === this@CommentsScreen && notice(live) == null)
                                    app.reveal(place, "Comments on Instagram")
                                else app.hide()
                            }
                        }
                    }
                }
                Tap(Icons.ArrowUp, "Post comment", Modifier.graphicsLayer { alpha = if (ready) 1f else .35f }, colors.action) { if (ready) send() }
            }
        }
    }
}
