package applet

import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** What can be done to a chat without opening it, which would tell the others that it was read. */
enum class Alter(val word: String, val doing: String, val failed: String) {
    PIN("pin", "Pinning…", "pin this chat"), UNPIN("unpin", "Unpinning…", "unpin this chat"),
    UNREAD("unread", "Marking as unread…", "mark this chat as unread"),
    MUTE("mute", "Muting…", "mute this chat"), UNMUTE("unmute", "Unmuting…", "unmute this chat"),
    DELETE("delete", "Deleting…", "delete this chat");
    val problem get() = "Couldn’t $failed"
}

private val list = Place("/direct/inbox/", desk = true)

/** Changes a chat from its row, or opens Instagram's list of chats, where opening the menu does not mark it as read. */
fun App.alter(live: Live, talk: Talk, how: Alter, seconds: Int = 0) {
    if (Effect.CHAT.on) return live.actions.alter(talk, how, seconds)
    finish(Effect.CHAT, list, hint = "Open the menu beside “${talk.title}” to ${how.failed}. Close to come back.") { live.actions.renew(live.feeds.follow(Site.inbox.list), Site.inbox) }
}

/** Uses the list of chats on the desktop page, whose rows have a menu. The row in the inbox says so meanwhile. */
fun Actions.alter(talk: Talk, how: Alter, seconds: Int = 0) {
    if (how == Alter.PIN) {
        val pinned = feeds.live("inbox").rows.filter { it.data.optBoolean("pin") }.map { it.key }
        val pending = talks.filterValues { it == Alter.PIN }.keys
        if ((pinned + pending).distinct().size >= 3) return tell("Unpin a chat before pinning another.", null) {}
    }
    if (talks.putIfAbsent(talk.key, how) != null) return
    scope.launch {
        try {
            val args = JSONObject().put("chat", talk.key).put("kind", how.word).put("seconds", seconds)
            var result: Outcome? = null
            var refused = false
            // A page that was used before can have something open on it, so a second try starts from a new one.
            // Only when nothing was sent: a message may have come in since, and a second deletion would take it too.
            for (anew in listOf(false, true)) {
                result = desk.use(list, keep = true, anew = anew) {
                    val there = withTimeoutOrNull(40_000) { while (!view("deskFind", "find ${talk.key}", JSONObject().put("chat", talk.key), DESK)) delay(400); true }
                    if (there == null) Outcome.FAILED else submit("deskChat", "chat ${talk.key}", args, DESK, 4_000) { refused = true }
                }
                if (refused || result != null && result != Outcome.FAILED) break
            }
            when (result) {
                Outcome.DONE -> if (how == Alter.DELETE) { feeds.forget("chat:${talk.key}"); feeds.drop("chat:${talk.key}") }
                Outcome.UNSURE -> tell("Not confirmed by Instagram", null) {}
                else -> tell(how.problem, null) {}
            }
        } finally { talks.remove(talk.key) }
    }
}

@Composable
fun PinRow(app: App, live: Live, talk: Talk) =
    SheetRow(if (talk.pinned) "Unpin chat" else "Pin chat", Icons.Pin, note = if (talk.pinned) "" else "Up to 3 chats") { app.hide(); app.alter(live, talk, if (talk.pinned) Alter.UNPIN else Alter.PIN) }

/** [leave] runs when the reader agreed. */
@Composable
fun DeleteRow(app: App, live: Live, talk: Talk, leave: () -> Unit) = SheetRow("Delete chat", Icons.Trash, colors.danger) {
    val alone = talk.mates.singleOrNull()?.who?.id == live.account.self?.id
    val others = when {
        talk.group -> " The others still have it."
        alone -> ""
        else -> " ${talk.title} still has it."
    }
    app.ask("Delete this chat?", "It’s removed from your inbox.$others" + if (Effect.CHAT.on) "" else " You confirm it on Instagram.", "Delete") {
        if (!Effect.CHAT.on) return@ask app.alter(live, talk, Alter.DELETE)
        leave()
        live.actions.alter(talk, Alter.DELETE)
    }
}
