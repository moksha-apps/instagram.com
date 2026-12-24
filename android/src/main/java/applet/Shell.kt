package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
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
    Box(Modifier.fillMaxSize().background(colors.page)) {
        when {
            app.ended -> Blank("Instagram was disconnected", "Reconnect to go on.", Modifier.align(Alignment.Center), "Reconnect", reconnect)
            live == null || live.account.phase == Phase.STARTING -> Opening()
            live.account.phase == Phase.SIGN_IN -> SignIn(app)
            live.account.phase == Phase.STUCK -> Column(Modifier.align(Alignment.Center)) {
                Blank("Couldn’t reach your account", "Check the connection, then try again.", action = "Try again") { live.account.retry() }
                Pill("Open Instagram", Modifier.padding(start = 24.dp), quiet = true, height = 44.dp) { app.signIn() }
            }
            else -> Signed(app, live)
        }
        ToastHost(app)
    }
}

@Composable
private fun Signed(app: App, live: Live) {
    key(live.account.self?.id) {
        val visits = app.visits
        val leaving = visits.leaving
        // The page below stays composed, so Back shows it at once.
        val pages = visits.stack.takeLast(if (leaving == null) 2 else 1) + listOfNotNull(leaving)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = visits.fade.value }.nestedScroll(app.bars)) {
            pages.forEachIndexed { index, page ->
                key(page) {
                    val upper = index == pages.lastIndex && pages.size > 1
                    val under = index < pages.lastIndex
                    // Covered, it cannot be reached. It is still drawn when the page above lets it through.
                    val covered by remember(under) { derivedStateOf { under && visits.leaving == null && visits.cover.value == 1f } }
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        if (!upper) return@graphicsLayer
                        // A panel over the page below moves by itself, so that its shade can fade.
                        if (page.rises && page.clear) return@graphicsLayer
                        if (page.rises) translationY = (1f - visits.cover.value) * size.height else alpha = visits.cover.value
                        if (!page.rises && !page.clear) translationX = (1f - visits.cover.value) * 24.dp.toPx()
                    }.drawWithContent { if (!covered || pages.last().clear) drawContent() }.then(if (covered) Modifier.clearAndSetSemantics { } else Modifier).then(if (page.clear) Modifier else Modifier.background(colors.page))) {
                        CompositionLocalProvider(LocalFront provides (page === visits.top || visits.top.clear && visits.top.rises && page === visits.stack.getOrNull(visits.stack.lastIndex - 1))) { page.Draw(app, live) }
                    }
                }
            }
        }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        if (!visits.top.bare && !visits.top.tall) Spacer(Modifier.fillMaxWidth().height(status).background(colors.page))
        if (!visits.top.bare) Box(Modifier.fillMaxSize(), Alignment.BottomCenter) { Themed(if (visits.top.dark) Dark else colors) { BottomBar(app, live.account.self) } }
        SheetHost(app)
        AskHost(app)
        if (live.account.covered) Box(Modifier.fillMaxSize().background(colors.page).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Ring() }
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
private fun SignIn(app: App) = Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.Center) {
    Icon(Icons.Shield, colors.action, size = 44.dp)
    Label("Sign in to Instagram", Modifier.padding(top = 20.dp).semantics { heading() }, 28, colors.strong, FontWeight.Bold, height = 34f)
    Label("You sign in on Instagram’s own website. This app never sees your password.", Modifier.padding(top = 8.dp), 16, colors.quiet, height = 23f)
    Pill("Continue", Modifier.padding(top = 28.dp).fillMaxWidth(), height = 52.dp, wide = true) { app.signIn() }
}
