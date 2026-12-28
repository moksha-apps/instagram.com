package applet

/*
 * Changes that Instagram makes from a menu or a question that does not say which one it is about. Nothing on the page proves
 * that such a menu belongs to the item that was chosen here, so the applet presses nothing: it opens Instagram at the item
 * and says what to tap.
 */

private fun said(text: String) = text.replace(Regex("\\s+"), " ").trim().let { if (it.length > 40) "“${it.take(40).trim()}…”" else "“$it”" }

/** The website did not show which message its menu is about, so nothing was changed. A reaction is small enough for a passing word. */
internal fun App.changeMessage(chat: ChatScreen, line: Line, word: String) {
    val detail = "Find ${said(line.brief)}, press and hold it, then choose ${word.replaceFirstChar(Char::uppercase)}. Close to come back."
    val open = { reveal(chat.place, "Chat", if (word == "react to") "Find ${said(line.brief)} and press and hold it to react. Close to come back." else detail) }
    if (visits.top !== chat) tell("Couldn’t $word a message", "Open Instagram") { open() }
    else if (word == "react to") tell("Your reaction wasn’t sent", "Open Instagram") { open() }
    else ask("${word.replaceFirstChar(Char::uppercase)} on Instagram", "Nothing was changed. The applet couldn’t make sure that Instagram’s menu was for this message, so you finish it on Instagram’s own page.", "Open Instagram", "Not now", danger = false) { open() }
}

/** The same for a note. [words] go along as a copy, since they were written here. */
internal fun App.finishNote(words: String) = ask("Finish on Instagram", if (words.isEmpty()) "Nothing was deleted. The applet couldn’t make sure that Instagram showed this note." else
    "Your note wasn’t shared. The applet couldn’t make sure of the note it replaces or of who would see it. Your words are copied for Instagram’s own page.", "Open Instagram", "Not now", danger = false) {
    if (words.isNotEmpty()) copy(words, "Your note is copied")
    reveal(Site.inbox, "Your note", if (words.isEmpty()) "Tap your note, then choose Delete note. Close to come back." else "Tap your picture, paste your words and check who sees them. Close to come back.")
}

internal fun App.revealComment(post: Post, comment: String, title: String = "Comment", detail: String = "This comment is shown first on Instagram’s own page.") =
    reveal(Site.comment(post.code, comment), title, detail)

/** [title] is what the reader chose: to edit, pin or delete one comment. */
internal fun App.changeComment(post: Post, comment: Said, title: String) = revealComment(post, comment.id, title,
    "Press and hold ${if (comment.text.isBlank()) "the first comment" else said(comment.text)}, then choose ${title.substringBefore(' ')}. Close to come back.")
