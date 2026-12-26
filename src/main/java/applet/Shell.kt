package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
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
        if (live?.account?.covered != true) ToastHost(app)
    }
}

@Composable
private fun Signed(app: App, live: Live) {
    key(live.account.self?.id) {
        val visits = app.visits
        val keys = androidx.compose.ui.platform.LocalFocusManager.current
        androidx.compose.runtime.SideEffect { app.rest = { keys.clearFocus() } }
        val covered = live.account.covered
        LaunchedEffect(covered) { if (covered) keys.clearFocus() }
        val leaving = visits.leaving
        // The page below stays composed, so Back shows it at once.
        val pages = visits.stack.takeLast(if (leaving == null) 2 else 1) + listOfNotNull(leaving)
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
                    }.drawWithContent { if (!covered || pages.last().clear) drawContent() }.then(if (covered) Modifier.clearAndSetSemantics { } else Modifier).drawBehind { if (upper && !page.clear && (visits.leaving != null || visits.cover.value < 1f)) drawRect(paper) }) {
                        CompositionLocalProvider(LocalFront provides (page === visits.top || visits.top.clear && visits.top.rises && page === visits.stack.getOrNull(visits.stack.lastIndex - 1))) { page.Draw(app, live) }
                    }
                }
            }
        }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        if (!visits.top.bare && !visits.top.tall) Spacer(Modifier.fillMaxWidth().height(status).background(colors.page))
        if (!visits.top.bare) Box(Modifier.fillMaxSize(), Alignment.BottomCenter) { Themed(if (visits.top.dark) colors.night else colors) { Column { Departing(app); if (!app.net.on) Offline(); BottomBar(app, live.account.self) } } }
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
    SheetRow("Discard it", Icons.Trash, colors.danger) { app.hide(); app.outbox.clear() }
}

/** The first moment, before the session answers. It already looks like Home. */
@Composable
private fun Opening() = Column(Modifier.statusBarsPadding()) {
    Box(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 16.dp), Alignment.CenterStart) { Label("Home", size = 24, color = colors.strong, weight = FontWeight.Bold, height = 30f) }
    TrayBones()
    Bones()
}

@Composable
private fun SignIn(app: App) = Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.Center) {
    Icon(Icons.Shield, colors.action, size = 44.dp)
    Label("Sign in to Instagram", Modifier.padding(top = 20.dp).semantics { heading() }, 28, colors.strong, FontWeight.Bold, height = 34f)
    Label("You sign in on Instagram’s own website. This app never sees your password.", Modifier.padding(top = 8.dp), 16, colors.quiet, height = 23f)
    Pill("Continue", Modifier.padding(top = 28.dp).fillMaxWidth(), height = 52.dp, wide = true) { app.signIn() }
}
