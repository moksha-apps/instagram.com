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
                            private val link: Place?, private val grant: Grant?, val inserted: () -> Unit,
                            private val group: String?, private val permitted: () -> Boolean) {
    fun available(live: Live) = live.account.verifiedScope == owner && !live.account.covered &&
        live.account.proof.value != 0L && live.desk.proof.value != 0L && link?.over != true &&
        grant?.allowed != false && permitted()

    /** A group name is not unique. Wait for the header of the exact thread selected in Share. */
    fun matches(live: Live, thread: String): Boolean {
        if (group == null) return true
        if (group != thread) return false
        val head = live.feeds.info("chat:$thread").value ?: return false
        return head.optString("key") == group && head.optBoolean("group") && head.optString("folder") == "inbox"
    }
}

internal fun App.offerLink(place: Place, title: String) = offerMessage(Site.address(place), title, place)

internal fun App.offerMessage(text: String, title: String = "Message copy", link: Place? = null,
                              recipient: Author? = null, group: Talk? = null, permitted: () -> Boolean = { true },
                              inserted: () -> Unit = {}) {
    val reader = live ?: return
    val owner = reader.account.verifiedScope ?: return
    if (!fronted || text.isBlank() || text.length > MESSAGE_MOST || link?.over == true) return
    val item = MessageOffer(title, text, owner, link, visits.top.facing, inserted, group?.key, permitted)
    val chat = if (group == null) recipient?.let { reader.conversation(it) } else {
        val current = reader.feeds.live("inbox").rows.singleOrNull { it.key == group.key }?.talk
        if (recipient != null || current == null || !current.group || current.folder != "inbox" ||
            current.title != group.title || runCatching { Site.chat(current.key) }.isFailure)
            return warn("This group changed. Choose it again in Share.", paired = true)
        ChatScreen(current.key, current)
    }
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
    fun ready() = item.matches(live, real) && canWrite(live) && !sending && to == null && staged.isEmpty()
    Row(Modifier.fillMaxWidth().background(colors.cream).line().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(if (available) item.title else "Item unavailable", size = 13, color = colors.quiet, lines = 1)
            if (available) Label(when {
                after == null -> "This won’t fit in the draft."
                !item.matches(live, real) -> "Waiting for a matching group chat. Go back if the group changed."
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
