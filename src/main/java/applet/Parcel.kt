package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.runtime.FileGrant
import computer.nirvana.moksha.sdk.Session
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Files the website may read for one piece of work. Only so many can be out at once, so [back] always follows, even when the work was given up. */
class Lent(private val session: Session) {
    private val grants = mutableListOf<FileGrant>()
    suspend fun give(context: String, files: List<File>): List<String> = session.offerFiles(context, files).also { grants += it }.map { it.handle }
    suspend fun back() = withContext(NonCancellable) { for (one in grants) runCatching { session.release(one) }; grants.clear() }
}

enum class Stage { PREPARING, READY, SHARING, DONE, FAILED, UNSURE }

/**
 * One post on its way to Instagram.
 *
 * It starts as soon as the reader is done with the pictures: the files are made and put into Instagram's own composer
 * while the caption is still being written. Nothing is public until [share]. The final press is made once and never repeated.
 */
@Stable
class Parcel(private val app: App, private val live: Live, val draft: Draft) {
    var stage by mutableStateOf(Stage.PREPARING)
        private set
    /** From 0 to 1, for as long as there is something to count. */
    var progress by mutableFloatStateOf(0f)
        private set
    /** Why it failed, in words. */
    var problem by mutableStateOf("")
        private set
    /** The reader pressed Share, and the post may still be waiting for its files. */
    var asked by mutableStateOf(false)
        private set
    private val word = CompletableDeferred<Unit>()
    private val turn = Mutex()
    private val composer = Composer(live)
    private var job: Job? = null
    private val export = Export(app.context)
    private var lent = Lent(live.session)
    /** The note of a press whose end is not known yet. Whatever breaks off while it is set may have happened after the post went out. */
    private var pressed = ""
    /** Instagram offers to write down what is said in this reel. */
    val speech get() = live.desk.upload.value.optBoolean("speech")
    /** Nothing has been pressed on Instagram yet, so it can still be stopped without a doubt. */
    var loose by mutableStateOf(true)
        private set
    val busy get() = asked && (stage == Stage.PREPARING || stage == Stage.READY || stage == Stage.SHARING)

    /** Finished files, kept so that another try does not make them again. */
    private var room: File? = null
    private var made: List<File>? = null

    /** Also starts over after a failure. */
    fun start() {
        if (job?.isActive == true || stage == Stage.DONE || stage == Stage.UNSURE) return
        problem = ""
        progress = 0f
        loose = true
        stage = Stage.PREPARING
        val lent = Lent(live.session).also { this.lent = it }
        job = live.actions.scope.launch {
            try {
                val room = room ?: export.room().also { room = it }
                if (draft.make == Make.STORY) story(room) else post(room)
            } catch (gone: CancellationException) { throw gone }
            catch (stop: Stop) { broke(stop.message.orEmpty()) }
            catch (_: Exception) { broke("Couldn’t prepare the files") }
            catch (_: OutOfMemoryError) { broke("There was not enough memory for these files") }
            finally { lent.back(); if (stage != Stage.FAILED) tidy() }
        }
    }

    private var backup: File? = null

    fun share() {
        if (asked) return
        asked = true
        word.complete(Unit)
    }

    private suspend fun preserve() {
        word.await()
        if (backup == null) backup = live.drafts.save(draft, submitting = true)
        if (backup == null) throw Stop("Couldn’t keep a recovery copy. Check storage and file access.")
    }

    fun cancel() { job?.cancel(); tidy() }

    fun discardCopy() {
        val folder = backup ?: return
        live.actions.scope.launch {
            if (!live.drafts.remove(folder)) app.tell("Couldn’t remove the recovery copy. Check Drafts.")
        }
    }

    private fun tidy() { room?.deleteRecursively(); room = null; made = null }

    private suspend fun broke(why: String) { if (pressed.isEmpty()) fail(why) else unsure() }

    private fun fail(why: String) { problem = if (app.net.on) why else "There’s no connection"; stage = Stage.FAILED; if (asked) app.outbox.ended(this) }

    private suspend fun files(room: File): List<File> {
        made?.let { return it }
        val items = draft.items.toList()
        val ratio = draft.ratio
        val rate = Export.rate(items)
        return items.mapIndexed { index, item ->
            val name = if (items.size == 1) if (item.film) "the video" else "the photo" else "number ${index + 1}"
            try {
                (if (item.film) export.film(item, ratio, rate, room) { progress = (index + it) / items.size }
                else if (draft.make == Make.STORY) export.photo(item, ratio, draft.back, Export.STORY, room, item.art)
                else export.photo(item, ratio, draft.back, Export.POST, room)).also { progress = (index + 1f) / items.size }
            } catch (gone: CancellationException) { throw gone } catch (_: Exception) { throw Stop("Couldn’t prepare $name") }
        }.also { files ->
            if (withContext(Dispatchers.IO) { files.any { it.length() !in 1L..MAX_UPLOAD_BYTES } })
                throw Stop("Each edited file must be between 1 byte and 100 MB. Try trimming the video.")
            made = files
        }
    }

    private suspend fun post(room: File) = coroutineScope {
        val making = async { files(room) }
        live.desk.use {
            val made = making.await()
            if (!open(made, room)) throw Stop("Instagram didn’t take the files")
            stage = Stage.READY
            preserve()
            turn.withLock { details(); send() }
        } ?: throw Stop("Couldn’t open Instagram’s composer")
    }

    private suspend fun open(files: List<File>, room: File): Boolean {
        if (!composer.step("deskOpen", place = "open")) return false
        if (!composer.step("deskAttach", JSONObject().put("files", JSONArray(lent.give(DESK, files))), "crop") || !composer.step("deskCrop", place = "edit")) return false
        val film = draft.items.singleOrNull()?.takeIf { it.film && (it.cover >= 0 || it.poster != null) }
        if (film != null && !composer.step("deskCover", JSONObject().put("file", lent.give(DESK, listOf(export.cover(film, draft.ratio, room))).single()))) return false
        return composer.step("deskNext", place = "last")
    }

    /** Places near [words], from Instagram. Null when it did not answer. */
    suspend fun places(words: String): List<Venue>? = turn.withLock {
        if (snapshotFlow { stage }.first { it != Stage.PREPARING } != Stage.READY) null else composer.places(words)
    }

    /** Everything the reader wrote goes in now. When one part cannot be set, nothing is shared without it. */
    private suspend fun details() {
        stage = Stage.SHARING
        progress = 0f
        val reel = draft.reel
        draft.place?.let { composer.place(it) }
        composer.invite(draft.mates)
        // A reel names people without a point on the picture.
        if (reel) draft.items[0].people.forEachIndexed { index, one ->
            if (!composer.step("deskName", composer.name(one.who).put("first", index == 0)) || !composer.step("deskNamed", composer.name(one.who))) throw Stop("Couldn’t tag ${one.who.handle}")
        } else draft.items.forEachIndexed { index, item ->
            for (one in item.people) {
                if (!composer.step("deskTag", composer.name(one.who).put("photo", index).put("x", one.x.toDouble()).put("y", one.y.toDouble())) || !composer.step("deskNamed", composer.name(one.who))) throw Stop("Couldn’t tag ${one.who.handle}")
            }
        }
        composer.describe(draft.items.map { it.alt.text.trim().toString().take(1_000).ifEmpty { null } })
        composer.switch("", listOfNotNull("Add AI label".takeIf { draft.ai }))
        composer.switch("Advanced settings", listOfNotNull("Hide like and view counts on this post".takeIf { draft.quiet }, "Turn off commenting".takeIf { draft.closed }))
        if (reel && speech) composer.switch("Accessibility", listOfNotNull("Auto-generated captions".takeIf { draft.captions }))
        draft.at?.let { composer.switch("", listOf("Schedule content")); composer.time(it) }
        val words = draft.words.text.trim().toString()
        if (words.isNotEmpty()) composer.write(words)
    }

    private suspend fun send() {
        if (!live.desk.prove()) throw Stop("Couldn’t reach your account")
        loose = false
        pressed = live.actions.pledge(if (draft.at == null) draft.name else "$PLANNED ${draft.name}") ?: throw Stop("Couldn’t share the post")
        if (live.actions.submit("deskShare", "desk", JSONObject().put("later", draft.at != null), DESK) == Outcome.FAILED) { redeem(); throw Stop("Couldn’t share the post") }
        val total = draft.items.sumOf { if (it.film) 2 else 1 }.toFloat()
        val watch = live.actions.scope.launch { live.desk.upload.map { it.optInt("sent") }.distinctUntilChanged().collect { progress = (it / total).coerceIn(0f, .95f) } }
        val wait = if (draft.items.any { it.film }) 600_000L else 180_000L
        val end = try { withTimeoutOrNull(wait) { live.desk.upload.first { it.optString("stage") in setOf("done", "failed") } } } finally { watch.cancel() }
        when (end?.optString("stage")) {
            "done" -> { redeem(); finish(end.optString("code")) }
            // Only a refusal is a certain end. The website also says that it failed when the answer to a post that went out was lost.
            else -> if (end?.optBoolean("refused") == true) { redeem(); throw Stop("Instagram refused the post") } else unsure()
        }
    }

    private suspend fun story(room: File) {
        val file = files(room).single()
        stage = Stage.READY
        preserve()
        stage = Stage.SHARING
        val sent = live.web.compose {
            live.feeds.drop(SENT)
            val self = live.account.self?.id ?: return@compose false
            val handle = lent.give(PRIMARY, listOf(file)).single()
            // Instagram moves to an address of its own here, so this step never hears how it ended. The next one finds out.
            if (live.actions.submit("storyAttach", "story $self", JSONObject().put("files", JSONArray(listOf(handle)))) == Outcome.FAILED || !live.account.prove()) return@compose false
            loose = false
            pressed = live.actions.pledge(draft.name) ?: return@compose false
            val ask = pressed
            val args = JSONObject().put("ai", draft.ai).put("ask", ask)
            val result = live.actions.submit("storyShare", "story $self", args, lateAnswer = {
                withTimeoutOrNull(60_000) {
                    snapshotFlow { live.feeds.info(SENT).value }.first { it?.optString("ask") == ask }?.opt("ok") as? Boolean
                }
            })
            when (result) {
                Outcome.DONE -> true
                Outcome.FAILED -> false
                else -> null
            }
        }
        if (sent == null && pressed.isNotEmpty()) return unsure()
        redeem()
        if (sent == true) finish("") else throw Stop("Couldn’t share the story")
    }

    /** The note of it goes only once the reader has seen the warning. Until then the next start repeats the warning, never the press. */
    private suspend fun unsure() {
        val note = pressed
        pressed = ""
        stage = Stage.UNSURE
        val seen = app.fronted
        app.outbox.ended(this)
        if (seen) live.actions.redeem(listOf(note))
    }

    /** How the press ended is known, so nothing has to be said about it after a restart. */
    private suspend fun redeem() { if (pressed.isNotEmpty()) live.actions.redeem(listOf(pressed)); pressed = "" }

    private suspend fun finish(code: String) {
        // Only a confirmed result can retire the exact revisions used here.
        for (folder in listOfNotNull(backup, draft.saved).distinct()) live.drafts.remove(folder)
        progress = 1f
        stage = Stage.DONE
        if (draft.at == null) live.account.self?.let {
            val mine = Site.profile(it.handle)
            live.web.outdate(mine)
            // It may have been shared from there, and nothing else would load that page again while it is shown.
            if (live.web.wants.value.path == mine.path) live.actions.scope.launch { live.actions.refresh(live.feeds.follow(mine.list), mine) }
        }
        app.outbox.ended(this, code)
    }

    private companion object { const val SENT = "story sent" }
}

/** Starts the name of a post that waits for its time, wherever it may not have arrived. */
const val PLANNED = "planned"

/** Says that a post may or may not have arrived, and leads to where the reader can see it. */
fun App.doubt(name: String, whence: String) {
    val later = name.startsWith(PLANNED)
    tell("Instagram didn’t confirm your ${name.replaceFirst(PLANNED, "scheduled")}$whence. Look at your ${if (later) "scheduled posts" else "profile"} before you share it again.", if (later) "View" else "View profile") { if (later) planned() else choose(Tab.ME) }
}

/** The one post that is being made or sent. */
@Stable
class Outbox(private val app: App) {
    var current by mutableStateOf<Parcel?>(null)
        private set

    fun begin(live: Live, draft: Draft): Parcel = Parcel(app, live, draft).also { current?.cancel(); current = it; it.start() }

    /** Gives up what is not shared yet. */
    fun drop() { current?.takeIf { !it.busy }?.let { it.cancel(); current = null } }

    /** Opens the editor again with everything that was chosen and written. */
    fun reopen() { val draft = current?.draft ?: return; discard(); app.edit(draft) }

    fun discard() {
        current?.discardCopy()
        clear()
    }

    /** Stops one that nothing was pressed for yet, and keeps it as a draft. */
    fun keep() {
        val now = current?.takeIf { it.loose } ?: return app.tell("It is with Instagram already")
        val live = app.live ?: return
        now.cancel()
        current = null
        live.actions.scope.launch {
            if (live.drafts.save(now.draft, submitting = false) == null) return@launch app.tell("Couldn’t save the draft. The recovery copy is in Drafts.")
            now.discardCopy()
            app.tell("Draft saved", glyph = Icons.Check)
        }
    }

    fun clear() { current?.cancel(); current = null }

    fun ended(which: Parcel, code: String = "") {
        if (current !== which) return
        // One that failed stays in sight until the reader decides about it.
        if (which.stage == Stage.FAILED) return
        current = null
        val draft = which.draft
        val name = draft.name
        when (which.stage) {
            Stage.DONE -> if (draft.at != null) app.tell("Scheduled for ${app.moment(draft.at!!)}", "View", Icons.Clock) { app.planned() }
                else if (draft.make == Make.STORY) app.tell("Shared to your story", "View", Icons.Check) { app.live?.account?.self?.let { app.stories(Author(it.id, it.handle, it.name, it.avatar, false, false, 0, "", null)) } }
                else if (code.isEmpty()) app.tell("${name.replaceFirstChar(Char::uppercase)} shared", glyph = Icons.Check)
                else app.tell("${name.replaceFirstChar(Char::uppercase)} shared", "View", Icons.Check) { app.open(PostScreen(code, null)) }
            else -> app.doubt(if (draft.at == null) name else "$PLANNED $name", "")
        }
    }
}
