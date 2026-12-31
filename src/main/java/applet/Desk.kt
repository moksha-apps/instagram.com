package applet

import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.DesktopPage
import computer.nirvana.moksha.runtime.SiteOptions
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The second website page, laid out for a desktop. It exists only while something needs it. */
const val DESK = "desk"

/**
 * Instagram as a desktop browser gets it. A post with several photos or a film can only be made there.
 *
 * It costs as much memory as the first page, so it is opened for one piece of work with [use] and closed soon after.
 */
class Desk(private val session: Session, private val account: Account, private val scope: CoroutineScope, private val net: Net, private val floor: FrameLayout) {
    private val lane = Mutex()
    private var leaving: Job? = null
    private var readers = 0

    internal fun hold() {
        readers++
        leaving?.cancel()
    }

    internal fun release() {
        readers--
        if (readers == 0) idle(30_000)
    }

    private fun idle(wait: Long) {
        leaving?.cancel()
        if (readers == 0) leaving = scope.launch {
            delay(wait)
            lane.withLock { if (readers == 0) leave() }
        }
    }

    internal fun warm() {
        if (open || lane.isLocked || !net.on || account.covered) return
        scope.launch {
            hold()
            try { matchReader() } finally { release() }
        }
    }

    /** Only verify. Do not replace the document supporting an active operation. */
    internal suspend fun matchReader(): Boolean {
        // The page kept closing its own answer. Whoever waits is told once, and may then ask for another round.
        if (worn) { worn = false; return false }
        if (open && watch?.isActive == true) return prove()
        return lane.withLock {
            if (!net.on || !enter()) return@withLock false
            opened()
            true
        }
    }

    private var generation = 0L
    /** Called as soon as the page's proof ends, while what depends on it can still be used. */
    internal var ending: () -> Unit = {}
    internal fun lost() {
        generation++
        if (proven.value != 0L) ending()
        proven.value = 0
    }
    private var worn = false
    private var open = false
    private var used = false
    /** Where the page was left as it was found, so that it can be used there again without loading it. */
    private var at: Place? = null
    private var stays = true
    private var proofs = 0L
    private val proven = MutableStateFlow(0L)
    /** A new number each time the page has proven whose it is, and 0 while it is closed. */
    val proof: StateFlow<Long> = proven.asStateFlow()
    private var watch: Job? = null
    /** Runs each time the page is open and proven, before anything is done on it. */
    var opened: suspend () -> Unit = {}
    /**
     * Runs [work] with the page open at [place] and the same person signed in there. Null when it could not be opened.
     * What the last piece of work left on the page is gone after a reload. [keep] is for work that leaves nothing behind:
     * the page is then used as it is when it is there already, unless [anew], and stays open longer.
     */
    suspend fun <T> use(place: Place = Site.editProfile, keep: Boolean = false, anew: Boolean = false, work: suspend () -> T): T? = lane.withLock {
        leaving?.cancel()
        try {
            val there = net.on && enter() && (!anew && (keep && at == place || !used && (place == Site.editProfile || place == storyReader)) || fresh(place))
            at = null
            if (!there) return@withLock null
            if (account.proof.value == 0L || account.covered) return@withLock null
            used = true
            stays = keep
            opened()
            work().also { if (stays) at = place }
        }
        finally { idle(if (keep) 90_000 else 30_000) }
    }

    private var dismissal: CompletableDeferred<Unit>? = null
    val visiting get() = dismissal != null
    fun returned() { dismissal?.complete(Unit) }

    /** Keep the desktop page exclusive until the website sheet has closed. */
    suspend fun visit(place: Place, sheet: WebsiteSheet, current: () -> Boolean): Boolean {
        if (visiting || !place.desk) return false
        val closed = CompletableDeferred<Unit>()
        dismissal = closed
        return try {
            use(place, anew = true) {
                if (!current() || !session.showWebsite(DESK, sheet)) return@use false
                closed.await()
                true
            } == true
        } catch (_: ClientFailure) {
            false
        } finally { dismissal = null }
    }

    // Use the second browser for Stories so a site navigation never interrupts
    // the account proof that protects the foreground viewer.
    private val storyReader = Place("/", "story-reader", true)

    suspend fun story(place: Place, pass: Opening, seen: Boolean, most: Long, anew: Boolean,
                      enough: () -> Boolean, work: suspend () -> Unit): Boolean {
        val owner = account.verifiedScope ?: return false
        fun active() = pass.grants(place) && !account.stopped && !account.visiting &&
            !account.covered && account.verifiedScope == owner && account.proof.value != 0L
        if (!active()) return false
        suspend fun pictures(path: String, ms: Long) = withTimeoutOrNull(2_000) {
            session.control(DESK, "pictures", org.json.JSONObject().put("path", path).put("ms", ms), Json) { it == "true" }
        } == true
        return try {
            use(storyReader, keep = true, anew = anew) {
                if (!active() || enough()) return@use false
                try {
                    if (!pictures(if (seen) place.path else "", if (seen) most + 3_000 else 0) || !active()) return@use false
                    if (!session.openPath(DESK, place.path) || !active() || !prove() || !active()) return@use false
                    val left = if (place.until > 0) place.until * 1000 - System.currentTimeMillis() else most
                    withTimeoutOrNull(minOf(most, left)) { work() }
                    true
                } finally {
                    withContext(NonCancellable) { pictures("", 0) }
                }
            } == true
        } catch (_: ClientFailure) { false }
    }

    /** A hidden Story can keep advancing. Retire the borrowed page on viewer exit. */
    internal fun endStories() {
        scope.launch { lane.withLock { if (at == storyReader && readers == 0) leave() } }
    }

    /** Loads the page again, so that nothing half done is left on it. */
    suspend fun fresh(place: Place = Site.editProfile): Boolean {
        val loaded = try { session.loadPath(DESK, place.path) } catch (_: ClientFailure) { false }
        return loaded && prove()
    }

    /** Follows the page's word on whose it is. The watch ends whenever the proof does, and is then taken again. */
    private suspend fun follow() {
        var short = 0
        while (true) {
            proven.value = ++proofs
            val since = SystemClock.elapsedRealtime()
            try {
                session.observeObjects(Query(DESK, "upload", emptyMap(), "account", emptyList(), "private"), Bounds(0, 1)).use { watch ->
                    watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.collect { }
                }
            } catch (_: ClientFailure) { }
            lost()
            // A watch that ends at once each time would prove and lose the page for ever.
            short = if (SystemClock.elapsedRealtime() - since < 5_000) short + 1 else 0
            if (short == 5) { worn = true; return }
            delay(400L * (short + 1))
            // Whoever needs the page next opens it again, so this does not ask forever.
            var proved = false
            for (wait in longArrayOf(0, 1_000, 3_000, 10_000, 30_000)) { delay(wait); if (prove()) { proved = true; break } }
            if (!proved) return
        }
    }

    /** Another person, or nobody, is signed in. The page and all it said is given up at once. */
    fun retire() {
        watch?.cancel()
        lost()
        at = null
        stays = false
        used = true
        leaving?.cancel()
        leaving = scope.launch { lane.withLock { leave() } }
    }

    /** Proves that the page still belongs to the person the applet shows. The page says itself who that is. */
    suspend fun prove(patience: Long = 15_000): Boolean {
        val self = account.self?.id ?: return false
        val token = account.verifiedScope ?: return false
        return withTimeoutOrNull(patience) {
            while (true) {
                if (account.self?.id != self || account.verifiedScope != token) return@withTimeoutOrNull false
                val before = generation
                val desktop = try {
                    if (session.verifyAccount(DESK)) session.accountScope(DESK) else null
                } catch (_: ClientFailure) { null }
                if (desktop == token && matchingViewer(self, token, viewer(), desktop) && before == generation) break
                delay(150)
            }
            val valid = account.self?.id == self && account.verifiedScope == token &&
                account.proof.value != 0L && !account.covered
            if (valid && proven.value == 0L && watch?.isActive == true) proven.value = ++proofs
            valid
        } == true
    }

    /** Whose page it is, from the page's own private value. */
    private suspend fun viewer(): String? = try {
        session.observeObjects(Query(DESK, "upload", emptyMap(), "account", emptyList(), "private"), Bounds(0, 1)).use { watch ->
            withTimeoutOrNull(2_000) {
                watch.states.firstOrNull { it is FeedState.Rows && it.items.isNotEmpty() || it is FeedState.Closed || it is FeedState.Failed }
                    .let { it as? FeedState.Rows }?.items?.singleOrNull()?.value?.optJSONObject("value")?.optString("me")
            }
        }
    } catch (_: ClientFailure) { null }

    private suspend fun enter(): Boolean {
        if (!open) try {
            session.mount(DESK, floor, View(floor.context), android.graphics.Color.BLACK, SiteOptions(desktop = DesktopPage())) { }
            open = true
        } catch (_: ClientFailure) { return false }
        return prove().also { matched ->
            if (matched) {
                if (watch?.isActive != true) watch = scope.launch(start = CoroutineStart.UNDISPATCHED) { follow() }
            } else leave()
        }
    }

    private suspend fun leave() {
        if (!open) return
        watch?.cancel()
        lost()
        at = null
        try { if (session.unmount(DESK)) { open = false; used = false; floor.removeAllViews() } } catch (_: ClientFailure) { }
    }
}
