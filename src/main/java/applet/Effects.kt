package applet

import android.content.ClipData
import android.content.ClipboardManager
import kotlinx.coroutines.launch

/**
 * Everything the applet can change on Instagram.
 *
 * One that is on is made by the applet itself with its [commands]. One that is off, or has none, is finished by the reader on
 * Instagram, at the exact post, person or chat: [title] names the page and [hint] says what to press there.
 */
enum class Effect(val title: String, val hint: String, vararg val commands: String) {
    LIKE("Like on Instagram", "Tap the heart under this post.", "setLiked"),
    SAVE("Save on Instagram", "Tap the bookmark under this post.", "setPostSaved"),
    REPOST("Repost on Instagram", "Tap the repost arrows under this post.", "setReposted"),
    SHARE("Send on Instagram", "Tap the paper plane under this post, then choose who gets it.", "share"),
    FOLLOW("Follow on Instagram", "Use the button at the top of this profile.", "followProfile"),
    TIE("Change on Instagram", "Open the menu at the top of this profile."),
    HIDE("Tell Instagram", "Open the three dots on this post and choose Not interested."),
    OWN_POST("Your post on Instagram", "Open the three dots on this post."),
    COMMENT("Comment on Instagram", "Your comment is copied. Paste it in the comment field.", "addComment"),
    COMMENT_LIKE("Like on Instagram", "Tap the heart beside this comment.", "setCommentLiked"),
    COMMENT_EDIT("Your comment on Instagram", "Hold the comment to see what you can do with it."),
    MESSAGE("Send on Instagram", "Your message is copied. Paste it in the message field.", "sendMessage"),
    REACTION("React on Instagram", "Hold the message to react.", "setReaction"),
    MESSAGE_FILE("Send on Instagram", "Choose it beside the message field."),
    MESSAGE_CHANGE("Message on Instagram", "Hold the message to see what you can do with it."),
    CHAT("Chat on Instagram", "Open the details at the top of this chat."),
    NICKNAME("Nicknames on Instagram", "Open the details at the top of this chat, then Nicknames."),
    NOTE("Note on Instagram", "Tap your picture above the chats. Anything you wrote is copied."),
    STORY("Story on Instagram", "Use the buttons under this story."),
    STORY_REPLY("Reply on Instagram", "Your reply is copied. Paste it in the field under this story."),
    /** Instagram's page can't take files of the phone here, so a story and a post are finished in its app. See [App.give]. */
    STORY_SHARE("", ""),
    PLANNED("Scheduled post on Instagram", "Open the menu of this post."),
    COLLECTION("Collection on Instagram", "Make the change here, then close to come back."),
    EDIT_FOLDER("Edit saved collection", "Check your saved posts.", "editCollection"),
    PROFILE("Your profile on Instagram", "Make the change here, then close to come back."),
    SETTING("Setting on Instagram", "Make the change here, then close to come back."),
    AUDIO("Save audio on Instagram", "Tap the bookmark beside this audio."),
    RECENT("Recent searches on Instagram", "Remove what you like here, then close to come back.");

    val on get() = this in PROVEN
}

/**
 * The changes whose exact buttons and questions were seen on Instagram, with the number of the post, person or message on them.
 * Nothing else is ever pressed: [Actions.submit] refuses the command of any other.
 */
private val PROVEN: Set<Effect> = setOf(Effect.EDIT_FOLDER, Effect.REACTION, Effect.MESSAGE, Effect.SHARE, Effect.FOLLOW, Effect.REPOST, Effect.LIKE, Effect.SAVE, Effect.COMMENT, Effect.COMMENT_LIKE)

/** On a button that ends on Instagram's own page. */
const val OPEN = "Continue on Instagram"

private val effects = buildMap {
    for (effect in Effect.entries) for (command in effect.commands) {
        check(put(command, effect) == null) { "Duplicate action: $command" }
    }
}

/** Whether the website may be asked for [command]. One that no effect names changes something nobody has looked at. */
internal fun allowed(command: String) = effects[command]?.on == true

/**
 * The steps that change nothing on Instagram: moving through a list or a chat, searching, translating and unfolding.
 */
private val READS = setOf("findPeople", "loadMore", "loadOlder", "deskMore", "openReplies", "deskReplies", "search", "showMessage", "translate", "translateMessage", "openNicknames")

/** Whether [command] may run as a look. A step that opens the menu of a change is no look: it needs that change to be on. */
internal fun readable(command: String) = command in READS

/** Puts what the reader wrote where Instagram's page can paste it. Marked, so that Android does not show it. */
fun App.carry(text: String) {
    if (text.isBlank()) return
    val clip = ClipData.newPlainText("", text)
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

/** Opens Instagram at [place], where the reader makes this change themselves. [text] is copied first. [back] runs after they return.
 * [went] hears that the reader goes there, and again if the page didn't open.
 * The line over that page can't change once it is open, so [look] may read the page first and choose better words than [hint]. */
fun App.finish(effect: Effect, place: Place, text: String = "", hint: String = effect.hint, look: (suspend () -> String)? = null, went: (Boolean) -> Unit = {}, back: suspend () -> Unit = {}) {
    val live = live ?: return
    if (away) return
    if (place.over) { hide(); return warn("This story has ended") }
    val owner = live.account.verifiedScope ?: return warn("Couldn’t open Instagram")
    fun current() = this.live === live && live.account.verifiedScope == owner
    val reason = when (effect) {
        Effect.STORY, Effect.STORY_REPLY -> "Instagram handles this Story action on its own page."
        Effect.SETTING, Effect.PROFILE -> "Instagram requires you to change this setting on its own page."
        Effect.COLLECTION -> "This collection option needs Instagram’s own controls."
        else -> "The applet can’t complete this step here. Continue on instagram.com."
    }
    val copy = if (text.isBlank()) "" else " Proceed also copies your text so you can paste it there."
    requestVisit(effect.title.ifBlank { "Open Instagram?" }, reason + copy) {
        if (!current() || place.over) return@requestVisit warn("This item is no longer available")
        hide()
        shut()
        playback.leave()
        carry(text)
        went(true)
        scope.launch {
            val shown = live.web.visit(place.copy(desk = false)) { website(effect.title, look?.invoke() ?: hint) }
            if (!shown) { went(false); if (current()) warn("Couldn’t open Instagram"); return@launch }
            if (live.actions.same() && current()) back()
        }
    }
}
