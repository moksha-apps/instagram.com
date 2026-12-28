package applet

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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

private val draftLock = Mutex()
private val revision = Regex("[a-f0-9-]{36}")
private fun Context.drafts() = noBackupFilesDir.resolve("drafts")

internal suspend fun Context.removeDrafts(profile: String) = withContext(Dispatchers.IO) {
    draftLock.withLock { drafts().resolve(ownerKey(profile)).deleteRecursively() }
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

private fun Draft.record(submitting: Boolean) = JSONObject().apply {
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
    if (make == Make.STORY) {
        val art = item.art
        put("text", art.words)
        put("ink", art.textColor)
        put("position", art.position.toDouble())
        put("drawing", JSONArray(art.strokes.map { line ->
            JSONObject().put("color", line.color).put("points", JSONArray(line.points))
        }))
    }
    at?.let { put("at", it) }
    place?.let { put("place", JSONObject().put("id", it.id).put("name", it.name).put("note", it.note).put("words", it.words)) }
    put("mates", JSONArray(mates.map { it.identity() }))
    put("submitting", submitting)
}

private fun Item.restore(data: JSONObject) {
    turns = data.getInt("turns")
    zoom = data.getDouble("zoom").toFloat()
    x = data.getDouble("x").toFloat()
    y = data.getDouble("y").toFloat()
    filter = Filter.valueOf(data.getString("filter"))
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

    suspend fun save(draft: Draft, submitting: Boolean): File? {
        val parent = root() ?: return null
        val previous = draft.saved
        val inputs = draft.items.map { it.uri }
        val record = draft.record(submitting).toString()
        if (inputs.size !in 1..20 || record.toByteArray().size > 32_768) return null
        return try {
            val folder = withContext(Dispatchers.IO) {
                draftLock.withLock {
                    require(previous == null || previous.parentFile == parent && previous.isDirectory)
                    val name = UUID.randomUUID().toString()
                    val pending = parent.resolve(".$name")
                    val committed = parent.resolve(name)
                    check(pending.mkdirs())
                    try {
                        for ((index, uri) in inputs.withIndex()) {
                            val job = currentCoroutineContext()
                            requireNotNull(context.contentResolver.openInputStream(uri)).use { source ->
                                pending.resolve(index.toString()).outputStream().use { target ->
                                    source.copyMedia(target) { job.ensureActive() }
                                }
                            }
                        }
                        pending.resolve("edit").writeText(record)
                        currentCoroutineContext().ensureActive()
                        check(pending.renameTo(committed))
                        if (!submitting) previous?.deleteRecursively()
                        committed
                    } finally { if (pending.exists()) pending.deleteRecursively() }
                }
            }
            if (!submitting) draft.saved = folder
            folder
        } catch (gone: CancellationException) { throw gone }
        catch (_: Exception) { null }
    }

    suspend fun list(): List<File> {
        val parent = root() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            draftLock.withLock {
                val files = parent.listFiles().orEmpty()
                files.filter { it.name.startsWith(".") && revision.matches(it.name.drop(1)) }.forEach { it.deleteRecursively() }
                files.filter { it.isDirectory && revision.matches(it.name) }.sortedByDescending { it.lastModified() }
            }
        }
    }

    suspend fun remove(folder: File): Boolean {
        if (folder.parentFile != root() || !revision.matches(folder.name)) return false
        return withContext(Dispatchers.IO) { draftLock.withLock { folder.deleteRecursively() } }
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
            val draft = Draft(Make.valueOf(data.getString("make")), items).apply {
                saved = folder
                shape = Format.valueOf(data.getString("shape"))
                current = data.getInt("current").coerceIn(items.indices)
                words.setTextAndPlaceCursorAtEnd(data.getString("words"))
                ai = data.getBoolean("ai")
                quiet = data.getBoolean("quiet")
                closed = data.getBoolean("closed")
                captions = data.getBoolean("captions")
                back = data.getInt("back")
                if (make == Make.STORY) {
                    require(items.size == 1 && !item.film)
                    val art = item.art
                    art.words = data.optString("text")
                    art.textColor = data.optInt("ink", -1)
                    art.position = data.optDouble("position", .5).toFloat().coerceIn(.08f, .92f)
                    data.optJSONArray("drawing")?.let { lines ->
                        for (index in 0 until lines.length()) {
                            val line = lines.getJSONObject(index)
                            val points = line.getJSONArray("points")
                            val color = line.getInt("color")
                            for (i in 0 until points.length()) require(art.add(points.getInt(i), i == 0, color))
                        }
                    }
                }
                at = data.optLong("at").takeIf { it > 0 }
                place = data.optJSONObject("place")?.let { Venue(it.getString("id"), it.getString("name"), it.getString("note"), it.getString("words")) }
                mates.addAll(data.getJSONArray("mates").items(Read::author))
            }
            if (folder.parentFile == root()) draft to data.getBoolean("submitting") else null
        } catch (gone: CancellationException) { throw gone }
        catch (_: Exception) { null }
    }
}

@Composable
internal fun DraftList(app: App, live: Live) {
    SheetTitle("Drafts on this phone")
    val owners = rememberOwners(app, live)
    if (!owners.matched) return Checking(owners)
    var files by remember { mutableStateOf<List<File>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { files = live.drafts.list() }
    if (files == null || busy) { Ring(Modifier.padding(16.dp)); return }
    if (files.isNullOrEmpty()) Label("Save an edit when leaving Create. Drafts stay on this phone for this account.", Modifier.padding(16.dp), 15, colors.quiet)
    for (folder in files.orEmpty()) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) {
                SheetRow(date("yMMMdjm", folder.lastModified()), Icons.Edit) {
                    if (busy) return@SheetRow
                    busy = true
                    scope.launch {
                        try {
                            val checked = OwnerProof(live.account.proof.value, live.desk.proof.value)
                            val loaded = live.drafts.load(folder)?.takeIf {
                                checked.current(live.account.proof.value, live.desk.proof.value)
                            }
                            if (loaded == null || !app.fronted) {
                                app.tell("Couldn’t open the draft. Check your connection and sign-in.")
                                return@launch
                            }
                            val (draft, interrupted) = loaded
                            if (interrupted) app.ask("Already shared?", "Check Instagram first. This upload may already be public. Opening the editor won’t send it again.", "Open editor") {
                                if (app.fronted) app.open(EditScreen(app, draft))
                            } else app.open(EditScreen(app, draft))
                        } finally { busy = false }
                    }
                }
            }
            Tap(Icons.Trash, "Delete this draft") {
                app.ask("Delete this draft?", "Its local copy and edits will be lost.", "Delete") {
                    live.actions.scope.launch {
                        app.tell(if (live.drafts.remove(folder)) "Draft deleted" else "Couldn’t delete the draft")
                    }
                }
            }
        }
    }
}
