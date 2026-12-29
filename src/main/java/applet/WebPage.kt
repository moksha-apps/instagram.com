package applet

import android.os.SystemClock
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The hidden website, which can be in one place at a time.
 *
 * A screen says where it wants the page with [want] and does not wait. An action borrows the page with [at],
 * and the page then returns to where the screen wants it. One lock keeps moves and actions from crossing.
 */
class WebPage(private val session: Session, private val account: Account, private val scope: CoroutineScope, private val net: Net, private val desk: Desk, private val known: (String) -> Boolean) {
    private val lane = Mutex()
    private val wanted = MutableStateFlow(Site.home)
    val wants: StateFlow<Place> get() = wanted
    /** The website's own back entries, oldest first. */
    private val trail = ArrayDeque(listOf(Site.home.path))
    private var checking: Job? = null
    /** The place that was already loaded again for want of an answer. */
    private var retried: Place? = null
    private val stale = HashSet<String>()
    private var signing = false
    private var moved = 0L
    /** The account proof that was current when the website was last known to be at [path]. 0 when that is in doubt. */
    private var stood = 0L

    /** Who a visit to the website started with: the person and the proof's own name for them. */
    private data class Reader(val id: String, val scope: String)
    private fun reader(): Reader? { return Reader(account.self?.id ?: return null, account.verifiedScope ?: return null) }
    /** Goes up when the person changes. What was asked for before that is no longer wanted by anyone. */
    private var generation = 0L
    /** Whose wish a move is. Taken before anything waits, and compared again after every wait, because a wait can end with somebody else signed in. */
    private data class Claim(val reader: Reader?, val generation: Long)
    private fun claim() = Claim(reader(), generation)
    private fun holds(claim: Claim) = claim.generation == generation && claim.reader == reader()
    /** Who opened the website that the reader is on, or has just closed. */
    private var left: Reader? = null
    /** The website was closed and nobody has been proven since, at an address that says nothing about anyone. */
    private var unsettled = false

    /** The website was just brought somewhere, so what belongs there may not be drawn yet. */
    val filling: Boolean get() = SystemClock.elapsedRealtime() - moved < 5_000

    /** The address the website is at. */
    val path: String get() = trail.last()

    fun start() {
        scope.launch {
            // A chat waits until both pages are the reader's. The screen that shows it asks for that.
            combine(wanted, account.proof, desk.proof) { place, phone, second -> place to (phone != 0L && (second != 0L || !place.direct)) }.distinctUntilChanged().collect { (place, proven) ->
                if (!proven) return@collect
                val claim = claim()
                lane.withLock { if (wanted.value == place && !account.visiting) go(place, claim) }
                check(place)
            }
        }
    }

    fun want(place: Place) { if (place != wanted.value) retried = null; wanted.value = place }

    /** Instagram draws some pages from what it already holds and asks nothing. What is then still missing is loaded once. */
    private fun check(place: Place) {
        checking?.cancel()
        // A story is only gone to when the reader opens it, since being there counts.
        if (place.list.isEmpty() || retried == place || place.path.startsWith("/stories/")) return
        checking = scope.launch {
            delay(10_000)
            if (wanted.value == place && !known(place.list) && !account.visiting && net.on) { retried = place; again(place) }
        }
    }

    /** Loads [place] from the start, for a refresh or after a failure. */
    suspend fun again(place: Place): Boolean {
        val claim = claim()
        return lane.withLock { withContext(NonCancellable) {
            cleared(place, claim) && moving { recover(place.path, claim) && proven(claim) }
        } }
    }

    /** The connection is back. A page that broke off, or never got its rows, is loaded again. */
    suspend fun back() {
        val place = wanted.value
        val whole = account.proof.value != 0L && place.path !in stale && (place.list.isEmpty() || known(place.list))
        if (!whole) again(place)
    }

    /** A move lasts until the account is proven again, because the website may still correct its address after it has loaded. */
    private suspend fun <T> moving(work: suspend () -> T): T {
        account.moving++
        try { return work() } finally {
            account.moving--
            moved = SystemClock.elapsedRealtime()
            // A failed load can short-circuit the normal check after a move.
            if (account.moving == 0 && account.covered && account.phase == Phase.READY)
                scope.launch { if (!account.visiting && !account.stopped) account.prove() }
        }
    }

    private suspend fun <T> pressing(work: suspend () -> T): T {
        account.pressing++
        try { return work() } finally { account.pressing-- }
    }

    /** Takes the website off a story when the applet leaves the screen, since a story plays on by itself. What the screen wants is brought back later. */
    fun shelter() {
        scope.launch { lane.withLock { if (account.stopped && trail.last().startsWith("/stories/")) move(Site.home.path, claim()) } }
    }

    /** Runs [work] with the website at [place]. Null when it could not be brought there. */
    suspend fun <T> at(place: Place, work: suspend () -> T): T? {
        val claim = claim()
        return lane.withLock {
            try { if (go(place, claim)) pressing(work) else null }
            finally { if (wanted.value.path != place.path) resume() }
        }
    }

    /** Brings the website back to what the screen wants, once it is free. */
    private fun resume() {
        val claim = claim()
        scope.launch { lane.withLock { if (!account.visiting) go(wanted.value, claim) } }
    }

    /** Like [at], but only while the screen wants the website at [place]. Reading on is not worth a move, or a wait. */
    suspend fun <T> here(place: Place, work: suspend () -> T): T? {
        val claim = claim()
        return lane.withLock {
            if (wanted.value.path != place.path || !go(place, claim)) return null
            coroutineScope {
                val job = async { pressing(work) }
                val leave = launch { wanted.first { it.path != place.path }; job.cancel() }
                try { job.await() } catch (left: CancellationException) { currentCoroutineContext().ensureActive(); null } finally { leave.cancel() }
            }
        }
    }

    /** Lends the website to something that needs its pictures, such as a story in the making, which also takes it to addresses of its own. It is loaded again afterwards. */
    suspend fun <T> compose(place: Place = Site.home, work: suspend () -> T): T? {
        val asked = claim()
        return lane.withLock {
            try { if (go(place, asked)) pressing(work) else null }
            finally {
                withContext(NonCancellable) {
                    // What is wanted now and who wants it are read together. Before the person is known again only the first page may be loaded.
                    val claim = claim()
                    val next = if (unsettled || account.visiting) Site.home else wanted.value
                    moving { recover(next.path, claim); account.prove() }
                }
            }
        }
    }

    /** What the website holds of [place] is out of date, so the next time it is shown it is loaded again. */
    fun outdate(place: Place) { stale += place.path }

    /** Loads [place] again if it is out of date and still what the screen wants, but never while the reader is on the website itself. */
    suspend fun renew(place: Place) {
        val claim = claim()
        lane.withLock { if (wanted.value == place && !account.visiting) go(place, claim) }
    }

    /** Nothing came from where the website should be, so its address is looked at again before the next step. */
    fun doubt() { stood = 0L }

    /** Proves the person, who still has to be the one whose wish this is. */
    private suspend fun proven(claim: Claim) = account.prove() && account.proof.value != 0L && holds(claim)

    /**
     * Whether the website may be taken to [place] for [claim]. After the reader was on it, it goes to its first page and proves there
     * who is signed in. Only the person who left goes on to where they were. For anyone else, and when it is not known who left,
     * that address is dropped unopened.
     */
    private suspend fun cleared(place: Place, claim: Claim): Boolean {
        if (account.visiting || !holds(claim)) return false
        if (unsettled) {
            val origin = left
            if (!moving { recover(Site.home.path, claim) } || account.visiting) return false
            val same = account.prove()
            if (account.proof.value == 0L) return false
            // Whoever it is, the website is at its first page and theirs.
            left = null
            unsettled = false
            if (!same || !holds(claim)) return false
            if (origin == null || origin != claim.reader) {
                drop()
                return place == Site.home && proven(claim())
            }
            visit?.let { (seen, closed) -> stale += seen.path; closed.complete(Unit) }
        }
        if (place.direct && !(proven(claim) && desk.matchReader() && account.proof.value != 0L)) return false
        return holds(claim) && !account.visiting
    }

    /** The person changed, so nothing that was wanted or being waited for goes on. */
    fun drop() {
        generation++
        wanted.value = Site.home
        left = null
        visit?.second?.cancel()
        visit = null
    }

    private suspend fun go(place: Place, claim: Claim): Boolean = withContext(NonCancellable) {
        if (!cleared(place, claim)) return@withContext false
        val there = if (trail.last() == place.path && place.path !in stale) proven(claim) && (stands(place.path, claim) || moving { recover(place.path, claim) && proven(claim) })
            else moving { move(place.path, claim) && proven(claim) }
        if (there) stood = account.proof.value
        there
    }

    /**
     * Whether the website is still at [path]. Every change of address ends the account proof, so an unbroken proof is answer enough.
     * Reels and stories change their own address while they play, which is only looked into when they are in doubt.
     */
    private suspend fun stands(path: String, claim: Claim): Boolean {
        if (stood == account.proof.value) return true
        val own = path.startsWith("/reels/") || path.startsWith("/stories/")
        if (own && stood != 0L) return true
        return moving { try { session.openPath(PRIMARY, path, back = own) && proven(claim) } catch (_: ClientFailure) { false } }
    }

    private suspend fun move(path: String, claim: Claim): Boolean = moving {
        try {
            if (stale.remove(path)) return@moving recover(path, claim)
            // Each step back is a move of its own, so a place far behind is gone to again instead. The way back from a story leads past its first address, which would show the next slide.
            while (!trail.last().startsWith("/stories/") && trail.size > 1 && trail.last() != path && trail.lastIndexOf(path) >= maxOf(0, trail.size - 3)) {
                if (!holds(claim)) return@moving false
                trail.removeLast()
                if (!session.openPath(PRIMARY, trail.last(), back = true)) return@moving recover(path, claim)
            }
            if (trail.last() == path) return@moving true
            if (!holds(claim)) return@moving false
            if (!session.openPath(PRIMARY, path)) return@moving recover(path, claim)
            trail.addLast(path)
            return@moving true
        } catch (_: ClientFailure) {
            return@moving recover(path, claim)
        }
    }

    /** The website ignored the move, so the address is loaded from the start. Its back entries are then unknown. */
    private suspend fun recover(path: String, claim: Claim): Boolean {
        // The first page says nothing about anyone. Any other address is only for whoever asked for it.
        if (path != Site.home.path && !holds(claim)) return false
        if (!net.on) {
            // Loading would only lose what the website still holds. The place counts as out of date until the connection is back.
            if (trail.last() != path) { trail.clear(); trail.addLast("") }
            stale += path
            return false
        }
        val before = document()
        trail.clear()
        // Somebody else may be signed in since. Where the website is then is not known, and it is not taken anywhere for them.
        if (path != Site.home.path && !holds(claim)) { trail.addLast(""); return false }
        trail.addLast(path)
        val asked = try { session.loadPath(PRIMARY, path) } catch (_: ClientFailure) { false }
        return asked && (before.isEmpty() || replaced(before))
    }

    /** Which document the website shows, or nothing while there is none. */
    private suspend fun document() = try { session.actionRevision(PRIMARY, "look", "document") } catch (_: ClientFailure) { "" }

    /** Waits until the document [before] is gone. It can still prove the account after the next one was asked for, and what is pressed on it then is lost. */
    private suspend fun replaced(before: String): Boolean {
        val end = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < end) {
            account.doubt()
            if (!account.prove()) return false
            val now = document()
            if (now.isNotEmpty() && now != before) return true
            delay(100)
        }
        return false
    }

    /** Shows the real website at [place] until the reader closes it. */
    suspend fun reveal(place: Place, sheet: WebsiteSheet): Boolean {
        val claim = claim()
        return lane.withLock {
            if (!cleared(place, claim)) return false
            if ((place.path != trail.last() || place.path in stale) && !(move(place.path, claim) && proven(claim))) return false
            departed()
            account.visiting = true
            val shown = try { session.showWebsite(PRIMARY, sheet) }
                catch (_: ClientFailure) { false }
            account.visiting = shown
            if (!shown) left = null
            shown
        }
    }

    /** The website, or the second page, is about to be the reader's. Their way back is theirs alone. */
    fun departed() { if (left == null) left = reader() }

    private var visit: Pair<Place, CompletableDeferred<Unit>>? = null

    /** The same for a change the reader makes there. Returns once they have closed it, and then what was read of [place] is out of date. */
    suspend fun visit(place: Place, sheet: WebsiteSheet): Boolean {
        val closed = CompletableDeferred<Unit>()
        visit?.second?.cancel()
        visit = place to closed
        try {
            if (!reveal(place, sheet)) return false
            closed.await()
            return true
        } finally { if (visit?.second === closed) visit = null }
    }

    /** Instagram first offers its own app, so the form is opened directly. A second try goes on where the first one stopped, such as at a code. */
    suspend fun signIn(sheet: WebsiteSheet): Boolean = lane.withLock {
        try {
            if (!signing) signing = session.loadPath(PRIMARY, "/accounts/login/")
            session.showWebsite(PRIMARY, sheet)
        } catch (_: ClientFailure) { false }
    }

    /** The reader may have gone anywhere on the website and signed in as anyone, so its place and its person are taken as unknown. */
    fun returned() {
        unsettled = true
        trail.clear()
        trail.addLast("")
        resume()
    }
}
