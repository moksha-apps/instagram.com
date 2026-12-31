package applet

import androidx.compose.runtime.Stable
import computer.nirvana.moksha.sdk.EntityTable
import computer.nirvana.moksha.sdk.RowWindow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.takeWhile
import computer.nirvana.moksha.sdk.BatchReader
import org.json.JSONObject

/** One list from the website, joined from its batches. The website's order is kept. */
@Stable
class Listing(val key: String) {
    var rows by mutableStateOf<List<Entry>>(emptyList())
    /** New posts wait here until the reader asks for them, so the page never shifts by itself. */
    var waiting by mutableStateOf<List<Entry>>(emptyList())
    /** The first answer has arrived, so an empty list is really empty. */
    var known by mutableStateOf(false)
    /** When Instagram last answered, in milliseconds. */
    var at by mutableLongStateOf(0L)
    var more by mutableStateOf(true)
    var loading by mutableStateOf(false)
    internal var needsRefresh by mutableStateOf(false)
    /** "", "limit", "changed", "failed" or "stopped". */
    var problem by mutableStateOf("")
    /** The website started over and failed, so the rows are from before. */
    var stale by mutableStateOf(false)
    /** The reader went on past the new posts. */
    var older by mutableStateOf(false)
    /** The reader pulled to refresh, so new posts may go straight to the top. */
    internal var asked by mutableStateOf(false)
    /** The website's name for its present reading of this list. It begins with when that reading began. */
    internal var run by mutableStateOf("")
    /** These rows, or their absence, are what Instagram answered after [moment], in milliseconds. */
    fun since(moment: Long) = run.began() >= moment
    internal var held by mutableStateOf(0)
    /** When Instagram began the last answer with each of these rows, in milliseconds. */
    internal var dates by mutableStateOf<Map<String, Long>>(emptyMap())
    /** What may be shown: every row once it is [sure] that the reader may see them, and until then only what Instagram sent after [moment]. */
    fun shown(sure: Boolean, moment: Long) = if (sure) rows else rows.filter { (dates[it.key] ?: 0L) >= moment }
}

/** When a reading of a list began, which its name says. */
private fun String.began() = substringBefore('-').toLongOrNull(36) ?: 0L

/** One record the website keeps, such as a profile header. Null until it has been read. */
@Stable
class Info(val key: String) { var value by mutableStateOf<JSONObject?>(null) }

/** Reads the website's lists into memory. A list is followed for as long as the applet runs, or until [forget]. */
class Feeds(private val session: Session, private val account: Account, private val desk: StateFlow<Long>, private val scope: CoroutineScope) {
    private val listings = HashMap<String, Listing>()
    private val watches = HashMap<String, Job>()
    private val holders = HashMap<String, HashSet<Screen>>()
    /** The pages that are built now, and those of them that were closed and are on their way out. */
    private val built = HashSet<Screen>()
    private val closing = HashSet<Screen>()
    private val lives = HashMap<String, Listing>()
    private val infos = HashMap<String, Info>()
    private val marks = HashMap<String, Mark>()
    private val posts = EntityTable<String, Post> { old, incoming ->
        when {
            old == null -> incoming
            !old.scant && incoming.scant -> old
            old.scant && !incoming.scant -> incoming
            old.asked > incoming.asked -> old
            else -> incoming
        }
    }

    internal fun observePost(id: String) = posts.observe(id) { it }
    /** The whole of posts that a list only sent in part. */
    private val wholes = androidx.compose.runtime.mutableStateMapOf<String, Post>()
    /** Counts [clear], so that what was asked for one person is never kept for the next. */
    internal var age by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    private val gone = HashSet<String>()
    private val bonds = HashMap<String, Bond>()
    val knownFavorites get() = bonds.values.count { it.favorite }
    private val people = HashMap<String, Author>()
    private val reading = BatchReader(session, parallelism = 2, rows = 150, timeoutMs = 5_000)
    // A small history for sheets and recently closed details, in addition to active collectors.
    private val recentPosts = LinkedHashSet<String>()
    private fun rememberPost(value: Post): Post {
        val accepted = posts.put(value.id, value)
        recentPosts.remove(value.id)
        recentPosts.add(value.id)
        if (recentPosts.size > 512) {
            val oldest = recentPosts.iterator()
            repeat(128) { oldest.next(); oldest.remove() }
            posts.retain(recentPosts)
            // Only discard full detail copies that no loaded preview can still expand.
            val needed = wholes.keys.toMutableSet()
            for (listing in listings.values) {
                if (needed.isEmpty()) break
                for (row in listing.rows) row.post?.let { needed.remove(it.id) }
                for (row in listing.waiting) row.post?.let { needed.remove(it.id) }
            }
            for (id in needed) if (posts[id] == null) wholes.remove(id)
        }
        return accepted
    }
    val looked = Looked()
    /** The messages of the chats read last, by the chat, so one opened again is there at once. */
    val lines = object : LinkedHashMap<String, HashMap<String, Line>>(16, .75f, true) { override fun removeEldestEntry(eldest: Map.Entry<String, HashMap<String, Line>>) = size > 12 }
    /** What Instagram made of foreign words, by the number of the caption or the comment. */
    private val versions = HashMap<String, Version>()
    /** Words written in a chat and not sent, by the chat. */
    val drafts = HashMap<String, androidx.compose.foundation.text.input.TextFieldState>()
    /** What [Writing] keeps, by the post or story it is about. The newest is first. */
    internal val kept = androidx.compose.runtime.mutableStateMapOf<String, List<Unsent>>()
    /** Files chosen for a chat and not sent yet. */
    internal val staged = HashMap<String, androidx.compose.runtime.snapshots.SnapshotStateList<Staged>>()
    /** Files of a chat that went to Instagram's app, by chat, until the reader says what became of them. */
    internal val packets = androidx.compose.runtime.mutableStateMapOf<String, Packet>()

    /** New Home posts are waiting, for the dot on the Home tab. */
    val waiting: Boolean get() = home.any { it.waiting.isNotEmpty() }
    private val home = androidx.compose.runtime.mutableStateListOf<Listing>()

    fun mark(post: Post): Mark { info(CHANGES); return marks.getOrPut(post.id) { Mark().apply { take(post) } } }

    /** The reader changed something on Instagram's own page, and Instagram confirmed it for this very post or person. */
    private fun changed(one: JSONObject) {
        val id = one.optString("id")
        val on = one.optBoolean("on")
        when (one.optString("kind")) {
            "follow" -> one.optBoolean("asked").let { asked ->
                bonds.getOrPut(id) { Bond() }.take(JSONObject().put("at", one.optLong("at")).put("following", on && !asked).put("requested", on && asked))
            }
            "like" -> marks[id]?.apply { if (liked != on) { liked = on; likes = (likes + if (on) 1 else -1).coerceAtLeast(0) }; recent.set(listOf("setLiked"), false) }
            "repost" -> marks[id]?.apply { if (reposted != on) { reposted = on; reposts = (reposts + if (on) 1 else -1).coerceAtLeast(0) }; recent.set(listOf("setReposted"), false) }
            "save" -> marks[id]?.saved(on)
        }
    }

    /** A fresh toolbar read updates the existing card without replaying an earlier website response. */
    internal fun checkedPost(code: String, command: String, on: Boolean) {
        val post = posts.values().singleOrNull { it.code == code } ?: return
        val mark = mark(post)
        if (command == "setReposted") {
            if (mark.reposted != on) mark.reposts = (mark.reposts + if (on) 1 else -1).coerceAtLeast(0)
            mark.reposted = on
            mark.recent.set(listOf(command), false)
        } else if (command == "setPostSaved") mark.saved(on)
        else {
            if (mark.liked != on) mark.likes = (mark.likes + if (on) 1 else -1).coerceAtLeast(0)
            mark.liked = on
            mark.recent.set(listOf("setLiked"), false)
        }
    }

    // A sheet can close before Instagram replaces its cached first page.
    // Keep only confirmed additions for that exact reading and account.
    private class Sent(val key: String, val run: String, val row: Entry)
    private val sent = androidx.compose.runtime.mutableStateListOf<Sent>()
    /** A repeated search in one document may show cached rows without an ID response. */
    internal var lastShareLookup: Pair<String, Long>? = null

    internal fun posted(listing: Listing, row: Entry) {
        sent.removeAll { it.row.key == row.key || it.key == listing.key && it.run != listing.run }
        sent.add(0, Sent(listing.key, listing.run, row))
        if (sent.size > 40) sent.removeAt(sent.lastIndex)
    }

    internal fun posted(listing: Listing): List<Entry> {
        if (!listing.known || listing.stale || listing.problem.isNotEmpty()) return emptyList()
        return sent.mapNotNull { if (it.key == listing.key && it.run == listing.run) it.row else null }
    }

    /** A recent or actively observed post, whichever list it came from. */
    fun post(id: String): Post? = posts[id]

    /**
     * A scant [post] with the rest of it, once that was read. When Instagram changed the post since, its new words and pictures
     * are shown, and it stays scant until its own page was read again.
     */
    fun now(post: Post): Post {
        val whole = (if (post.scant) wholes[post.id] else null) ?: return post
        val same = whole.caption == post.caption && whole.shots.map(Shot::id) == post.shots.map(Shot::id)
        return if (same || whole.asked >= post.asked) whole else post.copy(at = whole.at)
    }

    /** Waits for the rest of a scant [post], which its own page brings. What an earlier visit left there is only good until the page answers. */
    suspend fun fill(post: Post) {
        val age = age
        val key = "whole:${post.code}"
        fun keep(full: Post) {
            if (age != this.age || full.id != post.id) return
            val accepted = rememberPost(full)
            wholes[post.id] = accepted
            mark(accepted).take(accepted)
        }
        val first = Read.post(snapshotFlow { info(key).value }.filterNotNull().first())
        keep(first)
        if (first.asked < post.asked) withTimeoutOrNull(10_000) {
            snapshotFlow { info(key).value }.filterNotNull().map(Read::post).first { it.asked >= post.asked }
        }?.let(::keep)
        if (age == this.age) drop(key)
    }
    fun version(id: String): Version = versions.getOrPut(id) { Version() }

    /** The collections this post is known to be in. */
    fun shelved(id: String): List<Listing> = listings.values.filter { listing -> listing.key.startsWith("shelf:") && listing.rows.any { it.post?.id == id } }

    /** A collection visit may change several folders. Recheck each when opened. */
    fun collectionsChanged() {
        for ((key, listing) in listings) {
            if (key == SHELVES || key.startsWith("shelf:")) listing.needsRefresh = true
        }
    }

    /** What every button for this person shows. */
    fun bond(author: Author): Bond {
        info("bonds")
        info(CHANGES)
        return bonds.getOrPut(author.id) { Bond().apply { author.bond?.let(::take) } }
    }

    /** Someone seen since the applet started, so their profile has a face and a name at once. */
    fun person(handle: String): Author? = people[handle.lowercase()]

    private fun meet(author: Author) {
        people[author.handle.lowercase()] = author
        author.bond?.let { bond(author).take(it) }
    }

    // Keep one closed discussion for a quick return. It has no active watch
    // and can never cross a proof change or replace a newer website reading.
    private var discussion: Listing? = null
    private var discussionProof = 0L
    private var discussionUntil = 0L

    fun closeDiscussion(key: String) {
        val list = listings[key]
        forget(key)
        discussion = list?.takeIf { it.known && !it.stale && !it.loading && !it.asked && it.problem.isEmpty() }
        discussionProof = account.proof.value
        discussionUntil = android.os.SystemClock.elapsedRealtime() + 30_000
    }

    fun follow(key: String): Listing = listings.getOrPut(key) {
        val recent = discussion?.takeIf {
            it.key == key && discussionProof != 0L && discussionProof == account.proof.value &&
                android.os.SystemClock.elapsedRealtime() < discussionUntil
        }
        if (recent != null) discussion = null
        (recent ?: Listing(key)).also { listing -> if (key.startsWith("home:")) home.add(listing); watches[key] = scope.launch { watch(listing) } }
    }

    /** Whether [key] has had its first answer. A list nobody follows counts as answered. */
    fun known(key: String): Boolean = if (key.startsWith("info ")) infos[key.drop(5)]?.let { it.value != null } ?: true else listings[key]?.known ?: true

    /** The list [key] has rows, and Instagram answered with them after [moment]. */
    fun since(key: String, moment: Long) = listings[key]?.run { rows.isNotEmpty() && since(moment) } == true

    /** A confirmed empty final page is reusable too. A pending or failed read is not. */
    fun holds(key: String): Boolean = listings[key]?.run {
        known && !stale && !asked && !needsRefresh && problem.isEmpty() && (rows.isNotEmpty() || !more)
    } == true && vouched(key)

    /** What somebody shows on their profile is only good together with the record of that profile, and only if it says that the reader may see it. */
    private fun vouched(key: String): Boolean {
        if (key.substringBefore(':') !in PROFILE) return true
        val handle = key.substringAfter(':')
        val who = infos["profile:${handle.lowercase()}"]?.value?.optJSONObject("who")?.let(Read::author) ?: return false
        return who.handle.equals(handle, true) && sight(handle) == Sight.OPEN
    }

    /** Whether this reader may see what [handle] posts, from everything Instagram has said by now. */
    internal fun sight(handle: String, known: Author? = null): Sight {
        val who = named(handle)
        val self = account.self
        return sight(who, self != null && (who?.let { it.id == self.id } ?: self.handle.equals(handle, true)), tie(handle, known))
    }

    /** What is known between this reader and [handle], once anything said who that is, or for the one already [known]. */
    internal fun tie(handle: String, known: Author? = null) = (named(handle) ?: known ?: person(handle))?.let(::bond)

    internal fun named(handle: String) = info("profile:${handle.lowercase()}").value?.optJSONObject("who")?.let(Read::author)

    fun forget(key: String) {
        watches.remove(key)?.cancel()
        listings.remove(key)
    }

    /** Several pages can show the list [key], or the record behind "info [key]". It is followed until the last of them has let it go, or has [left]. */
    fun hold(key: String, page: Screen) { holders.getOrPut(key) { HashSet() }.add(page) }

    fun release(key: String, page: Screen) {
        val left = holders[key]
        left?.remove(page)
        if (!left.isNullOrEmpty()) return
        holders.remove(key)
        if (key.startsWith("info ")) drop(key.drop(5)) else forget(key)
    }

    /** [page] is closed and lets go of all it held. While it is still built that waits, since reading any of it would follow it again. */
    fun left(page: Screen) { if (page in built) closing.add(page) else for (key in holders.keys.filter { page in holders.getValue(it) }) release(key, page) }

    /** Whether [page] is built, also on its way out. */
    fun build(page: Screen, now: Boolean) { if (now) built.add(page) else { built.remove(page); if (closing.remove(page)) left(page) } }

    /** A record published with `info(key, …)` on the page. Followed until [drop]. */
    fun info(key: String): Info = infos.getOrPut(key) { Info(key).also { info -> watches["info $key"] = scope.launch { watch(info) } } }

    fun again() { for (listing in listings.values) if (listing.problem == "failed" || listing.problem == "stopped") listing.problem = "" }

    fun drop(key: String) {
        watches.remove("info $key")?.cancel()
        infos.remove(key)
    }

    /** Rows the website changes while they are shown, such as the newest messages of a chat. They always come whole. Followed until [mute]. */
    fun live(key: String): Listing = lives.getOrPut(key) { Listing(key).also { listing -> watches["live $key"] = scope.launch { track(listing) } } }

    fun mute(key: String) {
        watches.remove("live $key")?.cancel()
        lives.remove(key)
    }

    fun clear() {
        age++
        watches.values.forEach { it.cancel() }
        watches.clear()
        listings.clear()
        discussion = null
        holders.clear()
        lives.clear()
        drafts.clear()
        kept.clear()
        lines.clear()
        versions.clear()
        infos.clear()
        home.clear()
        marks.clear()
        bonds.clear()
        people.clear()
        recentPosts.clear()
        posts.clear()
        sent.clear()
        lastShareLookup = null
        wholes.clear()
        gone.clear()
        looked.clear()
        staged.clear()
        packets.clear()
    }

    fun show(listing: Listing) {
        listing.rows = join(listing.waiting, listing.rows)
        listing.waiting = emptyList()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun track(listing: Listing) {
        // Most rows of a new version are the old ones, so they stay the same objects and are not drawn again.
        var held = RowWindow<Entry>()
        account.proof.collectLatest { proof ->
            if (proof == 0L) return@collectLatest
            for (wait in WAITS) {
                try {
                    session.observe(query("live", listing.key), Bounds(0, 150)) { it }.use { watch ->
                        watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.collectLatest states@{ state ->
                            if (state !is FeedState.Rows || !state.complete || state.items.size < state.total) return@states
                            val next = withContext(Dispatchers.Default) {
                                held.reconcile(state.items) { item ->
                                    Read.rows(listOf(item.id to JSONObject(item.value))).singleOrNull()
                                }
                            }
                            if (proof != account.proof.value || lives[listing.key] !== listing) return@states
                            if (next !== held) {
                                held = next
                                listing.rows = next.rows
                            }
                            listing.known = true
                            listing.at = System.currentTimeMillis()
                        }
                    }
                } catch (_: ClientFailure) { }
                delay(wait)
            }
        }
    }

    private suspend fun watch(listing: Listing) = reopen("timeline", listing.key) { value -> update(listing, value) }

    private suspend fun watch(info: Info) = reopen("info", info.key) { value ->
        // Each new proof brings the same record again, and what the reader changed since then is newer.
        val last = info.value
        // Some of these grow with everyone seen, so they are not compared between two frames.
        if (withContext(Dispatchers.Default) { last?.toString() != value.toString() }) {
            value.optJSONObject("who")?.let { who -> meet(Read.author(who)) }
            if (info.key == "bonds") value.optJSONObject("people")?.let { found ->
                val old = last?.optJSONObject("people")
                for (id in found.keys()) if (old?.optJSONObject(id)?.toString() != found.getJSONObject(id).toString()) bonds.getOrPut(id) { Bond() }.take(found.getJSONObject(id))
            }
            if (info.key == CHANGES) value.optJSONObject("all")?.let { found ->
                val old = last?.optJSONObject("all")
                for (key in found.keys()) if (old?.optJSONObject(key)?.toString() != found.getJSONObject(key).toString()) changed(found.getJSONObject(key))
            }
            info.value = value
        }
        true
    }

    /**
     * Follows one record, and calls [take] again with a newer one while it still works on the last. [take] says whether it
     * could use it. The host ends a private watch whenever the website moves, so each new proof opens it again. One that
     * ends or fails in between is opened again shortly after.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun reopen(feed: String, key: String, take: suspend (JSONObject) -> Boolean) = (if (second(key)) desk else account.proof).collectLatest { proof ->
        if (proof == 0L) return@collectLatest
        for (wait in WAITS) {
            try {
                session.observeObjects(query(feed, key), Bounds(0, 1)).use { watch ->
                    watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.mapLatest { state ->
                        (state as? FeedState.Rows)?.items?.singleOrNull()?.value?.optJSONObject("value")?.let { take(it) } != false
                    }.first { !it }
                }
            } catch (_: ClientFailure) { } catch (_: NoSuchElementException) { }
            delay(wait)
        }
    }

    /** False when some of its rows could not be read. */
    private suspend fun update(listing: Listing, meta: JSONObject): Boolean {
        val run = meta.getString("run")
        val batches = meta.getInt("batches")
        val fresh = run != listing.run
        val held = if (fresh) 0 else listing.held
        val proof = if (second(listing.key)) desk else account.proof
        val stamp = proof.value
        val owner = age
        val pages = (held until batches).asSequence().map { query("batch", "${listing.key}/$run/$it") }
        val decoded = reading.read(pages, { stamp != 0L && proof.value == stamp && age == owner }) { items ->
            Read.rows(items.map { it.id to it.value })
        } ?: return false
        val below = rememberRows(decoded.flatten())
        val steady = listing.rows.isNotEmpty() && listing.key.startsWith("home:") && !listing.asked
        val whole = !meta.optBoolean("more") && meta.optString("problem").isEmpty()
        // A list that is empty and has nothing more to come is an answer too.
        val empty = meta.optInt("replies") > 0 && whole && below.isEmpty()
        // The website started over and has no answer yet, or only a failure. What is on screen stays until there is one.
        if (fresh && below.isEmpty() && !empty && listing.rows.isNotEmpty()) {
            listing.problem = meta.optString("problem")
            listing.stale = listing.problem.isNotEmpty()
            return true
        }
        val brought = below.associateBy { it.key }
        when {
            fresh && empty -> { listing.rows = emptyList(); listing.waiting = emptyList() }
            // The website started this list again by itself. The reader keeps their place and the new posts wait.
            fresh && steady -> {
                val known = listing.rows.mapTo(HashSet()) { it.key }
                // A re-ranked or extended page can contain unseen older posts.
                // Only announce newer items ahead of the first familiar post.
                val newest = listing.rows.maxOfOrNull { it.post?.takeUnless { post -> post.suggested }?.at ?: 0L } ?: 0L
                val arrivals = below.takeWhile { it.key !in known }.filter { row ->
                    row.kind == "post" && row.post?.let { !it.suggested && it.at > newest } == true
                }
                listing.waiting = join(arrivals, listing.waiting)
                val queued = listing.waiting.mapTo(HashSet()) { it.key }
                listing.rows = join(listing.rows, below.filterNot { it.key in queued })
            }
            // The website asked again from the start, often only because it moved there and back. Rows already read stay.
            fresh && !listing.asked && endless(listing.key) -> listing.rows = join(listing.rows, below)
            fresh && !listing.asked && !whole -> listing.rows = join(below, listing.rows)
            fresh -> { listing.rows = below; listing.waiting = emptyList() }
            below.isNotEmpty() -> listing.rows = join(listing.rows, below)
        }
        if (below.isNotEmpty()) {
            listing.rows = listing.rows.newest(brought)
            listing.waiting = listing.waiting.newest(brought)
            val now = run.began()
            val old = listing.dates
            listing.dates = (listing.rows + listing.waiting).associate { it.key to if (it.key in brought) now else old[it.key] ?: 0L }
        }
        if (fresh && (below.isNotEmpty() || empty)) {
            listing.asked = false
            listing.needsRefresh = false
        }
        listing.stale = false
        listing.run = run
        listing.held = batches
        listing.more = meta.optBoolean("more")
        listing.problem = meta.optString("problem")
        if (listing.problem.isEmpty()) listing.at = System.currentTimeMillis()
        listing.known = batches > 0 || meta.optInt("replies") > 0
        return true
    }

    /** Lists that are different on every visit, so new rows go to the end. */
    private fun endless(key: String) = key == "clips" || key == "explore"
    /** Lists that only the second page brings. */
    private fun second(key: String) = key.substringBefore('/').let {
        it == "seen" || it == CREATED_COLLECTION || it.startsWith("story:") || it.startsWith("highlight:") ||
            it == "shelves" || it == "planned" || it.startsWith("shelf:") || it.startsWith("tiles:") || it.startsWith("deskThread:")
    }

    internal fun seedExplore(rows: List<Entry>) {
        if (rows.isEmpty()) return
        val listing = follow(Site.explore.list)
        if (listing.known || listing.asked || listing.loading || listing.rows.isNotEmpty()) return
        val visible = rememberRows(rows)
        if (visible.isEmpty()) return
        listing.rows = visible
        listing.at = System.currentTimeMillis()
        listing.dates = visible.associate { it.key to listing.at }
        listing.known = true
        // Do not borrow a run ID, batch index or cursor from another document.
        listing.more = true
        Journey.mark("exploreHit")
    }

    private fun rememberRows(rows: List<Entry>): List<Entry> {
        for (row in rows) row.post?.let { post ->
            val known = rememberPost(post)
            if (post.scant && !known.scant) { if ((wholes[post.id]?.asked ?: -1L) < known.asked) wholes[post.id] = known }
            else if (!known.scant && wholes[post.id]?.let { it.asked <= known.asked } == true) wholes[post.id] = known
            if (known === post || post.scant) mark(post).take(post)
            meet(post.author)
            post.with.forEach(::meet)
        }
        for (row in rows) row.person?.let(::meet)
        return if (gone.isEmpty()) rows else rows.filter { it.post?.id !in gone && it.key !in gone }
    }

    private fun query(feed: String, key: String) = Query(if (second(key)) DESK else PRIMARY, if (!second(key)) feed else if (feed == "batch") "deskBatch" else "deskTimeline", mapOf("feedKey" to key), "account", emptyList(), "private")

    /** The website can send the same place in the list twice. The first one stays where it is. */
    private fun join(first: List<Entry>, second: List<Entry>): List<Entry> {
        val keys = first.mapTo(HashSet()) { it.key }
        return first + second.filter { keys.add(it.key) }
    }

    /** The same places in the list, each with what the website just [brought] for it. */
    private fun List<Entry>.newest(brought: Map<String, Entry>) = if (none { row -> brought[row.key].let { it != null && it !== row } }) this else map { brought[it.key] ?: it }

    private companion object { const val CHANGES = "changes"; val PROFILE = setOf("posts", "reels", "tagged", "reposts"); val WAITS = listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L) }
}
