package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** A local copy awaiting a destination and the reader's decision to insert it. */
internal class MessageOffer(val title: String, val text: String, private val owner: String,
                            private val link: Place?, private val grant: Grant?, val inserted: () -> Unit) {
    fun available(live: Live) = live.account.verifiedScope == owner && !live.account.covered &&
        live.account.proof.value != 0L && live.desk.proof.value != 0L && link?.over != true && grant?.allowed != false
}

internal fun App.offerLink(place: Place, title: String) = offerMessage(Site.address(place), title, place)

internal fun App.offerMessage(text: String, title: String = "Message copy", link: Place? = null,
                              recipient: Author? = null, inserted: () -> Unit = {}) {
    val reader = live ?: return
    val owner = reader.account.verifiedScope ?: return
    if (!fronted || text.isBlank() || text.length > MESSAGE_MOST || link?.over == true) return
    val item = MessageOffer(title, text, owner, link, visits.top.facing, inserted)
    val chat = recipient?.let { reader.conversation(it) }
    if (chat == null) open(NewChatScreen(recipient).apply { offer = item })
    else open(chat.apply { offer = item })
}

/** Existing words stay intact. The destination's ordinary Send gesture is always separate. */
internal fun withOffer(draft: String, text: String): String? {
    if (text.isBlank()) return null
    val result = if (draft.isEmpty() || draft.endsWith('\n')) draft + text else "$draft\n$text"
    return result.takeIf { it.length <= MESSAGE_MOST }
}

@Composable
internal fun ChatScreen.Offered(app: App, live: Live, item: MessageOffer) {
    val keys = LocalKeys.current
    val owners = LocalOwners.current
    val available = owners.matched && item.available(live)
    val before = draft.text.toString()
    val after = if (available) withOffer(before, item.text) else null
    fun ready() = canWrite(live) && !sending && to == null && staged.isEmpty()
    Row(Modifier.fillMaxWidth().background(colors.cream).line().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(if (available) item.title else "Item unavailable", size = 13, color = colors.quiet, lines = 1)
            if (available) Label(when {
                after == null -> "This won’t fit in the draft."
                to != null || staged.isNotEmpty() -> "Dismiss this copy to send your reply or attachment."
                else -> item.text.replace('\n', ' ')
            }, size = 14, color = colors.text, lines = 2)
        }
        if (after != null) Button(if (before.isEmpty()) "Insert" else "Append", small = true, enabled = ready()) {
            if (app.live === live && app.fronted && app.visits.top === this@Offered && offer === item &&
                owners.holds() && item.available(live) && ready() && draft.text.toString() == before) {
                draft.setTextAndPlaceCursorAtEnd(after)
                offer = null
                item.inserted()
                keys.want(draft)
            }
        }
        Tap(Icons.Close, "Dismiss without changing the draft", size = 18.dp, tint = colors.quiet) { offer = null }
    }
}
