package applet

import androidx.compose.runtime.Composable

/** What the reader can ask for a chat without opening it, which would tell the others that it was read. */
enum class Alter(val words: String) {
    PIN("pin this chat"), UNPIN("unpin this chat"), UNREAD("mark this chat as unread"), MUTE("mute this chat"), UNMUTE("unmute this chat"), DELETE("delete this chat")
}

private val list = Place("/direct/inbox/", desk = true)

/** Opens Instagram's list of chats, where opening the menu of a chat does not mark it as read. */
fun App.alter(live: Live, talk: Talk, how: Alter) =
    finish(Effect.CHAT, list, hint = "Find “${talk.title}” in the list and open the menu beside it to ${how.words}. Close to come back.") { live.actions.renew(live.feeds.follow(Site.inbox.list), Site.inbox) }

@Composable
fun PinRow(app: App, live: Live, talk: Talk) =
    SheetRow(if (talk.pinned) "Unpin chat" else "Pin chat", Icons.Pin, note = if (talk.pinned) OPENS else "Up to 3 chats. $OPENS") { app.hide(); app.alter(live, talk, if (talk.pinned) Alter.UNPIN else Alter.PIN) }

@Composable
fun DeleteRow(app: App, live: Live, talk: Talk) = SheetRow("Delete chat", Icons.Trash, colors.danger, note = OPENS) {
    val alone = talk.mates.singleOrNull()?.who?.id == live.account.self?.id
    val others = when {
        talk.group -> " The others still have it."
        alone -> ""
        else -> " ${talk.title} still has it."
    }
    app.ask("Delete this chat?", "It’s removed from your inbox.$others You confirm it on Instagram.", "Delete") { app.alter(live, talk, Alter.DELETE) }
}
