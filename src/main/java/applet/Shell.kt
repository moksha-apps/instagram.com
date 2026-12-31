package applet

import computer.nirvana.moksha.runtime.MokshaSettings
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.animation.core.animateFloatAsState
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The page is the top one, or lies under a panel. Films play only there. */
val LocalFront = compositionLocalOf { true }

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    val live = app.live
    Box(Modifier.fillMaxSize()) {
        val account = live?.account
        LaunchedEffect(account?.phase, account?.self) {
            val me = account?.self
            when (account?.phase) {
                Phase.READY -> if (me != null) { app.accounts.known(); app.accounts.announce(app) }
                Phase.SIGN_IN -> { app.accounts.out(); app.accounts.announce(app) }
                else -> Unit
            }
        }
        if (app.accounts.switching) {
            val waiting = app.accounts.waiting
            if (waiting.isEmpty()) Ring(Modifier.align(Alignment.Center))
            else Blank("Switching accounts", waiting, Modifier.align(Alignment.Center), "Stay here") { app.accounts.stayHere() }
            return@Box
        }
        when {
            app.accounts.unsure == Unsure.NEW -> First { app.accounts.choose(app, ORIGINAL) }
            app.accounts.unsure != null -> Choosing(app)
            app.ended -> Blank("Instagram was disconnected", "Reconnect to go on.", Modifier.align(Alignment.Center), "Reconnect", run = reconnect)
            live == null || live.account.phase == Phase.STARTING -> Opening(app)
            live.account.phase == Phase.SIGN_IN -> SignIn(app)
            // Once somebody is proven their pages stay beneath, with what they typed, until the same person is proven again or another one is.
            live.account.phase == Phase.STUCK && live.account.self == null -> Stuck(app, live)
            else -> Signed(app, live)
        }
        if (!app.away && (live?.account?.phase != Phase.READY || live.account.covered)) {
            // While the applet waits, these are in the menu of accounts. A short check of the same person leaves the bar as it was.
            val checking = live?.account?.run { self != null && phase == Phase.READY } == true
            var long by remember(checking) { mutableStateOf(!checking) }
            LaunchedEffect(checking) { if (checking) { delay(3_000); long = true } }
            if (!app.waiting && long) Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().background(if (checking) colors.page else Color.Transparent).padding(top = 6.dp, end = 4.dp)) {
                if (live?.account?.self == null) {
                    if (app.accounts.unsure == null) Tap(Icons.People, "Accounts") { app.accountsMenu() }
                    Tap(Icons.Moon, "Appearance") { app.show { LookSheet(app) } }
                }
                Tap(Icons.Settings, "Moksha Settings") { MokshaSettings.show(app.context) }
            }
            if (live?.account?.self == null) {
                SheetHost(app)
                AskHost(app)
            }
        }
        if (live?.account?.covered != true) ToastHost(app)
        app.offer?.let { visit ->
            if (!visit.current()) SideEffect { if (app.offer === visit) app.offer = null }
            else VisitDialog(app, visit)
        }
        // With one account to open links with, or no wish to be asked, a link opens at once. One to a chat always asks.
        val private = app.incoming?.let(Site::inside)?.direct == true
        val direct = app.incoming != null && !private && (!app.accounts.asks || app.accounts.order.size == 1) && app.fronted && app.sheet == null && app.question == null && account?.phase == Phase.READY && !account.covered
        LaunchedEffect(direct, app.incoming) { if (direct) app.incoming?.let { app.dismissLink(); app.link(it) } }
        val url = app.incoming.takeUnless { direct }
        if (url != null && !app.away && live?.account?.covered == false && app.sheet == null &&
            app.question == null && (account.phase == Phase.SIGN_IN || account.phase == Phase.READY)) {
            val me = account.self
            Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 12.dp).fillMaxWidth().clip(SheetShape).background(colors.card).border(1.dp, colors.edge, SheetShape).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 14.dp)) {
                Grip()
                SheetTitle(if (private) "Open this chat" else "Open this Instagram link")
                if (private) Note("The link leads to a private chat. Choose whose messages to open.")
                if (me != null) SheetRow("Open as ${me.handle}", Icons.Person) {
                    if (app.fronted && live.account.self?.id == me.id) {
                        app.dismissLink()
                        app.link(url)
                    }
                } else SheetRow("Sign in first", Icons.Person) { app.signIn() }
                SheetRow("Choose another account", Icons.People) { app.accountsMenu() }
                SheetRow("Cancel", Icons.Close) { app.dismissLink() }
            }
        }
    }
}

@Composable
private fun Signed(app: App, live: Live) {
    val visits = app.visits
    // Every page that is drawn, also one that is still leaving.
    val pages = visits.stack.takeLast(2) + listOfNotNull(visits.leaving, visits.past)
    // Direct needs both pages to be the reader's. Until then its pages show their bar only, and nothing opens over them.
    val direct = pages.any { it.direct }
    // The post on its way out is a draft too, but only its own bar waits for that.
    // Keep only the generation numbers within this foreground visit. Writes still prove both pages independently.
    val share = remember(live, app.fronted) { ShareProof() }
    val owners = if (direct || pages.any { it.waits(live) } || app.outbox.current != null)
        rememberOwners(app, live, share.takeIf { app.fronted && visits.top is ShareScreen })
    else remember { Owners() }
    // Only the top page can have something open over it, and only a private one needs both for that.
    val known = !visits.top.direct || visits.top.checks || owners.matched
    val owner = live.account.self?.id
    key(owner) {
        WatchAlerts(app, live)
        val keys = androidx.compose.ui.platform.LocalFocusManager.current
        val typing = remember { Keys() }
        androidx.compose.runtime.SideEffect { app.rest = { typing.drop(); keys.clearFocus() } }
        val stuck = live.account.phase == Phase.STUCK
        val covered = live.account.covered || stuck
        DisposableEffect(typing) {
            live.account.hiding = { app.gestures.end(); typing.cut(!app.shown || app.away) { keys.clearFocus() }; app.unproven() }
            live.desk.ending = {
                if (visits.stack.any { it.direct }) app.speaker.pause()
                // Only messages need this page too. Whatever else is open goes on undisturbed.
                if (visits.top.direct) { app.gestures.end(); typing.cut(!app.shown || app.away) { keys.clearFocus() }; app.playback.leave() }
                app.unproven(direct = true)
            }
            onDispose { live.account.hiding = {}; live.desk.ending = {} }
        }
        // Whoever left, or had to ask again, puts the cursor back themselves.
        val left = !app.shown || app.away || stuck
        LaunchedEffect(left) { if (left) { keys.clearFocus(); typing.drop() } }
        val checks = covered || visits.top.direct && !owners.matched
        val waits = checks || left
        val shut by rememberUpdatedState(checks)
        androidx.compose.runtime.SideEffect {
            typing.shut = { live.account.covered || shut }
            typing.told = { app.warn("Your last typing came too late and was left out. Look at your last words.") }
            // Whoever is here now may not be the one who typed.
            typing.gone = { if (app.live === live && live.account.self?.id == owner) app.warn("Some of your last typing came too late and was left out.") }
        }
        LaunchedEffect(waits, typing.cuts) { if (!waits && !live.account.covered && typing.mend()) app.warn("Typing stopped while your account was checked. Look at your last words.") }
        // Covered, none of it can be seen or reached, and a screen reader does not find it either.
        CompositionLocalProvider(LocalOwners provides owners, LocalKeys provides typing, LocalGestures provides app.gestures) { Reach({ live.account.covered || live.account.phase == Phase.STUCK || !app.shown || app.away }) { Box(Modifier.fillMaxSize().then(if (covered) Modifier.drawWithContent { }.clearAndSetSemantics { } else Modifier)
            .focusProperties { onEnter = { if (app.hidden) cancelFocusChange() } }.focusGroup()) {
        Beneath(app, known) {
        Box(Modifier.fillMaxSize().nestedScroll(app.bars)) { Pages(app, live) }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        if (!visits.top.bare && !visits.top.tall) Spacer(Modifier.fillMaxWidth().height(status).background(colors.page))
        val hidden by remember(visits) { derivedStateOf { visits.sunk() == 1f } }
        if (!hidden) Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
            Themed(if (visits.top.dark && !visits.top.bare) colors.night else colors) { BottomBar(app, live.account.self.takeUnless { covered }, Modifier.graphicsLayer { translationY = visits.sunk() * size.height }) }
        }
        }
        if (known) key(app.cast) { MenuHost(app); SheetHost(app); AskHost(app) }
        } } }
        if (covered) Box(Modifier.fillMaxSize().background(colors.page)) {
            if (!stuck) Themed(if (visits.top.dark) colors.night else colors) { Cover(app) }
            Spacer(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.clearAndSetSemantics { if (!stuck) contentDescription = "Checking your account" })
            if (stuck) Stuck(app, live)
        }
    }
}

/**
 * Over the pages while the account is proven again. The bars stand where they stood, so only what is private goes and comes back.
 * Nothing here says who is signed in, what they were reading or whether something is new, and nothing here can be pressed.
 */
@Composable
private fun Cover(app: App) = Box(Modifier.fillMaxSize().background(colors.page).clearAndSetSemantics { }) {
    val visits = app.visits
    val page = visits.top
    val first = visits.stack.size == 1 && !page.bare
    // Private rows disappear immediately. Draw their neutral replacements
    // in that same frame, without fading up from a blank window.
    var long by remember(page) { mutableStateOf(false) }
    LaunchedEffect(page) { delay(400); long = true }
    Headed({
        when {
            page.tall && !(first && visits.tab == Tab.ME) -> Unit
            !first -> Row(Modifier.fillMaxWidth().line().heightIn(min = BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { Still(if (page.rises) Icons.Close else Icons.Back) }
            visits.tab == Tab.HOME -> Box(Modifier.graphicsLayer { alpha = (1f - app.bars.level * Bars.FADE).coerceAtLeast(0f) }) { HomeBar(app, still = true) }
            visits.tab == Tab.DISCOVER -> Box(Modifier.fillMaxWidth().heightIn(min = BarHeight + 4.dp).padding(horizontal = 16.dp), Alignment.CenterStart) { SearchLink("Search", Modifier.fillMaxWidth(), null) }
            visits.tab == Tab.INBOX -> BigBar(visits.tab.label) { Still(Icons.Edit) }
            else -> BigBar("") { Still(Icons.Plus); Still(Icons.Menu) }
        }
    }, Modifier.graphicsLayer { if (first && visits.tab == Tab.HOME) translationY = -app.bars.level * app.bars.travel }) { above ->
        if (!first && !page.dark) {
            Column(Modifier.padding(above.space()).padding(top = 12.dp)) {
                Lines(count = 5)
                if (long) Label("Checking your account…", Modifier.align(Alignment.CenterHorizontally), 14, colors.quiet)
            }
        }
        if (first && !page.dark) Box(Modifier.padding(above.space()).clipToBounds()) {
            Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true)) {
                when (visits.tab) {
                    Tab.HOME -> { TrayBones(); Bones() }
                    Tab.DISCOVER -> Tiles(ratio = TILE)
                    Tab.INBOX -> Lines()
                    Tab.ME -> { Lines(count = 1, face = 78.dp); Tiles() }
                    Tab.REELS -> Unit
                }
            }
        }
    }
    if (page.dark && (page !is StoriesScreen || long)) Ring(Modifier.padding(bottom = if (page.bare) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight).align(Alignment.Center), 32.dp)
    if (!page.bare) BottomBar(app, null, Modifier.align(Alignment.BottomCenter), still = true)
}

/** The pages and the tabs. While something asks for an answer above them, and until it has left, a screen reader and the cursor stay with that. Its own shade takes the touches. */
@Composable
private fun Beneath(app: App, known: Boolean, content: @Composable BoxScope.() -> Unit) {
    val asked by remember(known) { derivedStateOf { known && (app.sheet != null || app.question != null || app.menu != null || app.over > 0) } }
    Box(Modifier.fillMaxSize().then(if (asked) Modifier.clearAndSetSemantics { } else Modifier)
        .focusProperties { onEnter = { if (asked) cancelFocusChange() } }.focusGroup()) { Reach({ asked }) { content() } }
}

/** The post on its way out, under the bar of Home until the reader has decided about it. */
@Composable
fun Departing(app: App) {
    val now = app.outbox.current?.takeIf { it.stage != Stage.STORING } ?: return
    val draft = now.draft
    val owners = LocalOwners.current
    val part = animateFloatAsState(now.progress, Motion.flow(), label = "ready")
    Column(Modifier.fillMaxWidth().background(colors.cream).line().semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (!owners.matched) Box(Modifier.size(44.dp).clip(Control).background(colors.fog), Alignment.Center) { Icon(Icons.Draft, colors.quiet, size = 20.dp) }
            else Spacer(Modifier.size(44.dp).clip(Control).drawBehind { drawIntoCanvas { draft.items[0].small(it.nativeCanvas, 1f, size.width, draft.back) } })
            Column(Modifier.weight(1f)) {
                Label(when (now.stage) {
                    Stage.FAILED -> "Your ${draft.name} isn’t ready"
                    Stage.READY -> "Your ${draft.name} is ready"
                    Stage.GIVEN -> "Did you share your ${draft.name}?"
                    else -> "Getting your ${draft.name} ready"
                }, size = 14.5f, color = if (now.stage == Stage.FAILED) colors.danger else colors.strong, weight = FontWeight.Bold)
                val more = if (owners.failed) "Couldn’t check whose draft this is." else now.problem.ifEmpty { if (now.refused) REFUSED else if (now.stage == Stage.READY) "You share it in Instagram’s app." else "" }
                if (now.stage == Stage.PREPARING) Progress(Modifier.padding(top = 8.dp, end = 12.dp)) { part.value }
                else if (more.isNotEmpty()) Label(more, size = 13, color = colors.quiet)
            }
            Tap(Icons.More, "More about this ${draft.name}", enabled = owners.matched) { app.show(paired = true) { ParcelSheet(app) } }
        }
        if (owners.failed) Button(AGAIN, Modifier.padding(top = 8.dp), small = true) { owners.tries++ }
        else if (now.stage != Stage.PREPARING) { val able = owners.matched && !app.outbox.busy; FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            when (now.stage) {
                Stage.FAILED -> Button(AGAIN, enabled = able, small = true) { now.start() }
                Stage.READY -> {
                    Button(if (now.refused) AGAIN else "Continue in Instagram’s app", kind = if (now.refused) Kind.LINE else Kind.WINE, enabled = able, small = true) { app.outbox.give() }
                    now.ready?.takeIf { now.refused }?.let { files -> Button("Save ${items(files.size)} to gallery", enabled = able, small = true) { app.outbox.save(now, files) } }
                }
                else -> {
                    if (draft.dues(app).isNotEmpty()) Button("What to set there", enabled = able, small = true, kind = Kind.LINE) { app.show(paired = true) { DueSheet(app, now) } }
                    Button("Yes, remove the draft", enabled = able, small = true) { app.outbox.shared() }
                    now.ready?.takeIf { now.refused }?.let { files -> Button("Save ${items(files.size)} to gallery", kind = Kind.LINE, enabled = able, small = true) { app.outbox.save(now, files) } }
                    Button("No, keep it", kind = Kind.LINE, enabled = able, small = true) { app.outbox.keep(sure = true) }
                }
            }
        } }
    }
}

/** Everything that can be done with the post on its way out. */
@Composable
private fun ParcelSheet(app: App) {
    val now = app.outbox.current ?: return
    val draft = now.draft
    SheetTitle("Your ${draft.name}")
    val owners = LocalOwners.current
    if (!owners.matched) return Checking(owners)
    if (now.stage == Stage.GIVEN) SheetRow("Open Instagram’s app again", Icons.Share) { app.outbox.give() }
    if (draft.dues(app).isNotEmpty()) SheetRow("What to set there", Icons.Menu) { app.show(paired = true) { DueSheet(app, now) } }
    now.ready?.let { files -> SheetRow("Save ${items(files.size)} to gallery", Icons.Download) { app.hide(); app.outbox.save(now, files) } }
    now.cover?.let { cover -> SheetRow("Save the cover to gallery", Icons.Photo) { app.hide(); app.outbox.save(now, listOf(cover)) } }
    SheetRow("Go on editing", Icons.Edit) { app.hide(); app.outbox.reopen() }
    SheetRow("Keep it in Drafts", Icons.Draft) { app.hide(); app.outbox.keep() }
    SheetRow("Delete it", Icons.Trash, colors.danger) { app.outbox.discard() }
}

/** What the reader still sets on Instagram, within reach while they go back and forth. */
@Composable
private fun DueSheet(app: App, now: Parcel) {
    val owners = LocalOwners.current
    SheetTitle("What to set there")
    if (!owners.matched) return Checking(owners)
    if (app.outbox.current !== now) return Note("You decided about this one already.")
    val words = now.draft.words.text.trim().toString()
    Dues(app, listOfNotNull(Due("Caption", words, words).takeIf { words.isNotEmpty() }) + now.draft.dues(app))
    Note("Copy each one, then go back to Instagram’s app.")
}

/** What the reader agrees to before anything leaves: whose it is, what goes along, and what they do there themselves. */
@Composable
internal fun GiveSheet(app: App, now: Parcel, files: List<File>) {
    val owners = LocalOwners.current
    val self = app.live?.account?.self
    val draft = now.draft
    SheetTitle("Share in Instagram’s app")
    if (!owners.matched || self == null) return Checking(owners)
    if (now.ready !== files) return Note("These files were replaced. Close this and try again.")
    ItemRow("Share it as ${self.handle}", sub = "Instagram’s app can be signed in as someone else. Look there first.", subLines = 3, lead = { Avatar(self.avatar, 40.dp) })
    ItemRow("Your ${draft.name}, ${items(files.size)}", sub = if (draft.words.text.isBlank()) "" else "The caption is copied when it opens, ready to paste.", subLines = 3, lead = { Icon(Icons.Photo, colors.quiet, size = 22.dp) })
    val dues = draft.dues(app)
    if (dues.isNotEmpty()) {
        Eyebrow("Set these there", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp))
        Dues(app, dues)
        Note("They don’t travel with your files. This list stays on Home until you say it was shared.")
    }
    now.cover?.let { cover -> SheetRow("Save the cover to gallery", Icons.Download, note = "To choose there") { app.outbox.save(now, listOf(cover)) } }
    Note("Instagram’s app decides where it goes. Nothing here can see or undo what you do there.")
    Button("Open Instagram’s app", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), enabled = !app.outbox.busy, wide = true) { app.hide(); app.outbox.give(now, files) }
}

/** The first moment, before the session answers. It already looks like Home. */
@Composable
private fun Opening(app: App) = Box(Modifier.fillMaxSize()) {
    Column(Modifier.statusBarsPadding().clipToBounds()) {
        HomeBar(app)
        TrayBones()
        // Two posts are taller than a phone. They run on under the tabs and aren't pressed together.
        Bones(Modifier.wrapContentHeight(Alignment.Top, unbounded = true))
    }
    BottomBar(app, null, Modifier.align(Alignment.BottomCenter), enabled = false)
}

/** The bar of Home before anybody is proven. What needs a person keeps its place and is disabled. During a short check of the same person it is [still]: not pale, and only a drawing. For somebody [known] the account can't be changed under the cover, so Moksha's settings stand there. */
@Composable
private fun HomeBar(app: App, known: Boolean = false, still: Boolean = false) = Row(Modifier.fillMaxWidth().line().heightIn(min = BarHeight).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(Modifier.weight(1f), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Label("Instagram", Modifier.weight(1f, false).semantics { heading() }, 24, colors.strong, FontWeight.Bold, 1, height = 28f, tracking = (-.02).em)
        Icon(Icons.Down, if (still) colors.quiet else colors.quiet.copy(alpha = OFF), size = 18.dp)
    }
    if (still) { Still(Icons.Plus); Still(Icons.Heart); return@Row Still(Icons.Person, size = 24.dp) }
    Tap(Icons.Plus, "New", enabled = false) { }
    Tap(Icons.Heart, "Notifications", enabled = false) { }
    if (known) Tap(Icons.Settings, "Moksha Settings") { MokshaSettings.show(app.context) }
    else Tap(Icons.Person, "Accounts", size = 24.dp) { app.accountsMenu() }
}

/** Instagram has not said who is signed in. Nothing is taken away for that: it is asked again, by itself once there is a connection. */
@Composable
private fun Stuck(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    HomeBar(app, live.account.self != null)
    val from = app.accounts.from
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        if (!app.net.on) Blank("You’re offline", "Instagram opens by itself once you are connected.", broken = true)
        else Blank("Instagram didn’t answer", "Your connection is fine. This is usually short.", action = AGAIN, site = { app.signIn() }) { live.account.retry() }
        if (from != null) Button("Back to ${app.accounts.title(from)}", Modifier.fillMaxWidth().padding(16.dp), Kind.LINE, wide = true) { app.accounts.cancel(app) }
    }
    BottomBar(app, null, enabled = false)
}

/** Another account signs in on Instagram's own page, which opens by itself once. */
@Composable
private fun Adding(app: App, from: String) {
    LaunchedEffect(Unit) { snapshotFlow { app.shown && !app.away }.first { it }; if (app.accounts.opening()) app.signIn() }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Welcome()
            Column(Modifier.padding(horizontal = 24.dp).padding(top = 28.dp, bottom = 28.dp)) {
                Eyebrow("Accounts on this phone")
                Label("Add an account", Modifier.padding(top = 14.dp).semantics { heading() }, 32, colors.strong, FontWeight.Bold, height = 37f, tracking = (-.02).em)
                Label(app.accounts.staying, Modifier.padding(top = 14.dp), 16, colors.soft, height = 24f)
            }
        }
        Foot {
            Button(if (app.accounts.opening()) "Sign in on instagram.com" else "Resume sign-in", Modifier.fillMaxWidth(), wide = true) { app.signIn() }
            Button("Back to ${app.accounts.title(from)}", Modifier.fillMaxWidth().padding(top = 8.dp), Kind.LINE, wide = true) { app.accounts.cancel(app) }
        }
    }
}

@Composable
private fun SignIn(app: App) = app.accounts.from.let { if (it != null) Adding(app, it) else {
    LaunchedEffect(Unit) { snapshotFlow { app.shown && !app.away }.first { it }; if (app.accounts.begun()) app.signIn() }
    First { app.signIn() }
} }

/** The welcome. It names nobody, so it also stands before anything was opened. */
@Composable
private fun First(start: () -> Unit) = Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Welcome()
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 28.dp, bottom = 28.dp)) {
            Eyebrow("Moksha · instagram.com")
            Label("Pictures from people,", Modifier.padding(top = 14.dp).semantics { heading() }, 32, colors.strong, FontWeight.Bold, height = 37f, tracking = (-.02).em)
            Label("at your own pace.", size = 32, color = colors.action, weight = FontWeight.Bold, height = 37f, tracking = (-.02).em)
            Label("You sign in on instagram.com itself. Your password goes only to them, and the session stays on this phone.", Modifier.padding(top = 14.dp), 16, colors.soft, height = 24f)
        }
    }
    Foot { Button("Sign in on instagram.com", Modifier.fillMaxWidth(), wide = true, action = start) }
}

// The welcome illustration. A layered, translucent flower on a warm gradient, drawn in Compose so
// it scales to any width and loads with the screen. It is brand artwork, the same under every theme.
private val Bloom = listOf(
    Color(0xFFE2793A), Color(0xFFAF3E2C), Color(0xFF6E2348), Color(0xFF7A1F2B),
    Color(0xFFE2793A), Color(0xFFAF3E2C), Color(0xFF7A1F2B), Color(0xFF6E2348), Color(0xFFAF3E2C),
)
private val Dawn = Color(0xFFF1CEB9)
private val Dusk = Color(0xFFEA8F61)
private val Seed = Color(0xFF1C0B1E)
private val Glow = Color(0xFFFFFAF4).copy(alpha = .55f)
private val ArtHeight = 330.dp

/** The flower at the top of the welcome. A warm gradient fills the width and runs under the status
 * bar; the nine petals are sized from the band's height, so they stay inside it and keep their
 * proportion however wide the screen is. They overlap at a low opacity, so where they cross they
 * deepen toward the dark middle on their own. A soft light wash sits under the top-right controls so
 * the Accounts, Appearance and Settings glyphs stay legible over the art. */
@Composable
private fun Welcome() {
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxWidth().height(status + ArtHeight).background(Brush.verticalGradient(listOf(Dawn, Dusk)))
        .semantics { contentDescription = "Instagram" }) {
        Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(ArtHeight).clipToBounds()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val len = size.height / 2f - 6.dp.toPx()
            val wide = len * 0.41f
            Bloom.forEachIndexed { i, petal ->
                rotate(i * 40f, center) {
                    drawOval(petal.copy(alpha = .72f), Offset(center.x - wide / 2f, center.y - len), Size(wide, len))
                }
            }
            drawCircle(Seed, len * 0.17f, center)
            drawRect(Brush.radialGradient(listOf(Glow, Color.Transparent), Offset(size.width - 44.dp.toPx(), 28.dp.toPx()), 160.dp.toPx()))
        }
    }
}
