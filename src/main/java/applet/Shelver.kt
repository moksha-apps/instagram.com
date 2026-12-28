package applet

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Makes changes on a page of [what] that only the second page has. */
abstract class Changer(protected val live: Live, private val what: String) {
    protected val composer = Composer(live)
    protected suspend fun <T> on(place: Place, anew: Boolean = false, work: suspend () -> T): T = live.desk.use(place, keep = true, anew = anew, work = work) ?: throw Stop("Couldn’t reach $what")

    protected suspend fun answer(turn: String, wait: Long, good: (JSONObject) -> Boolean) = withTimeoutOrNull(wait) {
        live.desk.upload.map { it.optJSONObject("shelf") }.first { it != null && it.optString("turn") == turn && good(it) }
    }

    /** Sends one change once. The page may move before its command can end, so only Instagram's answer counts. */
    protected suspend fun finish(command: String, did: String, args: JSONObject = JSONObject(), good: (JSONObject) -> Boolean = { true }): JSONObject {
        if (!live.desk.prove(40_000)) throw Stop("Couldn’t reach your account")
        val turn = UUID.randomUUID().toString()
        if (live.actions.submit(command, "desk", args.put("turn", turn), DESK) == Outcome.FAILED) throw Stop("That didn’t go through")
        val found = answer(turn, 20_000) { it.optString("did") == "failed" || it.optString("did") == did && good(it) } ?: throw Stop("Instagram didn’t confirm it")
        if (found.optString("did") == "failed") throw Stop("Instagram refused it")
        return found
    }
}

/** Changes the reader's collections, on the second page. Each part ends with Instagram's own answer, or throws a [Stop]. */
internal class Shelver(live: Live, private val handle: String) : Changer(live, "your collections") {
    /** Ticks [posts] in the list of everything saved, going down it as far as needed. Returns how many were not found. */
    private suspend fun tick(posts: List<Post>): Int {
        var left = posts.size
        var tiles = 0
        var still = 0
        while (left > 0 && still < 2) {
            val turn = UUID.randomUUID().toString()
            if (!composer.step("shelfTick", JSONObject().put("turn", turn).put("files", JSONArray(posts.map { it.file })))) throw Stop("Couldn’t choose the posts")
            val now = answer(turn, 5_000) { true } ?: throw Stop("Couldn’t choose the posts")
            if (now.optInt("left") == left && now.optInt("tiles") == tiles) still++ else still = 0
            left = now.optInt("left")
            tiles = now.optInt("tiles")
        }
        return left
    }

    /** Puts saved [posts] into a collection. [anew] is for posts saved a moment ago, which the page does not list yet. */
    suspend fun add(id: String, posts: List<Post>, anew: Boolean = false, active: () -> Boolean = { true }) = on(Site.shelf(handle, id), anew) {
        val files = posts.map { it.file }
        val ids = posts.map { it.id }
        if (files.isEmpty() || files.any { it.isBlank() } || files.distinct().size != files.size || ids.distinct().size != ids.size || id in ids)
            throw Stop("Couldn’t identify every selected post")
        if (!active() || !composer.step("shelfPick")) throw Stop("Couldn’t open your saved posts")
        if (tick(posts) != 0) throw Stop("Couldn’t find every post. Nothing was added.")
        if (!live.desk.prove() || !active() || posts.any { post ->
            val mark = live.feeds.mark(post)
            !mark.saved || "setSaved" in mark.busy || live.feeds.shelved(post.id).any { it.key == "shelf:$id" }
        }) throw Stop("Your selection changed. Check the collection again.")
        val args = JSONObject().put("collection", id).put("posts", JSONArray(ids)).put("files", JSONArray(files))
        if (live.actions.submit("shelfDone", "desk", args, DESK, queued = active) != Outcome.DONE)
            throw Stop("Instagram didn’t confirm every post. Check the collection before adding again.")
        val known = live.feeds.follow("shelf:$id")
        if (known.known) known.rows = posts.map { Entry(it.id, "post", it, null, JSONObject()) }.let { fresh -> fresh + known.rows.filter { old -> fresh.none { it.key == old.key } } }
        live.feeds.card(id) { copy(count = count + posts.size, covers = (posts.map { it.small } + covers).take(4)) }
    }

    suspend fun make(name: String, posts: List<Post>, anew: Boolean = false): Folder = on(Site.shelves(handle), anew) {
        if (!composer.step("shelfNew", JSONObject().put("name", name))) throw Stop("Couldn’t name the collection")
        if (tick(posts) != 0) throw Stop("Couldn’t find every post. Nothing was added.")
        val count = posts.size
        live.desk.moves()
        val made = Folder(finish("shelfDone", "new").optString("id"), name, count, posts.take(4).map { it.small })
        live.feeds.follow(SHELVES).let { if (it.known) it.rows = listOf(made.entry()) + it.rows.filter { row -> row.key != made.id } }
        made
    }

    suspend fun rename(id: String, wanted: String) = on(Site.shelf(handle, id)) {
        live.desk.moves()
        finish("shelfRename", "rename", JSONObject().put("name", wanted))
        live.feeds.card(id) { copy(name = wanted) }
    }

    suspend fun remove(id: String) = on(Site.shelf(handle, id)) {
        live.desk.moves()
        finish("shelfDelete", "delete")
        live.feeds.erase(id)
    }
}

/** Brings the second page to a list it has not read yet. */
@Composable
fun Fetch(live: Live, listing: Listing, place: Place) = LaunchedEffect(live, listing, listing.known) {
    if (listing.known) return@LaunchedEffect
    val open = live.desk.use(place, keep = true) { withTimeoutOrNull(30_000) { snapshotFlow { listing.known }.first { it } }; true }
    if (open == null) listing.problem = "failed"
}

/** One change that is written on its own page. The page stays while Instagram works on it, and it goes on when the reader leaves. */
@Stable
abstract class Shelving(protected val app: App) : Screen {
    final override val bare = true
    protected var busy by mutableStateOf(false)
        private set
    private var problem by mutableStateOf("")

    protected fun send(live: Live, done: String, action: String? = null, open: () -> Unit = {}, after: () -> Unit = {}, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = ""
        live.actions.scope.launch {
            try {
                work()
                if (app.visits.top === this@Shelving) { app.visits.pop(); after() }
                app.tell(done, action, Icons.Check, open)
            } catch (stop: Stop) {
                problem = stop.message.orEmpty()
                if (app.visits.top !== this@Shelving) app.tell(problem, "Open") { app.open(this@Shelving) }
            } finally { busy = false }
        }
    }

    @Composable
    protected fun Send(text: String, enabled: Boolean, run: () -> Unit) =
        if (busy) Ring(Modifier.padding(end = 24.dp), 22.dp) else Button(text, Modifier.padding(end = 8.dp), enabled = enabled, action = run, small = true)

    @Composable
    protected fun Problem() { if (problem.isNotEmpty()) Label(problem, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 15, colors.danger) }
}
