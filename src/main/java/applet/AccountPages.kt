package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The picture of who is proven in this place, or a plain figure. */
@Composable
private fun Holding(app: App, id: String) {
    val who = app.accounts.who(id)
    if (who != null) Avatar(who.avatar, 42.dp) else Box(Modifier.size(42.dp).background(colors.fog, CircleShape), Alignment.Center) { Icon(Icons.Person, colors.quiet, size = 22.dp) }
}

/** Every account on this phone, over whatever was open, once the list of them is read. */
fun App.accountsMenu() {
    if (accounts.loaded) { if (accounts.unsure == null) accountSheet() }
    else scope.launch { snapshotFlow { accounts.loaded }.first { it }; if (accounts.unsure == null) accountSheet() }
}

private fun App.accountSheet() = show {
    val app = this@accountSheet
    SheetTitle("Accounts")
    for (id in accounts.order) key(id) {
        val active = id == accounts.current
        ItemRow(accounts.title(id), Modifier.selectable(active, role = Role.RadioButton) { if (active) hide() else accounts.switch(app, id) }, app.accounts.state(id), chosen = active, lead = { Holding(app, id) }) {
            if (active) Icon(Icons.Check, colors.action, size = 22.dp)
        }
    }
    SheetRow("Add another account", Icons.Plus) { accounts.add(app) }
    if (live?.account?.phase == Phase.READY) SheetRow("Manage accounts", Icons.Settings) { open(AccountsScreen()) }
    Note("Each account keeps its own sign-in, drafts and settings inside the Instagram applet.")
}

/** The accounts in the order they are offered, and what happens when one is opened. */
internal class AccountsScreen : Screen {
    override val key = "accounts"
    override val place = null

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Accounts") {
        val accounts = app.accounts
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Eyebrow("On this phone", Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp))
            Orderly(app)
            SheetRow("Add another account", Icons.Plus) { accounts.add(app) }
            Eyebrow("When you switch", Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp))
            Toggle("Ask which account opens links", if (accounts.asks) "" else "Links open with the account you are using", accounts.asks) { accounts.ask(it) }
            Spacer(Modifier.height(DockHeight + 24.dp))
        }
    }
}

/** It is not known which account to open, so nothing was opened, and nobody is named. */
@Composable
internal fun Choosing(app: App) = Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
    val accounts = app.accounts
    val unread = accounts.unsure == Unsure.LIST
    Column(Modifier.padding(horizontal = 24.dp).padding(top = 72.dp, bottom = 20.dp)) {
        Eyebrow("Accounts on this phone")
        Label(if (unread) "Couldn’t read your accounts" else "Choose an account", Modifier.padding(top = 14.dp).semantics { heading() }, 32, colors.strong, FontWeight.Bold, height = 37f)
        Label(if (unread) "The list of accounts on this phone can’t be read. No account was opened, and nothing was changed or deleted."
            else "Nothing opens until you choose. You can change it later in Accounts.", Modifier.padding(top = 14.dp), 16, colors.soft, height = 24f)
        if (unread) Button(AGAIN, Modifier.padding(top = 24.dp).fillMaxWidth(), wide = true) { app.context.recreate() }
    }
    if (!unread) for (id in accounts.order) key(id) { ItemRow(accounts.title(id), Modifier.clickable(role = Role.Button) { accounts.choose(app, id) }, "Open to see who is signed in", lead = { Holding(app, id) }) { Icon(Icons.Right, colors.quiet, size = 20.dp) } }
}

/** The rows with a handle each. A row changes places as soon as it is dragged over half of the next one. */
@Composable
private fun Orderly(app: App) {
    val accounts = app.accounts
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sizes = remember { mutableStateMapOf<String, Int>() }
    val away = remember { Animatable(0f) }
    var held by remember { mutableStateOf<String?>(null) }
    for (id in accounts.order) key(id) {
        val active = id == accounts.current
        ItemRow(accounts.title(id), Modifier.onSizeChanged { sizes[id] = it.height }.zIndex(if (held == id) 1f else 0f).graphicsLayer { if (held == id) { translationY = away.value; alpha = .94f } }
            .clickable(role = Role.Button) { app.show { AccountSheet(app, id) } }
            .semantics { customActions = listOf(CustomAccessibilityAction("Move up") { accounts.move(id, -1) }, CustomAccessibilityAction("Move down") { accounts.move(id, 1) }) },
            app.accounts.state(id), chosen = active || held == id, lead = { Holding(app, id) }) {
            if (accounts.order.size > 1) Box(Modifier.size(48.dp).pointerInput(id) {
                fun drop() { scope.launch { away.animateTo(0f, Motion.settle()); if (held == id) held = null } }
                detectVerticalDragGestures({ scope.launch { away.snapTo(0f) }; held = id; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, ::drop, ::drop) { change, by ->
                    change.consume()
                    var now = away.value + by
                    val at = accounts.order.indexOf(id)
                    val next = accounts.order.getOrNull(if (now > 0) at + 1 else at - 1)?.let { sizes[it] }?.toFloat()
                    if (next == null) now = now.coerceIn(-size.height / 4f, size.height / 4f)
                    else if (now > next / 2) { if (accounts.move(id, 1)) now -= next }
                    else if (now < -next / 2) { if (accounts.move(id, -1)) now += next }
                    scope.launch { away.snapTo(now) }
                }
            }.clearAndSetSemantics { }, Alignment.Center) { Icon(Icons.Drag, colors.quiet) }
            Tap(Icons.Dots, "More about ${accounts.title(id)}") { app.show { AccountSheet(app, id) } }
        }
    }
}

/** What can be done with one account on this phone. */
@Composable
private fun AccountSheet(app: App, id: String) {
    val accounts = app.accounts
    val active = id == accounts.current
    SheetTitle(accounts.title(id))
    if (active) {
        SheetRow("Notifications", Icons.Bell) { app.open(OwnScreen("Notifications") { host, owner -> AlertPage(host, owner) }) }
        SheetRow("Sign out here", Icons.Logout) { app.logOut() }
    } else SheetRow(if (accounts.state(id) == Accounts.RESUME) Accounts.RESUME else "Switch to this account", Icons.Swap, note = "Its notifications and sign-out are there") { accounts.switch(app, id) }
    if (active && accounts.removable(app)) SheetRow("Remove from this phone", Icons.Trash, colors.danger) { accounts.remove(app) }
    else if (id != ORIGINAL) Note("Open this account to remove it from this phone.")
    if (id == ORIGINAL) Note("This is the applet’s first account. It can be signed out, and stays on the list.")
}
