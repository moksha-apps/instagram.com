package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.PriorityQueue

/** A null ID is an inbox preview. It opens the conversation without guessing which message it was. */
internal data class MessageMatch(val thread: String, val id: String?, val text: String, val at: Long, val mine: Boolean)

internal const val MATCH_LIMIT = 60

/** Keep the newest matches across loaded conversations without sorting a copy of every chat. */
internal suspend fun messageMatches(term: String, messages: Sequence<MessageMatch>): List<MessageMatch> {
    if (term.isBlank()) return emptyList()
    val order = compareBy<MessageMatch> { it.at }.thenBy { it.thread }.thenBy { it.id }
    val matches = PriorityQueue(order)
    val job = currentCoroutineContext()
    for (message in messages) {
        job.ensureActive()
        if (message.text.contains(term, ignoreCase = true)) {
            matches.add(message)
            if (matches.size > MATCH_LIMIT) matches.poll()
        }
    }
    return matches.sortedWith(order.reversed())
}

/** Only take messages belonging to chats still in the verified inbox. Never subscribe to hidden requests. */
@Composable
internal fun loadedMatches(live: Live, chats: List<Talk>, term: String): List<MessageMatch>? {
    val visible = LocalFront.current && live.app.fronted && LocalOwners.current.matched
    if (term.isEmpty() || !visible) return emptyList()
    // Copy references on the UI thread once. Only immutable messages cross to the worker.
    val snapshot = remember(live, chats) {
        val allowed = chats.mapTo(HashSet()) { it.key }
        live.feeds.lines.entries.filter { it.key in allowed }.associate { it.key to it.value.values.toList() }
    }
    var results by remember(chats, snapshot, term) { mutableStateOf<List<MessageMatch>?>(null) }
    LaunchedEffect(chats, snapshot, term) {
        delay(100)
        results = withContext(Dispatchers.Default) {
            messageMatches(term, sequence {
                for (chat in chats) {
                    if (mailbox(chat.folder) != Mailbox.INBOX) continue
                    val preview = if (chat.mine) chat.text.removePrefix("You: ") else chat.text
                    var latest = false
                    for (line in snapshot[chat.key].orEmpty()) {
                        if (line.gone) {
                            if (line.id == chat.lastId) latest = true
                            continue
                        }
                        if (line.kind == "system" || line.text.isBlank() || line.at > chat.at) continue
                        if (line.id == chat.lastId) {
                            if (!line.text.startsWith(preview)) continue
                            latest = true
                        }
                        yield(MessageMatch(chat.key, line.id, line.text, line.at, line.mine))
                    }
                    if (!latest && preview.isNotBlank()) yield(MessageMatch(chat.key, null, preview, chat.at, chat.mine))
                }
            })
        }
    }
    return results
}
