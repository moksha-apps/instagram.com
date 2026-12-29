package applet

/*
 * Changes that Instagram makes from a menu or a question that does not say which one it is about. Nothing on the page proves
 * that such a menu belongs to the item that was chosen here, so the applet presses nothing: it opens Instagram at the item
 * and says what to tap.
 */

/**
 * After a visit to Instagram, only the reader knows whether what they wrote went out. [clear] runs when they say that it may go,
 * and only while the words are the [same] as before.
 */
internal fun App.release(from: Screen, word: String, same: () -> Boolean, clear: () -> Unit) {
    if (visits.top !== from || !fronted || !same()) return
    ask("Clear your $word here?", "The applet can’t tell whether Instagram sent it. Keep it if you’re not sure.", "Clear it", "Keep it", danger = false) { if (same()) clear() }
}

/** [word] is what the reader chose for [line]. Its chat opens, with what to do there. The bar over Instagram's page never repeats a message. */
internal fun App.changeMessage(chat: ChatScreen, line: Line, word: String) = finish(Effect.MESSAGE_CHANGE, chat.place,
    hint = "Find the message from ${moment(line.at / 1000)} and press and hold it" + if (word == "react to") " to react." else ", then choose ${word.replaceFirstChar(Char::uppercase)}.")

/** Instagram's page of [post], opened at one comment. */
internal fun App.revealComment(post: Post, comment: String, title: String = "Comment", detail: String = "This comment is shown first on Instagram’s own page.") =
    reveal(Site.comment(post.code, comment), title, detail)

/** [title] is what the reader chose: to edit, pin or delete one comment. */
internal fun App.changeComment(post: Post, comment: Said, title: String) = revealComment(post, comment.id, title,
    "Look for the comment by ${comment.by.handle} from ${moment(comment.at)}. Press and hold it, then choose ${title.substringBefore(' ')}. Close to come back.")
