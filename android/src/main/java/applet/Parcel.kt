package applet

import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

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
    private var job: Job? = null
    private val export = Export(app.context)
    /** Instagram offers to write down what is said in this reel. */
    val speech get() = live.desk.upload.value.optBoolean("speech")
    val busy get() = asked && (stage == Stage.PREPARING || stage == Stage.READY || stage == Stage.SHARING)

    /** Finished files, kept so that another try does not make them again. */
    private var room: File? = null
    private var made: List<File>? = null

    /** Also starts over after a failure. */
    fun start() {
        problem = ""
        progress = 0f
        stage = Stage.PREPARING
        job = live.actions.scope.launch {
            try {
                val room = room ?: export.room().also { room = it }
                if (draft.make == Make.STORY) story(room) else post(room)
            } catch (gone: CancellationException) { throw gone }
            catch (stop: Stop) { fail(stop.message.orEmpty()) }
            catch (_: Exception) { fail("Couldn’t prepare the files") }
            catch (_: OutOfMemoryError) { fail("There was not enough memory for these files") }
            finally { if (stage != Stage.FAILED) tidy() }
        }
    }

    fun share() { asked = true; word.complete(Unit) }

    fun cancel() { job?.cancel(); tidy() }

    private fun tidy() { room?.deleteRecursively(); room = null; made = null }

    private class Stop(message: String) : Exception(message)

    private fun fail(why: String) { problem = why; stage = Stage.FAILED; if (asked) app.outbox.ended(this) }

    private suspend fun files(room: File): List<File> {
        made?.let { return it }
        val items = draft.items.toList()
        val ratio = draft.ratio
        val rate = Export.rate(items)
        return items.mapIndexed { index, item ->
            val name = if (items.size == 1) if (item.film) "the video" else "the photo" else "number ${index + 1}"
            try {
                (if (item.film) export.film(item, ratio, rate, room) { progress = (index + it) / items.size }
                else export.photo(item, ratio, draft.back, if (draft.make == Make.STORY) Export.STORY else Export.POST, room)).also { progress = (index + 1f) / items.size }
            } catch (gone: CancellationException) { throw gone } catch (_: Exception) { throw Stop("Couldn’t prepare $name") }
        }.also { made = it }
    }

    private suspend fun post(room: File) = coroutineScope {
        val making = async { files(room) }
        live.desk.use {
            val made = making.await()
            if (!(open(made, room) || live.desk.fresh() && open(made, room))) throw Stop("Instagram didn’t take the files")
            stage = Stage.READY
            word.await()
            turn.withLock { details(); send() }
        } ?: throw Stop("Couldn’t open Instagram’s composer")
    }

    /**
     * One step in the composer. Nothing is public before the last one, so a step that did not get through is tried again,
     * except where [once] says that a second time could do it twice.
     * On a slow phone the page may get to [place] only after the step's own time is over, and that counts too.
     */
    private suspend fun step(command: String, args: JSONObject = JSONObject(), place: String = "", once: Boolean = false): Boolean {
        repeat(3) {
            if (!live.desk.prove(40_000)) return false
            when (live.actions.submit(command, "desk", JSONObject(args.toString()), DESK)) {
                Outcome.DONE -> return true
                Outcome.FAILED -> delay(400)
                else -> if (place.isNotEmpty() && withTimeoutOrNull(10_000) { live.desk.upload.first { it.optString("at") == place } } != null) return true else if (once) return false
            }
        }
        return false
    }

    private suspend fun lend(files: List<File>) = live.session.offerFiles(DESK, files).map { it.handle }

    private suspend fun open(files: List<File>, room: File): Boolean {
        if (!step("deskOpen", place = "open")) return false
        if (!step("deskAttach", JSONObject().put("files", JSONArray(lend(files))), "crop") || !step("deskCrop", place = "edit")) return false
        val film = draft.items.singleOrNull()?.takeIf { it.film && it.cover >= 0 }
        if (film != null && !step("deskCover", JSONObject().put("file", lend(listOf(export.cover(film, draft.ratio, room))).single()))) return false
        return step("deskNext", place = "last")
    }

    /** Places near [words], from Instagram. Null when it did not answer. */
    suspend fun places(words: String): List<Venue>? = turn.withLock {
        if (snapshotFlow { stage }.first { it != Stage.PREPARING } != Stage.READY || !step("deskPlaces", JSONObject().put("query", words))) return null
        val found = live.desk.upload.value.takeIf { it.optString("query") == words } ?: withTimeoutOrNull(3_000) { live.desk.upload.first { it.optString("query") == words } } ?: return null
        found.optJSONArray("places").items { Venue(it.optString("id"), it.optString("name"), it.optString("note"), words) }.distinctBy { it.id }
    }

    /** Everything the reader wrote goes in now. When one part cannot be set, nothing is shared without it. */
    private suspend fun details() {
        stage = Stage.SHARING
        progress = 0f
        val reel = draft.reel
        val spot = draft.place
        if (spot != null) {
            if (!step("deskPlaces", JSONObject().put("query", spot.words)) || !step("deskPlace", JSONObject().put("name", spot.name).put("note", spot.note))) throw Stop("Couldn’t add the location")
        }
        for (who in draft.mates) if (!step("deskInvite", JSONObject().put("handle", who.handle))) throw Stop("Couldn’t invite ${who.handle}")
        if (draft.mates.isNotEmpty() && !step("deskInvited")) throw Stop("Couldn’t invite the others")
        var shown = 0
        draft.items.forEachIndexed { index, item ->
            for (one in item.people) {
                if (!step("deskTag", JSONObject().put("turns", index - shown).put("x", one.x.toDouble()).put("y", one.y.toDouble()).put("handle", one.who.handle), once = true)) throw Stop("Couldn’t tag ${one.who.handle}")
                shown = index
            }
        }
        val told = draft.items.map { it.alt.text.trim().toString().take(1_000) }
        if (told.any { it.isNotEmpty() } && !step("deskAlt", JSONObject().put("texts", JSONArray(told)))) throw Stop("Couldn’t add the descriptions")
        suspend fun turnOn(part: String, vararg names: Pair<Boolean, String>) {
            val on = names.filter { it.first }.map { it.second }
            if (on.isNotEmpty() && !step("deskSwitches", JSONObject().put("part", part).put("names", JSONArray(on)))) throw Stop("Couldn’t set every choice")
        }
        turnOn("", draft.ai to "Add AI label")
        turnOn("Advanced settings", draft.quiet to "Hide like and view counts on this post", draft.closed to "Turn off commenting")
        if (reel && speech) turnOn("Accessibility", draft.captions to "Auto-generated captions")
        val words = draft.words.text.trim().toString()
        if (words.isNotEmpty() && !step("deskCaption", JSONObject().put("text", words))) throw Stop("Couldn’t write the caption")
    }

    private suspend fun send() {
        if (!live.desk.prove()) throw Stop("Couldn’t reach your account")
        if (live.actions.submit("deskShare", "desk", JSONObject(), DESK) == Outcome.FAILED) throw Stop("Couldn’t share the post")
        val total = draft.items.sumOf { if (it.film) 2 else 1 }.toFloat()
        val watch = live.actions.scope.launch { live.desk.upload.map { it.optInt("sent") }.distinctUntilChanged().collect { progress = (it / total).coerceIn(0f, .95f) } }
        val wait = if (draft.items.any { it.film }) 600_000L else 180_000L
        val end = try { withTimeoutOrNull(wait) { live.desk.upload.first { it.optString("stage") in setOf("done", "failed") } } } finally { watch.cancel() }
        when (end?.optString("stage")) {
            "done" -> finish(end.optString("code"))
            "failed" -> throw Stop("Instagram refused the post")
            else -> { stage = Stage.UNSURE; app.outbox.ended(this) }
        }
    }

    private suspend fun story(room: File) {
        val file = files(room).single()
        stage = Stage.READY
        word.await()
        stage = Stage.SHARING
        val sent = live.web.compose {
            live.feeds.drop(SENT)
            val self = live.account.self?.id
            val since = System.currentTimeMillis()
            val lent = live.session.offerFiles(PRIMARY, listOf(file)).single().handle
            // Instagram moves to an address of its own here, so this step never hears how it ended. The next one finds out.
            if (live.actions.submit("storyAttach", "story $self", JSONObject().put("files", JSONArray(listOf(lent)))) == Outcome.FAILED || !live.account.prove()) return@compose false
            if (live.actions.submit("storyShare", "story $self", JSONObject().put("ai", draft.ai)) == Outcome.FAILED) return@compose false
            withTimeoutOrNull(60_000) { snapshotFlow { live.feeds.info(SENT).value }.first { it != null && it.optLong("at") >= since } }?.optBoolean("ok")
                ?: run { stage = Stage.UNSURE; null }
        }
        when {
            sent == true -> finish("")
            stage == Stage.UNSURE -> app.outbox.ended(this)
            else -> throw Stop("Couldn’t share the story")
        }
    }

    private fun finish(code: String) {
        progress = 1f
        stage = Stage.DONE
        live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
        app.outbox.ended(this, code)
    }

    private companion object { const val SENT = "story sent" }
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
    fun reopen() { val draft = current?.draft ?: return; clear(); app.open(EditScreen(app, draft)) }

    fun clear() { current?.cancel(); current = null }

    fun ended(which: Parcel, code: String = "") {
        if (current !== which) return
        // One that failed stays in sight until the reader decides about it.
        if (which.stage == Stage.FAILED) return
        current = null
        val draft = which.draft
        val name = draft.name
        when (which.stage) {
            Stage.DONE -> if (code.isEmpty()) app.tell("Your $name is shared", glyph = Icons.Check) else app.tell("Your $name is shared", "View", Icons.Check) { app.open(PostScreen(code, null)) }
            else -> app.tell("Instagram didn’t confirm your $name. Look at your profile before you share it again.", "View profile") { app.choose(Tab.ME) }
        }
    }
}
