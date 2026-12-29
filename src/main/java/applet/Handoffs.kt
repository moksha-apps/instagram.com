package applet

/*
 * Changes that Instagram makes from a menu or a question that does not say which one it is about. Nothing on the page proves
 * that such a menu belongs to the item that was chosen here, so the applet presses nothing: it opens Instagram at the item
 * and says what to tap.
 */

internal fun said(text: String) = text.replace(Regex("\\s+"), " ").trim().let { if (it.length > 40) "“${it.take(40).trim()}…”" else "“$it”" }

/** [word] is what the reader chose for [line]. Its chat opens, with what to do there. */
internal fun App.changeMessage(chat: ChatScreen, line: Line, word: String) = finish(Effect.MESSAGE_CHANGE, chat.place,
    hint = "Find ${said(line.brief)} and press and hold it" + if (word == "react to") " to react." else ", then choose ${word.replaceFirstChar(Char::uppercase)}.")

/** The same for a note. [words] go along as a copy, since they were written here. */
internal fun App.revealComment(post: Post, comment: String, title: String = "Comment", detail: String = "This comment is shown first on Instagram’s own page.") =
    reveal(Site.comment(post.code, comment), title, detail)

/** [title] is what the reader chose: to edit, pin or delete one comment. */
internal fun App.changeComment(post: Post, comment: Said, title: String) = revealComment(post, comment.id, title,
    "Press and hold ${if (comment.text.isBlank()) "the first comment" else said(comment.text)}, then choose ${title.substringBefore(' ')}. Close to come back.")
