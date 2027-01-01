package applet

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** [messages] is how many chats are unread, and only says that there are some while they are not [counted]. */
@Immutable
data class Self(val id: String, val handle: String, val name: String, val avatar: String, val activity: Int, val messages: Int, val counted: Boolean, val home: Boolean = false)

enum class Phase { STARTING, SIGN_IN, READY, STUCK }

/**
 * Who is signed in, and whether that is proven right now.
 *
 * Every move of the website ends the proof. [proof] is 0 without one and a new number with each fresh one, so
 * whatever reads private data collects it and starts again on each number.
 */
class Account(private val session: Session, private val scope: CoroutineScope, private val net: Net, private val signedIn: suspend () -> Unit, private val belongs: (String?) -> Unit, private val changed: () -> Unit) {
    var phase by mutableStateOf(Phase.STARTING)
        private set
    var self by mutableStateOf<Self?>(null)
        private set
    /** Private rows are hidden: the reader was away, or on the website, and may have changed account there. */
    var covered by mutableStateOf(false)
        private set
    private val current = MutableStateFlow(0L)
    val proof: StateFlow<Long> = current.asStateFlow()
    var verifiedScope: String? = null
        private set
    private var count = 0L
    private val proving = Mutex()
    private var profile: Job? = null
    /** Counts what may have changed the person. A proof that was begun before the last of these is worth nothing. */
    private var epoch = 0L

    /**
     * Since when, in milliseconds, nothing but a move that the applet asked for has ended the proof, or 0 while that isn't so. Such a move ends it as
     * well, and the same person is proven again behind it. When the website moves by itself, this starts over. Lives as long as the process.
     */
    var sure by mutableLongStateOf(0L)
        private set

    /** The applet itself is moving the page. A lost proof is expected and is taken again at the end of the move. */
    var moving = 0

    /** A move of the applet has arrived, and the website may still correct its address once. That belongs to the same move. */
    var settling = false

    /** Works that press something on the page, which may move it as well. */
    var pressing = 0

    /** The reader is on the website itself, where nothing can be proven until they come back. */
    var visiting = false

    /** The applet is not on screen. Nothing is proven until it is, because that would uncover it for nobody. */
    var stopped = false

    /** Called just before what is shown gets covered, while it can still be used. */
    var hiding: () -> Unit = {}

    private var hiddenSince = 0L
    private fun hide() {
        if (covered) return
        hiddenSince = android.os.SystemClock.elapsedRealtime()
        Journey.mark("cover")
        hiding()
        covered = true
    }

    fun start() {
        val started = SystemClock.elapsedRealtime()
        // This watch says nothing about the person. While it is open the host also reports moves the website makes.
        scope.launch {
            // It ends when the session does, which can be while it is still being opened. Only a session that lives on is watched again.
            while (session.failure.value == null) {
                try {
                    session.observeObjects(Query(PRIMARY, "session", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)).use { watch ->
                        watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.collectLatest { state ->
                            if (state !is FeedState.Rows) return@collectLatest
                            when (state.items.singleOrNull()?.value?.optJSONObject("value")?.optString("phase")) {
                                "ready" -> {
                                    if (phase == Phase.STARTING) Journey.mark("siteReady", started)
                                    if (phase == Phase.SIGN_IN || phase == Phase.STUCK) signedIn()
                                    first()
                                }
                                "signin" -> { forget(); belongs(null); phase = Phase.SIGN_IN }
                            }
                        }
                    }
                } catch (_: ClientFailure) { }
                delay(500)
            }
        }
        scope.launch {
            if (!net.on) phase = Phase.STUCK
            delay(20_000)
            // A first load that broke off mostly works the second time.
            if (phase == Phase.STARTING) retry()
        }
    }

    fun cover() {
        sure = 0
        shade()
    }

    private fun shade() {
        epoch++
        hide()
        current.value = 0
    }

    // A reload can keep answering at the old URL. Never publish a transient
    // proof to the UI or reopen all its private feeds for that document.
    private var outgoing = ""
    suspend fun document() = try { session.actionRevision(PRIMARY, "look", "document") } catch (_: ClientFailure) { "" }

    fun replacing(before: String) {
        outgoing = before
        doubt()
    }

    /** The next proof has to be a fresh one. */
    fun doubt() {
        epoch++
        if (moving == 0 && !settling) sure = 0
        current.value = 0
        if (phase == Phase.READY) hide()
    }

    fun lost() {
        if (phase != Phase.READY) { doubt(); return }
        if (moving == 0 && !settling) sure = 0
        shade()
        if (!visiting && moving == 0) scope.launch { prove() }
    }

    /** A busy phone can miss the first check while it is still starting. The same check then begins again at once, long before the page is loaded again. */
    private suspend fun first() { if (!prove() && phase == Phase.STARTING && !visiting && !stopped) prove() }

    /** Proves the account again and returns whether it is still the same person. */
    suspend fun prove(): Boolean = proving.withLock {
        if (current.value != 0L) return true
        // A person who was proven before is worth a longer wait than an error page over what they were reading.
        val verified = withTimeoutOrNull(if (self == null) 8_000 else 20_000) {
            var round = 0
            while (!visiting && !stopped) {
                val began = epoch
                // This is the whole check, and it also names the account. Without proof it answers nothing.
                val token = try { session.accountScope(PRIMARY) } catch (_: ClientFailure) { null }
                val ready = token != null && (outgoing.isEmpty() || document().let { it.isNotEmpty() && it != outgoing })
                val person = if (ready && began == epoch) read() else null
                if (person != null && token != null && began == epoch) {
                    return@withTimeoutOrNull person to token
                }
                // A page that only just moved mostly answers a moment later.
                delay(if (round++ < 5) 40 else 120)
            }
            null
        }
        if (verified == null) {
            if (phase == Phase.READY && !visiting && !stopped) {
                // A busy phone gets a second chance, but nothing private stays on screen meanwhile.
                if (covered) phase = Phase.STUCK else { hide(); scope.launch { delay(1_000); prove() } }
            }
            return false
        }
        val (found, token) = verified
        val before = self
        if (before != null && before.id != found.id) forget()
        outgoing = ""
        verifiedScope = token
        if (before?.id != found.id) {
            Journey.mark("ownerReady")
            belongs(verifiedScope)
            scope.launch {
                withTimeoutOrNull(2_000) { try { session.flushProfile() } catch (_: ClientFailure) { false } }
            }
        }
        self = found
        phase = Phase.READY
        if (covered) Journey.mark("uncover", hiddenSince)
        covered = false
        settling = false
        if (sure == 0L) sure = System.currentTimeMillis()
        current.value = ++count
        before == null || before.id == found.id
    }

    /** How long a line has to hold before the next break counts as the first one. */
    private val STEADY = 30_000L

    /** Reads the profile line once, then keeps it current until the proof ends. */
    private suspend fun read(): Self? {
        profile?.cancel()
        val first = CompletableDeferred<Self?>()
        val began = epoch
        profile = scope.launch {
            var wait = 400L
            while (true) {
                var since = 0L
                try {
                    session.observeObjects(Query(PRIMARY, "self", emptyMap(), "account", emptyList(), "private"), Bounds(0, 1)).use { watch ->
                        watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.collect { state ->
                            if (state !is FeedState.Rows) return@collect
                            val person = state.items.singleOrNull()?.value?.let(::self) ?: return@collect
                            val found = if (state.cached) person.copy(home = false) else person
                            if (since == 0L) since = SystemClock.elapsedRealtime()
                            if (!first.complete(found) && began == epoch && found.id == self?.id) self = found
                        }
                    }
                } catch (_: ClientFailure) { }
                // One that ends before it said anything is no proof. One that ends later is opened again, or the numbers would stand still.
                if (first.complete(null) || first.await() == null || began != epoch || session.failure.value != null) return@launch
                // One row and then the end is no sound line yet. Only one that held for a while begins with a short wait again.
                if (since != 0L && SystemClock.elapsedRealtime() - since >= STEADY) wait = 400
                delay(wait)
                if (began != epoch || session.failure.value != null) return@launch
                wait = (wait * 2).coerceAtMost(30_000)
            }
        }
        return withTimeoutOrNull(2_000) { first.await() }
    }

    private fun self(record: JSONObject): Self? {
        val value = record.optJSONObject("value") ?: return null
        val id = value.optString("id")
        if (id.isEmpty()) return null
        return Self(id, value.optString("handle"), value.optString("name").ifEmpty { value.optString("handle") }, value.optString("avatar"), value.optInt("activity"), value.optInt("messages"), value.optBoolean("counted"), value.optBoolean("home"))
    }

    /** The connection is back. [reload] brings the website to life when it broke off meanwhile. */
    suspend fun again(reload: suspend () -> Unit) {
        when (phase) {
            Phase.STUCK, Phase.STARTING -> retry()
            Phase.READY -> if (!visiting && !stopped) reload()
            Phase.SIGN_IN -> Unit
        }
    }

    fun retry() {
        if (!net.on) return
        phase = if (self == null) Phase.STARTING else Phase.READY
        scope.launch {
            // The page itself may never have loaded, and then asking it again would never help.
            val loaded = try { session.loadPath(PRIMARY, "/") } catch (_: ClientFailure) { false }
            if (!prove() && phase != Phase.SIGN_IN && (!loaded || phase == Phase.STARTING)) phase = Phase.STUCK
        }
    }

    /** Someone else is signed in, or nobody. Nothing of the last person may stay. */
    private fun forget() {
        epoch++
        sure = 0
        current.value = 0
        profile?.cancel()
        if (self != null) changed()
        self = null
        outgoing = ""
        verifiedScope = null
        covered = false
    }
}
