package applet

import android.view.View
import android.widget.FrameLayout
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.DesktopPage
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** The second website page, laid out for a desktop. It exists only while something needs it. */
const val DESK = "desk"

/**
 * Instagram as a desktop browser gets it. A post with several photos or a film can only be made there.
 *
 * It costs as much memory as the first page, so it is opened for one piece of work with [use] and closed soon after.
 */
class Desk(private val session: Session, private val account: Account, private val scope: CoroutineScope, private val floor: FrameLayout) {
    private val lane = Mutex()
    private var leaving: Job? = null
    private var open = false
    private var used = false
    private var watch: Job? = null
    private val state = MutableStateFlow(JSONObject())
    /** What the page last said about the post it is making. */
    val upload: StateFlow<JSONObject> = state.asStateFlow()

    /** Runs [work] with the page open at [place] and the same person signed in there. Null when it could not be opened. */
    suspend fun <T> use(place: Place = Site.editProfile, work: suspend () -> T): T? = lane.withLock {
        leaving?.cancel()
        try {
            // What the last piece of work left open is gone after a reload.
            if (enter() && (!used && place == Site.editProfile || fresh(place))) { used = true; work() } else null
        }
        finally { leaving = scope.launch { delay(30_000); lane.withLock { leave() } } }
    }

    /** Loads the page again, so that nothing half done is left on it. */
    suspend fun fresh(place: Place = Site.editProfile): Boolean {
        val loaded = try { session.loadPath(DESK, place.path) } catch (_: ClientFailure) { false }
        state.value = JSONObject()
        return loaded && prove()
    }

    /** Follows the page's word on the post. The watch ends whenever the proof does, and is then taken again. */
    private suspend fun follow() {
        while (true) {
            try {
                session.observe(Query(DESK, "upload", emptyMap(), "account", emptyList(), "private"), Bounds(0, 1)) { JSONObject(it) }.use { watch ->
                    watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.collect { now ->
                        (now as? FeedState.Rows)?.items?.singleOrNull()?.value?.optJSONObject("value")?.let { state.value = it }
                    }
                }
            } catch (_: ClientFailure) { }
            delay(400)
            prove()
        }
    }

    /** Proves that the page still belongs to the person the applet shows. */
    suspend fun prove(patience: Long = 15_000): Boolean {
        val self = account.self?.id ?: return false
        return withTimeoutOrNull(patience) {
            while (true) {
                if (try { session.verifyAccount(DESK) } catch (_: ClientFailure) { false }) break
                delay(150)
            }
            account.self?.id == self
        } == true
    }

    private suspend fun enter(): Boolean {
        if (!open) try {
            session.mount(DESK, floor, View(floor.context), android.graphics.Color.BLACK, DesktopPage()) { }
            open = true
        } catch (_: ClientFailure) { return false }
        return prove().also { if (it) { if (watch?.isActive != true) watch = scope.launch { follow() } } else leave() }
    }

    private suspend fun leave() {
        if (!open) return
        watch?.cancel()
        state.value = JSONObject()
        try { if (session.unmount(DESK)) { open = false; used = false; floor.removeAllViews() } } catch (_: ClientFailure) { }
    }
}
