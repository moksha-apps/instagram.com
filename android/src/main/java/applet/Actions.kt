package applet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.contracts.FailureCode
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import org.json.JSONObject

object Json : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/** [CHANGED] is a wish the reader took back before Instagram answered. */
enum class Outcome { DONE, FAILED, UNSURE, CHANGED }

/**
 * Everything that makes the website do something.
 *
 * A toggle such as Like shows at once, then runs in the background. The website is asked first what the button says,
 * so a post that is already as wanted, or is not on the page, never becomes a write. A write whose answer was lost is
 * never sent again: the reader is told and can check on Instagram.
 *
 * Each part of the applet adds its own actions as extensions in its own file, over [write], [submit], [view] and [revision].
 * [submit] and [view] act on the page the website shows now, so call them inside [WebPage.at].
 */
class Actions(val session: Session, private val account: Account, val web: WebPage, val desk: Desk, val feeds: Feeds,
              private val journal: Journal, private val base: CoroutineScope, val tell: (String, String?, () -> Unit) -> Unit,
              private val check: (Post) -> Unit) {
    /** Whose work a coroutine is. It is set at the gesture and never read again. */
    private class Bearer(val id: String) : AbstractCoroutineContextElement(Bearer) { companion object Key : CoroutineContext.Key<Bearer> }
    private var works: CoroutineScope? = null

    /**
     * Where a gesture's work runs. It carries the person who made the gesture and ends with [stop], so work that waits
     * its turn, such as the next of several people to send to, can never go on as somebody else.
     */
    val scope: CoroutineScope get() {
        val id = account.self?.id.orEmpty()
        works?.let { if (it.coroutineContext[Bearer]?.id == id && it.isActive) return it; it.cancel() }
        return CoroutineScope(base.coroutineContext + SupervisorJob(base.coroutineContext[Job]) + Bearer(id)).also { works = it }
    }

    /** The person this work was started for, or null when somebody else is signed in now. */
    private suspend fun owner(): String? {
        val context = currentCoroutineContext()
        context.ensureActive()
        val now = account.self?.id ?: return null
        val asked = context[Bearer] ?: return now
        return now.takeIf { it == asked.id }
    }

    private class Wish(var on: Boolean, var job: Job?) { val done = mutableListOf<Pair<Boolean, (Outcome) -> Unit>>() }
    private val wishes = HashMap<String, Wish>()

    fun like(post: Post, from: Place) {
        val mark = feeds.mark(post)
        toggle(post, "setLiked", "like", !mark.liked, from, "like") { on ->
            if (mark.liked != on) { mark.liked = on; mark.likes = (mark.likes + if (on) 1 else -1).coerceAtLeast(0) }
            if (on) mark.burst++
        }
    }

    fun repost(post: Post, from: Place) {
        val mark = feeds.mark(post)
        toggle(post, "setReposted", "repost", !mark.reposted, from, "repost") { on ->
            if (mark.reposted != on) { mark.reposted = on; mark.reposts = (mark.reposts + if (on) 1 else -1).coerceAtLeast(0) }
        }
    }

    /** Whether Instagram has this post saved now, read from its own button. Null when that could not be read. */
    suspend fun saved(post: Post, from: Place): Boolean? = shown(post, "save", from)?.also { feeds.mark(post).saved = it }

    /** Where the post's buttons are, the nearest first. The second page is never used for them. */
    private fun places(post: Post, from: Place) = listOf(from, Site.post(post.code)).distinct().filter { !it.desk }

    /** What Instagram's own button says now, without pressing it. */
    private suspend fun shown(post: Post, button: String, from: Place): Boolean? {
        for (place in places(post, from)) {
            val state = web.at(place) { find(button, post.code) } ?: 0
            if (state > 0) return state == 2
        }
        return null
    }

    /** [done] runs with the result once Instagram has answered. */
    fun save(post: Post, on: Boolean, from: Place, done: (Outcome) -> Unit) {
        val mark = feeds.mark(post)
        toggle(post, "setSaved", "save", on, from, if (on) "save" else "remove", done) { now ->
            mark.saved = now
            mark.decided = true
        }
    }

    private fun toggle(post: Post, command: String, button: String, on: Boolean, from: Place, word: String, done: (Outcome) -> Unit = {}, show: (Boolean) -> Unit) {
        val mark = feeds.mark(post)
        wish("$command ${post.id}", on, { mark.busy = if (it) mark.busy + command else mark.busy - command }, show, { press(post, command, button, it, from) }, done) { result, held ->
            if (result == Outcome.FAILED) { show(held); tell("Couldn’t $word this post", null) {} }
            else { shown(post, button, from)?.let(show); tell("Not confirmed by Instagram", "Check on Instagram") { check(post) } }
        }
    }

    /**
     * Shows [on] at once and then brings the website to it with [press]. [busy] is told while an answer is awaited.
     * When it did not work out, [failed] gets the result and the last state Instagram confirmed.
     */
    fun wish(key: String, on: Boolean, busy: (Boolean) -> Unit, show: (Boolean) -> Unit, press: suspend (Boolean) -> Outcome,
             done: (Outcome) -> Unit = {}, failed: suspend (Outcome, Boolean) -> Unit) {
        show(on)
        // A second tap while the first is on its way changes what is wanted. Taps back and forth cancel out.
        wishes[key]?.let { it.on = on; it.done += on to done; return }
        val wish = Wish(on, null)
        wish.done += on to done
        wishes[key] = wish
        busy(true)
        wish.job = scope.launch {
            var held = !on
            var result = Outcome.DONE
            try {
                while (wish.on != held) {
                    val next = wish.on
                    result = press(next)
                    if (result != Outcome.DONE) break
                    held = next
                }
            } finally {
                wishes.remove(key)
                busy(false)
            }
            if (result == Outcome.FAILED || result == Outcome.UNSURE) failed(result, held)
            for ((wanted, answer) in wish.done) answer(if (wanted == wish.on) result else Outcome.CHANGED)
        }
    }

    private suspend fun press(post: Post, command: String, button: String, on: Boolean, from: Place): Outcome {
        for (place in places(post, from)) {
            val result = web.at(place) {
                val state = find(button, post.code)
                when (state) {
                    0 -> null
                    if (on) 2 else 1 -> Outcome.DONE
                    else -> submit(command, "$button ${post.code}", JSONObject().put("id", post.id).put("code", post.code).put("on", on))
                }
            }
            if (result != null) return result
        }
        return Outcome.FAILED
    }

    /** 0 when the post is not on the page, 1 when its button is off, 2 when it is on. A page just opened draws it a moment later. */
    suspend fun find(button: String, code: String): Int {
        repeat(if (code in web.path) 30 else 2) {
            val state = revision("look", "$button $code").toIntOrNull() ?: 0
            if (state > 0) return state
            delay(120)
        }
        return 0
    }

    /** One write that is not a button of a post, with the website brought to [place] first. */
    suspend fun write(command: String, target: String, args: JSONObject, place: Place): Outcome =
        web.at(place) { submit(command, target, args) } ?: Outcome.FAILED

    /** Writes and publications begun since the applet started. What is left of others is from before. */
    private val begun = mutableSetOf<String>()

    /** Notes that a [name] is about to be made public. Null when that cannot be stored, and then nothing may be pressed. */
    suspend fun pledge(name: String): String? {
        val owner = owner() ?: return null
        val id = UUID.randomUUID().toString().also { begun += it }
        return id.takeIf { journal.pledge(owner, id, name) }
    }

    /** Instagram has said how it ended, or the reader was told that it did not. */
    suspend fun redeem(ids: Collection<String>) { journal.redeem(owner() ?: return, ids) }

    /** What was being made public when the applet was closed, and never got an answer. */
    suspend fun pledges(): Map<String, String> = owner()?.let { journal.pledges(it) }.orEmpty().filterKeys { it !in begun }

    /** Sends one write once. Its identity is stored first, so a restart can still learn how it ended. */
    suspend fun submit(command: String, target: String, args: JSONObject, context: String = PRIMARY): Outcome {
        val owner = owner() ?: return Outcome.FAILED
        val before = baseline(command, target, context).ifEmpty { return Outcome.FAILED }
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        begun += identity.submissionId
        if (!journal.open(owner, identity)) return Outcome.FAILED
        if (owner() != owner) { withContext(NonCancellable) { journal.close(owner, identity) }; return Outcome.FAILED }
        args.put("owner", owner)
        val status = send(identity, args) ?: if (cleared(owner, identity)) send(identity, args) ?: "cancelled" else "cancelled"
        val outcome = when (status) {
            "confirmed" -> Outcome.DONE
            "cancelled", "rejected" -> Outcome.FAILED
            else -> Outcome.UNSURE
        }
        if (reviewed(identity)) journal.close(owner, identity)
        return outcome
    }

    /** How [identity] ended. Null when an older write for its target, never cleared, held it back: then nothing was sent. */
    private suspend fun send(identity: Submission, args: JSONObject): String? =
        try { session.perform(identity, args, Json).await().status }
        catch (failure: ClientFailure) { if (failure.code == FailureCode.conflict) null else "uncertain" }

    /** Clears what is left of older writes for the target of [next], such as one the applet was closed in the middle of. */
    private suspend fun cleared(owner: String, next: Submission): Boolean {
        val old = journal.left(owner).filter { it.context == next.context && it.command == next.command && it.target == next.target && it.submissionId != next.submissionId }
        for (identity in old) if (reviewed(identity)) journal.close(owner, identity)
        return old.isNotEmpty()
    }

    /** Clears a finished write, which would otherwise hold back the next one for its target. While Instagram moves its page, the account has to be proven again first. */
    private suspend fun reviewed(identity: Submission): Boolean {
        repeat(10) {
            // One that was refused before it began left nothing to clear.
            if (runCatching { session.markReviewed(identity) }.isSuccess || runCatching { session.lookup(identity) }.let { it.isSuccess && it.getOrNull() == null }) return true
            delay(100)
        }
        return false
    }

    /** Runs one [view], and gives it up when nobody waits for it any more. Null as in [send]. */
    private suspend fun read(identity: Submission, args: JSONObject): String? {
        val action = session.perform(identity, args, Json)
        return try { action.await().status }
        catch (failure: ClientFailure) { if (failure.code == FailureCode.conflict) null else "uncertain" }
        catch (left: CancellationException) { withContext(NonCancellable) { withTimeoutOrNull(1_000) { runCatching { action.cancel(); action.await() } } }; throw left }
    }

    /** Moves the website without changing anything there, so a lost answer needs no care. */
    suspend fun view(command: String, target: String, args: JSONObject, context: String = PRIMARY): Boolean {
        val owner = owner() ?: return false
        val before = revision(command, target, context).ifEmpty { return false }
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        begun += identity.submissionId
        if (!journal.open(owner, identity, quiet = true)) return false
        args.put("owner", owner)
        var status: String? = null
        try { status = read(identity, args) ?: if (cleared(owner, identity)) read(identity, args) else null }
        finally {
            // Moksha keeps every result until it is cleared, and takes no more commands when too many are left.
            val clearing = base.launch { if (reviewed(identity)) journal.close(owner, identity) }
            if (status != "confirmed") withContext(NonCancellable) { clearing.join() }
        }
        return status == "confirmed"
    }

    /** [revision], asked again while the page is busy or proving its account. Nothing was sent yet, so this repeats nothing. */
    private suspend fun baseline(command: String, target: String, context: String): String {
        repeat(3) {
            revision(command, target, context).ifEmpty { null }?.let { return it }
            delay(500)
        }
        return ""
    }

    /** The evidence for [target] now: a write's last answer, or what an area's `views` says. Empty when unknown. */
    suspend fun revision(command: String, target: String, context: String = PRIMARY): String =
        try { session.actionRevision(context, command, target) } catch (_: ClientFailure) { "" }

    /** Asks the website for the next part of a list. A chat grows at its other end, with a [command] of its own. */
    fun more(listing: Listing, place: Place, command: String = "loadMore", args: () -> JSONObject = { JSONObject() }) {
        if (listing.loading || !listing.more) return
        listing.loading = true
        listing.problem = ""
        scope.launch {
            val held = listing.held
            try {
                // A page that has only just arrived may miss the first scroll, so a silent miss is tried once more.
                for (last in listOf(false, true)) {
                    val asked = args().put("list", listing.key)
                    val moved = (if (place.desk) desk.use(place, keep = true) { view("deskMore", "more ${listing.key}", asked, DESK) }
                        else web.here(place) { view(command, "more ${listing.key}", asked) }) == true
                    // The rows follow their count by a moment.
                    withTimeoutOrNull(1_500) { while (listing.held == held && listing.more && listing.problem.isEmpty()) delay(30) }
                    if (listing.held != held || !listing.more || listing.problem.isNotEmpty()) break
                    if (!place.desk && web.wants.value.path != place.path) break
                    if (last) listing.problem = if (moved) "stopped" else "failed"
                }
            } finally { listing.loading = false }
        }
    }

    /** Loads the website's page for [place] again. */
    suspend fun again(place: Place): Boolean = if (place.desk) desk.use(place, keep = true, anew = true) { true } == true else web.again(place)

    /** Reads a list again from the top. Returns when the new rows are in, or it has failed. */
    suspend fun refresh(listing: Listing, place: Place): Boolean {
        listing.asked = true
        val done = again(place)
        if (done) withTimeoutOrNull(10_000) { while (listing.asked) delay(30) }
        val came = !listing.asked
        listing.asked = false
        if (!came) tell("Couldn’t refresh", null) {}
        return came
    }

    /** After a restart: writes that never got an answer here are looked up once, and only an unknown one is mentioned. */
    fun recover() {
        val owner = account.self?.id ?: return
        scope.launch {
            var unknown = 0
            for (identity in journal.left(owner)) {
                if (identity.submissionId in begun) continue
                // The desktop page is closed now, so nobody can say how something sent from it ended.
                val status = if (identity.context == DESK) "uncertain".takeIf { identity.command in SENDS } else try { session.lookup(identity)?.status } catch (_: ClientFailure) { continue }
                if (status == "uncertain" && journal.mention(owner, identity)) unknown++
                // On the desktop page it can only be cleared while that is open. The next write there does it.
                if (identity.context != DESK && reviewed(identity)) journal.close(owner, identity)
            }
            if (unknown > 0) tell("Your last action was not confirmed by Instagram", null) {}
        }
    }

    private companion object { val SENDS = setOf("deskFileSend", "deskTile", "postDone") }

    /** Somebody else, or nobody, is signed in. Nothing that was started may go on. */
    fun stop() {
        works?.cancel()
        works = null
        wishes.clear()
    }
}
