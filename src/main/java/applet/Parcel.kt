package applet

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.*

/** Instagram's own app. Its page can't open the phone's files inside the applet, so finished pictures and videos go there. */
internal const val INSTAGRAM = "com.instagram.android"

/**
 * Offers finished [files] to Instagram's app, where the reader shares them. Each is a file of [Picker.folder]. False when the
 * phone has no such app, or it takes nothing. They go nowhere else then: only the reader puts anything in the gallery.
 */
internal fun App.give(files: List<File>): Boolean {
    val uris = ArrayList(files.map(picker::address))
    if (uris.isEmpty()) return false
    val films = files.count { it.extension == "mp4" }
    val type = if (films == 0) "image/jpeg" else if (films == files.size) "video/mp4" else "*/*"
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(type).setPackage(INSTAGRAM)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0]) else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    send.clipData = ClipData.newRawUri("", uris[0]).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
    return try { context.startActivity(send); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
}

/** Both pages prove again that they belong to the person of [scope]. Null when either does not, or when they take too long to say. */
internal suspend fun Live.pair(scope: String?): OwnerProof? = withTimeoutOrNull(PROOF) {
    if (scope == null || !actions.same() || !desk.matchReader()) null
    else OwnerProof(account.proof.value, desk.proof.value).takeIf { holds(it, scope) }
}
/** How long the reader waits for both pages to say whose they are, before they can try again. */
private const val PROOF = 30_000L

/** Whether [proof] still stands at this very moment. */
internal fun Live.holds(proof: OwnerProof, scope: String?) =
    proof.current(account.proof.value, desk.proof.value) && account.verifiedScope == scope && !account.covered

internal fun items(count: Int) = if (count == 1) "1 item" else "$count items"
internal const val REFUSED = "Instagram’s app isn’t on this phone, or it didn’t take the files. They’re still here."

/** Puts [files] in the gallery because the reader asked for it, and says what became of them. */
internal suspend fun App.toGallery(files: List<File>) = tell(context.keepAll(files))
internal fun App.tell(kept: Placed) = if (kept.whole) tell(kept.said, glyph = Icons.Check) else warn(kept.said)

enum class Stage { STORING, PREPARING, READY, GIVEN, FAILED }

private class Stop(why: String) : Exception(why)

/**
 * One post, reel or story on its way to Instagram.
 *
 * The draft is stored and read back first. Files are made from that stored copy, and Instagram's own app gets them when the reader
 * asks for it. The copy stays until the reader says that it was shared, or throws it away.
 */
@Stable
class Parcel internal constructor(private val app: App, private val live: Live, draft: Draft) {
    var draft by mutableStateOf(draft)
        private set
    var stage by mutableStateOf(Stage.STORING)
        private set
    /** From 0 to 1, for as long as there is something to count. */
    var progress by mutableFloatStateOf(0f)
        private set
    /** Why it failed, or what else has to be known, in words. */
    var problem by mutableStateOf("")
        private set
    /** Instagram's app was not there, or took nothing. */
    var refused by mutableStateOf(false)
        private set
    /** The chosen cover of a video. Instagram's app takes the video alone, so the reader can save this and pick it there. */
    var cover: File? = null
        private set
    /** Whose this is. */
    internal val scope = live.account.verifiedScope
    internal var folder: File? = null
        private set
    private var room: File? = null
    private var made = emptyList<File>()
    private var job: Job? = null

    /** True once the draft is stored whole, and only then may its editor close. */
    internal suspend fun store(): Boolean {
        draft = live.drafts.save(draft) ?: return false
        folder = draft.saved
        live.drafts.reserved = folder
        return true
    }

    /** Also starts over after a failure. */
    fun start() {
        if (job?.isActive == true || folder == null) return
        problem = ""
        refused = false
        progress = 0f
        stage = Stage.PREPARING
        job = live.actions.scope.launch {
            try {
                tidy()
                val room = app.picker.folder().also { room = it }
                made = files(room)
                stage = Stage.READY
                if (app.fronted) app.tell("Your ${draft.name} is ready", "Open Instagram") { app.outbox.give() }
            } catch (gone: CancellationException) { throw gone }
            catch (stop: Stop) { fail(stop.message.orEmpty()) }
            catch (_: Exception) { fail("Couldn’t prepare the files") }
            catch (_: OutOfMemoryError) { fail("There was not enough memory for these files") }
        }
    }

    /** The files as they are now. What the reader agreed to is this very list, and a list made since is another one. */
    internal val ready get() = made.takeIf { it.isNotEmpty() && (stage == Stage.READY || stage == Stage.GIVEN) }

    /** Hands [files] over. It can be done again, since only the reader shares them. */
    internal suspend fun give(files: List<File>) {
        val folder = folder ?: return
        val proof = live.pair(scope)
        if (proof == null || ready !== files) return app.warn("Couldn’t check whose draft this is. Try again.")
        // From here on it may be public, which a restart has to know. An earlier handoff that nobody answered for stays noted.
        val before = draft.unsure
        if (!live.drafts.mark(folder, true)) return app.warn("Couldn’t note this on the phone. Check the storage.")
        var went = false
        try {
            currentCoroutineContext().ensureActive()
            // Nothing waits between this look and the handoff.
            if (!live.holds(proof, scope) || !app.fronted || ready !== files) return app.warn("Something changed before it was handed over. Try again.")
            went = app.give(files)
            refused = !went
            if (went) { app.carry(draft.words.text.trim().toString()); draft.unsure = true; stage = Stage.GIVEN }
        } finally { if (!went && !before) live.drafts.mark(folder, false) }
    }

    fun cancel() { job?.cancel(); tidy() }

    private fun fail(why: String) { problem = why; stage = Stage.FAILED; tidy() }

    private fun tidy() { room?.let(app.picker::drop); room = null; made = emptyList(); cover = null }

    private suspend fun files(room: File): List<File> {
        val export = Export(app.context)
        val items = draft.items.toList()
        val ratio = draft.ratio
        val rate = Export.rate(items)
        val files = items.mapIndexed { index, item ->
            val name = if (items.size == 1) if (item.film) "the video" else "the photo" else "number ${index + 1}"
            try {
                (if (item.film) export.film(item, ratio, rate, room) { progress = (index + it) / items.size }
                else if (draft.make == Make.STORY) export.photo(item, ratio, draft.back, Export.STORY, room, item.art)
                else export.photo(item, ratio, draft.back, Export.POST, room)).also { progress = (index + 1f) / items.size }
            } catch (gone: CancellationException) { throw gone } catch (_: Exception) { throw Stop("Couldn’t prepare $name") }
        }
        if (withContext(Dispatchers.IO) { files.any { it.length() !in 1L..MAX_UPLOAD_BYTES } })
            throw Stop("Each edited file must be between 1 byte and 100 MB. Try trimming the video.")
        cover = items.singleOrNull()?.takeIf { it.film && (it.cover >= 0 || it.poster != null) }?.let { export.cover(it, ratio, room) }
        return files
    }
}

/** The one post that is being made or handed over. Another is refused until the reader has decided about it. */
@Stable
class Outbox(private val app: App) {
    var current by mutableStateOf<Parcel?>(null)
        private set
    /** One thing is done to it at a time. */
    var busy by mutableStateOf(false)
        private set

    /**
     * Stores [draft] and starts on its files. [stored] runs once the copy is safe, and [failed] when there is none. Until then
     * its editor stays open and takes no changes, so nothing is written that the copy does not have.
     */
    fun begin(live: Live, draft: Draft, failed: () -> Unit, stored: () -> Unit) {
        current?.let { failed(); return app.warn("Decide about your last ${it.draft.name} first. It is at the top of Home.") }
        val next = Parcel(app, live, draft).also { current = it }
        live.actions.scope.launch {
            var safe = false
            try { safe = next.store() } finally { if (!safe) { if (current === next) current = null; failed() } }
            if (!safe) return@launch app.warn("Couldn’t keep a copy on this phone, so nothing was started. Check the storage.")
            if (current !== next) return@launch
            stored()
            draft.shot?.let(app.picker::drop)
            next.start()
        }
    }

    /**
     * Both pages have to be the reader's before anything is done with what they made. When that can't be shown, [stopped] says
     * which thing did not happen, and [again] is how it can still happen. One that gives something away or drops it asks anew.
     */
    private fun act(stopped: String, again: (() -> Unit)? = null, work: suspend (Parcel, Live) -> Unit) {
        val now = current ?: return
        val live = app.live ?: return
        if (busy) return
        busy = true
        live.actions.scope.launch {
            try {
                if (live.pair(now.scope) != null) { if (current === now) work(now, live) }
                else app.warn("Couldn’t check whose draft this is. $stopped", AGAIN) { if (current === now) again?.invoke() ?: act(stopped, again, work) }
            } finally { busy = false }
        }
    }

    /** Says first whose it is and where it goes. */
    fun give() {
        val now = current ?: return
        val files = now.ready ?: return
        app.show(paired = true) { GiveSheet(app, now, files) }
    }

    internal fun give(which: Parcel, files: List<File>): Unit = act("It wasn’t handed to Instagram’s app.", ::give) { now, _ -> if (now === which) now.give(files) }

    internal fun save(which: Parcel, files: List<File>) = act("${items(files.size).replaceFirstChar(Char::uppercase)} not saved to the gallery.") { now, _ -> if (now === which) app.toGallery(files) }

    /** The reader saw it on Instagram, so the copy has done its work. */
    fun shared(): Unit = act("The draft wasn’t removed.", { current?.let { app.ask("Remove this ${it.draft.name} from the phone?", "Do this only if you see it on Instagram. The pictures, your edits and what you wrote are only kept here.", "Remove", no = "Keep it", paired = true) { shared() } } }) { now, live ->
        val gone = now.folder?.let { live.drafts.remove(it) } != false
        end(now)
        if (gone) app.tell("Draft removed", glyph = Icons.Check) else app.warn("Couldn’t remove the draft. It is still in Drafts.")
        live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
    }

    /** It is an ordinary draft again. Only when the reader said that it was not shared, [sure], does the doubt about that go. */
    fun keep(sure: Boolean = false, stopped: String = "It wasn’t moved to Drafts.", then: (Draft) -> Unit = { app.tell("It is in your drafts", glyph = Icons.Check) }) = act(stopped) { now, live ->
        if (sure) {
            now.folder?.let { if (!live.drafts.mark(it, false)) return@act app.warn("Couldn’t change the draft. Check the storage.") }
            now.draft.unsure = false
        }
        end(now)
        then(now.draft)
    }

    /** Opens the editor again with everything that was chosen and written. */
    fun reopen() = keep(stopped = "The editor wasn’t opened.") { app.edit(it) }

    /** Asks first, also when it is tried again. */
    fun discard() { current?.let { app.ask("Delete this ${it.draft.name}?", "Its pictures, your edits and what you wrote are only kept here.", "Delete", no = "Keep it", paired = true) { remove() } } }

    private fun remove(): Unit = act("It wasn’t deleted.", ::discard) { now, live ->
        if (now.folder?.let { live.drafts.remove(it) } == false) return@act app.warn("Couldn’t delete the draft")
        end(now)
        app.tell("Draft deleted")
    }

    private fun end(which: Parcel) { which.cancel(); app.live?.drafts?.reserved = null; if (current === which) current = null }

    /** Another person is signed in, or nobody. The stored copy stays with its owner. */
    fun clear() { current?.let(::end); busy = false }
}
