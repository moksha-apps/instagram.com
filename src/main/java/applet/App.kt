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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

/**
 * One visited page. A new screen is a class with its own file: open it with [App.open].
 * Its scroll and choices live here, so they are still there when the reader comes back to it.
 */
@Stable
interface Screen {
    val key: String
    val direct: Boolean get() = false
    /** A [direct] page that may stay built, out of sight, while another tab is open. What it shows still waits for the proof each time. */
    val rests: Boolean get() = false
    /** Something here waits until both pages are known to be the reader's, while the rest of the page is shown before that. */
    fun waits(live: Live): Boolean = false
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
    /** Back now closes something inside the page, so the page itself does not follow the finger. */
    val inner: Boolean get() = false
    /** The page itself draws [Checking] until both pages are known to be the reader's. */
    val checks: Boolean get() = false
    /** The leave this whole page needs, when it came from a post that not everybody may see. Without it nothing of the page is drawn. */
    val grant: Grant? get() = null
    /** The leave for what is in front on the page, where it shows one person after the other. Whatever is opened over it takes it along. */
    val facing: Grant? get() = grant
    /** The leave [post] needs on this page. Whatever is opened from the post takes it along. */
    fun grants(post: Post): Grant? = grant
    /** What the page grows out of and goes back into, as named by [origin]. Null for a page that slides in. */
    val grows: String? get() = null
    /** The page is dark in every theme, so the clock above it is white. */
    val dark: Boolean get() = false
    /** Back closes something inside the page first. False when there is nothing to close. */
    fun back(): Boolean = false
    /** The same tab was tapped again at its first page. */
    suspend fun top(app: App) {}
    /** The reader left this page for good. What is its own ends here, also while the same page is still open further down. */
    fun end(live: Live) {}
    /** The last page with this [key] is gone, and with it what they shared. */
    fun close(live: Live) {}
}

/** Something to be sure about before it happens. */
class Question(val title: String, val text: String, val yes: String, val run: () -> Unit, val no: String = "Cancel", val danger: Boolean = true, val other: String = "", val also: () -> Unit = {},
               val refuse: () -> Unit = {}, val loss: Boolean = false, val ready: () -> Boolean = { true }, val body: (@Composable ColumnScope.() -> Unit)? = null) {
    private val since = System.nanoTime()
    /** Long enough on the screen that a tap is meant for it, and not for what was there before. A loss waits for that. */
    val settled get() = !danger && !loss || System.nanoTime() - since > 500_000_000
}

/** What the Back gesture is about to close. */
enum class Layer { QUESTION, SHEET, PAGE }

/** A short message. One that [warns] is shown at once and stays until it was seen. Any other is only for now. */
class Toast(val text: String, val action: String?, val glyph: Glyph?, internal var run: () -> Unit, val warns: Boolean = false, internal val paired: Boolean = false, internal val proven: Int = 0,
            /** What its button acts on. The same words about something else are another message. */
            internal val key: String = "",
            /** It takes back what the reader just did, so it waits until it was seen. */
            internal val undoes: Boolean = false)

/** What the applet holds while one session is open. */
@Stable
class Live(val app: App, val session: Session, scope: CoroutineScope, floor: android.widget.FrameLayout) {
    val account: Account = Account(session, scope, app.net, { app.closeWebsite() }, app::belongs) { app.forget() }
    internal val drafts = DraftStore(app.context, app.accounts.current, account)
    val desk = Desk(session, account, scope, app.net, floor)
    val feeds = Feeds(session, account, desk.proof, scope)
    val web = WebPage(session, account, scope, app.net, desk, feeds::known, feeds::holds) { place ->
        val page = app.visits.top
        app.fronted && page.place == place && place != Site.typing &&
            (page !is CommentsScreen || !page.sending && page.field.text.isEmpty()) &&
            (page !is ChatScreen || !page.sending && page.draft.text.isEmpty() && page.to == null)
    }
    val journal = Journal(session, app.accounts.handle)
    val actions = Actions(session, account, app.net, web, desk, feeds, journal, scope, { text, action, run -> app.warn(text, action, run = run) }, app::review) { effect, place -> app.finish(effect, place) }
}

@Stable
class App(val context: Activity, val appearance: Appearance, val scope: CoroutineScope) {
    val accounts = Accounts(context).also { it.self = { live?.account?.run { self.takeIf { phase == Phase.READY } } } }
    val net by lazy(LazyThreadSafetyMode.NONE) { Net(context) }
    /** What the applet keeps on this phone for the people of the open account. The next three all read and write through it. */
    internal val store by lazy(LazyThreadSafetyMode.NONE) {
        Store(context, mediaFile(accounts.current)).also { it.refused = { warn("That can’t be kept. Your settings on this phone can’t be read.", AGAIN) { reread() } } }
    }
    internal val alerts by lazy(LazyThreadSafetyMode.NONE) { Alerts(store) }
    internal val library by lazy(LazyThreadSafetyMode.NONE) { Library(store) }
    internal val mediaSettings by lazy(LazyThreadSafetyMode.NONE) { MediaSettings(store) }
    val autoplay get() = mediaSettings.autoplay.allows(net.wifi)
    /** How wide a picture in a list may be to fill [width] pixels. Less on mobile data, when the reader wants that. */
    internal fun wide(width: Int) = if (mediaSettings.fullOnWifi && !net.wifi) minOf(width, 640) else width
    val images by lazy(LazyThreadSafetyMode.NONE) { Images(context.applicationContext, scope, net) }
    internal var chatWallpaper by mutableStateOf<ImageBitmap?>(null)
    val visits by lazy(LazyThreadSafetyMode.NONE) { Visits(scope) }
    val bars by lazy(LazyThreadSafetyMode.NONE) { Bars() }
    val playback by lazy(LazyThreadSafetyMode.NONE) { Playback(context.applicationContext, scope).also { it.voice.refused = { stuck -> warn(if (stuck) "The last sound couldn’t be stopped, so no other can start. Close the applet and open it again." else "The sound couldn’t be turned on. The connection may be slow, or another app is using it. Press the button again to try.") } } }
    var speaker by mutableStateOf(Speaker { playback })
        private set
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
    var menu by mutableStateOf<Popover?>(null)
        private set
    private val warnings = mutableStateListOf<Toast>()
    /** The way back from the reader's last change. Only their next change takes its place. */
    private var undone by mutableStateOf<Toast?>(null)
    /** The newest thing said that is no warning. */
    var notice by mutableStateOf<Toast?>(null)
        private set
    /** What the short message says now. Warnings come first, in their order. */
    val toast get() = warnings.firstOrNull { !barred(it) } ?: undone?.takeIf { !barred(it) } ?: notice?.takeIf { !barred(it) }
    /** The website layer is over the applet. */
    var websiteContext by mutableStateOf<String?>(null)
    val away get() = websiteContext != null
    /** The reader can see the applet's window. */
    var shown by mutableStateOf(true)
    /** The window also has the reader's attention, so something may start by itself. A question of the system takes it away. */
    var resumed by mutableStateOf(true)
    /** The applet is on screen, with nothing over it and the person proven. Only then does anything play. */
    val fronted get() = present && resumed
    /** The same without [resumed], for what may stay on screen behind a question of the system. */
    val present get() = !accounts.switching && shown && !away && live?.account?.phase == Phase.READY && live?.account?.covered == false
    lateinit var palette: Palette

    private val began = System.currentTimeMillis()

    fun begin(session: Session, floor: android.widget.FrameLayout): Live {
        val live = Live(this, session, scope, floor)
        this.live = live
        // An account was chosen. Until then nothing that was stored is changed or deleted.
        appearance.settle()
        images.begin()
        // These observations wait for proof in Feeds. Both can receive their first
        // batch before Home composes, even if the other list has not arrived.
        live.feeds.follow(Site.home.list)
        live.feeds.follow("tray")
        live.account.start()
        live.web.start()
        val navigation = visits
        scope.launch { snapshotFlow { navigation.top.place }.collectLatest { place ->
            live.web.pause()
            if (place == null || place.desk || place.story) return@collectLatest
            // Start discussion and inbox checks during entry, before the controls settle.
            if (!navigation.top.direct && !place.direct && navigation.top !is CommentsScreen)
                withTimeoutOrNull(800) { snapshotFlow { navigation.still }.first { it } }
            if (navigation.top.place == place) live.web.want(place)
        } }
        scope.launch { snapshotFlow { sheet != null || question != null || visits.top.run { clear && rises } }.collect(playback::veil) }
        scope.launch { snapshotFlow { menu != null || incoming != null }.collect { if (it) playback.hush() } }
        // Once for each person proven here, as that person. Another account can be proven without a sign-in between, and ends the work for the last.
        scope.launch {
            snapshotFlow { live.account.self?.id.takeIf { live.account.phase == Phase.READY } }.collectLatest { owner ->
                if (owner != null) withContext(live.actions.scope.coroutineContext.minusKey(Job)) {
                    live.actions.recover()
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
        // The website lost its line for messages for a while. Any page of Messages it shows after that is loaded once more first.
        scope.launch {
            snapshotFlow { live.feeds.info("socket").value?.optLong("back") ?: 0L }.filter { it > began }.collect { back ->
                live.web.missed(back)
                // Only the page that is open now is read by itself. One the reader goes to later is read then, and if the website was
                // loaded meanwhile there is nothing left to do.
                visits.top.place?.takeIf { !it.desk && it.direct }?.let(live.web::catchUp)
            }
        }
        // A message came for a chat that is not in the list, or some may have been missed. The list is read once more on the next visit.
        scope.launch {
            snapshotFlow { live.feeds.info("socket").value?.optLong("old") ?: 0L }.filter { it > began }.collect { live.web.outdate(Site.inbox) }
        }
        return live
    }

    val gestures = Gestures()
    /** Ends typing. The page below a new one stays composed, so its cursor would otherwise show through. */
    var rest: () -> Unit = {}

    fun open(screen: Screen) {
        if (visits.top.key == screen.key) return
        rest()
        sheet = null
        bars.show()
        visits.push(screen)
    }

    /** Opens search itself, ready to type. The Discover tab may still show an earlier search. */
    fun seek() = open(DiscoverScreen(""))

    fun choose(tab: Tab) {
        rest()
        when {
            tab.make == null -> reveal(tab.place, tab.label)
            tab != visits.tab -> { bars.show(); playback.leave(); images.settle(); visits.select(tab) }
            visits.stack.size > 1 -> { bars.show(); visits.reset().forEach(::closed) }
            else -> scope.launch { bars.show(); visits.top.top(this@App) }
        }
    }

    private val pull = Animatable(0f)
    private var pulled: Layer? = null
    /** The one thing that moves [pull]. */
    private var pulling: Job? = null
    /** The gesture before is over, and what it pulled is on its way back or away. */
    private var settling = false
    private var closing = false
    /** Which side the finger came from: 1 from the start, -1 from the end. */
    var side = 1f
        private set

    /** How far the Back gesture has come for [layer], from 0 to 1. Read it only while drawing. */
    fun peeked(layer: Layer) = if (pulled == layer) pull.value else 0f

    fun peek(part: Float, left: Boolean) {
        // The page that was just closed goes first.
        if (closing) return
        if (settling) { settling = false; pulled = null }
        if (pulled == null) {
            side = if (left) 1f else -1f
            pulled = when {
                hidden || accounts.switching || incoming != null || menu != null -> null
                question != null -> Layer.QUESTION
                sheet != null -> Layer.SHEET
                visits.stack.size > 1 && visits.leaving == null && !visits.top.inner -> Layer.PAGE
                else -> null
            }
        }
        if (pulled != null) pull { pull.snapTo(part) }
    }

    /** The gesture ended. A closed page keeps its place under the finger until it is gone. */
    fun unpeek(done: Boolean) {
        val layer = pulled ?: return
        if (closing || settling) return
        settling = true
        closing = done && layer == Layer.PAGE
        pull {
            if (closing) snapshotFlow { visits.leaving }.first { it == null } else pull.animateTo(0f, Motion.settle())
            pull.snapTo(0f)
            pulled = null
            settling = false
            closing = false
        }
    }

    private fun pull(move: suspend () -> Unit) { pulling?.cancel(); pulling = scope.launch { move() } }

    private val spots = HashMap<String, androidx.compose.ui.layout.LayoutCoordinates>()
    internal fun placed(id: String, at: androidx.compose.ui.layout.LayoutCoordinates) { spots[id] = at }
    internal fun lost(id: String, at: androidx.compose.ui.layout.LayoutCoordinates?) { if (spots[id] === at) spots.remove(id) }
    /** Where [id] is drawn now, or null when it is not on screen. */
    fun where(id: String): androidx.compose.ui.geometry.Rect? = spots[id]?.takeIf { it.isAttached }?.boundsInWindow()?.takeIf { it.width > 8f && it.height > 8f }

    /** An account is opening, or Instagram has not answered for it. Home's own bar and tabs are drawn, and what needs a person is disabled. */
    internal val waiting get() = !ended && accounts.unsure == null && live?.account?.phase.let { it == null || it == Phase.STARTING || it == Phase.STUCK }

    /** The pages of a known person are kept under a cover, because it is not proven that they are still the one signed in. */
    internal val hidden get() = live?.account?.run { self != null && (covered || phase == Phase.STUCK) } == true

    /** Back closes the nearest layer first. False when nothing is left to close. */
    fun back(): Boolean = if (hidden) waits() else rest().let { when {
        accounts.switching -> true
        incoming != null && sheet == null && question == null -> { dismissLink(); true }
        menu != null -> { menu = null; true }
        question != null -> { answered(); true }
        sheet != null -> { hide(); true }
        visits.top.run { grant?.allowed != false && back() } -> true
        visits.pop() -> { bars.show(); visits.leaving?.let(::closed); true }
        visits.tab != Tab.HOME -> { choose(Tab.HOME); true }
        accounts.from != null && live?.account?.self == null -> { accounts.cancel(this); true }
        else -> false
    } }

    /** What lies under the cover stays as it is, with the words typed there. A check that failed lets the reader leave the applet, which goes on behind. */
    private fun waits(): Boolean {
        if (live?.account?.phase == Phase.STUCK) context.moveTaskToBack(true)
        return true
    }

    internal fun closed(page: Screen) { live?.run { page.end(this); if (!visits.holds(page.key)) page.close(this); feeds.left(page) } }

    /** How many sheets, questions and menus are drawn, also those on their way out. Until they are gone the pages stay out of reach. */
    internal var over by mutableIntStateOf(0)

    /** The page a sheet, question or menu was opened over. It ends with that, and never comes back by itself. */
    private var under: Screen? = null
    /**
     * The sheets, questions and menus that need both of the reader's pages, as everything in Direct does. Each stays here until
     * nothing of it is drawn any more, because one on its way out still shows what is in it.
     */
    private val pairs: MutableSet<Any> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())
    /** Those of [pairs] that lost a page. Nothing more of them is drawn. */
    internal var lapsed by mutableStateOf<Set<Any>>(emptySet())
        private set
    /** Nothing of [layer] is drawn any more. */
    internal fun left(layer: Any) { if (!holds(layer)) { pairs.remove(layer); terms.remove(layer) } }
    private fun holds(layer: Any) = layer === sheet || layer === question || layer === menu
    /** What has to stay true for each of them, such as the leave to see the post it is about. One that opens from another needs all that the other needs. */
    private val terms: MutableMap<Any, List<() -> Boolean>> = java.util.IdentityHashMap()
    /** The one place that says whether anything of a sheet, question or menu may be drawn, also while it is on its way out. */
    internal fun barred(layer: Any) = layer in lapsed || terms[layer]?.any { !it() } == true || layer is Toast && layer.paired && layer.proven != proofs
    /** Goes up when either of the reader's pages stops being known, and with it goes every message that needed both. */
    private var proofs by mutableIntStateOf(0)
    /** What was [barred] is gone for good, so it doesn't come back when the leave does. Words typed there are kept. */
    internal fun bar(layer: Any) {
        if (layer !in lapsed) lapsed = lapsed + layer
        if (layer === sheet || layer === question) typing = null
        if (layer === sheet) sheet = null
        if (layer === question) question = null
        if (layer === menu) menu = null
    }
    /** No host holds [layer] any more, or it opens anew. */
    internal fun settled(layer: Any?) { if (layer != null && layer in lapsed) lapsed = lapsed.minus(layer) }
    /** Goes up when what was open had to go at once, so that nothing of it is drawn on its way out. */
    internal var cast by mutableIntStateOf(0)
        private set
    private val typed = HashMap<String, androidx.compose.foundation.text.input.TextFieldState>()
    /** Which of [typed] belongs to what is open now. */
    private var typing: String? = null

    /** Nothing opens over a page that may not be shown just now, and nothing [paired] while one of the reader's pages is unknown. What asked for it was started before that. */
    private fun opens(layer: Any, paired: Boolean = false, about: Post? = null, still: (() -> Boolean)? = null, by: Grant? = visits.top.facing, again: () -> Unit = {}): Boolean {
        if (hidden) return false
        val page = visits.top
        if ((paired || page.direct && !page.checks) && live?.desk?.proof?.value == 0L) {
            if (paired && !page.direct) warn("Still checking whose this is", AGAIN, run = again)
            return false
        }
        if (over == 0) { pairs.retainAll(::holds); terms.keys.retainAll(::holds) }
        val needs = (terms.values.flatten() + listOfNotNull(by, about?.let(page::grants)).map { it.stands } + listOfNotNull(still)).distinct()
        if (needs.any { !it() }) return false
        if (needs.isEmpty()) terms.remove(layer) else terms[layer] = needs
        if (paired || page.direct) pairs.add(layer) else pairs.remove(layer)
        settled(layer)
        under = page
        typing = null
        return true
    }

    /** The words typed into the sheet or question that is about to open. They outlive it when it was taken away, and go when the reader closes it. */
    internal fun words(id: String, start: String = ""): androidx.compose.foundation.text.input.TextFieldState = typed.getOrPut(id) { androidx.compose.foundation.text.input.TextFieldState(start) }
    internal fun keeps(id: String) { if (sheet != null || question != null) typing = id }
    private fun done() { typing?.let(typed::remove); typing = null }

    /**
     * Whose pages these are is not proven any more, for Direct alone when [direct] is set. What was open over them is gone for good,
     * and so is what was just closing. What needs only the first page goes on when the second is lost.
     */
    internal fun unproven(direct: Boolean = false) {
        proofs++
        warnings.removeAll(::barred)
        if (notice?.let(::barred) == true) notice = null
        if (undone?.let(::barred) == true) undone = null
        if (!direct) {
            if (sheet == null && question == null && menu == null && over == 0) return
            dismiss()
            cast++
        } else if (pairs.isNotEmpty()) {
            lapsed = lapsed + pairs
            fun lost(layer: Any?) = layer != null && layer in pairs
            if (lost(sheet) || lost(question)) typing = null
            if (lost(sheet)) sheet = null
            if (lost(question)) question = null
            if (lost(menu)) menu = null
        }
    }

    private fun dismiss() { typing = null; under = null; sheet = null; question = null; menu = null }

    init { visits.moved = { if (under != null && under !== visits.top) dismiss() } }

    /** [paired] is for what belongs to the reader's drafts, wherever it opens. It goes when the leave to see the post it is [about] does, or as soon as it is not so [still]. [by] is the leave it was opened with, when the page has several. */
    fun show(paired: Boolean = false, about: Post? = null, still: (() -> Boolean)? = null, by: Grant? = visits.top.facing, content: @Composable ColumnScope.() -> Unit) { rest(); if (opens(content, paired, about, still, by) { show(paired, about, still, by, content) }) sheet = content }
    fun hide() { done(); sheet = null }
    fun menu(from: Spot, content: @Composable ColumnScope.() -> Unit) { rest(); Popover(from.bounds, content = content).let { if (opens(it)) menu = it } }
    /** A closer look at the picture named [id] while it is held. It goes as soon as it is not so [still]. See [Modifier.origin]. */
    fun peek(id: String, about: Post? = null, still: (() -> Boolean)? = null, content: @Composable ColumnScope.() -> Unit) { rest(); Popover(where(id) ?: androidx.compose.ui.geometry.Rect.Zero, true, content).let { if (opens(it, about = about, still = still)) menu = it } }
    fun shut() { menu = null }
    /** [danger] marks an answer that destroys something. [no] can say it in kinder words than Cancel, and [other] offers a middle way, which destroys something when [loss] is set. */
    fun ask(title: String, text: String, yes: String, no: String = "Cancel", danger: Boolean = true, other: String = "", also: () -> Unit = {}, refuse: () -> Unit = {}, loss: Boolean = false, ready: () -> Boolean = { true },
            paired: Boolean = false, body: (@Composable ColumnScope.() -> Unit)? = null, run: () -> Unit) {
        rest()
        val asked = Question(title, text, yes, run, no, danger, other, also, refuse, loss, ready, body)
        if (!opens(asked, paired) { ask(title, text, yes, no, danger, other, also, refuse, loss, ready, paired, body, run) }) return
        sheet = null
        menu = null
        question = asked
    }
    /** Something to know, with nothing to decide. */
    fun note(title: String, text: String) = ask(title, text, "OK", "", false) { }
    fun answered() { done(); question = null }

    /** Says that something went as asked, or is new. It may be left out when there is no room for it. [paired] is for whatever holds something from Direct or acts on it. */
    fun tell(text: String, action: String? = null, glyph: Glyph? = null, paired: Boolean = false, run: () -> Unit = {}) { if (!paired || pair()) notice = Toast(text, action, glyph, run, false, paired, proofs) }
    /** Says what the reader just changed on this phone, with [run] to take it back. */
    fun undo(text: String, paired: Boolean = false, run: () -> Unit) {
        if (paired && !pair()) return
        undone = Toast(text, "Undo", null, run, false, paired, proofs, undoes = true)
        notice = null
    }
    private fun pair() = live?.run { !account.covered && desk.proof.value != 0L } == true
    /** Says that something didn't happen, or that words may be lost. Nothing said later takes its place. [key] names what its button acts on. */
    fun warn(text: String, action: String? = null, paired: Boolean = false, key: String = "", run: () -> Unit = {}) {
        if (paired && !pair()) return
        // One that is said again stays the same message, so it doesn't hold up the next one for longer.
        val same = warnings.firstOrNull { it.text == text && it.key == key && it.action == action && it.paired == paired }
        if (same != null) same.run = run else warnings += Toast(text, action, null, run, true, paired, proofs, key)
        // What was still being done has now failed.
        if (notice?.text?.endsWith("…") == true) notice = null
    }
    fun quiet(which: Toast) { if (warnings.remove(which)) return; if (undone === which) undone = null else if (notice === which) notice = null }
    private fun mute() { warnings.clear(); notice = null; undone = null }
    /** The button of [which] works once, and only for as long as the message stands. */
    fun take(which: Toast) { if (toast === which) { quiet(which); which.run() } }

    internal class VisitOffer(val title: String, val message: String, val current: () -> Boolean, val go: () -> Unit)
    internal var offer by mutableStateOf<VisitOffer?>(null)

    internal fun requestVisit(title: String, reason: String, authentication: Boolean = false, proceed: () -> Unit) {
        val reader = live ?: return
        val scope = reader.account.verifiedScope
        val phase = reader.account.phase
        val page = visits.top
        val account = accounts.current
        fun current() = live === reader && !away && shown && accounts.current == account && visits.top === page &&
            reader.account.verifiedScope == scope && reader.account.phase == phase &&
            (authentication || present && (!page.direct || reader.desk.proof.value != 0L))
        if (offer != null || !current()) return
        rest()
        offer = VisitOffer(title, reason, ::current, proceed)
    }

    fun website(title: String, detail: String = "") = WebsiteSheet(title, detail, color = palette.page.argb(), accent = palette.action.argb())

    /** Opens Instagram itself for what the applet does not draw. */
    fun reveal(place: Place, title: String, detail: String = "You’re on the real page. Close to come back.") {
        val live = live ?: return
        if (place.over) return warn("This story has ended")
        requestVisit("Open Instagram?", "The applet can’t show the full page for “$title”. Continue on instagram.com to see it.") {
            hide()
            shut()
            playback.leave()
            scope.launch { if (!live.web.reveal(place.copy(desk = false)) { website(title, detail) }) warn("Couldn’t open Instagram") }
        }
    }

    /** Opens [place] in Instagram's own app, for what its website doesn't have. The reader is told when the phone lacks that app. */
    fun outside(place: Place) {
        hide()
        val open = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Site.address(place))).setPackage(INSTAGRAM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(open) } catch (_: android.content.ActivityNotFoundException) { warn("Instagram’s app isn’t on this phone") }
    }

    /** Signing in happens on Instagram. */
    fun signIn() {
        val live = live ?: return
        val sheet = when {
            live.account.phase == Phase.STUCK -> website("Security check", "Instagram may want to check it’s you. Finish here and the applet carries on by itself.")
            accounts.from != null -> website("Add an account", accounts.staying)
            else -> website("Sign in", "This is the real instagram.com page. Moksha doesn’t read or keep what you type here.")
        }
        requestVisit("Continue on instagram.com?", sheet.detail, authentication = true) {
            scope.launch {
                if (!accounts.shows()) warn(if (accounts.damaged) "Nobody has signed in to this account yet. ${Accounts.PARTLY}" else "Couldn’t open the sign-in page. Try again.")
                else if (this@App.live === live && !live.web.signIn(sheet)) warn("Couldn’t open Instagram")
            }
        }
    }

    suspend fun closeWebsite() {
        val context = websiteContext ?: return
        try { live?.session?.showWebsite(context, false) } catch (_: ClientFailure) { }
    }

    fun send(place: Place) = send(Site.address(place))
    fun send(address: String) {
        sheet = null
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address)
        context.startActivity(Intent.createChooser(send, null))
    }

    /** [private] keeps words meant for few people out of Android's own preview of what was copied. */
    fun copy(text: String, said: String = "Copied", private: Boolean = false) {
        sheet = null
        if (private) carry(text) else context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
        // Android 13 and later say this themselves.
        if (android.os.Build.VERSION.SDK_INT < 33) tell(said)
    }

    /** Another person, or nobody, is signed in. Nothing of the last one stays. */
    fun forget() {
        bind(null)
        outbox.clear()
        live?.actions?.stop()
        live?.feeds?.run { packets.values.forEach { it.end(picker) }; clear() }
        live?.web?.drop()
        live?.desk?.retire()
        speaker.close()
        speaker = Speaker { playback }
        playback.forget()
        images.forget()
        dismiss()
        typed.clear()
        mute()
        // A Back gesture that was halfway has no page to come back to.
        pulled = null
        settling = false
        closing = false
        pull { pull.snapTo(0f) }
        visits.clear()
    }

    /** Shows what this phone keeps for [owner]. */
    private fun bind(owner: String?) {
        alerts.bind(owner)
        library.bind(owner)
        mediaSettings.bind(owner)
        // Only a limit the reader set may delete pictures.
        images.limit(mediaSettings.cacheMiB.takeIf { owner != null && store.sound })
    }

    /** Tries once more to read what this phone keeps for the open account. */
    internal fun reread() {
        if (store.look()) bind(live?.account?.verifiedScope) else warn("Your settings still can’t be read. Nothing was changed.")
    }

    /** Empties the stored pictures and films when they are not [owner]'s. The account can also change while the applet is closed. */
    fun belongs(owner: String?) {
        if (!store.sound) store.look()
        bind(owner)
        val store = context.getSharedPreferences("media", Context.MODE_PRIVATE)
        val name = owner?.let(::ownerKey).orEmpty()
        if (kept(null) { store.getString("owner", null) } == name) return
        playback.forget()
        images.forget()
        store.edit().putString("owner", name).apply()
    }

    fun end() {
        outbox.clear()
        dismiss()
        typed.clear()
        mute()
        live = null
        websiteContext = null
        ended = true
        playback.leave()
    }
}

/** The five places in the bottom bar. A tab without [make] still opens Instagram. Give it its first page to make it native. */
enum class Tab(val label: String, val line: Glyph, val fill: Glyph, val place: Place, val make: (() -> Screen)?) {
    HOME("Home", Icons.Home, Icons.HomeFill, Site.home, { HomeScreen() }),
    DISCOVER("Search", Icons.Search, Icons.SearchFill, Site.explore, { DiscoverScreen() }),
    REELS("Reels", Icons.Reels, Icons.ReelsFill, Site.reels, { ReelsScreen() }),
    INBOX("Messages", Icons.Chat, Icons.ChatFill, Site.inbox, { InboxScreen() }),
    ME("Profile", Icons.Person, Icons.PersonTab, Site.settings, { ProfileScreen() })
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
    /** The page of the tab that was just left, while the next one fades in over it. */
    var past by mutableStateOf<Screen?>(null)
        private set
    /** How far a newly chosen tab has come in, and from which side. */
    val turn = Animatable(1f)
    var way = 1f
        private set
    private var motion: Job? = null
    /** Another page is on top now. */
    internal var moved: () -> Unit = {}
    /** Every page is in its place. */
    val still get() = leaving == null && past == null && cover.value == 1f && turn.value == 1f
    /** The open pages of the other tabs. They stay built, out of sight and out of reach, so a tab that was visited only has to move. */
    val resting: List<Screen> get() = Tab.entries.filter { it != tab }.mapNotNull { stacks[it]?.lastOrNull() }.filter { it !== past && !it.bare && !it.clear && (!it.direct || it.rests) }

    fun push(screen: Screen) {
        settle()
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            turn.snapTo(1f)
            cover.snapTo(0f)
            stack.add(screen)
            moved()
            built()
            cover.animateTo(1f, if (screen.rises) Motion.rise() else Motion.page())
        }
    }

    /** Puts [screen] where the top page is, which only led to it. */
    fun swap(screen: Screen) { if (stack.isNotEmpty()) { stack[stack.lastIndex] = screen; moved() } }

    fun pop(): Boolean {
        if (stack.size < 2) return false
        // A page that is still coming in turns round where it is.
        val from = if (leaving == null) cover.value else 1f
        settle()
        val page = stack.removeAt(stack.lastIndex)
        leaving = page
        moved()
        motion = scope.launch {
            turn.snapTo(1f)
            cover.snapTo(from)
            cover.animateTo(0f, if (page.rises) Motion.fall() else Motion.back())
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
        settle()
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            cover.snapTo(1f)
            turn.snapTo(0f)
            way = if (next > tab) 1f else -1f
            stacks.getOrPut(next) { start(next) }
            past = top
            tab = next
            moved()
            built()
            turn.animateTo(1f, Motion.tab())
            past = null
        }
    }

    /** Ends whatever moves, so that the next movement starts from pages in their places. */
    private fun settle() {
        motion?.cancel()
        leaving = null
        past = null
    }

    /** Waits for the frame that builds the new page, so that its time is not taken from the movement. */
    private suspend fun built() = withFrameNanos { }

    fun clear() {
        settle()
        tab = Tab.HOME
        stacks.clear()
        stacks[Tab.HOME] = start(Tab.HOME)
        moved()
        motion = scope.launch { cover.snapTo(1f); turn.snapTo(1f) }
    }
}
