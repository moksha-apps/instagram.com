package applet

import androidx.compose.runtime.getValue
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
import org.json.JSONObject

object Json : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/** The command that saves a post or takes it out, and the name of that change wherever it is waited for. */
const val SAVED = "setSaved"

/** [CHANGED] is a wish the reader took back before Instagram answered. */
enum class Outcome { DONE, FAILED, UNSURE, CHANGED }

/** One tap's leave for one press: good for this post, this person and this direction, and spent by the first command that takes it. */
class Permit(private val id: String, private val code: String, private val owner: String, private val on: Boolean) {
    private var spent = false
    fun take(args: JSONObject, now: String): Boolean {
        if (spent || now != owner || args.optString("id") != id || args.optString("code") != code || args.opt("on") != on) return false
        spent = true
        return true
    }
}

/**
 * Everything that makes the website do something.
 *
 * Nearly every change is finished by the reader on Instagram, see [finish]. The one the applet can make itself shows at once
 * and then runs in the background. The website is asked first what the button says, so a post that is already as wanted, or
 * is not on its page, never becomes a write. A write needs the [Permit] of one tap, and one whose answer was lost is never
 * sent again: the reader is told and can check on Instagram.
 *
 * Each part of the applet adds its own actions as extensions in its own file, over [view] and [revision]. These and [submit]
 * act on the page the website shows now, so call them inside [WebPage.at].
 */
class Actions(val session: Session, private val account: Account, private val net: Net, val web: WebPage, val desk: Desk, val feeds: Feeds,
              private val journal: Journal, private val base: CoroutineScope, val tell: (String, String?, () -> Unit) -> Unit,
              private val check: (Post) -> Unit, private val finish: (Effect, Place) -> Unit) {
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

    /**
     * Waits until the person is proven again after the applet was away, as for a file picker, and says whether it is still
     * the one this work was started for. What was chosen before may go on only then.
     */
    suspend fun same(): Boolean {
        // Nothing that was started long ago may go on by surprise.
        val ready = withTimeoutOrNull(300_000) { snapshotFlow { account.phase == Phase.READY && !account.covered }.first { it } }
        return ready != null && owner() != null
    }

    fun like(post: Post) = finish(Effect.LIKE, Site.post(post.code))

    fun repost(post: Post) = finish(Effect.REPOST, Site.post(post.code))

    /** Whether Instagram has [post] saved, as the bookmark on its own page says. Null when that page doesn't show it within [most] milliseconds. */
    suspend fun bookmark(post: Post, most: Long = 7_000): Boolean? = withTimeoutOrNull(most) {
        while (true) {
            when (revision("look", "save ${post.code}")) { "1" -> return@withTimeoutOrNull false; "2" -> return@withTimeoutOrNull true }
            delay(120)
        }
        null
    }

    /**
     * Saves [post] or takes it out, on the post's own page and nowhere else: only there does the bookmark belong to one post alone.
     * Every tap brings a [Permit] of its own, so another try needs another tap. [done] runs once it is known how it ended.
     */
    fun save(post: Post, on: Boolean, done: (Outcome) -> Unit) {
        val mark = feeds.mark(post)
        val owner = account.self?.id ?: return
        if (SAVED in mark.busy) return
        val place = Site.post(post.code)
        val leave = Permit(post.id, post.code, owner, on)
        val before = mark.saved
        fun show(now: Boolean) { mark.saved = now; mark.decided = true }
        mark.busy += SAVED
        mark.recent.set(listOf(SAVED), true)
        show(on)
        scope.launch {
            var result = Outcome.UNSURE
            try {
                result = web.at(place) {
                    when (bookmark(post)) {
                        null -> Outcome.FAILED
                        on -> Outcome.DONE
                        else -> submit(SAVED, "save ${post.code}", JSONObject().put("id", post.id).put("code", post.code).put("on", on), leave)
                    }
                } ?: Outcome.FAILED
            } finally {
                mark.busy -= SAVED
                if (result == Outcome.DONE) mark.saved(on) else { mark.recent.drop(listOf(SAVED)); show(before) }
            }
            if (result == Outcome.FAILED) tell(if (on) "Couldn’t save that post" else "Couldn’t remove that post", null) {}
            else if (result != Outcome.DONE) {
                // The page may still show the press and not what Instagram holds, so it is loaded again before it is believed.
                web.outdate(place)
                web.at(place) { bookmark(post) }?.let(mark::saved)
                tell("Not confirmed by Instagram", "Check on Instagram") { check(post) }
            }
            done(result)
        }
    }

    /** What the website is doing for the applet right now. Anything else in the journal is left over. */
    private val running = mutableSetOf<String>()
    val busy get() = running.isNotEmpty() || account.pressing > 0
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
     * Sends one write once, and only one of an [Effect] that is on and that [leave] is good for. Its identity is stored first, so a restart can still learn how it ended. [Outcome.UNSURE] also
     * comes back, with nothing sent, when an older write for the same target ended unknown and the reader has not heard of it.
     * After [Outcome.FAILED] nothing was sent either, and [refused] also stops retries for cancelled or rejected commands.
     */
    suspend fun submit(
        command: String, target: String, args: JSONObject, leave: Permit, context: String = PRIMARY, refused: () -> Unit = {}
    ): Outcome {
        if (!allowed(command)) { refused(); return Outcome.FAILED }
        val paired = requiresOwnerPair(command, context)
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
            while (true) {
                if (proof?.current(account.proof.value, desk.proof.value) == false) return Outcome.FAILED
                val outcome = attempt(command, target, args, context, proof, leave, refused)
                // Only missing evidence before dispatch can be checked again.
                if (outcome != null || context != PRIMARY || !web.filling) return outcome ?: Outcome.FAILED
                delay(400)
            }
        } finally {
            if (acquire) desk.release()
        }
    }

    /** Null only before creating a submission, while the page is loading. */
    private suspend fun attempt(
        command: String, target: String, args: JSONObject, context: String, proof: OwnerProof?,
        leave: Permit, refused: () -> Unit
    ): Outcome? {
        // Without a connection a press would only leave everyone guessing.
        if (!net.on) return Outcome.FAILED
        val owner = owner() ?: return Outcome.FAILED
        val before = baseline(command, target, context).ifEmpty { return null }
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        running += identity.submissionId
        try {
            if (!journal.open(owner, identity)) return Outcome.FAILED
            if (owner() != owner || !proven(owner, context) || proof?.current(account.proof.value, desk.proof.value) == false || !leave.take(args, owner)) {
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
        unresolved.clear()
        damaged = false
        unavailable = false
    }
}
