package applet

import computer.nirvana.moksha.client.WorkLedger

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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

object Json : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/** Freshness key shared with bookmarks changed on the website. */
const val SAVED = "setSaved"

/** [CHANGED] is a wish the reader took back before Instagram answered. */
enum class Outcome { DONE, FAILED, UNSURE, CHANGED }

/** Stop only reversible recipient lookups. A dispatched Send must keep its receipt. */
internal suspend fun shareLookup(current: () -> Boolean, read: suspend () -> Boolean): Boolean = coroutineScope {
    if (!current()) return@coroutineScope false
    val lookup = async { read() }
    val leave = launch { snapshotFlow { current() }.first { !it }; lookup.cancel() }
    try { lookup.await() && current() }
    catch (_: CancellationException) { currentCoroutineContext().ensureActive(); false }
    finally { leave.cancel() }
}

/** One tap's leave for one press: good for this post, this person and this direction, and spent by the first command that takes it. */
private class Permit(private val command: String, private val target: String, private val owner: String, args: JSONObject, private val current: () -> Boolean) {
    private val request = args.toString()
    private val until = android.os.SystemClock.elapsedRealtime() + 30_000
    private var spent = false
    fun take(name: String, item: String, args: JSONObject, now: String): Boolean {
        if (spent || now != owner || name != command || target != item || args.toString() != request) return false
        if (android.os.SystemClock.elapsedRealtime() > until || !current()) return false
        spent = true
        return true
    }
}

/**
 * Each change needs a fresh gesture. The journal keeps unresolved attempts across restarts.
 *
 * Each part of the applet adds its own actions as extensions in its own file, over [view] and [revision]. These and [submit]
 * act on the page the website shows now, so call them inside [WebPage.at].
 */
class Actions(val session: Session, private val account: Account, private val net: Net, val web: WebPage, val desk: Desk, val feeds: Feeds,
              private val journal: Journal, private val base: CoroutineScope, val warn: (String, String?, () -> Unit) -> Unit,
              private val check: (Attempt) -> Unit, private val finish: (Effect, Place) -> Unit) {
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

    fun like(post: Post, on: Boolean = !feeds.mark(post).liked) = toggle(post, on, Effect.LIKE) {}

    fun repost(post: Post, on: Boolean, done: (Outcome) -> Unit = {}) = toggle(post, on, Effect.REPOST, done)

    fun save(post: Post, on: Boolean, done: (Outcome) -> Unit) = toggle(post, on, Effect.SAVE, done)

    /** A selection may only remove a bookmark. A live Save button already satisfies that request. */
    internal suspend fun unsave(post: Post, current: () -> Boolean): Outcome {
        val command = Effect.SAVE.commands.single()
        val target = "save ${post.code}"
        if (unresolved.any { it.command == command && it.target == target }) return Outcome.UNSURE
        val mark = feeds.mark(post)
        val reader = owner() ?: return Outcome.CHANGED
        if (!current() || SAVED in mark.busy || !mark.saved) return Outcome.CHANGED
        val args = JSONObject().put("id", post.id).put("code", post.code).put("on", false)
        mark.busy += SAVED
        try {
            return web.at(Site.post(post.code), current) {
                val proof = OwnerProof(account.proof.value, desk.proof.value)
                fun valid() = current() && proof.current(account.proof.value, desk.proof.value) && mark.out == null
                val leave = Permit(command, target, reader, args, ::valid)
                val saved = state(target)
                when {
                    !valid() -> Outcome.CHANGED
                    saved == null -> Outcome.FAILED
                    !saved -> Outcome.DONE
                    else -> submit(command, target, args, leave, queued = true)
                }
            } ?: Outcome.FAILED
        } finally {
            mark.busy -= SAVED
        }
    }

    /** A verified button may tell the person which action is available. It never grants access to posts. */
    internal suspend fun following(who: Author, current: () -> Boolean): Boolean? {
        val reader = owner() ?: return null
        if (!current() || !proven(reader, PRIMARY)) return null
        val place = Site.profile(who.handle)
        if (earlier(Effect.FOLLOW, "follow ${who.id}") != null) web.outdate(place)
        return web.at(place, current) {
            val page = account.proof.value
            fun valid() = current() && proven(reader, PRIMARY) && account.proof.value == page
            state("relationship ${who.handle} ${who.id}", ::valid)?.takeIf { valid() }
        }
    }

    private suspend fun state(target: String, current: () -> Boolean = { true }): Boolean? = withTimeoutOrNull(7_000) {
        while (current()) {
            when (revision("look", target)) { "1" -> return@withTimeoutOrNull false; "2" -> return@withTimeoutOrNull true }
            delay(120)
        }
        null
    }

    // The toolbar appears before the owner bubble. Its plain Repost label
    // alone cannot confirm removal.
    private suspend fun repostPresent(target: String): Boolean? = withTimeoutOrNull(4_000) {
        while (revision("look", target) != "2") delay(150)
        true
    }

    private fun toggle(post: Post, on: Boolean, effect: Effect, done: (Outcome) -> Unit) {
        val mark = feeds.mark(post)
        val owner = account.self?.id ?: return
        val save = effect == Effect.SAVE
        val command = effect.commands.single()
        val key = if (save) SAVED else command
        val repost = effect == Effect.REPOST
        val target = (if (save) "save " else if (repost) "repost " else "like ") + post.code
        val waiting = unresolved.firstOrNull { it.command == command && it.target == target }
        if (waiting != null) return check(waiting)
        val before = if (save) mark.saved else if (repost) mark.reposted else mark.liked
        if (key in mark.busy || on == before) return
        val place = Site.post(post.code)
        val args = JSONObject().put("id", post.id).put("code", post.code).put("on", on)
        val leave = Permit(command, target, owner, args) { !account.covered }
        val count = if (repost) mark.reposts else mark.likes
        val decided = mark.decided
        fun show(now: Boolean) {
            if (repost) {
                mark.reposted = now
                mark.reposts = if (before == now) count else (count + if (now) 1 else -1).coerceAtLeast(0)
            } else if (save) { mark.saved = now; mark.decided = true }
            else {
                mark.liked = now
                mark.likes = if (before == now) count else (count + if (now) 1 else -1).coerceAtLeast(0)
            }
        }
        mark.busy += key
        mark.recent.set(listOf(key), true)
        show(on)
        if (effect == Effect.LIKE && on) mark.burst++
        scope.launch {
            var result = Outcome.UNSURE
            try {
                // A history entry can still hold the pre-like toolbar or a handler from its animation.
                if (!save && !on) web.outdate(place)
                result = web.at(place) {
                    val state = if (repost && !on) repostPresent(target) else state(target)
                    when (state) {
                        null -> Outcome.FAILED
                        on -> Outcome.DONE
                        else -> submit(command, target, args, leave)
                    }
                } ?: Outcome.FAILED
                if (result == Outcome.UNSURE && owner() == owner) {
                    val pending = unresolved.singleOrNull { it.command == command && it.target == target }
                    if (pending != null) {
                        // A fresh read is safe here. Never send the change twice.
                        val actual = inspect(pending, place)
                        if (actual == on) {
                            acknowledge(pending)
                            result = Outcome.DONE
                        }
                    }
                }
            } finally {
                mark.busy -= key
                if (result == Outcome.DONE) mark.recent.set(listOf(key), false)
                else {
                    mark.recent.drop(listOf(key))
                    show(before)
                    if (save) mark.decided = decided
                }
            }
            if (result == Outcome.FAILED) warn("Couldn’t change this post", "Open Instagram") {
                if (proven(owner, PRIMARY)) finish(effect, place)
            } else if (result != Outcome.DONE) {
                web.outdate(place)
                val pending = unresolved.firstOrNull { it.command == command && it.target == target }
                warn("Instagram didn’t confirm the change", "Check") {
                    if (pending != null) check(pending) else retidy()
                }
            }
            done(result)
        }
    }

    /** Read a new document. This proves only the current state, never which gesture changed it. */
    internal suspend fun inspect(one: Attempt, place: Place): Boolean? {
        if (!one.postToggle || one !in unresolved) return null
        val owner = owner() ?: return null
        web.outdate(place)
        val on = web.at(place) {
            if (one.command == "setReposted") repostPresent(one.target) else state(one.target)
        } ?: return null
        if (!proven(owner, PRIMARY) || one !in unresolved) return null
        feeds.checkedPost(one.target.substringAfter(' '), one.command, on)
        return on
    }

    /** Release only the exact submission the reader inspected. Never repeat it. */
    internal fun acknowledge(one: Attempt) {
        if (!one.postToggle && !one.reviewable) return
        val identity = one.identity ?: return
        scope.launch {
            val owner = owner() ?: return@launch
            tidying.withLock {
                if (one !in unresolved || !proven(owner, PRIMARY)) return@withLock
                val status = try { session.lookup(identity)?.status } catch (_: ClientFailure) {
                    return@withLock warn("Couldn’t check the change. Try again.", null) {}
                }
                if (!proven(owner, PRIMARY)) return@withLock
                when (status) {
                    null -> journal.close(owner, identity)
                    "uncertain", "confirmed", "cancelled", "rejected" -> review(owner, identity, false)
                    else -> return@withLock warn("Still waiting for Instagram", null) {}
                }
                if (one in unresolved) {
                    if (status == null) unresolved.remove(one)
                    else warn("Couldn’t clear the earlier reminder", "Retry clearing") { acknowledge(one) }
                }
            }
        }
    }

    /** Bind the command before waiting for navigation. Never replay it if the page goes away. */
    internal suspend fun change(
        place: Place, effect: Effect, target: String, args: JSONObject, current: () -> Boolean,
        prepare: suspend () -> Boolean = { true }
    ): Outcome {
        val owner = owner() ?: return Outcome.FAILED
        val command = effect.commands.single()
        val leave = Permit(command, target, owner, args, current)
        return web.at(place, current) {
            val ready = when (effect) {
                Effect.MESSAGE -> target
                Effect.SHARE -> "save ${args.getString("code")}"
                Effect.FOLLOW -> "${if (args.getBoolean("on")) "profile" else "following"} ${args.getString("handle")} ${args.getString("id")}"
                Effect.COMMENT -> "discussion ${args.getString("code")} ${args.getString("post")}"
                else -> null
            }
            if (!current() || ready != null && state(ready, current) == null || !current()) return@at Outcome.FAILED
            if (!prepare() || !current()) return@at Outcome.FAILED
            submit(command, target, args, leave)
        } ?: Outcome.FAILED
    }

    internal var collecting by mutableStateOf(false)

    internal suspend fun collection(place: Place, target: String, args: JSONObject, current: () -> Boolean): Outcome {
        val person = owner() ?: return Outcome.FAILED
        val before = account.proof.value
        val command = Effect.EDIT_FOLDER.commands.single()
        fun valid() = current() && before != 0L && account.proof.value == before && !account.covered && !account.stopped
        val permit = Permit(command, target, person, args, ::valid)
        if (!allowed(command) || !valid()) return Outcome.FAILED
        return desk.use(place, anew = true) {
            val proof = OwnerProof(before, desk.proof.value)
            fun ready() = valid() && proof.current(account.proof.value, desk.proof.value)
            if (!ready() || unresolved.any { it.command == command && it.target == target }) return@use Outcome.UNSURE
            val prepared = move("prepareCollection", target, JSONObject(args.toString()), DESK, ::ready)
            if (!prepared || !ready()) return@use Outcome.FAILED
            submit(command, target, args, permit, DESK)
        } ?: Outcome.FAILED
    }

    /** What the website is doing for the applet right now. Anything else in the journal is left over. */
    // Entries live through receipt cleanup. A journal reminder by itself owns no slot.
    private val running = WorkLedger()
    /** A switch invalidates the whole selection even if the person decides to stay. */
    internal fun shareAdmission() = running.admission()
    internal fun retire() {
        running.retire()
        web.pause()
    }
    internal fun resumeAdmission() = running.resume()
    internal fun blocker(stop: Boolean) = running.gate(account.pressing > 0, stop)

    internal fun describeWait(): String {
        val age = running.oldest?.let { (android.os.SystemClock.elapsedRealtime() - it) / 1000 }
        val task = when (blocker(false)) {
            WorkLedger.Gate.WRITE -> "Finishing a change"
            WorkLedger.Gate.VIEW -> "Finishing a website request"
            else -> "Waiting for the browser"
        }
        return if (age == null) task else "$task · ${running.size} active · oldest ${age}s"
    }

    private fun release(id: String) {
        running.release(id)
    }
    val busy get() = running.size > 0 || account.pressing > 0
    /** Leftovers are looked at by one piece of work at a time, so the reader hears of each once. */
    private val tidying = Mutex()
    private val reviews = Mutex()
    private val unresolved = mutableStateListOf<Attempt>()
    private val hidden = mutableStateListOf<String>()
    internal val outstanding get() = unresolved.toList()
    internal val reminders get() = unresolved.filterNot { it.id in hidden }
    val pending get() = unresolved.lastOrNull { it.id !in hidden }

    /** Silence a batch of Home notices without acknowledging a single submission. */
    internal fun notified(batch: List<Attempt>) {
        val fresh = batch.filter { it in unresolved && it.id !in hidden }
        if (fresh.isEmpty()) return
        hidden.addAll(fresh.map { it.id })
        scope.launch {
            val reader = owner() ?: return@launch
            tidying.withLock {
                if (proven(reader, PRIMARY)) journal.notified(reader, fresh.filter { it in unresolved })
            }
        }
    }
    internal fun earlier(effect: Effect, target: String) =
        unresolved.firstOrNull { it.target == target && it.command in effect.commands && it.reviewable }
    internal var checking by mutableStateOf(false)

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
                if (!journal.hide(owner, one.id, one.identity == null)) return@withLock warn("Couldn’t hide this. Try again.", null) {}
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
    private suspend fun submit(
        command: String, target: String, args: JSONObject, leave: Permit, context: String = PRIMARY,
        queued: Boolean = false, refused: () -> Unit = {}
    ): Outcome {
        if (!allowed(command)) { refused(); return Outcome.FAILED }
        val paired = requiresOwnerPair(command, context, queued)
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
        val admitted = running.admission()
        if (!admitted()) return Outcome.FAILED
        val before = baseline(command, target, context).ifEmpty { return null }
        if (!admitted() || owner() != owner) return Outcome.FAILED
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        val op = running.register(identity.submissionId, WorkLedger.Kind.WRITE, android.os.SystemClock.elapsedRealtime())
        Journey.mark("writeRegistered")
        try {
            if (!journal.open(owner, identity) || !op.advance(WorkLedger.Phase.RECORDED)) return Outcome.FAILED
            if (!admitted() || account.stopped || account.visiting || account.covered || owner() != owner || !proven(owner, context) || proof?.current(account.proof.value, desk.proof.value) == false || !leave.take(command, target, args, owner)) {
                withContext(NonCancellable) { journal.close(owner, identity) }
                return Outcome.FAILED
            }
            args.put("owner", owner)
            if (!op.advance(WorkLedger.Phase.DISPATCHED)) return Outcome.FAILED
            val status = cleanly(owner, identity) { answer(identity, args) }
            if (!op.advance(WorkLedger.Phase.RECONCILING)) return Outcome.UNSURE
            val outcome = when (status) {
                "confirmed" -> Outcome.DONE
                "cancelled", "rejected" -> { refused(); Outcome.FAILED }
                // A conflicting receipt may be an earlier send or removal. Never invite a retry.
                BLOCKED -> Outcome.UNSURE
                FULL -> Outcome.FAILED
                else -> Outcome.UNSURE
            }
            if (outcome == Outcome.DONE) review(owner, identity, false)
            // Moksha never took it, so there is nothing to remember.
            else if (status == FULL) journal.close(owner, identity)
            else reconcile(owner, Journal.Left(identity, false, false))
            return outcome
        } finally { release(identity.submissionId); Journey.mark("writeReleased", op.since) }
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
            ReceiptStep.ASK -> {
                val attempt = Attempt(identity.submissionId, identity.command, identity.target, identity)
                // Hiding a banner never consumed its host receipt. Keep the
                // exact destination available to the composer for review.
                if ((one.hidden || one.notified) && attempt.id !in hidden) hidden += attempt.id
                if (!one.hidden || attempt.reviewable || attempt.postToggle) doubt(attempt)
            }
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
            if (!quiet && proven(owner, identity.context)) unresolved.removeAll { it.id == identity.submissionId }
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
    suspend fun view(command: String, target: String, args: JSONObject, context: String = PRIMARY, current: () -> Boolean = { true }): Boolean {
        if (!current() || !readable(command)) return false
        return move(command, target, args, context, current)
    }

    /** Only the two reversible steps of an enabled share may use its menu. */
    internal suspend fun prepareShare(command: String, target: String, args: JSONObject, current: () -> Boolean): Boolean {
        if (!allowed("share") || command != "findShareRecipient" && command != "selectShareRecipient") return false
        return shareLookup(current) { move(command, target, args, PRIMARY, current) }
    }

    private suspend fun move(command: String, target: String, args: JSONObject, context: String, current: () -> Boolean): Boolean {
        val owner = owner() ?: return false
        val admitted = running.admission()
        if (!admitted() || !current()) return false
        val before = revision(command, target, context).ifEmpty { return false }
        if (!admitted() || !current()) return false
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        val id = identity.submissionId
        val op = running.register(id, WorkLedger.Kind.READ, android.os.SystemClock.elapsedRealtime())
        var status = "cancelled"
        var opened = false
        try {
            opened = journal.open(owner, identity, quiet = true)
            if (!opened || !op.advance(WorkLedger.Phase.RECORDED)) return false
            args.put("owner", owner)
            if (!admitted() || !current() || owner() != owner || !proven(owner, context)) return false
            if (!op.advance(WorkLedger.Phase.DISPATCHED)) return false
            Journey.mark("readDispatched", op.since)
            status = cleanly(owner, identity) { read(identity, args) }
        }
        finally {
            // Moksha keeps every result until it is cleared, and takes no more commands when too many are left.
            if (!opened || !op.advance(WorkLedger.Phase.RECONCILING)) release(id)
            else {
                // Start even if the parent is already cancelling. A failed lookup leaves the journal intact.
                val clearing = base.launch(start = CoroutineStart.UNDISPATCHED) {
                    try { reconcile(owner, Journal.Left(identity, false, true)) } finally { release(id) }
                }
                if (status != "confirmed") withContext(NonCancellable) { clearing.join() }
            }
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
                    if (!place.desk && !web.showing(place)) break
                    val asked = args().put("list", listing.key)
                    val moved = (if (place.desk) desk.use(place, keep = true) { view("deskMore", "more ${listing.key}", asked, DESK) }
                        else web.here(place) { view(command, "more ${listing.key}", asked) }) == true
                    // The rows follow their count by a moment.
                    withTimeoutOrNull(1_500) {
                        snapshotFlow { listing.held != held || !listing.more || listing.problem.isNotEmpty() }
                            .combine(web.visible) { done, page -> done || !place.desk && page?.path != place.path }
                            .first { it }
                    }
                    if (listing.held != held || !listing.more || listing.problem.isNotEmpty()) break
                    if (!place.desk && !web.showing(place)) break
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
        if (done) withTimeoutOrNull(10_000) { snapshotFlow { listing.asked }.first { !it } }
        val came = !listing.asked
        listing.asked = false
        if (!came) warn("Couldn’t refresh", null) {}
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
        // Replacing a website owner without changing the Android profile also
        // invalidates operations waiting for a revision or journal write.
        running.invalidate()
        works?.cancel()
        works = null
        unresolved.clear()
        hidden.clear()
        damaged = false
        unavailable = false
    }
}
