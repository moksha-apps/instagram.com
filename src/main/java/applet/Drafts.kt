package applet

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Private media copies outlive the picker grant. Only complete folders are visible.
 * Every save gets a new revision, so an older upload cannot delete a newer edit. */
internal fun draftRoot(root: File, profile: String, owner: String): File {
    require(owner.isNotBlank())
    return root.resolve(ownerKey(profile)).resolve(ownerKey(owner))
}

internal fun InputStream.copyMedia(output: OutputStream, limit: Long = MAX_UPLOAD_BYTES, check: () -> Unit = {}) {
    val buffer = ByteArray(64 * 1024)
    var written = 0L
    while (true) {
        check()
        val count = read(buffer)
        if (count < 0) break
        written += count
        require(written <= limit)
        output.write(buffer, 0, count)
    }
    require(written > 0)
}

/** The file of a reel's own cover. */
private const val POSTER = "poster"
private val draftLock = Mutex()
private fun File.whole(text: String) = outputStream().use { it.write(text.toByteArray()); it.fd.sync() }
private val revision = Regex("[a-f0-9-]{36}")
private fun Context.drafts() = noBackupFilesDir.resolve("drafts")

/** Everything one person has begun and not shared in one account's place. */
internal fun Context.draftFolder(profile: String, owner: String): File = draftRoot(drafts(), profile, owner)

internal suspend fun Context.removeDrafts(profile: String, owner: String) = withContext(Dispatchers.IO) {
    draftLock.withLock { draftFolder(profile, owner).deleteRecursively() and shotFolder(profile, owner).deleteRecursively() }
}

/** Whether [owner] has camera pictures in this account's place that were neither sent nor discarded. */
internal suspend fun Context.hasShots(profile: String, owner: String): Boolean = withContext(Dispatchers.IO) { shotFolder(profile, owner).walk().any { it.isFile } }

/** How many drafts [owner] has in this account's place, counted by name alone. One whose save was cut off counts too. Null when they could not be counted. */
internal suspend fun Context.countDrafts(profile: String, owner: String): Int? = withContext(Dispatchers.IO) {
    val folder = draftFolder(profile, owner)
    // While one is saved its new revision stands beside the old one.
    draftLock.withLock { if (!folder.exists()) 0 else folder.listFiles()?.count { it.isDirectory && revision.matches(it.name.removePrefix(".")) } }
}

private fun Author.identity() = JSONObject().put("id", id).put("handle", handle)
private fun Item.record() = JSONObject().apply {
    put("video", film)
    put("turns", turns)
    put("zoom", zoom.toDouble())
    put("x", x.toDouble())
    put("y", y.toDouble())
    put("filter", filter.name)
    put("strength", strength.toDouble())
    put("levels", JSONObject().also { map -> levels.forEach { (level, amount) -> map.put(level.name, amount.toDouble()) } })
    put("from", from)
    put("until", until)
    put("sound", sound)
    put("cover", cover)
    put("alt", alt.text.toString())
    put("people", JSONArray(people.map { it.who.identity().put("x", it.x.toDouble()).put("y", it.y.toDouble()) }))
}

/** All that a reader can change in it. Which picture was looked at last, and whether it was handed over, is no change. */
internal fun Draft.content(): String = record().apply { remove("current"); remove("submitting") }.toString() + items.map { it.uri } + items[0].poster?.uri

private fun Draft.record() = JSONObject().apply {
    put("make", make.name)
    put("items", JSONArray(items.map { it.record() }))
    put("shape", shape.name)
    put("current", current)
    put("words", words.text.toString())
    put("ai", ai)
    put("quiet", quiet)
    put("closed", closed)
    put("captions", captions)
    put("back", back)
    put("music", music)
    put("title", title)
    put("near", near)
    put("grid", grid)
    put("reuse", reuse)
    if (make == Make.STORY) {
        val art = item.art
        put("text", art.words)
        put("ink", art.textColor)
        put("hand", art.hand.name)
        put("across", art.across.toDouble())
        put("position", art.position.toDouble())
        put("size", art.size.toDouble())
        put("drawing", JSONArray(art.strokes.map { line ->
            JSONObject().put("color", line.color).put("wide", line.wide).put("points", JSONArray(line.points))
        }))
    }
    at?.let { put("at", it) }
    place?.let { put("place", JSONObject().put("id", it.id).put("name", it.name).put("note", it.note).put("words", it.words)) }
    put("mates", JSONArray(mates.map { it.identity() }))
    put("submitting", unsure)
}

private fun Item.restore(data: JSONObject) {
    turns = data.getInt("turns")
    zoom = data.getDouble("zoom").toFloat()
    x = data.getDouble("x").toFloat()
    y = data.getDouble("y").toFloat()
    filter = Filter.entries.find { it.name == data.getString("filter") } ?: Filter.NONE
    strength = data.getDouble("strength").toFloat()
    val values = data.getJSONObject("levels")
    for (level in Level.entries) if (values.has(level.name)) levels[level] = values.getDouble(level.name).toFloat()
    from = data.getLong("from")
    until = data.getLong("until")
    sound = data.getBoolean("sound")
    cover = data.getLong("cover")
    alt.setTextAndPlaceCursorAtEnd(data.getString("alt"))
    people.addAll(data.getJSONArray("people").items { Face(Read.author(it), it.getDouble("x").toFloat(), it.getDouble("y").toFloat()) })
}

internal class DraftStore(private val context: Context, private val profile: String, private val account: Account) {
    private fun root(): File? {
        if (account.covered || account.proof.value == 0L) return null
        return account.verifiedScope?.let { draftRoot(context.drafts(), profile, it) }
    }

    /** The draft on its way to Instagram. Nothing opens, replaces or deletes it from elsewhere. */
    var reserved by mutableStateOf<File?>(null)

    /** Null when they could not be counted, or while it is not known whose to count. */
    suspend fun count(): Int? {
        val parent = root() ?: return null
        val owner = account.verifiedScope ?: return null
        return context.countDrafts(profile, owner).takeIf { parent == root() }
    }

    /** The new revision, opened again from its own files. Only then does the one before it go. */
    suspend fun save(draft: Draft): Draft? {
        val parent = root() ?: return null
        val previous = draft.saved
        val inputs = draft.items.map { it.uri }
        val poster = draft.items[0].poster?.uri
        val record = draft.record().toString()
        if (inputs.size !in 1..20 || record.toByteArray().size > 262_144) return null
        return try {
            val folder = withContext(Dispatchers.IO) {
                draftLock.withLock {
                    require(previous == null || previous.parentFile == parent && previous.isDirectory)
                    val name = UUID.randomUUID().toString()
                    val pending = parent.resolve(".$name")
                    val committed = parent.resolve(name)
                    check(pending.mkdirs())
                    try {
                        val job = currentCoroutineContext()
                        for ((file, uri) in inputs.mapIndexed { index, uri -> "$index" to uri } + listOfNotNull(poster?.let { POSTER to it })) {
                            requireNotNull(context.contentResolver.openInputStream(uri)).use { source ->
                                pending.resolve(file).outputStream().use { target ->
                                    source.copyMedia(target) { job.ensureActive() }
                                    target.fd.sync()
                                }
                            }
                        }
                        pending.resolve("edit").whole(record)
                        currentCoroutineContext().ensureActive()
                        check(pending.renameTo(committed))
                        check(committed.resolve("edit").readText() == record && committed.listFiles()?.count { it.length() > 0 } == inputs.size + 1 + if (poster == null) 0 else 1)
                        committed
                    } finally { if (pending.exists()) pending.deleteRecursively() }
                }
            }
            // One that does not open stays beside the older one, since it may hold more.
            val whole = load(folder)?.first ?: return null
            if (previous != null && previous != reserved) withContext(Dispatchers.IO + NonCancellable) { draftLock.withLock { previous.deleteRecursively() } }
            draft.saved = folder
            whole
        } catch (gone: CancellationException) { throw gone }
        catch (_: Exception) { null }
    }

    /** Notes that the draft in [folder] went to Instagram's app, where it may have been shared, or that it did not. */
    suspend fun mark(folder: File, given: Boolean): Boolean {
        if (folder.parentFile != root() || !revision.matches(folder.name)) return false
        return withContext(Dispatchers.IO + NonCancellable) {
            draftLock.withLock {
                try {
                    val data = JSONObject(folder.resolve("edit").readText()).put("submitting", given).toString()
                    val next = folder.resolve("edit.next")
                    next.whole(data)
                    next.renameTo(folder.resolve("edit"))
                } catch (_: Exception) { false }
            }
        }
    }

    /** Null while it is not known whose drafts to show, which is not the same as having none. */
    suspend fun list(): List<File>? {
        val parent = root() ?: return null
        return withContext(Dispatchers.IO) {
            draftLock.withLock {
                val files = parent.listFiles() ?: return@withLock if (parent.exists()) null else emptyList()
                // A save that was cut off may be the only copy, so it is listed like the others. Whether it can be read shows there.
                for (file in files) if (file.name.startsWith(".") && revision.matches(file.name.drop(1))) file.renameTo(parent.resolve(file.name.drop(1)))
                (parent.listFiles() ?: return@withLock null).filter { it.isDirectory && revision.matches(it.name) }.sortedByDescending { it.lastModified() }
            }
        }
    }

    suspend fun remove(folder: File): Boolean {
        if (folder.parentFile != root() || !revision.matches(folder.name)) return false
        return withContext(Dispatchers.IO) { draftLock.withLock { folder.deleteRecursively() } }
    }

    /** What the list of drafts shows of one, without opening all of its files. */
    suspend fun glance(folder: File): Glance? {
        if (folder.parentFile != root() || !revision.matches(folder.name)) return null
        return withContext(Dispatchers.IO) {
            try {
                val data = JSONObject(folder.resolve("edit").readText())
                val info = data.getJSONArray("items").getJSONObject(0)
                val film = info.getBoolean("video")
                val name = when { data.getString("make") == Make.STORY.name -> "Story"; film && data.getJSONArray("items").length() == 1 -> "Reel"; else -> "Post" }
                val own = folder.resolve(POSTER)
                val picture = if (own.isFile) readItem(context, Uri.fromFile(own), false) else readItem(context, Uri.fromFile(folder.resolve("0")), film)?.apply { restore(info) }
                Glance(folder, name, data.getString("words").trim().ifEmpty { data.optString("text") }, folder.lastModified(), data.optInt("back"), picture)
            } catch (gone: CancellationException) { throw gone } catch (_: Exception) { Glance(folder, "", "", folder.lastModified(), 0, null) }
        }.takeIf { folder.parentFile == root() }
    }

    suspend fun load(folder: File): Pair<Draft, Boolean>? {
        if (folder.parentFile != root() || !revision.matches(folder.name)) return null
        return try {
            val data = withContext(Dispatchers.IO) { JSONObject(folder.resolve("edit").readText()) }
            val photos = data.getJSONArray("items")
            require(photos.length() in 1..20)
            val items = (0 until photos.length()).map { index ->
                val info = photos.getJSONObject(index)
                val uri = Uri.fromFile(folder.resolve(index.toString()))
                requireNotNull(readItem(context, uri, info.getBoolean("video"))).apply { restore(info) }
            }
            val poster = folder.resolve(POSTER)
            if (withContext(Dispatchers.IO) { poster.isFile }) items[0].poster = readItem(context, Uri.fromFile(poster), false)?.let { Poster(it.uri, it.thumb) }
            val draft = Draft(Make.valueOf(data.getString("make")), items).apply {
                saved = folder
                unsure = data.getBoolean("submitting")
                shape = Format.valueOf(data.getString("shape"))
                current = data.getInt("current").coerceIn(items.indices)
                words.setTextAndPlaceCursorAtEnd(data.getString("words"))
                ai = data.getBoolean("ai")
                quiet = data.getBoolean("quiet")
                closed = data.getBoolean("closed")
                captions = data.getBoolean("captions")
                back = data.getInt("back")
                music = data.optString("music")
                title = data.optString("title")
                near = data.optBoolean("near")
                grid = data.optBoolean("grid", true)
                reuse = data.optBoolean("reuse", true)
                if (make == Make.STORY) {
                    require(items.size == 1 && !item.film)
                    val art = item.art
                    art.words = data.optString("text")
                    art.textColor = data.optInt("ink", inks[0].second)
                    art.hand = Hand.entries.find { it.name == data.optString("hand") } ?: Hand.CLEAN
                    art.across = data.optDouble("across", .5).toFloat().coerceIn(0f, 1f)
                    art.size = data.optDouble("size", 1.0).toFloat().coerceIn(.5f, 3f)
                    art.position = data.optDouble("position", .5).toFloat().coerceIn(.04f, .96f)
                    data.optJSONArray("drawing")?.let { lines ->
                        for (index in 0 until lines.length()) {
                            val line = lines.getJSONObject(index)
                            val points = line.getJSONArray("points")
                            val color = line.getInt("color")
                            val wide = line.optBoolean("wide")
                            for (i in 0 until points.length()) require(art.add(points.getInt(i), i == 0, color, wide))
                        }
                    }
                }
                at = data.optLong("at").takeIf { it > 0 }
                place = data.optJSONObject("place")?.let { Venue(it.getString("id"), it.getString("name"), it.getString("note"), it.getString("words")) }
                mates.addAll(data.getJSONArray("mates").items(Read::author))
                kept = content()
            }
            if (folder.parentFile == root()) draft to data.getBoolean("submitting") else null
        } catch (gone: CancellationException) { throw gone }
        catch (_: Exception) { null }
    }
}

/** Without a [name] it could not be read. It is still listed, so that nothing disappears without a word. */
@Immutable
internal class Glance(val folder: File, val name: String, val words: String, val at: Long, val back: Int, val picture: Item?)

private const val DEPARTING = "This one is on its way to Instagram. Decide about it at the top of Home."

/** What was begun and is kept on this phone. */
@Stable
class DraftsScreen(private val app: App) : Screen {
    override val key = "drafts"
    override val direct = true
    private var rows by mutableStateOf<List<Glance>?>(null)
    private var busy by mutableStateOf(false)

    override fun close(live: Live) { rows = null }

    private fun open(live: Live, row: Glance) {
        if (busy) return
        if (row.folder == live.drafts.reserved) return app.tell(DEPARTING)
        busy = true
        live.actions.scope.launch {
            try {
                val checked = OwnerProof(live.account.proof.value, live.desk.proof.value)
                val loaded = live.drafts.load(row.folder)?.takeIf { checked.current(live.account.proof.value, live.desk.proof.value) }
                if (app.visits.top !== this@DraftsScreen || !app.fronted) return@launch
                if (loaded == null) return@launch app.tell("Couldn’t open the draft. Check your connection and sign-in.")
                val (draft, interrupted) = loaded
                if (interrupted) app.ask("Already shared?", "Look on Instagram first. You may have shared it there already. Opening it here won’t share it again.", "Open the draft", danger = false) { app.edit(draft) }
                else app.edit(draft)
            } finally { busy = false }
        }
    }

    private fun delete(live: Live, row: Glance) = if (row.folder == live.drafts.reserved) app.tell(DEPARTING) else app.ask("Delete this draft?", "Its copy on this phone and your edits will be lost.", "Delete", no = "Keep it") {
        live.actions.scope.launch {
            if (row.folder == live.drafts.reserved) app.tell(DEPARTING)
            else if (live.drafts.remove(row.folder)) { rows = rows?.filter { it !== row }; app.tell("Draft deleted") } else app.tell("Couldn’t delete the draft")
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Drafts") {
        val top = app.visits.top === this@DraftsScreen
        val proof by live.account.proof.collectAsState()
        var failed by remember { mutableStateOf(false) }
        var tries by remember { mutableIntStateOf(0) }
        LaunchedEffect(live, top, proof, tries) {
            if (!top) return@LaunchedEffect
            failed = false
            // Without a proof of whose drafts these are the wait has an end too.
            if (proof == 0L) { delay(20_000); failed = true; return@LaunchedEffect }
            val all = live.drafts.list()
            if (all == null) failed = true else rows = all.mapNotNull { live.drafts.glance(it) }
        }
        val shown = rows
        when {
            failed -> Blank("Couldn’t read your drafts", "They are still on this phone.", action = AGAIN, broken = true) { tries++ }
            shown == null -> Lines(count = 5, face = 48.dp)
            shown.isEmpty() -> Blank("No drafts", "Leave a post, a reel or a story before you share it, and you can keep it here.")
            else -> LazyColumn(Modifier.weight(1f)) {
                items(shown, { it.folder.name }) { row ->
                    ItemRow(if (row.name.isEmpty()) "This draft can’t be read" else row.words.ifEmpty { "No caption yet" }, moving(Modifier).clickable(enabled = !busy, role = Role.Button) { open(live, row) }, listOf(row.name, if (row.folder == live.drafts.reserved) "On its way to Instagram" else whenKept(app, row.at)).filter(String::isNotEmpty).joinToString(" · "), subLines = 1, lead = {
                        val ground = colors.fog
                        Spacer(Modifier.size(48.dp).clip(Control).drawBehind { drawRect(ground); row.picture?.let { picture -> drawIntoCanvas { picture.small(it.nativeCanvas, 1f, size.width, row.back) } } })
                    }) { Tap(Icons.Trash, "Delete this draft") { delete(live, row) } }
                }
                item { Note("Drafts are kept on this phone. If you remove this account from it, yours are deleted too.") }
            }
        }
    }
}

private fun whenKept(app: App, at: Long) = if (dayOf(at / 1000) == java.time.LocalDate.now()) "today ${app.clock(at / 1000)}" else date("dMMMM", at)
