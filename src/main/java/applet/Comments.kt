package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** One comment or reply. [thread] is the comment it answers, or "" at the top level. */
@Stable
class Said(internal val json: JSONObject, val thread: String) {
    val id: String = json.optString("id")
    val precise = json.optBoolean("precise")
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
    var liking by mutableStateOf(false)
    var liked by mutableStateOf(json.optBoolean("liked"))
    var likes by mutableLongStateOf(json.optLong("likes"))

    /** What tells it apart on the website, where most comments do not show their number. */
    fun args(): JSONObject = JSONObject().put("id", id).put("handle", by.handle).put("at", at).put("text", text)
}

internal fun commentNotice(off: Boolean, limited: Boolean, disabled: Boolean, notice: String): String? = when {
    off -> "Comments are turned off for this post."
    notice.isNotBlank() -> notice
    limited -> "Instagram limits who can comment on this post. You can still read the conversation."
    disabled -> "Commenting is unavailable right now."
    else -> null
}

/** Waiting for a numbered desktop row can repeat. The press itself never does. */
internal suspend fun expandOnce(current: () -> Boolean, row: suspend () -> Boolean, press: suspend () -> Boolean): Boolean {
    val found = withTimeoutOrNull(6_000) {
        while (current() && !row()) delay(300)
        current()
    }
    return found == true && current() && press()
}

/** The comments of a post: a page of their own, or a panel [over] a reel that stays in view. */
@Stable
class CommentsScreen(internal val post: Post, private val over: Boolean = false, override val grant: Grant? = null,
                     linked: CommentLink? = null) : Screen {
    override val key = "comments:${post.id}"
    override val place = Site.comments(post.code, post.id)
    override val bare = true
    override val rises = true
    override val clear get() = over
    override val inner get() = to != null || viewingPosted
    override fun waits(live: Live) = sending || writing.claimed || key in live.feeds.kept
    private val scroll = LazyListState()
    private var focus by mutableStateOf(linked?.takeIf { it.code == post.code })
    private var viewingPosted by mutableStateOf(false)
    private var order by mutableStateOf(CommentOrder.PERSONAL)
    private val panel = Panel()
    internal val writing = Writing(key)
    internal val field get() = writing.field
    internal var to by mutableStateOf<Said?>(null)
    internal val made = HashMap<String, Said>()
    /** Open threads by parent. A fresh local reply has no page yet. */
    private val opened = mutableStateMapOf<String, String>()
    private val asking = mutableStateMapOf<String, Boolean>()

    override fun back(): Boolean = when {
        to != null -> { answer(null); true }
        viewingPosted -> { allComments(); true }
        else -> false
    }

    private fun allComments() {
        focus = null
        viewingPosted = false
    }

    override fun end(live: Live) = writing.close(live, grant?.allowed == false, to)

    override fun close(live: Live) {
        live.feeds.closeDiscussion(place.list)
        live.feeds.drop("commentTools")
    }

    private fun said(row: Entry, thread: String): Said {
        val old = made[row.key]
        if (old != null && old.thread == thread && old.json === row.data) return old
        return Said(row.data, thread).also { made[row.key] = it }
    }

    internal fun answer(who: Said?) {
        val old = to?.let { "@${it.by.handle} " }
        // Only the name in front changes. What was already written stays.
        val written = if (writing.bare(to)) "" else field.text.toString().let { if (old != null) it.removePrefix(old) else it }
        to = who
        if (who != null) field.setTextAndPlaceCursorAtEnd("@${who.by.handle} $written")
        else if (old != null) field.setTextAndPlaceCursorAtEnd(written)
    }

    /** The comment [id], if it is among those on the page. */
    internal fun find(live: Live, id: String): Said? = live.feeds.posted(live.feeds.follow(place.list)).find { it.key == id }?.let { said(it, it.data.optString("parent")) }
        ?: live.feeds.follow(place.list).rows.firstOrNull { it.data.optString("id") == id }?.let { said(it, "") }
        ?: opened.entries.firstNotNullOfOrNull { (top, key) ->
            if (key.isEmpty()) null else live.feeds.follow(key).rows.firstOrNull { it.key == id }?.let { said(it, top) }
        }

    /** Puts [kept] back as it was: under [under], the very comment it answered. Without that one it is a comment of its own, and the name in front goes. */
    internal fun use(kept: Unsent, under: Said?) {
        to = under
        field.setTextAndPlaceCursorAtEnd(if (under == null && kept.to.isNotEmpty()) kept.text.removePrefix("@${kept.name} ") else kept.text)
    }

    private fun open(live: Live, comment: Said) {
        val id = comment.id
        val since = live.account.sure
        fun here() = since != 0L && live.account.sure == since && live.app.live === live && live.app.fronted &&
            live.app.visits.top === this && grant?.allowed != false && made[id] === comment
        if (!here() || asking[id] == true) return
        val desk = apart(live, comment)
        val list = if (desk) "deskThread:$id" else "thread:$id"
        opened[id] = list
        live.feeds.hold(list, this)
        val listing = live.feeds.follow(list)
        if (listing.known && !listing.more && !listing.stale) return
        val args = comment.args().put("list", list).put("code", post.code)
        fun current() = here() && opened[id] == list
        asking[id] = true
        live.actions.scope.launch {
            try {
                if (!current()) return@launch
                val previous = listing.at
                val came = if (desk) live.desk.use(Site.wide(post.code), keep = true) {
                    val proof = OwnerProof(live.account.proof.value, live.desk.proof.value)
                    fun ready() = current() && proof.current(live.account.proof.value, live.desk.proof.value)
                    expandOnce(::ready, { live.actions.revision("deskReplies", "row ${post.code} $id", DESK) == "1" }) {
                        live.actions.view("deskReplies", "more $list", args, DESK, ::ready)
                    }
                } else live.web.at(place, ::current) { live.actions.view("openReplies", "more $list", args, current = ::current) }
                if (came == true && current()) withTimeoutOrNull(2_000) {
                    snapshotFlow { !current() || listing.at != previous || listing.problem.isNotEmpty() }.first { it }
                }
                if (current() && (!listing.known || listing.at == previous || listing.problem.isNotEmpty())) {
                    live.app.warn("The replies didn’t load", "Open Instagram") {
                        if (current()) live.app.revealComment(post, id, "Replies")
                    }
                } else if (current() && listing.rows.isEmpty() && !listing.more) live.app.tell("No replies to show")
            } finally {
                asking.remove(id)
            }
        }
    }

    internal fun tools(live: Live) = live.feeds.info("commentTools").value?.takeIf { it.optString("code") == post.code }

    internal fun notice(live: Live): String? {
        val tools = tools(live)
        // A busy submit form can be disabled for the duration of the write.
        return commentNotice(post.noComments, post.viewerLimited, !sending && tools?.optBoolean("disabled") == true, tools?.optString("notice").orEmpty())
    }

    internal fun earlier(live: Live) = live.actions.earlier(Effect.COMMENT, "comment ${post.code}")
    private var uncertain by mutableStateOf<Pair<String, String?>?>(null)
    private var failed by mutableStateOf<Pair<String, String?>?>(null)
    internal var pendingText by mutableStateOf<String?>(null)
        private set

    internal fun needsCheck() = uncertain != null && uncertain == (field.text.trim().toString() to to?.id)
    internal fun refused() = failed != null && failed == (field.text.trim().toString() to to?.id)

    internal var sending by mutableStateOf(false)
        private set

    /** Keep the original strings. The page reader checks Instagram’s number conversion for both IDs. */
    internal val manualReply get() = to?.let { !it.precise || it.thread.isNotEmpty() && made[it.thread]?.precise != true } == true

    private fun send(live: Live, owners: Owners) {
        if (sending || notice(live) != null || writing.bare(to)) return
        earlier(live)?.let { return live.app.review(it) }
        if (needsCheck()) return live.app.reveal(place, "Comments", "Check whether your comment appeared. Nothing will be posted again.")
        if (manualReply) return hand(live)
        val under = to
        val draft = field.text.toString()
        val owner = live.account.self ?: return
        val key = draft.trim() to under?.id
        val token = java.util.UUID.randomUUID().toString()
        val receipt = live.feeds.info("postedComment")
        val args = JSONObject().put("token", token).put("code", post.code).put("post", post.id).put("text", draft.trim())
        if (under != null) args.put("to", under.args().put("thread", under.thread))
        fun sameDraft() = to === under && field.text.toString() == draft
        fun current() = live.app.live === live && live.app.fronted && live.app.visits.top === this &&
            grant?.allowed != false && notice(live) == null && sameDraft() && writing.free(owners)
        failed = null
        pendingText = draft.trim()
        sending = true
        live.actions.scope.launch {
            try {
                when (live.actions.change(place, Effect.COMMENT, "comment ${post.code}", args, ::current)) {
                    Outcome.DONE -> {
                        allComments()
                        uncertain = null
                        if (sameDraft()) { field.clearText(); to = null }
                        live.feeds.mark(post).comments++
                        val result = withTimeoutOrNull(1200) {
                            snapshotFlow { receipt.value }.first { it?.optString("token") == token }
                        }
                        val parent = under?.run { thread.ifEmpty { id } }.orEmpty()
                        val id = result?.optString("id").orEmpty()
                        val notice = if (under == null) "Comment posted" else "Reply posted"
                        if (live.app.live !== live || live.account.self?.id != owner.id ||
                            live.app.visits.top !== this@CommentsScreen || grant?.allowed == false) return@launch
                        if (result != null && result.optString("owner") == owner.id && result.optString("parent") == parent &&
                            id != parent && id.length in 1..30 && id.all { it in '0'..'9' }) {
                            val by = JSONObject().put("id", owner.id).put("handle", owner.handle).put("name", owner.name).put("pic", owner.avatar)
                            val data = JSONObject(result.toString()).put("by", by).put("text", draft.trim())
                            live.feeds.posted(live.feeds.follow(place.list), Entry(id, "comment", null, null, data))
                            if (parent.isNotEmpty() && parent !in opened) opened[parent] = ""
                            // Pinned rows and sorting can put the new row anywhere. Keep the reader's place until View.
                            val target = if (parent.isEmpty()) CommentLink(post.code, id) else CommentLink(post.code, parent, id)
                            live.app.tell(notice, "View", paired = true) {
                                if (live.app.live === live && live.app.fronted && live.app.visits.top === this@CommentsScreen &&
                                    live.account.self?.id == owner.id && grant?.allowed != false && !sending) {
                                    focus = target
                                    viewingPosted = true
                                }
                            }
                        } else {
                            live.actions.renew(live.feeds.follow(place.list), place)
                            live.app.tell(notice)
                        }
                    }
                    Outcome.FAILED -> if (current()) failed = key
                    else -> if (earlier(live) == null) uncertain = key
                }
            } finally {
                pendingText = null
                sending = false
            }
        }
    }

    internal fun hand(live: Live) {
        if (notice(live) != null) return
        if (writing.bare(to)) return
        val under = to
        val where = if (under == null) place else Site.comment(post.code, under.id, thread = under.thread)
        writing.hand(live.app, this, Effect.COMMENT, where, if (under == null) "comment" else "reply", if (under == null) Effect.COMMENT.hint else "Your reply is copied. Tap Reply under the comment by ${under.by.handle} and paste it.",
            // The same words may stand there from an earlier time, so only the reader lets go of these.
            { to }, { live.actions.renew(live.feeds.follow(place.list), place) }) { field.clearText(); to = null }
    }

    /** The website's phone layout leaves out a comment that was pinned on the reader's own post. Its desktop layout has them all. */
    private fun apart(live: Live, comment: Said?) = comment?.lead == true && post.author.id == live.account.self?.id

    internal fun like(live: Live, comment: Said) {
        if (comment.liking) return
        live.actions.earlier(Effect.COMMENT_LIKE, "heart ${post.code} ${comment.id}")?.let { return live.app.review(it) }
        val on = !comment.liked
        val count = comment.likes
        val args = JSONObject().put("code", post.code).put("id", comment.id).put("thread", comment.thread).put("on", on)
        fun current() = live.app.live === live && live.app.fronted && live.app.visits.top === this && grant?.allowed != false && find(live, comment.id) === comment
        comment.liking = true
        comment.liked = on
        comment.likes = (count + if (on) 1 else -1).coerceAtLeast(0)
        live.actions.scope.launch {
            var outcome = Outcome.UNSURE
            try {
                outcome = live.actions.change(place, Effect.COMMENT_LIKE, "heart ${post.code} ${comment.id}", args, ::current)
            } finally {
                comment.liking = false
                if (outcome != Outcome.DONE) { comment.liked = !on; comment.likes = count }
            }
            if (outcome == Outcome.FAILED && current()) live.app.warn("Couldn’t change this like", "Open Instagram") {
                if (current()) live.app.finish(Effect.COMMENT_LIKE, Site.comment(post.code, comment.id, thread = comment.thread)) { live.actions.renew(live.feeds.follow(place.list), place) }
            }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val typing = LocalKeys.current
        val keys = LocalFocusManager.current
        val reason = notice(live)
        val owners = LocalOwners.current
        val reply = { comment: Said -> if (notice(live) == null) { answer(comment); typing.want(field) }; Unit }
        val posted = live.feeds.posted(listing)
        val byParent = remember(posted) { posted.groupBy { it.data.optString("parent") } }
        val ordered by remember(listing.rows, posted, order) {
            val comments = (byParent[""].orEmpty() + listing.rows)
                .distinctBy { it.key }.map { said(it, "") }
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
            if (reason == null) CommentBar(app, live) { if (writing.free(owners)) { keys.clearFocus(); send(live, owners) } }
            else Label(reason, Modifier.fillMaxWidth().line(top = true).padding(horizontal = 24.dp, vertical = 22.dp), 14, colors.quiet, align = TextAlign.Center)
        }
        val sort: @Composable () -> Unit = {
            if (focus != null) Button("All comments", Modifier.padding(end = 12.dp), Kind.LINE, small = true) { allComments() }
            else Tap(Icons.Sort, "Sort by, now ${order.label}") {
                app.show {
                    SheetTitle("Sort by")
                    for (choice in CommentOrder.entries) ChoiceRow(choice.label, choice == order) {
                        if (order != choice) {
                            order = choice
                            scroll.requestScrollToItem(0)
                        }
                        app.hide()
                    }
                }
            }
        }
        Frame(app, foot, sort, live.feeds.mark(post).comments) {
            val target = focus
            if (target != null) {
                Linked(app, live, listing, target, ordered.firstOrNull { it.id == target.parent }, byParent[target.parent].orEmpty(), reply)
                return@Frame
            }
            Ahead(live, listing, place, scroll) { scroll.layoutInfo.run { totalItemsCount - (visibleItemsInfo.lastOrNull()?.index ?: 0) < 8 } }
            var late by remember { mutableStateOf(false) }
            LaunchedEffect(listing.known, late) { if (!listing.known && !late) { delay(25_000); late = true } }
            LazyColumn(Modifier.fillMaxSize(), scroll, listPadding()) {
                for (comment in ordered) {
                    item(comment.id, "comment") { CommentRow(app, live, comment, reply, moving()) }
                    val source = opened[comment.id]
                    val open = source != null
                    val thread = source?.takeIf { it.isNotEmpty() }?.let { live.feeds.follow(it) }
                    val ownReplies = byParent[comment.id].orEmpty()
                    val rows = if (open) (ownReplies + thread?.rows.orEmpty()).distinctBy { it.key } else emptyList()
                    val total = if (thread?.known == true && !thread.more && !thread.stale) rows.size
                        else maxOf(rows.size, comment.replies + ownReplies.count { own -> thread?.rows?.none { it.key == own.key } != false })
                    val left = total - rows.size
                    if (total > 0) item("fold ${comment.id}", "fold") {
                        Fold(if (open && rows.isNotEmpty()) "Hide replies" else "View $total ${if (total == 1) "reply" else "replies"}", open && rows.isNotEmpty(), asking[comment.id] == true && rows.isEmpty(), moving()) {
                            if (open && rows.isNotEmpty()) opened.remove(comment.id) else open(live, comment)
                        }
                    }
                    items(rows, { "${comment.id} ${it.key}" }, { "comment" }) { CommentRow(app, live, said(it, comment.id), reply, moving()) }
                    if (rows.isNotEmpty() && (thread?.more == true || thread?.known != true && left > 0 || thread?.stale == true)) item("more ${comment.id}", "fold") {
                        Fold(if (left > 0) "View $left more" else "View more replies", false, asking[comment.id] == true, moving()) { open(live, comment) }
                    }
                }
                when {
                    listing.rows.isNotEmpty() -> foot(live, listing, place)
                    listing.problem.isNotEmpty() || late && !listing.known -> item { Blank("The comments didn’t load", problem(listing), action = AGAIN) { late = false; listing.problem = ""; live.actions.scope.launch { live.web.again(place) } } }
                    !listing.known -> item { Lines(count = 7, face = 40.dp) }
                    ordered.isEmpty() -> item { Blank("No comments yet", if (reason == null) "Start the conversation." else "") }
                }
            }
        }
    }

    /** Leave room for the composer and the part of a collapsed reel panel below the screen. */
    @Composable
    private fun listPadding() = PaddingValues(bottom = if (over) with(LocalDensity.current) {
        panel.foot.toDp() + 16.dp + if (panel.low) panel.rest.toDp() else 0.dp
    } else 16.dp)

    /** A link asks for one exact row. More pages require a gesture, even when the first one has no match. */
    @Composable
    private fun Linked(app: App, live: Live, listing: Listing, target: CommentLink, parent: Said?,
                       local: List<Entry>, reply: (Said) -> Unit) {
        val child = target.reply.isNotEmpty()
        val source = opened[target.parent]?.takeIf { it.isNotEmpty() }?.let { live.feeds.follow(it) }
        val match = if (!child || parent == null) null else local.firstOrNull { it.key == target.reply } ?: source?.rows?.firstOrNull { it.key == target.reply }
        val front = app.fronted && app.visits.top === this
        var tried by remember(target) { mutableStateOf(false) }
        LaunchedEffect(front, parent, child, match) {
            if (front && child && parent != null && match == null && !tried) {
                tried = true
                open(live, parent)
            }
        }
        val more = parent == null && listing.known && listing.more && listing.problem.isEmpty()
        val waiting = if (parent == null) listing.loading || !listing.known && listing.problem.isEmpty() && !late(listing).value
            else asking[target.parent] == true || !tried
        // A long parent may fill the whole sheet. Start on the reply when it arrives.
        val showReply = viewingPosted && match != null
        val location = remember(target, showReply) { LazyListState(if (showReply) 2 else 0) }
        LazyColumn(Modifier.fillMaxSize(), location, listPadding()) {
            item { Section(if (viewingPosted) { if (child) "Your reply" else "Your comment" }
                           else if (child) "Linked reply" else "Linked comment") }
            if (parent != null) item(parent.id) { CommentRow(app, live, parent, reply, moving()) }
            if (match != null) item(match.key) { CommentRow(app, live, said(match, target.parent), reply, moving()) }
            else if (parent == null || child) item {
                when {
                    waiting -> Lines(count = 2, face = 40.dp)
                    more -> Button("Load more comments", Modifier.fillMaxWidth().padding(16.dp), Kind.LINE, wide = true) {
                        if (app.fronted && app.visits.top === this@CommentsScreen && focus == target) live.actions.more(listing, place)
                    }
                    parent != null && source?.known == true && source.more -> Button("Load more replies",
                        Modifier.fillMaxWidth().padding(16.dp), Kind.LINE, wide = true) { open(live, parent) }
                    else -> Blank(if (child) "Couldn’t find that reply" else "Couldn’t find that comment",
                        "The link may be old or Instagram may have hidden this thread.", small = true, action = "Open Instagram") {
                        if (focus == target && app.visits.top === this@CommentsScreen) app.reveal(target.place, "Comment")
                    }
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
