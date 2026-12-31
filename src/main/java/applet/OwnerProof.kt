package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Both proof numbers must still identify the pages that passed the same-owner check. */
internal data class OwnerProof(val mobile: Long, val desktop: Long) {
    fun current(phone: Long, desk: Long) = mobile != 0L && desktop != 0L && mobile == phone && desktop == desk
}

internal fun matchingViewer(expected: String?, scope: String?, viewer: String?, desktopScope: String?) =
    !expected.isNullOrBlank() && !scope.isNullOrBlank() && expected == viewer && scope == desktopScope

/** Direct, queued uploads and selected removals need both owners even on the mobile page. */
internal fun requiresOwnerPair(command: String, context: String, queued: Boolean = false) = queued || context == DESK || command in pairedMobileWrites

private val pairedMobileWrites = setOf(
    "addComment", "share", "replyStory", "attachMedia", "sendMedia", "sendMessage", "editMessage", "unsendMessage",
    "pinMessage", "unpinMessage", "setReaction", "muteChat", "setNickname", "setNicknameEditors",
    "saveNote", "deleteNote", "storyAttach", "storyShare"
)

/** Whether both pages belong to the same reader, and what to do when that could not be found out. */
@Stable
internal class Owners {
    var matched by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var tries by mutableIntStateOf(0)
    internal var now: () -> Boolean = { false }
    /** The same at this moment, for a press: what is drawn hears of a change a little later. */
    fun holds() = matched && now()
}

/** Share can reopen while both pages still hold the exact pair established on the previous visit. */
internal class ShareProof {
    private var previous: OwnerProof? = null

    fun matched(proof: OwnerProof?) { previous = proof }
    fun display(mobile: Long, desktop: Long) = previous?.takeIf { it.current(mobile, desktop) }
}

/** Keep both pages verified for Direct and restored drafts. Never navigate the desktop composer here. */
@Composable
internal fun rememberOwners(app: App, live: Live, share: ShareProof? = null): Owners {
    val phone by live.account.proof.collectAsState()
    val desktop by live.desk.proof.collectAsState()
    val shown = app.present
    val owners = remember(live) { Owners() }
    var checked by remember(live, phone, shown) { mutableStateOf(share?.display(phone, desktop)) }
    if (shown) DisposableEffect(live) {
        live.desk.hold()
        onDispose { live.desk.release() }
    }
    LaunchedEffect(live, phone, if (checked == null) 0L else desktop, shown, owners.tries) {
        if (!shown || phone == 0L || checked?.current(phone, desktop) == true) return@LaunchedEffect
        owners.failed = false
        val match = live.desk.matchReader()
        if (phone == live.account.proof.value && app.present) {
            checked = if (match) OwnerProof(phone, live.desk.proof.value) else null
            owners.failed = checked?.current(phone, live.desk.proof.value) != true
        }
    }
    owners.now = { app.present && checked?.current(live.account.proof.value, live.desk.proof.value) == true }
    owners.matched = shown && checked?.current(phone, desktop) == true && owners.now()
    if (share != null) SideEffect { share.matched(checked.takeIf { owners.holds() }) }
    return owners
}

/** In place of what may not be shown before both pages are known to be the reader's. */
@Composable
internal fun Checking(owners: Owners, modifier: Modifier = Modifier) {
    if (owners.failed) Blank("Couldn’t check whose these are",
        "Check the connection, and that Instagram is signed in to this account.", modifier, AGAIN) { owners.tries++ }
    else Lines(modifier.semantics { contentDescription = "Checking your account" })
}

/** Whose messages a panel over another page may show. Any other page is not drawn at all before that is known. */
internal val LocalOwners = compositionLocalOf { Owners() }

/** The same for a whole page, which keeps its bar and its way back. */
@Composable
internal fun CheckingPage(app: App, page: Screen, owners: Owners) = Themed(if (page.dark) colors.night else colors) {
    // A page that lets the one below through covers it here.
    Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        if (page.bare || app.visits.stack.size > 1) TopBar(app, "", close = page.rises) else BigBar(app.visits.tab.label)
        Checking(owners)
    }
}
