package applet

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import computer.nirvana.moksha.sdk.BrowserLane
import org.json.JSONObject

/**
 * The reader's leave to bring the website to one person's story, or to one highlight, since being there counts as seeing it.
 * It begins with their tap and ends for good when they close the story, leave the applet, go to the website or change account.
 * Whoever wants to go on after that needs a new one, and so another tap.
 */
@Stable
class Opening(val list: String) {
    private val over = CompletableDeferred<Unit>()
    var good by mutableStateOf(true)
        private set
    /** The slides the website was already brought to. Each is worth one visit. */
    private val told = HashSet<String>()

    /** Whether the website may go to [place] now. */
    fun grants(place: Place) = good && place.list == list && !place.over
    fun once(slide: String) = good && told.add(slide)
    fun end() { good = false; over.complete(Unit) }
    suspend fun ended() = over.await()
}

/**
 * The hidden website, which can be in one place at a time.
 *
 * A screen says where it wants the page with [want] and does not wait. An action borrows the page with [at],
 * and the page then returns to where the screen wants it. One lock keeps moves and actions from crossing.
 */
class WebPage(private val session: Session, private val account: Account, private val scope: CoroutineScope, private val net: Net, private val desk: Desk, private val known: (String) -> Boolean, private val holds: (String) -> Boolean,
              private val canRetry: (Place) -> Boolean) {
    private val lane = BrowserLane()
    private var wanted = Site.home
    // Keep the return address for borrowed pages, but stop ordinary requests
    // as soon as a local panel or an incoming tab takes the foreground.
    private val foreground = MutableStateFlow<Place?>(Site.home)
    val visible: StateFlow<Place?> get() = foreground
    // Only automatic navigation can be superseded. User actions and
    // ownership recovery keep exclusive use of the page until they finish.
    private var pendingVisit: Deferred<Boolean>? = null
    fun pause() {
        foreground.value = null
        pendingVisit?.cancel()
    }
    fun showing(place: Place) = foreground.value?.path == place.path
    /** The website's own back entries, oldest first. */
    private val trail = ArrayDeque(listOf(Site.home.path))
    internal val requiresExit get() = unsettled || path.isEmpty() || QUICK.any(path::startsWith)
    private var checking: Job? = null
    /** The place that was already loaded again for want of an answer. */
    private var retried: Place? = null
    /** The places of which the website holds something out of date, and since when. */
    private val stale = HashMap<String, Long>()
    /** When the document that the website shows was asked for, and since when one has to be to hold every message. */
    var loaded = 0L
        private set
    private var missed = 0L
    /** When messages were last read again by themselves, and the one that waits for its turn. */
    private var caught = 0L
    private var catching: Job? = null
    private fun owes(path: String) = path in stale || missed > loaded && path.startsWith("/direct/")
    private var signing = false
    private var moved = 0L
    /** The account proof that was current when the website was last known to be at [path]. 0 when that is in doubt. */
    private var stood = 0L
    private var firstDemand = true

    /** Who a visit to the website started with: the person and the proof's own name for them. */
    private data class Reader(val id: String, val scope: String)
    private fun reader(): Reader? { return Reader(account.self?.id ?: return null, account.verifiedScope ?: return null) }
    /** Goes up when the person changes. What was asked for before that is no longer wanted by anyone. */
    private var generation = 0L
    /** Whose wish a move is. Taken before anything waits, and compared again after every wait, because a wait can end with somebody else signed in. */
    private data class Claim(val reader: Reader?, val generation: Long, val pass: Opening?)
    private fun claim(pass: Opening? = null) = Claim(reader(), generation, pass)
    private fun holds(claim: Claim) = claim.generation == generation && claim.reader == reader() && claim.pass?.good != false
    /** The one story that is open. */
    private var opening: Opening? = null
    /** Who opened the website that the reader is on, or has just closed. */
    private var left: Reader? = null
    /** The website was closed and nobody has been proven since, at an address that says nothing about anyone. */
    private var unsettled = false

    /** The website was just brought somewhere, so what belongs there may not be drawn yet. */
    val filling: Boolean get() = SystemClock.elapsedRealtime() - moved < 5_000

    /** The address the website is at. */
    val path: String get() = trail.last()

    // Keep the initial loading state through the first navigation. Otherwise
    // the toolbar becomes tappable between the desktop and mobile checks.
    var prepared by mutableStateOf<Place?>(null)
        private set

    fun start() {
        scope.launch {
            // A chat waits until both pages are the reader's. The screen that shows it asks for that.
            combine(foreground, account.proof, desk.proof) { place, phone, second ->
                place?.takeIf { phone != 0L && (second != 0L || !it.direct) }
            }.distinctUntilChanged().collect { place ->
                if (place == null) return@collect
                // Only the first passive Home can reuse the exact, live launch
                // document. Actions still check their destination through go().
                if (firstDemand) {
                    firstDemand = false
                    if (place == Site.home && path == place.path && account.proof.value == 1L &&
                        account.self?.home == true && !unsettled && !account.visiting && !owes(path) &&
                        !lane.isLocked && !account.stopped) {
                        prepared = place
                        Journey.mark("launchHome")
                        check(place)
                        return@collect
                    }
                }
                if (rests(place)) { prepared = place; return@collect }
                val claim = claim()
                lane.withLock {
                    if (foreground.value == place && !account.visiting && !account.stopped && !rests(place))
                        go(place, claim, passive = true)
                }
                if (foreground.value == place && holds(claim)) {
                    prepared = place
                    check(place)
                }
            }
        }
    }

    /**
     * The rows of [place] are here already, so the website may stay where it is until more of them are asked for. Every move ends the
     * account proof and covers the page for a moment. The website never stays behind in a chat, a story or the reels, which go on by themselves.
     * It may stay at the list of chats, which marks nothing as read, so going there and back is one move.
     */
    private fun rests(place: Place) = place != Site.typing && (!place.direct || place == Site.inbox) && holds(place.list) && !owes(place.path) && !unsettled &&
        trail.last().let { at -> at == Site.inbox.path || at.startsWith("/") && QUICK.none(at::startsWith) }

    /** Background Story visits use the other browser. Never restore one automatically. */
    fun want(place: Place) {
        if (place.story) return
        if (place != wanted) {
            retried = null
            prepared = null
            checking?.cancel()
        }
        wanted = place
        foreground.value = place
    }

    /** Instagram draws some pages from what it already holds and asks nothing. What is then still missing is loaded once. */
    private fun check(place: Place) {
        checking?.cancel()
        if (place.list.isEmpty() || retried == place) return
        checking = scope.launch {
            delay(10_000)
            retryMissing(place) { !known(place.list) }
        }
    }

    /** The list and its access check share one automatic retry per visit.
     * Recheck after waiting for a manual refresh, action or navigation. */
    suspend fun retryMissing(place: Place, missing: () -> Boolean) {
        if (place.story || retried == place || !missing()) return
        val claim = claim()
        lane.withLock {
            if (foreground.value != place || retried == place || !canRetry(place) || !missing() ||
                account.visiting || account.stopped || !net.on || !holds(claim)) return@withLock
            retried = place
            reload(place, claim) { foreground.value == place && canRetry(place) && missing() }
        }
    }

    /** Loads [place] from the start, for a refresh or after a failure. */
    suspend fun again(place: Place): Boolean {
        if (place.story) return false
        val claim = claim()
        return lane.withLock { reload(place, claim) }
    }

    private suspend fun reload(place: Place, claim: Claim, current: () -> Boolean = { true }) = withContext(NonCancellable) {
        cleared(place, claim) && current() && moving { recover(place.path, claim, current) && proven(claim) }
    }

    /** The connection is back. A page that broke off, or never got its rows, is loaded again. */
    suspend fun back() {
        val place = wanted
        if (place.story) return
        val claim = claim()
        lane.withLock {
            if (wanted != place || account.visiting || account.stopped || !net.on || !holds(claim)) return@withLock
            // A missing account still needs recovery. Once proven, reconnect
            // only for a visible, incomplete page that can tolerate a reload.
            if (account.proof.value == 0L) reload(place, claim)
            else {
                fun needed() = foreground.value == place && canRetry(place) &&
                    (owes(place.path) || place.list.isNotEmpty() && !known(place.list))
                if (needed()) reload(place, claim, ::needed)
            }
        }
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

    /** Ends the open story when the applet leaves the screen, and takes the website off it, since a story plays on by itself. What the screen wants is brought back later. */
    fun shelter() {
        opening?.end()
        scope.launch { lane.withLock { if (account.stopped && !account.visiting && (trail.last().isEmpty() || trail.last().startsWith("/stories/"))) move(Site.home.path, claim()) } }
    }

    /** The reader opened the story or highlight that is named [list]. Whatever story was open before ends with that. */
    fun open(list: String): Opening { opening?.end(); return Opening(list).also { opening = it } }

    /**
     * Runs [work] in the secondary browser for at most [most] milliseconds. False when
     * it was never there. All of it ends with [pass], also while the website is still on its way.
     *
     * Only with [seen] may the slide's picture load, which is what tells its owner. Without, the website answers what the slides are.
     * With [anew] it starts from its first page, because it would give the same answer again. Once [enough] is known it goes nowhere any more.
     */
    suspend fun story(place: Place, pass: Opening, seen: Boolean, most: Long, anew: Boolean = false, enough: () -> Boolean = { false }, work: suspend () -> Unit): Boolean {
        return coroutineScope {
            val job = async { desk.story(place, pass, seen, most, anew, enough, work) }
            val stop = launch { pass.ended(); job.cancel() }
            try { job.await() }
            catch (_: CancellationException) { currentCoroutineContext().ensureActive(); false }
            finally { stop.cancel() }
        }
    }

    /**
     * The only way to a story. The website is asked for that one address and is never loaded from it, since a load that comes late would
     * open the story after the reader has gone. When it ignores the move, it gets one more try from its first page.
     */
    private suspend fun arrive(place: Place, claim: Claim, pictures: Long, anew: Boolean = false, enough: () -> Boolean = { false }): Boolean {
        suspend fun first() = moving { recover(Site.home.path, claim) && proven(claim) }
        if (!cleared(place, claim) || anew && !first()) return false
        return reach(place, claim, pictures) || !enough() && first() && reach(place, claim, pictures)
    }

    private suspend fun reach(place: Place, claim: Claim, pictures: Long): Boolean {
        // A page that can't keep its pictures to this one slide is not taken there. Each new document has to be told.
        if (!holds(claim) || !confine(if (pictures > 0) place.path else "", pictures)) return false
        if (!holds(claim) || claim.pass?.grants(place) != true || !net.on) return false
        // Wherever the website ends up, it is not where the last screen left it.
        trail.clear()
        trail.addLast("")
        if (!moving { (try { session.openPath(PRIMARY, place.path) } catch (_: ClientFailure) { false }) && proven(claim) }) return false
        trail.clear()
        trail.addLast(place.path)
        return true
    }

    /** Lets pictures load at [path] alone, for [length] milliseconds. With "" none load anywhere. */
    private suspend fun confine(path: String, length: Long): Boolean = withTimeoutOrNull(3_000) {
        try { session.control(PRIMARY, "pictures", JSONObject().put("path", path).put("ms", length), Json) { it == "true" } } catch (_: ClientFailure) { false }
    } == true

    /** Runs [work] with the website at [place]. Null when it could not be brought there. */
    suspend fun <T> at(place: Place, current: () -> Boolean = { true }, work: suspend () -> T): T? {
        val claim = claim()
        val queued = SystemClock.elapsedRealtime()
        return lane.withLock(BrowserLane.Priority.INTERACTION) {
            Journey.mark("primaryWait", queued)
            try { if (current() && go(place, claim) && current()) pressing(work) else null }
            finally { if (wanted.path != place.path) resume() }
        }
    }

    /** Brings the website back to what the screen wants, once it is free. */
    private var returning: Job? = null
    private fun resume() {
        val claim = claim()
        if (returning?.isActive == true) return
        returning = scope.launch {
            lane.withLock(BrowserLane.Priority.PREFETCH) {
                if (account.visiting || !holds(claim)) return@withLock
                // Recheck the owner on a neutral page. Decide where to go only
                // afterwards: that load may already have restored the visible list.
                if (unsettled && !cleared(Site.home, claim)) return@withLock
                val target = foreground.value
                if (target != null) {
                    if (!rests(target)) go(target, claim, passive = true)
                } else if (path.isEmpty() || QUICK.any(path::startsWith) && path != Site.inbox.path) {
                    // Never leave a story or a chat running behind a local panel.
                    go(Site.home, claim)
                }
            }
        }
    }

    /** Like [at], but only while the screen wants the website at [place]. Reading on is not worth a move, or a wait. */
    suspend fun <T> here(place: Place, work: suspend () -> T): T? {
        val claim = claim()
        return lane.withLock(BrowserLane.Priority.PREFETCH) {
            if (!showing(place) || !go(place, claim, passive = true) || !showing(place)) return null
            coroutineScope {
                val job = async { pressing(work) }
                val leave = launch { foreground.first { it?.path != place.path }; job.cancel() }
                try { job.await() } catch (left: CancellationException) { currentCoroutineContext().ensureActive(); null } finally { leave.cancel() }
            }
        }
    }

    /** What the website holds of [place] is out of date, so the next time it is shown it is loaded again. */
    fun outdate(place: Place) { stale[place.path] = System.currentTimeMillis() }

    /** Messages that came before [back] may never have reached the website. Only a document that is asked for after it has them all. */
    fun missed(back: Long) { missed = maxOf(missed, back) }

    /**
     * Reads [place] again for what was missed, if nothing did so meanwhile and the reader is still there. A line that keeps breaking has
     * it read once a minute, and the last break is never left out.
     */
    fun catchUp(place: Place) {
        catching?.cancel()
        catching = scope.launch {
            delay((caught + 60_000 - SystemClock.elapsedRealtime()).coerceIn(0, 60_000))
            if (foreground.value != place || !owes(place.path)) return@launch
            caught = SystemClock.elapsedRealtime()
            // The load itself is not given up when the line breaks once more.
            scope.launch { renew(place) }
        }
    }

    /** Loads [place] again if it is out of date and still what the screen wants, but never while the reader is on the website itself. */
    suspend fun renew(place: Place) {
        val claim = claim()
        lane.withLock { if (foreground.value == place && !account.visiting) go(place, claim, passive = true) }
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
            visit?.let { (seen, closed) -> stale[seen.path] = System.currentTimeMillis(); closed.complete(Unit) }
        }
        if (place.direct && !(proven(claim) && desk.matchReader() && account.proof.value != 0L)) return false
        return holds(claim) && !account.visiting
    }

    /** The person changed, so nothing that was wanted or being waited for goes on. */
    fun drop() {
        generation++
        opening?.end()
        checking?.cancel()
        retried = null
        prepared = null
        pendingVisit?.cancel()
        foreground.value = Site.home
        wanted = Site.home
        left = null
        visit?.second?.cancel()
        visit = null
    }

    private suspend fun go(place: Place, claim: Claim, passive: Boolean = false): Boolean = withContext(NonCancellable) {
        fun current() = !passive || showing(place) && !account.stopped && !account.visiting
        if (place.story || !current() || !cleared(place, claim) || !current()) return@withContext false
        val began = SystemClock.elapsedRealtime()
        val there = if (path == place.path && !owes(path)) {
            proven(claim) && current() && (stands(place.path, claim, passive) ||
                moving { current() && recover(place.path, claim, ::current) && proven(claim) })
        } else moving { move(place.path, claim, passive, ::current) && proven(claim) }
        Journey.mark(if (there) "proven" else "miss", began)
        if (there) stood = account.proof.value
        there
    }

    /**
     * Whether the website is still at [path]. Every change of address ends the account proof, so an unbroken proof is answer enough.
     * Reels change their own address while they play, which is only looked into when they are in doubt.
     */
    private suspend fun stands(path: String, claim: Claim, passive: Boolean): Boolean {
        if (stood == account.proof.value) return true
        val own = path.startsWith("/reels/")
        if (own && stood != 0L) return true
        return moving { visitPath(path, own, passive) && proven(claim) }
    }

    // Cancelling openPath also tells the runtime to abandon a queued visit.
    // A dispatched move may still land, so its old address is no longer proof.
    private suspend fun visitPath(path: String, back: Boolean, passive: Boolean): Boolean {
        suspend fun visit() = try { Journey.mark("openPath"); session.openPath(PRIMARY, path, back) } catch (_: ClientFailure) { false }
        if (!passive) return visit()
        return coroutineScope {
            val request = async(start = CoroutineStart.UNDISPATCHED) { visit() }
            pendingVisit = request
            try {
                request.await()
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                stood = 0L
                false
            } finally { pendingVisit = null }
        }
    }

    private suspend fun move(path: String, claim: Claim, passive: Boolean = false, current: () -> Boolean = { true }): Boolean = moving {
        if (!holds(claim) || !current()) return@moving false
        if (owes(path)) return@moving recover(path, claim, current)
        if (trail.last() == path) return@moving true
        // Only go back one entry. Visiting an intermediate page would retire
        // every private watch and could reopen a chat the reader already left.
        val back = trail.size > 1 && trail[trail.lastIndex - 1] == path
        val arrived = visitPath(path, back, passive)
        if (!arrived) {
            // A failed visit may still have moved the site. Never trust the old route.
            trail.clear()
            trail.addLast("")
            stood = 0
            return@moving current() && recover(path, claim, current)
        }
        if (back) trail.removeLast() else {
            if (trail.size == 2) trail.removeFirst()
            trail.addLast(path)
        }
        true
    }

    /** The website ignored the move, so the address is loaded from the start. Its back entries are then unknown. */
    private suspend fun recover(path: String, claim: Claim, current: () -> Boolean = { true }): Boolean {
        // The first page says nothing about anyone. Any other address is only for whoever asked for it.
        if (path != Site.home.path && !holds(claim)) return false
        if (!net.on) {
            // Loading would only lose what the website still holds. The place counts as out of date until the connection is back.
            if (trail.last() != path) { trail.clear(); trail.addLast("") }
            stale[path] = System.currentTimeMillis()
            return false
        }
        val before = account.document()
        if (!current()) return false
        val began = System.currentTimeMillis()
        trail.clear()
        // Somebody else may be signed in since. Where the website is then is not known, and it is not taken anywhere for them.
        if (path != Site.home.path && !holds(claim)) { trail.addLast(""); return false }
        trail.addLast(path)
        account.replacing(before)
        Journey.mark("loadPath")
        val asked = try { session.loadPath(PRIMARY, path) } catch (_: ClientFailure) { false }
        if (!asked) {
            account.replacing("")
            trail.clear()
            trail.addLast("")
            return false
        }
        if (before.isNotEmpty() && !account.prove()) return false
        // What became out of date after this was asked for still is.
        loaded = began
        if ((stale[path] ?: Long.MAX_VALUE) <= began) stale -= path
        return true
    }

    /** Shows the real website at [place] until the reader closes it. [sheet] is asked for once the website is there. */
    suspend fun reveal(place: Place, sheet: suspend () -> WebsiteSheet): Boolean {
        // The reader asked for the real page, which is leave enough for the one story on it.
        val claim = claim(if (place.story) open(place.list) else null)
        return lane.withLock(BrowserLane.Priority.INTERACTION) {
            if (place.story) { if (!arrive(place, claim, 0)) { claim.pass?.end(); resume(); return false } }
            else if (!cleared(place, claim)) return false
            else if ((place.path != trail.last() || owes(place.path)) && !(move(place.path, claim) && proven(claim))) return false
            val words = sheet()
            if (!holds(claim) || account.visiting) { claim.pass?.end(); return false }
            departed()
            account.visiting = true
            val shown = try { session.showWebsite(PRIMARY, words) }
                catch (_: ClientFailure) { false }
            account.visiting = shown
            if (!shown) left = null
            shown
        }
    }

    /** The website, or the second page, is about to be the reader's. Their way back is theirs alone. */
    fun departed() { opening?.end(); if (left == null) left = reader() }

    private var visit: Pair<Place, CompletableDeferred<Unit>>? = null

    /** The same for a change the reader makes there. Returns once they have closed it, and then what was read of [place] is out of date. */
    suspend fun visit(place: Place, sheet: suspend () -> WebsiteSheet): Boolean {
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

    private companion object { val QUICK = listOf("/direct/", "/stories/", "/reels/") }
}
