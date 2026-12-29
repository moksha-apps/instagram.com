package applet

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.*

/** Instagram's own app. Its page can't open the phone's files inside the applet, so finished pictures and videos go there. */
private const val INSTAGRAM = "com.instagram.android"

enum class Gave {
    /** Instagram's app has the files. What the reader does with them there is not known here. */
    APP,
    /** There is no such app on this phone, so the files are in the gallery instead. */
    GALLERY,
    NOWHERE
}

/** Offers finished [files] to Instagram's app, where the reader shares them. Each is a file of [Picker.folder]. */
internal suspend fun App.give(files: List<File>): Gave {
    val uris = ArrayList(files.map(picker::address))
    val films = files.count { it.extension == "mp4" }
    val type = if (films == 0) "image/jpeg" else if (films == files.size) "video/mp4" else "*/*"
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(type).setPackage(INSTAGRAM)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0]) else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    send.clipData = ClipData.newRawUri("", uris[0]).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
    try { context.startActivity(send); return Gave.APP } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
    return if (files.all { context.keep(it) }) Gave.GALLERY else Gave.NOWHERE
}

/** What to say when the files went to the gallery, or nowhere. */
internal fun Gave.said(many: Boolean) = when (this) {
    Gave.APP -> ""
    Gave.GALLERY -> "Instagram’s app isn’t on this phone. ${if (many) "The files are" else "The file is"} in your gallery, to share from instagram.com in a browser."
    Gave.NOWHERE -> "Instagram’s app isn’t on this phone, and the gallery didn’t take ${if (many) "the files" else "the file"}. Your draft is kept."
}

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
    internal var folder: File? = null
        private set
    private var room: File? = null
    private var made = emptyList<File>()
    private var job: Job? = null

    /** True once the draft is stored whole, and only then may its editor close. */
    internal suspend fun store(): Boolean {
        val kept = live.drafts.save(draft) ?: return false
        draft = live.drafts.load(kept)?.first ?: return false
        folder = kept
        return true
    }

    /** Also starts over after a failure. */
    fun start() {
        if (job?.isActive == true || folder == null) return
        problem = ""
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

    /** Hands the finished files over. It can be done again, since only the reader shares them. */
    internal suspend fun give() {
        val folder = folder ?: return
        if (stage != Stage.READY && stage != Stage.GIVEN) return
        if (!live.desk.matchReader() || !live.actions.same()) return app.tell("Couldn’t check whose draft this is. Try again.")
        // From here on it may be public, which a restart has to know.
        if (!live.drafts.mark(folder, true)) return app.tell("Couldn’t note this on the phone. Check the storage.")
        val gave = app.give(made)
        problem = gave.said(made.size > 1)
        if (gave == Gave.NOWHERE) { live.drafts.mark(folder, false); return app.tell(problem) }
        app.carry(draft.words.text.trim().toString())
        stage = Stage.GIVEN
    }

    fun cancel() { job?.cancel(); tidy() }

    private fun fail(why: String) { problem = why; stage = Stage.FAILED; tidy() }

    private fun tidy() { room?.let(app.picker::drop); room = null; made = emptyList() }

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
        // Instagram's app takes the video alone, so a chosen cover goes to the gallery, where it can be picked.
        items.singleOrNull()?.takeIf { it.film && (it.cover >= 0 || it.poster != null) }?.let { film ->
            val cover = export.cover(film, ratio, app.picker.folder())
            try { app.tell(if (app.context.keep(cover)) "Your cover is in the gallery, to choose on Instagram" else "The cover couldn’t be saved to the gallery. Choose one on Instagram.") }
            finally { cover.parentFile?.let(app.picker::drop) }
        }
        return files
    }
}

/** The one post that is being made or handed over. Another is refused until the reader has decided about it. */
@Stable
class Outbox(private val app: App) {
    var current by mutableStateOf<Parcel?>(null)
        private set

    /** Stores [draft] and starts on its files. [stored] runs once the copy is safe; until then its editor stays open. */
    fun begin(live: Live, draft: Draft, stored: () -> Unit) {
        if (current != null) return app.tell("Decide about your last ${current?.draft?.name} first. It is at the top of Home.")
        val next = Parcel(app, live, draft).also { current = it }
        live.actions.scope.launch {
            var safe = false
            try { safe = next.store() } finally { if (!safe && current === next) current = null }
            if (current !== next) return@launch
            if (!safe) return@launch app.tell("Couldn’t keep a copy on this phone, so nothing was started. Check the storage.")
            stored()
            next.start()
        }
    }

    private fun act(work: suspend (Parcel, Live) -> Unit) {
        val now = current ?: return
        val live = app.live ?: return
        live.actions.scope.launch { if (current === now) work(now, live) }
    }

    fun give() = act { now, _ -> now.give() }

    /** The reader saw it on Instagram, so the copy has done its work. */
    fun shared() = act { now, live ->
        val gone = now.folder?.let { live.drafts.remove(it) } != false
        end(now)
        if (gone) app.tell("Draft removed", glyph = Icons.Check) else app.tell("Couldn’t remove the draft. It is still in Drafts.")
        live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
    }

    /** It was not shared. Its copy is an ordinary draft again. */
    fun keep(then: (Draft) -> Unit = { app.tell("It is in your drafts", glyph = Icons.Check) }) = act { now, live ->
        now.folder?.let { if (!live.drafts.mark(it, false)) return@act app.tell("Couldn’t change the draft. Check the storage.") }
        end(now)
        then(now.draft)
    }

    /** Opens the editor again with everything that was chosen and written. */
    fun reopen() = keep { app.edit(it) }

    fun discard() = act { now, live ->
        if (now.folder?.let { live.drafts.remove(it) } == false) return@act app.tell("Couldn’t delete the draft")
        end(now)
        app.tell("Draft deleted")
    }

    private fun end(which: Parcel) { which.cancel(); if (current === which) current = null }

    /** Another person is signed in, or nobody. The stored copy stays with its owner. */
    fun clear() { current?.cancel(); current = null }
}
