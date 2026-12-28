package applet

import computer.nirvana.moksha.runtime.MokshaSettings
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The page is the top one, or lies under a panel. Films play only there. */
val LocalFront = compositionLocalOf { true }

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    app.bars.travel = with(LocalDensity.current) { BarHeight.toPx() }
    val live = app.live
    Box(Modifier.fillMaxSize()) {
        val account = live?.account
        LaunchedEffect(account?.phase, account?.self?.id) {
            if (account != null && account.phase in setOf(Phase.SIGN_IN, Phase.READY))
                app.accounts.announce(app, account.self?.handle)
        }
        if (app.accounts.switching) {
            Ring(Modifier.align(Alignment.Center))
            return@Box
        }
        when {
            app.ended -> Blank("Instagram was disconnected", "Reconnect to go on.", Modifier.align(Alignment.Center), "Reconnect", reconnect)
            live == null || live.account.phase == Phase.STARTING -> Opening()
            live.account.phase == Phase.SIGN_IN -> SignIn(app)
            live.account.phase == Phase.STUCK && !app.net.on -> Blank("There’s no connection", "Instagram opens by itself once you are connected.", Modifier.align(Alignment.Center))
            live.account.phase == Phase.STUCK -> Column(Modifier.align(Alignment.Center)) {
                Blank("Couldn’t reach your account", "Check the connection, then try again.", action = "Try again") { live.account.retry() }
                Pill("Open Instagram", Modifier.padding(start = 24.dp), quiet = true, height = 44.dp) { app.signIn() }
            }
            else -> Signed(app, live)
        }
        if (!app.away && (live?.account?.phase != Phase.READY || live.account.covered)) {
            Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 8.dp)) {
                if (live?.account?.self == null) {
                    Tap(Icons.People, "Accounts") { app.accountsMenu() }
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
        val url = app.incoming
        if (url != null && !app.away && live?.account?.covered == false && app.sheet == null &&
            app.question == null && account != null && (account.phase == Phase.SIGN_IN || account.phase == Phase.READY)) {
            val me = account.self
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.card)
                .navigationBarsPadding().padding(16.dp)) {
                SheetTitle("Open this Instagram link")
                if (me != null) SheetRow("Open as @${me.handle}", Icons.Person) {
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
    val leaving = visits.leaving
    // Include the departing page and the page beneath transparent panels.
    val pages = visits.stack.takeLast(if (leaving == null) 2 else 1) + listOfNotNull(leaving)
    if (pages.any { it.direct } && !checkOwners(app, live)) return
    key(live.account.self?.id) {
        WatchAlerts(app, live)
        val keys = androidx.compose.ui.platform.LocalFocusManager.current
        androidx.compose.runtime.SideEffect { app.rest = { keys.clearFocus() } }
        val covered = live.account.covered
        LaunchedEffect(covered) { if (covered) keys.clearFocus() }
        // Covered, none of it can be seen or reached, and a screen reader does not find it either.
        Box(Modifier.fillMaxSize().then(if (covered) Modifier.drawWithContent { }.clearAndSetSemantics { } else Modifier)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = visits.fade.value }.nestedScroll(app.bars)) {
            pages.forEachIndexed { index, page ->
                key(page) {
                    val upper = index == pages.lastIndex && pages.size > 1
                    val under = index < pages.lastIndex
                    // The view behind all pages has this colour already. Only a page that moves over another one paints its own.
                    val paper = colors.page
                    // Covered, it cannot be reached. It is still drawn when the page above lets it through.
                    val covered by remember(under) { derivedStateOf { under && visits.leaving == null && visits.cover.value == 1f } }
                    // Listening for touches, even without using them, keeps them from the page below.
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { }.graphicsLayer {
                        if (!upper) return@graphicsLayer
                        // A panel over the page below moves by itself, so that its shade can fade.
                        if (page.rises && page.clear) return@graphicsLayer
                        if (page.rises) translationY = (1f - visits.cover.value) * size.height else alpha = visits.cover.value
                        if (!page.rises && !page.clear) translationX = (1f - visits.cover.value) * 24.dp.toPx()
                    }.drawWithContent { if (!covered || pages.last().clear) drawContent() }.then(if (covered || under && visits.top is SourcePostScreen) Modifier.clearAndSetSemantics { } else Modifier).drawBehind { if (upper && !page.clear && (visits.leaving != null || visits.cover.value < 1f)) drawRect(paper) }) {
                        CompositionLocalProvider(LocalFront provides (page === visits.top || visits.top.clear && visits.top.rises && page === visits.stack.getOrNull(visits.stack.lastIndex - 1))) { page.Draw(app, live) }
                    }
                }
            }
        }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        if (!visits.top.bare && !visits.top.tall) Spacer(Modifier.fillMaxWidth().height(status).background(colors.page))
        if (!visits.top.bare) Box(Modifier.fillMaxSize(), Alignment.BottomCenter) { Themed(if (visits.top.dark) colors.night else colors) { Column { Departing(app); if (!app.net.on) Offline(); BottomBar(app, live.account.self) } } }
        if (!covered && app.fronted) live.actions.pending?.let { pending ->
            val task = when (pending.command) {
                "share", "replyStory", "sendMessage", "sendMedia", "deskFileSend", "deskTile" -> "message"
                "storyShare" -> "story"
                "deskShare" -> "post"
                "setLiked" -> "like"
                else -> "change"
            }
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
                .padding(bottom = if (visits.top.bare) 56.dp else DockHeight)
                .fillMaxWidth().background(colors.card).padding(12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                Label("Instagram didn’t confirm your $task. Check it before trying again.", Modifier.weight(1f), 14)
                Pill("Reviewed") { live.actions.acknowledge(pending) }
            }
        }
        SheetHost(app)
        AskHost(app)
        }
        if (covered) Box(Modifier.fillMaxSize().background(colors.page).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Ring() }
    }
}

@Composable
private fun Offline() = Row(Modifier.fillMaxWidth().background(colors.card).pointerInput(Unit) { detectTapGestures { } }.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.Center) {
    Label("No connection", size = 13, color = colors.quiet, weight = FontWeight.Medium, lines = 1)
}

/** The post on its way out, above the bottom bar until it is there. */
@Composable
private fun Departing(app: App) {
    val now = app.outbox.current?.takeIf { it.asked } ?: return
    val failed = now.stage == Stage.FAILED
    val line = colors.divider
    val fill = colors.action
    val part by androidx.compose.animation.core.animateFloatAsState(now.progress, label = "sent")
    val draft = now.draft
    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(colors.card).border(1.dp, colors.divider, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).pointerInput(Unit) { detectTapGestures { } }
        .semantics(true) { liveRegion = LiveRegionMode.Polite }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).drawBehind { drawIntoCanvas { paint(it.nativeCanvas, draft.items[0].face, draft.items[0], 1f, size.width, draft.back) } })
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (failed) {
                Label("Your ${draft.name} isn’t shared", size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 1)
                Label(now.problem, size = 13, color = colors.danger, lines = 2)
            } else {
            Label(if (now.stage != Stage.SHARING) "Getting your ${draft.name} ready" else if (draft.at == null) "Sharing your ${draft.name}" else "Planning your ${draft.name}", size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 1)
            Spacer(Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(androidx.compose.foundation.shape.CircleShape).drawBehind { drawRect(line); drawRect(fill, size = size.copy(width = size.width * part)) })
            }
        }
        if (failed) { Pill("Try again", quiet = true) { now.start() }; Tap(Icons.Dots, "More about this ${draft.name}") { app.show { UnsentSheet(app) } } } else Ring(size = 22.dp)
    }
}

/** What to do with a post that Instagram did not take. */
@Composable
private fun UnsentSheet(app: App) {
    val draft = app.outbox.current?.draft ?: return
    SheetTitle("This ${draft.name} isn’t shared")
    SheetRow("Open the draft", Icons.Edit) { app.hide(); app.outbox.reopen() }
    SheetRow("Discard it", Icons.Trash, colors.danger) {
        app.ask("Discard this upload?", "Its recovery copy will be deleted. Previously saved drafts are kept.", "Discard") { app.outbox.discard() }
    }
}

/** The first moment, before the session answers. It already looks like Home. */
@Composable
private fun Opening() = Column(Modifier.statusBarsPadding()) {
    Box(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 16.dp), Alignment.CenterStart) { Label("Home", size = 24, color = colors.strong, weight = FontWeight.Bold, height = 30f) }
    TrayBones()
    Bones()
}

@Composable
private fun SignIn(app: App) = Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Welcome()
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 28.dp)) {
            Eyebrow("MOKSHA  ·  INSTAGRAM.COM", color = colors.danger)
            Label("Pictures from people,", Modifier.padding(top = 14.dp).semantics { heading() }, 32, colors.strong, FontWeight.Bold, height = 36f)
            Label("at your own pace.", size = 32, color = colors.action, weight = FontWeight.Bold, height = 36f)
            Label("You sign in on instagram.com itself. Your password goes only to Instagram and the session stays on this phone.", Modifier.padding(top = 16.dp), 16, colors.text, height = 23f)
        }
    }
    Divider()
    Box(Modifier.background(colors.card).navigationBarsPadding().padding(16.dp)) {
        Pill("Sign in on instagram.com", Modifier.fillMaxWidth(), height = 52.dp, wide = true) { app.signIn() }
    }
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
