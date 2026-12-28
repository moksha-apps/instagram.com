package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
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
internal class Sending(val key: String, val text: String, val to: Said?) { var state by mutableStateOf(Outcome.CHANGED) }

internal fun commentNotice(off: Boolean, limited: Boolean, disabled: Boolean, notice: String): String? = when {
    off -> "Comments are turned off for this post."
    notice.isNotBlank() -> notice
    limited -> "Instagram limits who can comment on this post. You can still read the conversation."
    disabled -> "Commenting is unavailable right now."
    else -> null
}

/** The comments of a post: a page of their own, or a panel [over] a reel that stays in view. */
@Stable
class CommentsScreen(internal val post: Post, private val over: Boolean = false) : Screen {
    override val key = "comments:${post.id}"
    override val place = Site.comments(post.code, post.id)
    override val bare = true
    override val rises = true
    override val clear get() = over
    override val inner get() = to != null
    private val scroll = LazyListState()
    private var order by mutableStateOf(CommentOrder.PERSONAL)
    private val panel = Panel()
    internal val field = TextFieldState()
    internal var to by mutableStateOf<Said?>(null)
    internal val made = HashMap<String, Said>()
    /** The threads that are unfolded, and every one that was read. */
    private val opened = mutableStateListOf<String>()
    private val read = HashSet<String>()
    /** The reader's newest comment, marked for a moment. */
    internal var fresh by mutableStateOf("")
    private val asking = mutableStateMapOf<String, Boolean>()
    internal val gone = mutableStateMapOf<String, Boolean>()
    private val sending = mutableStateListOf<Sending>()
    private var count = 0
    private var replied = false

    override fun back(): Boolean = (to != null).also { if (it) answer(null) }

    override fun close(live: Live) {
        live.feeds.forget(place.list)
        for (id in read) live.feeds.forget("thread:$id")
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

    internal fun answer(who: Said?) {
        val old = to?.let { "@${it.by.handle} " }
        to = who
        // Only the name in front changes. What was already written stays.
        val written = field.text.toString().let { if (old != null) it.removePrefix(old) else it }
        if (who != null) field.setTextAndPlaceCursorAtEnd("@${who.by.handle} $written")
        else if (old != null && written.isEmpty()) field.clearText()
    }

    private fun open(live: Live, comment: Said) {
        val list = "thread:${comment.id}"
        if (comment.id !in opened) opened += comment.id
        read += comment.id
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

    internal fun tools(live: Live) = live.feeds.info("commentTools").value?.takeIf { it.optString("code") == post.code }

    internal fun notice(live: Live): String? {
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

    internal fun push(live: Live, item: Sending) {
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
                    if (folded) { opened += root!!; read += root }
                    if (list.rows.none { it.key == row.key }) list.rows = if (inside) list.rows + row else listOf(row) + list.rows
                    list.known = true
                    if (inside && top!!.replies == 0) list.more = false
                    if (top != null) replied = true
                    if (lost) live.web.outdate(place)
                    // The website folds a first reply away, and nothing can be done with it there until it shows.
                    if (folded) live.web.at(place) { live.actions.view("openReplies", "more ${list.key}", top!!.args().put("list", list.key)) }
                    sending -= item
                    fresh = row.key
                    live.actions.tell("Comment posted", "Undo") { delete(live, said(row, if (inside) root!! else "")) }
                    delay(4_000)
                    if (fresh == row.key) fresh = ""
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

    internal fun like(live: Live, comment: Said, on: Boolean) {
        val actions = live.actions
        actions.wish("comment ${comment.id}", on, { comment.busy = it }, { now ->
            if (comment.liked != now) { comment.liked = now; comment.likes = (comment.likes + if (now) 1 else -1).coerceAtLeast(0) }
        }, { now -> press(live, comment, "setCommentLiked", "deskHeart", comment.args().put("on", now)) }) { result, held ->
            if (held == comment.liked) return@wish
            comment.liked = held
            comment.likes = (comment.likes + if (held) 1 else -1).coerceAtLeast(0)
            actions.tell(if (result == Outcome.FAILED) "Couldn’t ${if (on) "like" else "unlike"} this comment" else "Not confirmed by Instagram", null) {}
        }
    }

    /** Hidden at once, and sent when the time to change one's mind is over. */
    internal fun remove(live: Live, comment: Said) {
        gone[comment.id] = true
        live.actions.scope.launch {
            var kept = false
            live.actions.tell("Deleting this comment", "Undo") { kept = true; gone.remove(comment.id) }
            delay(5_000)
            if (!kept) delete(live, comment)
        }
    }

    internal fun delete(live: Live, comment: Said) {
        gone[comment.id] = true
        live.actions.scope.launch {
            val result = press(live, comment, "deleteComment", "deskGone", comment.args())
            if (result == Outcome.DONE) {
                live.feeds.mark(post).let { it.comments = (it.comments - 1 - comment.replies).coerceAtLeast(0) }
                live.actions.tell("Comment deleted", null) {}
                return@launch
            }
            gone.remove(comment.id)
            live.actions.tell(if (result == Outcome.FAILED) "Couldn’t delete the comment" else "Not confirmed by Instagram", null) {}
        }
    }

    internal fun pin(live: Live, comment: Said, on: Boolean) = live.actions.wish("pin ${comment.id}", on, {}, { comment.pinned = it },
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
        val foot: @Composable () -> Unit = {
            if (reason == null) CommentBar(app, live, focus) { keys.clearFocus(); send(live) }
            else Label(reason, Modifier.fillMaxWidth().line(top = true).padding(horizontal = 24.dp, vertical = 22.dp), 14, colors.quiet, align = TextAlign.Center)
        }
        val sort: @Composable () -> Unit = {
            Tap(Icons.Sort, "Sort by, now ${order.label}") {
                app.show {
                    SheetTitle("Sort by")
                    for (choice in CommentOrder.entries) ChoiceRow(choice.label, choice == order) { order = choice; app.hide() }
                }
            }
        }
        Frame(app, foot, sort, live.feeds.mark(post).comments) {
            Ahead(live, listing, place) { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
            var late by remember { mutableStateOf(false) }
            LaunchedEffect(listing.known, late) { if (!listing.known && !late) { delay(25_000); late = true } }
            LaunchedEffect(sending.size) { if (sending.lastOrNull()?.to == null && sending.isNotEmpty()) scroll.animateScrollToItem(0) }
            LaunchedEffect(order) { if (scroll.firstVisibleItemIndex > 0) scroll.scrollToItem(0) }
            // The part of the panel below the screen's edge has to be reachable too.
            val rest = with(LocalDensity.current) { panel.rest.toDp() }
            val below = if (over) 96.dp + (if (panel.shift > 0f) rest else 0.dp) + WindowInsets.ime.asPaddingValues().calculateBottomPadding() else 16.dp
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = below)) {
                items(sending.filter { it.to == null }, { it.key }) { Waiting(live, it, false, moving()) { sending -= it } }
                for (comment in ordered) {
                    if (comment.id in gone) continue
                    item(comment.id, "comment") { CommentRow(app, live, comment, reply, moving()) }
                    val answers = sending.filter { it.to?.let { to -> to.thread.ifEmpty { to.id } } == comment.id }
                    val open = comment.id in opened
                    val thread = if (open) live.feeds.follow("thread:${comment.id}") else null
                    val rows = thread?.rows.orEmpty().filter { it.key !in gone }
                    val left = comment.replies - rows.size
                    if (comment.replies > 0) item("fold ${comment.id}", "fold") {
                        Fold(if (open && rows.isNotEmpty()) "Hide replies" else "View ${comment.replies} ${if (comment.replies == 1) "reply" else "replies"}", open && rows.isNotEmpty(), asking[comment.id] == true && rows.isEmpty(), moving()) {
                            if (open && rows.isNotEmpty()) opened -= comment.id else open(live, comment)
                        }
                    }
                    items(rows, { "${comment.id} ${it.key}" }, { "comment" }) { CommentRow(app, live, said(it, comment.id), reply, moving()) }
                    items(answers, { it.key }) { Waiting(live, it, true, moving()) { sending -= it } }
                    if (rows.isNotEmpty() && thread?.more == true && left > 0) item("more ${comment.id}", "fold") { Fold("View $left more", false, asking[comment.id] == true, moving()) { open(live, comment) } }
                }
                when {
                    listing.rows.isNotEmpty() -> foot(live, listing, place)
                    listing.problem.isNotEmpty() || late && !listing.known -> item { Blank("The comments didn’t load", problem(listing), action = AGAIN) { late = false; listing.problem = ""; live.actions.scope.launch { live.web.again(place) } } }
                    !listing.known -> item { Lines(count = 7, face = 40.dp) }
                    sending.isEmpty() -> item { Blank("No comments yet", if (reason == null) "Start the conversation." else "") }
                }
            }
        }
    }

    @Composable
    private fun Frame(app: App, foot: @Composable () -> Unit, sort: @Composable () -> Unit, count: Long, content: @Composable () -> Unit) {
        if (over) Panel(app, this, panel, if (count > 0) "${short(count)} ${if (count == 1L) "comment" else "comments"}" else "Comments", foot, sort) { content() }
        else Column(Modifier.fillMaxSize().background(colors.page)) {
            Column(Modifier.statusBarsPadding()) { TopBar(app, "Comments", close = true) { sort() } }
            Box(Modifier.weight(1f)) { content() }
            Box(Modifier.fillMaxWidth().background(colors.card).navigationBarsPadding().imePadding()) { foot() }
        }
    }
}
