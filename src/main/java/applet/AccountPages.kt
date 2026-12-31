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
import androidx.compose.animation.core.animate
import kotlinx.coroutines.Job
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
    if (accounts.damaged) Note(PART) else SheetRow("Add another account", Icons.Plus) { accounts.add(app) }
    if (live?.account?.phase == Phase.READY) SheetRow("Manage accounts", Icons.Settings) { open(AccountsScreen()) }
    // Until somebody is proven the bar has no room for these two, and no settings page can be opened.
    if (app.waiting) {
        SheetRow("Appearance", Icons.Moon) { show { LookSheet(app) } }
        SheetRow("Moksha Settings", Icons.Settings) { hide(); computer.nirvana.moksha.runtime.MokshaSettings.show(context) }
    }
    Note("Each account keeps its own sign-in, drafts and settings inside the Instagram applet.")
}

/** The accounts in the order they are offered, and what happens when one is opened. */
internal class AccountsScreen : Screen {
    override val key = "accounts"
    override val place = null

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Manage accounts") {
        val accounts = app.accounts
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Eyebrow("On this phone", Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp))
            Orderly(app)
            if (accounts.damaged) Note(PART) else SheetRow("Add another account", Icons.Plus) { accounts.add(app) }
            Eyebrow("When you switch", Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp))
            Toggle("Ask which account opens links", if (accounts.asks) "" else "Links open with the account you are using", accounts.asks, !accounts.damaged) { accounts.ask(it) }
            Spacer(Modifier.height(DockHeight + 24.dp))
        }
    }
}

private const val PART = "Part of the list of accounts on this phone can’t be read. The accounts shown are fine. Until the list is whole, you can’t add, remove or reorder accounts, and the one you choose stays open only until you close Instagram."

/** It is not known which account to open, so nothing was opened, and nobody is named. */
@Composable
internal fun Choosing(app: App) = Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
    val accounts = app.accounts
    val unread = accounts.unsure == Unsure.LIST
    Column(Modifier.padding(horizontal = 24.dp).padding(top = 72.dp, bottom = 20.dp)) {
        Eyebrow("Accounts on this phone")
        Label(if (unread) "Couldn’t read your accounts" else "Choose an account", Modifier.padding(top = 14.dp).semantics { heading() }, 32, colors.strong, FontWeight.Bold, height = 37f)
        Label(if (unread) "The list of accounts on this phone can’t be read. No account was opened, and nothing was changed or deleted."
            else if (accounts.damaged) "Part of the list can’t be read, so some accounts may be missing here. Nothing was changed or deleted. Your choice lasts until you close Instagram."
            else "Nothing opens until you choose. Your choice is kept, and you can change it later in Accounts.", Modifier.padding(top = 14.dp), 16, colors.soft, height = 24f)
        if (unread) Button(AGAIN, Modifier.padding(top = 24.dp).fillMaxWidth(), wide = true) { app.context.recreate() }
    }
    if (!unread) for (id in accounts.order) key(id) { ItemRow(accounts.title(id), Modifier.clickable(role = Role.Button) { accounts.choose(app, id) }, "Open to see who is signed in", lead = { Holding(app, id) }) { Icon(Icons.Right, colors.quiet, size = 20.dp) } }
}

/**
 * The rows with a handle each. A row changes places on the screen as soon as it is dragged over half of the next one. The order
 * is stored when it is let go, and a drag that is broken off puts everything back.
 */
@Composable
private fun Orderly(app: App) {
    val accounts = app.accounts
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sizes = remember { mutableStateMapOf<String, Int>() }
    val away = remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<List<String>?>(null) }
    var settling by remember { mutableStateOf<Job?>(null) }
    fun rest() {
        settling?.cancel()
        settling = scope.launch { animate(away.floatValue, 0f, animationSpec = Motion.settle()) { at, _ -> away.floatValue = at }; held = null }
    }
    /** Shows the stored order again. The held row starts from where it is on the screen. */
    fun undo() {
        val id = held
        val shown = preview
        preview = null
        if (id == null) return
        if (shown != null) {
            val from = shown.indexOf(id)
            val to = accounts.order.indexOf(id)
            if (from > to) away.floatValue += shown.subList(to, from).sumOf { sizes[it] ?: 0 }
            else if (to > from) away.floatValue -= shown.subList(from + 1, to + 1).sumOf { sizes[it] ?: 0 }
        }
        rest()
    }
    val open = app.live?.account?.run { phase == Phase.READY && !covered } == true
    LaunchedEffect(open, accounts.order) { if (preview != null) { settling?.cancel(); preview = null; held = null; away.floatValue = 0f } }
    val order = preview ?: accounts.order
    val movable = order.size > 1 && !accounts.damaged
    for (id in order) key(id) {
        val active = id == accounts.current
        ItemRow(accounts.title(id), Modifier.onSizeChanged { sizes[id] = it.height }.zIndex(if (held == id) 1f else 0f).graphicsLayer { if (held == id) { translationY = away.floatValue; alpha = .94f } }
            .clickable(role = Role.Button) { app.show { AccountSheet(app, id) } }
            .semantics { if (movable) customActions = listOf(CustomAccessibilityAction("Move up") { accounts.move(id, -1) }, CustomAccessibilityAction("Move down") { accounts.move(id, 1) }) },
            listOf(accounts.who(id)?.name.orEmpty(), app.accounts.state(id).let { if (active && accounts.who(id) != null) "in use" else it }).filter(String::isNotEmpty).joinToString(" · ").replaceFirstChar(Char::uppercase), chosen = active || held == id, lead = { Holding(app, id) }) {
            if (movable) Box(Modifier.size(48.dp).pointerInput(id) {
                detectVerticalDragGestures({
                    settling?.cancel()
                    away.floatValue = 0f
                    held = id
                    preview = accounts.order
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }, {
                    val next = preview
                    if (held == id && next != null && accounts.arrange(next)) { preview = null; rest() } else undo()
                }, ::undo) { change, by ->
                    val shown = preview.takeIf { held == id } ?: return@detectVerticalDragGestures
                    change.consume()
                    var now = away.floatValue + by
                    val at = shown.indexOf(id)
                    val step = if (now > 0) 1 else -1
                    val next = shown.getOrNull(at + step)?.let { sizes[it] }?.toFloat()
                    if (next == null) now = now.coerceIn(-size.height / 4f, size.height / 4f)
                    else if (now * step > next / 2) { preview = shown.toMutableList().apply { removeAt(at); add(at + step, id) }; now -= next * step }
                    away.floatValue = now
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
