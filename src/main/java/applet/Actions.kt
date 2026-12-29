package applet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.contracts.FailureCode
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.os.SystemClock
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
class Actions(val session: Session, private val account: Account, private val net: Net, val web: WebPage, val desk: Desk, val feeds: Feeds,
              private val journal: Journal, private val base: CoroutineScope, val tell: (String, String?, () -> Unit) -> Unit,
              private val check: (Post) -> Unit, private val finish: (Effect, Place) -> Unit) {
    /** Whose work a coroutine is. It is set at the gesture and never read again. */
    private class Bearer(val id: String) : AbstractCoroutineContextElement(Bearer) { companion object Key : CoroutineContext.Key<Bearer> }
    private var works: CoroutineScope? = null
    /** Chats that something is being done to from the inbox. */
    val talks = mutableStateMapOf<String, Alter>()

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

    /**
     * Waits until the person is proven again after the applet was away, as for a file picker, and says whether it is still
     * the one this work was started for. What was chosen before may go on only then.
     */
    suspend fun same(): Boolean {
        snapshotFlow { account.phase == Phase.READY && !account.covered }.first { it }
        return owner() != null
    }

    private class Wish(var on: Boolean, var job: Job?) { val done = mutableListOf<Pair<Boolean, (Outcome) -> Unit>>() }
    private val wishes = HashMap<String, Wish>()

    fun like(post: Post, from: Place) {
        if (!Effect.LIKE.on) return finish(Effect.LIKE, Site.post(post.code))
        val mark = feeds.mark(post)
        toggle(post, "setLiked", "like", !mark.liked, from, if (mark.liked) "unlike" else "like") { on ->
            if (mark.liked != on) { mark.liked = on; mark.likes = (mark.likes + if (on) 1 else -1).coerceAtLeast(0) }
            if (on) mark.burst++
        }
    }

    fun repost(post: Post, from: Place, done: (Outcome) -> Unit = {}) {
        if (!Effect.REPOST.on) return finish(Effect.REPOST, Site.post(post.code))
        val mark = feeds.mark(post)
        toggle(post, "setReposted", "repost", !mark.reposted, from, "repost", done) { on ->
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
        if (!Effect.SAVE.on) return finish(Effect.SAVE, Site.post(post.code))
        val mark = feeds.mark(post)
        toggle(post, "setSaved", "save", on, from, if (on) "save" else "remove", done) { now ->
            mark.saved = now
            mark.decided = true
        }
    }

    private fun toggle(post: Post, command: String, button: String, on: Boolean, from: Place, word: String, done: (Outcome) -> Unit = {}, show: (Boolean) -> Unit) {
        val mark = feeds.mark(post)
        wish("$command ${post.id}", on, { mark.busy = if (it) mark.busy + command else mark.busy - command; mark.recent.set(listOf(command), it) }, show, { press(post, command, button, it, from) }, done) { result, held ->
            mark.recent.drop(listOf(command))
            // Nothing was sent, so the same wish may be made again. It is dropped when the reader has changed the post since.
            if (result == Outcome.FAILED) { show(held); tell("Couldn’t $word that post", AGAIN) { if (command !in mark.busy) toggle(post, command, button, !held, from, word, done, show) } }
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

    /** Waits until every change of this [kind] has its last answer. */
    suspend fun settled(kind: String) {
        while (true) (wishes.entries.firstOrNull { it.key.startsWith("$kind ") } ?: return).value.job?.join() ?: yield()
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
        repeat(if (code in web.path) 60 else 2) {
            val state = revision("look", "$button $code").toIntOrNull() ?: 0
            if (state > 0) return state
            delay(120)
        }
        return 0
    }

    /** One write that is not a button of a post, with the website brought to [place] first. */
    suspend fun write(command: String, target: String, args: JSONObject, place: Place, refused: () -> Unit = {}): Outcome =
        web.at(place) { submit(command, target, args, refused = refused) } ?: Outcome.FAILED

    /** What the website is doing for the applet right now. Anything else in the journal is left over. */
    private val running = mutableSetOf<String>()
    val busy get() = running.isNotEmpty() || wishes.isNotEmpty() || talks.isNotEmpty() || account.pressing > 0
    /** Leftovers are looked at by one piece of work at a time, so the reader hears of each once. */
    private val tidying = Mutex()
    private val reviews = Mutex()
    private val unresolved = mutableStateListOf<Attempt>()
    /** The first change that Instagram never confirmed. The journal keeps each of them, so a restart brings them back. */
    val pending get() = unresolved.firstOrNull()

    /** Some notes about earlier changes can't be read. They are kept, and the others are still looked at. */
    var damaged by mutableStateOf(false)
        private set
    /** The notes about earlier changes could not be opened, or what became of one could not be asked. There may be some. */
    var unavailable by mutableStateOf(false)
        private set
    private var seen = false
    /** Hides that warning until the applet starts again. */
    fun warned() { seen = true; damaged = false }
    private fun unreadable(found: Boolean) { if (found && !seen) damaged = true }

    /** Looks at the notes once more. */
    fun retidy() {
        unavailable = false
        scope.launch {
            val owner = owner() ?: return@launch
            recall(owner)
            if (desk.proof.value != 0L) tidy(owner, DESK)
        }
    }

    private fun doubt(one: Attempt) { if (unresolved.none { it.id == one.id }) unresolved += one }

    /**
     * The reader wants no more reminders of [one]. That is not an answer: it stays in the journal as not confirmed, and the
     * same change is still not sent from here. The item's own page on Instagram stays open to them.
     */
    fun dismiss(one: Attempt) {
        scope.launch {
            val owner = owner() ?: return@launch
            tidying.withLock {
                if (one !in unresolved || !proven(owner, PRIMARY)) return@withLock
                // Another note that reads the same can be about something else, so only this one goes.
                if (!journal.hide(owner, one.id, one.identity == null)) return@withLock tell("Couldn’t hide this. Try again.", null) {}
                unresolved.remove(one)
            }
        }
    }

    init { desk.opened = { owner()?.let { tidy(it, DESK) } } }

    /**
     * Sends one write once, and only one of an [Effect] that is on. Its identity is stored first, so a restart can still learn how it ended. [Outcome.UNSURE] also
     * comes back, with nothing sent, when an older write for the same target ended unknown and the reader has not heard of it.
     * After [Outcome.FAILED] nothing was sent either, and [refused] also stops retries for cancelled or rejected commands.
     */
    suspend fun submit(
        command: String, target: String, args: JSONObject, context: String = PRIMARY, patience: Long = 0,
        lateAnswer: (suspend () -> Boolean?)? = null, queued: (() -> Boolean)? = null, refused: () -> Unit = {}
    ): Outcome {
        if (!allowed(command)) { refused(); return Outcome.FAILED }
        val paired = requiresOwnerPair(command, context, queued != null)
        // Desktop commands already run inside Desk.use. A mobile send can outlive
        // the share sheet or start on a story without a desktop page open.
        val acquire = paired && context == PRIMARY
        if (acquire) desk.hold()
        try {
            val proof = if (paired) {
                val phone = account.proof.value
                if (phone == 0L || owner() == null || account.covered || !net.on) return Outcome.FAILED
                if (acquire && withTimeoutOrNull(18_000) { desk.matchReader() } != true) return Outcome.FAILED
                OwnerProof(phone, desk.proof.value)
            } else null
            val end = SystemClock.elapsedRealtime() + patience
            while (true) {
                if (proof?.current(account.proof.value, desk.proof.value) == false) return Outcome.FAILED
                val outcome = attempt(command, target, args, context, proof, lateAnswer, queued, refused)
                // Only missing evidence before dispatch can be checked again.
                if (outcome != null || (if (context == PRIMARY) !web.filling else SystemClock.elapsedRealtime() > end)) return outcome ?: Outcome.FAILED
                delay(400)
            }
        } finally {
            if (acquire) desk.release()
        }
    }

    /** Null only before creating a submission, while the page is loading. */
    private suspend fun attempt(
        command: String, target: String, args: JSONObject, context: String, proof: OwnerProof?,
        lateAnswer: (suspend () -> Boolean?)?, queued: (() -> Boolean)?, refused: () -> Unit
    ): Outcome? {
        // Without a connection a press would only leave everyone guessing.
        if (!net.on) return Outcome.FAILED
        val owner = owner() ?: return Outcome.FAILED
        val before = baseline(command, target, context).ifEmpty { return null }
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        running += identity.submissionId
        try {
            if (!journal.open(owner, identity)) return Outcome.FAILED
            if (owner() != owner || !proven(owner, context) || proof?.current(account.proof.value, desk.proof.value) == false || queued?.invoke() == false) {
                withContext(NonCancellable) { journal.close(owner, identity) }
                return Outcome.FAILED
            }
            args.put("owner", owner)
            val status = cleanly(owner, identity) { answer(identity, args) }
            val outcome = when (status) {
                "confirmed" -> Outcome.DONE
                "cancelled", "rejected" -> { refused(); Outcome.FAILED }
                BLOCKED, FULL -> Outcome.FAILED
                else -> Outcome.UNSURE
            }
            // A slow upload can finish after the page command times out.
            // Keep this submission in flight until its own answer arrives.
            if (outcome == Outcome.UNSURE && lateAnswer != null && proof != null) {
                val accepted = lateAnswer()
                if (owner() == owner && proof.current(account.proof.value, desk.proof.value)) {
                    val late = try { session.lookup(identity)?.status } catch (_: ClientFailure) { null }
                    val result = lateOutcome(late, accepted)
                    if (result != Outcome.UNSURE && owner() == owner && proof.current(account.proof.value, desk.proof.value)) {
                        review(owner, identity, false)
                        return result
                    }
                }
            }
            if (outcome == Outcome.DONE) review(owner, identity, false)
            // Moksha never took it, so there is nothing to remember.
            else if (status == FULL) journal.close(owner, identity)
            else reconcile(owner, Journal.Left(identity, false, false))
            return outcome
        } finally { running -= identity.submissionId }
    }

    /** A conflict may be an earlier delivery. Check it without issuing the input again. */
    private suspend fun cleanly(owner: String, identity: Submission, send: suspend () -> String): String {
        val status = send()
        if (status == BLOCKED || status == FULL) {
            tidy(owner, identity.context)
            if (status == BLOCKED) return "uncertain"
        }
        return status
    }

    private suspend fun answer(identity: Submission, args: JSONObject): String =
        try { session.perform(identity, args, Json).await().status } catch (failure: ClientFailure) { ending(identity, failure) }

    /** What [failure] says about [identity]. Only one that Moksha never let begin is known to have sent nothing. */
    private suspend fun ending(identity: Submission, failure: ClientFailure): String = when {
        failure.code == FailureCode.conflict -> BLOCKED
        failure.code == FailureCode.serviceFailure && runCatching { session.lookup(identity) }.let { it.isSuccess && it.getOrNull() == null } -> FULL
        else -> "uncertain"
    }

    private fun proven(owner: String, context: String) =
        account.self?.id == owner && account.proof.value != 0L &&
            (context == PRIMARY || context == DESK && desk.proof.value != 0L)

    private suspend fun tidy(owner: String, context: String) = tidying.withLock {
        if (!proven(owner, context)) return@withLock
        val notes = journal.left(owner)
        // A look that ended after somebody else came says nothing about them.
        if (!proven(owner, context)) return@withLock
        unreadable(notes.broken)
        if (notes.unavailable) unavailable = true
        for (one in notes.found) {
            if (one.identity.context != context || one.identity.submissionId in running) continue
            reconcile(owner, one)
        }
    }

    private suspend fun reconcile(owner: String, one: Journal.Left) {
        val identity = one.identity
        if (!proven(owner, identity.context)) return
        if (one.reviewing) return finishReview(owner, identity, one.quiet)
        val status = try { session.lookup(identity)?.status } catch (_: ClientFailure) {
            if (one.old && !one.quiet && !one.hidden && proven(owner, identity.context)) unavailable = true
            return
        }
        if (!proven(owner, identity.context)) return
        // Without its receipt nobody knows how a change ended, and an earlier build took a press on Share for a post that is out.
        val step = when {
            one.quiet -> receiptStep(status, true)
            status == null || one.old && status == "confirmed" && identity.command in PUBLISHED -> ReceiptStep.ASK
            else -> receiptStep(status, false)
        }
        when (step) {
            ReceiptStep.REMOVE -> journal.close(owner, identity, one.quiet)
            ReceiptStep.WAIT -> Unit
            ReceiptStep.ASK -> if (!one.hidden) doubt(Attempt(identity.submissionId, identity.command, identity.target, identity))
            ReceiptStep.REVIEW -> review(owner, identity, one.quiet)
        }
    }

    private suspend fun review(owner: String, identity: Submission, quiet: Boolean) {
        if (proven(owner, identity.context) && journal.review(owner, identity, quiet)) {
            finishReview(owner, identity, quiet)
        }
    }

    private suspend fun finishReview(owner: String, identity: Submission, quiet: Boolean) {
        reviews.withLock {
            if (!proven(owner, identity.context)) return
            try { session.markReviewed(identity) } catch (_: ClientFailure) { return }
            journal.close(owner, identity, quiet)
        }
    }

    /** Runs one [view], and gives it up when nobody waits for it any more. */
    private suspend fun read(identity: Submission, args: JSONObject): String {
        val action = try { session.perform(identity, args, Json) } catch (failure: ClientFailure) { return ending(identity, failure) }
        return try { action.await().status }
        catch (failure: ClientFailure) { ending(identity, failure) }
        catch (left: CancellationException) { withContext(NonCancellable) { withTimeoutOrNull(1_000) { runCatching { action.cancel(); action.await() } } }; throw left }
    }

    /** Moves the website without changing anything there, so a lost answer needs no care. */
    suspend fun view(command: String, target: String, args: JSONObject, context: String = PRIMARY): Boolean {
        if (!readable(command)) return false
        val owner = owner() ?: return false
        val before = revision(command, target, context).ifEmpty { return false }
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        running += identity.submissionId
        if (!journal.open(owner, identity, quiet = true)) { running -= identity.submissionId; return false }
        args.put("owner", owner)
        var status = "cancelled"
        try {
            if (owner() != owner || !proven(owner, context)) return false
            status = cleanly(owner, identity) { read(identity, args) }
        }
        finally {
            // Moksha keeps every result until it is cleared, and takes no more commands when too many are left.
            val clearing = base.launch { try { reconcile(owner, Journal.Left(identity, false, true)) } finally { running -= identity.submissionId } }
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
        if (!net.on) { listing.problem = "failed"; return }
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
                    if (!place.desk) web.doubt()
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

    /** What [listing] shows is out of date. It is read again at once if the reader is looking at it, and otherwise when they next do. */
    suspend fun renew(listing: Listing, place: Place) {
        listing.asked = true
        web.outdate(place)
        web.renew(place)
    }

    /** Watch every new proof, including one restored after a browser interruption. */
    suspend fun recover() {
        val owner = owner() ?: return
        account.proof.filter { it != 0L }.collect { recall(owner) }
    }

    private suspend fun recall(owner: String) {
        unavailable = false
        tidy(owner, PRIMARY)
        val pledges = journal.pledges(owner)
        if (!proven(owner, PRIMARY)) return
        unreadable(pledges.broken)
        if (pledges.unavailable) unavailable = true
        pledges.found.forEach { (id, word) -> doubt(Attempt(id, Attempt.PUBLICATION, word, null)) }
    }

    private companion object {
        /** An older command for the same target is in the way, and nothing was sent. */
        const val BLOCKED = "blocked"
        /** Moksha keeps no more results until some are cleared, and nothing was sent. */
        const val FULL = "full"
        /** What an earlier build made public by pressing a button that named nothing. */
        val PUBLISHED = setOf("storyShare", "deskShare", "storyAttach", "share", "replyStory", "sendMedia", "deskFileSend", "deskTile")
    }

    /** Somebody else, or nobody, is signed in. Nothing that was started may go on. */
    fun stop() {
        works?.cancel()
        works = null
        wishes.clear()
        unresolved.clear()
        damaged = false
        unavailable = false
        talks.clear()
    }
}
