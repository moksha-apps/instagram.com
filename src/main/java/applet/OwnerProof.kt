package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Both proof numbers must still identify the pages that passed the same-owner check. */
internal data class OwnerProof(val mobile: Long, val desktop: Long) {
    fun current(phone: Long, desk: Long) = mobile != 0L && desktop != 0L && mobile == phone && desktop == desk
}

internal fun matchingViewer(expected: String?, scope: String?, viewer: String?, desktopScope: String?) =
    !expected.isNullOrBlank() && !scope.isNullOrBlank() && expected == viewer && scope == desktopScope

/** A reply to a story goes to Direct. Publishing a story uses the mobile composer,
 * but its queued upload must pass the same account check before either step. */
internal fun requiresOwnerPair(command: String, context: String) = context == DESK || command in pairedMobileWrites

private val pairedMobileWrites = setOf(
    "share", "replyStory", "attachMedia", "sendMedia", "sendMessage", "editMessage", "unsendMessage",
    "pinMessage", "unpinMessage", "setReaction", "muteChat", "setNickname", "setNicknameEditors",
    "saveNote", "deleteNote", "storyAttach", "storyShare"
)

/** Keep both pages verified for Direct and restored drafts. Never navigate the desktop composer here. */
@Composable
internal fun checkOwners(app: App, live: Live): Boolean {
    val phone by live.account.proof.collectAsState()
    val desktop by live.desk.proof.collectAsState()
    val shown = app.fronted
    var checked by remember(live, phone, shown) { mutableStateOf<OwnerProof?>(null) }
    var failed by remember(live, phone, shown) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    if (shown) DisposableEffect(live) {
        live.desk.hold()
        onDispose { live.desk.release() }
    }
    LaunchedEffect(live, phone, if (checked == null) 0L else desktop, shown, retry) {
        if (!shown || phone == 0L || checked?.current(phone, desktop) == true) return@LaunchedEffect
        failed = false
        val match = live.desk.matchReader()
        if (phone == live.account.proof.value && app.fronted) {
            checked = if (match) OwnerProof(phone, live.desk.proof.value) else null
            failed = checked?.current(phone, live.desk.proof.value) != true
        }
    }
    if (shown && checked?.current(phone, desktop) == true) return true
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (failed) Blank("Couldn’t verify both Instagram pages",
            "Check your connection and make sure both pages are signed in to the same account.", action = "Try again") { retry++ }
        else {
            Ring()
            Label("Checking your account…", Modifier.padding(16.dp), 15, colors.quiet)
        }
        Pill("Back", quiet = true) { app.back() }
    }
    return false
}
