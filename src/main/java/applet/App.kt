package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * One visited page. A new screen is a class with its own file: open it with [App.open].
 * Its scroll and choices live here, so they are still there when the reader comes back to it.
 */
@Stable
interface Screen {
    val key: String
    val direct: Boolean get() = false
    /** Where the hidden website should be while this screen is shown, or null to leave it alone. */
    val place: Place? get() = null
    @Composable fun Draw(app: App, live: Live)
    /** The page fills the screen, without the bottom bar. */
    val bare: Boolean get() = false
    /** The page comes up from the bottom, as a composer does, instead of in from the side. */
    val rises: Boolean get() = false
    /** The page lets the one below show through, as a photo does while it is dragged away. */
    val clear: Boolean get() = false
    /** The page draws under the clock itself. */
    val tall: Boolean get() = false
    /** The page is dark in every theme, so the clock above it is white. */
    val dark: Boolean get() = false
    /** Back closes something inside the page first. False when there is nothing to close. */
    fun back(): Boolean = false
    /** The same tab was tapped again at its first page. */
    suspend fun top(app: App) {}
    /** The reader left this page for good. */
    fun close(live: Live) {}
}

/** Something to be sure about before it happens. */
class Question(val title: String, val text: String, val yes: String, val run: () -> Unit)

class Toast(val text: String, val action: String?, val glyph: Glyph?, val run: () -> Unit)

/** What the applet holds while one session is open. */
@Stable
class Live(app: App, val session: Session, scope: CoroutineScope, floor: android.widget.FrameLayout) {
    val account: Account = Account(session, scope, app.net, { app.closeWebsite() }, app::belongs) { app.forget() }
    internal val drafts = DraftStore(app.context, app.accounts.current, account)
    val desk = Desk(session, account, scope, app.net, floor)
    val feeds = Feeds(session, account, desk.proof, scope)
    val web = WebPage(session, account, scope, app.net, feeds::known)
    val journal = Journal(session, app.accounts.handle)
    val actions = Actions(session, account, app.net, web, desk, feeds, journal, scope, { text, action, run -> app.tell(text, action, run = run) }) { app.reveal(Site.post(it.code), "Post") }
}

@Stable
class App(val context: Activity, val appearance: Appearance, val scope: CoroutineScope) {
    val accounts = Accounts(context.getSharedPreferences("accounts", Context.MODE_PRIVATE))
    val net by lazy(LazyThreadSafetyMode.NONE) { Net(context) }
    internal val alerts by lazy(LazyThreadSafetyMode.NONE) { Alerts(context, accounts.current) }
    internal val library by lazy(LazyThreadSafetyMode.NONE) { Library(context, accounts.current) }
    internal val mediaSettings by lazy(LazyThreadSafetyMode.NONE) { MediaSettings(context, accounts.current) }
    val autoplay get() = mediaSettings.autoplay.allows(net.wifi)
    val images by lazy(LazyThreadSafetyMode.NONE) { Images(context.applicationContext, scope, net) }
    val visits by lazy(LazyThreadSafetyMode.NONE) { Visits(scope) }
    val bars by lazy(LazyThreadSafetyMode.NONE) { Bars() }
    val playback by lazy(LazyThreadSafetyMode.NONE) { Playback(context.applicationContext, scope) }
    val speaker by lazy(LazyThreadSafetyMode.NONE) { Speaker(playback) }
    val outbox = Outbox(this)
    lateinit var picker: Picker
    var incoming by mutableStateOf<String?>(null)
    fun dismissLink() {
        incoming = null
        context.intent.data = null
    }
    var live by mutableStateOf<Live?>(null)
    /** The session ended. Only a new Activity can open another. */
    var ended by mutableStateOf(false)
    var sheet by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null)
        private set
    var question by mutableStateOf<Question?>(null)
        private set
    var toast by mutableStateOf<Toast?>(null)
        private set
    /** The website layer is over the applet. */
    var websiteContext by mutableStateOf<String?>(null)
    val away get() = websiteContext != null
    /** The reader can see the applet's window. */
    var shown by mutableStateOf(true)
    /** The applet is on screen, with nothing over it and the person proven. Only then does anything play or record. */
    val fronted get() = !accounts.switching && shown && !away && live?.account?.phase == Phase.READY && live?.account?.covered == false
    /** The microphone listens for this one. It ends with the applet's time on screen, even when nothing is drawn any more. */
    var recording: Recorder? = null
    lateinit var palette: Palette

    private val began = System.currentTimeMillis()

    /** A post that was on its way when the applet was closed may be public or not. The reader is told, and it is never sent again. */
    private suspend fun warn(live: Live) {
        val left = live.actions.pledges().ifEmpty { return }
        doubt(left.values.last(), " before the applet closed")
        snapshotFlow { fronted }.first { it }
        live.actions.redeem(left.keys)
    }

    fun begin(session: Session, floor: android.widget.FrameLayout): Live {
        val live = Live(this, session, scope, floor)
        this.live = live
        // These observations wait for proof in Feeds. Both can receive their first
        // batch before Home composes, even if the other list has not arrived.
        live.feeds.follow(Site.home.list)
        live.feeds.follow("tray")
        live.account.start()
        live.web.start()
        val navigation = visits
        scope.launch { snapshotFlow { navigation.top.place }.filterNotNull().filter { !it.desk }.collect { live.web.want(it) } }
        scope.launch { snapshotFlow { sheet != null || question != null || visits.top.run { clear && rises } }.collect(playback::veil) }
        // Once for each person proven here, as that person. Another account can be proven without a sign-in between, and ends the work for the last.
        scope.launch {
            snapshotFlow { live.account.self?.id.takeIf { live.account.phase == Phase.READY } }.collectLatest { owner ->
                if (owner != null) withContext(live.actions.scope.coroutineContext.minusKey(Job)) {
                    launch { live.actions.recover() }
                    warn(live)
                }
            }
        }
        // The connection is back. What could not be read meanwhile is asked for again.
        scope.launch {
            snapshotFlow { net.round }.filter { it > 0 }.collect {
                playback.again()
                live.feeds.again()
                live.account.again { live.web.back() }
            }
        }
        // The website lost its line for messages for a while. What came meanwhile is read again, but no other chat is opened.
        scope.launch {
            snapshotFlow { live.feeds.info("socket").value?.optLong("again") ?: 0L }.filter { it > began }.collect {
                live.web.outdate(Site.inbox)
                visits.top.place?.takeIf { !it.desk && it.path.startsWith("/direct/") }?.let { place -> live.web.again(place) }
            }
        }
        return live
    }

    /** Ends typing. The page below a new one stays composed, so its cursor would otherwise show through. */
    var rest: () -> Unit = {}

    fun open(screen: Screen) {
        if (visits.top.key == screen.key) return
        rest()
        sheet = null
        bars.show()
        visits.push(screen)
    }

    fun choose(tab: Tab) {
        when {
            tab.make == null -> reveal(tab.place, tab.label)
            tab != visits.tab -> { bars.show(); playback.stop(); visits.select(tab) }
            visits.stack.size > 1 -> { bars.show(); visits.reset().forEach(::closed) }
            else -> scope.launch { bars.show(); visits.top.top(this@App) }
        }
    }

    /** Back closes the nearest layer first. False when nothing is left to close. */
    fun back(): Boolean = when {
        accounts.switching -> true
        incoming != null && sheet == null && question == null -> { dismissLink(); true }
        question != null -> { question = null; true }
        sheet != null -> { sheet = null; true }
        visits.top.back() -> true
        visits.pop() -> { bars.show(); visits.leaving?.let(::closed); true }
        visits.tab != Tab.HOME -> { choose(Tab.HOME); true }
        else -> false
    }

    private fun closed(page: Screen) { if (!visits.holds(page.key)) live?.let(page::close) }

    fun show(content: @Composable ColumnScope.() -> Unit) { sheet = content }
    fun hide() { sheet = null }
    fun ask(title: String, text: String, yes: String, run: () -> Unit) { sheet = null; question = Question(title, text, yes, run) }
    fun answered() { question = null }

    fun tell(text: String, action: String? = null, glyph: Glyph? = null, run: () -> Unit = {}) { toast = Toast(text, action, glyph, run) }
    fun quiet(which: Toast) { if (toast === which) toast = null }

    fun website(title: String) = WebsiteSheet(title, color = palette.page.argb(), accent = palette.action.argb())

    /** Opens Instagram itself for what the applet does not draw. */
    fun reveal(place: Place, title: String) {
        val live = live ?: return
        sheet = null
        playback.stop()
        scope.launch { if (!live.web.reveal(place, title, palette)) tell("Couldn’t open Instagram") }
    }

    /** Signing in happens on Instagram. */
    fun signIn() {
        val live = live ?: return
        scope.launch { if (!live.web.signIn(website("Sign in to Instagram"))) tell("Couldn’t open Instagram") }
    }

    suspend fun closeWebsite() {
        val context = websiteContext ?: return
        try { live?.session?.showWebsite(context, false) } catch (_: ClientFailure) { }
    }

    fun send(place: Place) {
        sheet = null
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Site.address(place))
        context.startActivity(Intent.createChooser(send, null))
    }

    fun copy(text: String, said: String = "Copied") {
        sheet = null
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
        // Android 13 and later say this themselves.
        if (android.os.Build.VERSION.SDK_INT < 33) tell(said)
    }

    /** Another person, or nobody, is signed in. Nothing of the last one stays. */
    fun forget() {
        alerts.bind(null)
        library.bind(null)
        mediaSettings.bind(null)
        outbox.clear()
        live?.actions?.stop()
        live?.feeds?.clear()
        live?.desk?.retire()
        speaker.stop()
        playback.forget()
        images.forget()
        sheet = null
        question = null
        toast = null
        visits.clear()
    }

    /** Empties the stored pictures and films when they are not [owner]'s. The account can also change while the applet is closed. */
    fun belongs(owner: String?) {
        alerts.bind(owner)
        library.bind(owner)
        mediaSettings.bind(owner)
        images.limit(mediaSettings.cacheMiB)
        val store = context.getSharedPreferences("media", Context.MODE_PRIVATE)
        val name = owner?.let(::ownerKey).orEmpty()
        if (store.getString("owner", null) == name) return
        playback.forget()
        images.forget()
        store.edit().putString("owner", name).apply()
    }

    fun end() {
        outbox.clear()
        sheet = null
        question = null
        toast = null
        live = null
        websiteContext = null
        ended = true
        playback.stop()
    }
}

/** The five places in the bottom bar. A tab without [make] still opens Instagram. Give it its first page to make it native. */
enum class Tab(val label: String, val line: Glyph, val fill: Glyph, val place: Place, val make: (() -> Screen)?) {
    HOME("Home", Icons.Home, Icons.HomeFill, Site.home, { HomeScreen() }),
    DISCOVER("Discover", Icons.Search, Icons.SearchFill, Site.explore, { DiscoverScreen() }),
    REELS("Reels", Icons.Reels, Icons.ReelsFill, Site.reels, { ReelsScreen() }),
    INBOX("Inbox", Icons.Plane, Icons.PlaneFill, Site.inbox, { InboxScreen() }),
    ME("Me", Icons.Person, Icons.PersonFill, Site.settings, { ProfileScreen() })
}

/** Each tab's own pages. The page under the top one stays composed, so Back has nothing to build. */
@Stable
class Visits(private val scope: CoroutineScope) {
    var tab by mutableStateOf(Tab.HOME)
        private set
    // A tab owns its scrolling, text and pager state only after the reader visits it.
    private fun start(tab: Tab) = mutableStateListOf<Screen>().apply { tab.make?.let { add(it()) } }
    private val stacks = mutableStateMapOf<Tab, SnapshotStateList<Screen>>(Tab.HOME to start(Tab.HOME))
    val stack get() = stacks.getValue(tab)
    val top get() = stack.last()
    /** The page sliding away after Back. */
    var leaving by mutableStateOf<Screen?>(null)
        private set
    /** How far the top page, or the one that is leaving, covers the one below. */
    val cover = Animatable(1f)
    /** How far a newly chosen tab has faded in. */
    val fade = Animatable(1f)
    private var motion: Job? = null

    fun push(screen: Screen) {
        motion?.cancel()
        leaving = null
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            fade.snapTo(1f)
            cover.snapTo(0f)
            stack.add(screen)
            cover.animateTo(1f, Motion.page())
        }
    }

    /** Puts [screen] where the top page is, which only led to it. */
    fun swap(screen: Screen) { if (stack.isNotEmpty()) stack[stack.lastIndex] = screen }

    fun pop(): Boolean {
        if (stack.size < 2) return false
        motion?.cancel()
        leaving = stack.removeAt(stack.lastIndex)
        motion = scope.launch {
            fade.snapTo(1f)
            cover.animateTo(0f, Motion.page())
            leaving = null
            cover.snapTo(1f)
        }
        return true
    }

    /** The same page is open further down, and still needs what it reads. */
    fun holds(key: String) = stacks.values.any { stack -> stack.any { it.key == key } }

    /** Goes to the tab's first page and returns the pages that were closed. */
    fun reset(): List<Screen> {
        val closed = stack.drop(1)
        while (stack.size > 2) stack.removeAt(1)
        pop()
        return closed
    }

    fun select(next: Tab) {
        motion?.cancel()
        leaving = null
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            cover.snapTo(1f)
            fade.snapTo(0f)
            stacks.getOrPut(next) { start(next) }
            tab = next
            fade.animateTo(1f, androidx.compose.animation.core.tween(100))
        }
    }

    fun clear() {
        motion?.cancel()
        leaving = null
        tab = Tab.HOME
        stacks.clear()
        stacks[Tab.HOME] = start(Tab.HOME)
        scope.launch { cover.snapTo(1f); fade.snapTo(1f) }
    }
}
