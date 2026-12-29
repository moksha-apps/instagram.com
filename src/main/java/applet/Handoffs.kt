package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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

/**
 * Words being written about one post or story. When their page has to close because the reader may not see that any more, they wait by
 * [key] with whatever else this owner has not sent. They come back on the same post or story, and only while both pages are the reader's.
 */
@Stable
internal class Unsent(private val key: String) {
    private val fresh = TextFieldState()
    private var kept by mutableStateOf<TextFieldState?>(null)
    private var owners by mutableStateOf<Owners?>(null)
    /** Words were kept here, so the page has to find out whose they are. */
    var waits by mutableStateOf(false)
        private set
    /** What was typed since goes before what was kept. */
    val field get() = kept?.takeIf { owners?.matched == true && fresh.text.isBlank() } ?: fresh

    @Composable
    fun Follow(live: Live) {
        val now = LocalOwners.current
        val matched = now.matched
        SideEffect { owners = now; if (key in live.feeds.drafts) waits = true; if (matched && kept == null) kept = live.feeds.drafts.remove(key) }
    }

    /** The page is gone. Only when it was [forced] to go are the words kept, since the reader didn't leave them. */
    fun close(live: Live, forced: Boolean) { if (forced) listOfNotNull(fresh, kept).firstOrNull { it.text.isNotBlank() }?.let { live.feeds.drafts[key] = it } }
}

/** Something that was prepared here and is set on Instagram by the reader. [text] is what can be pasted there. */
@Immutable
internal class Due(val title: String, val value: String, val text: String = "")

/** What is left to do on Instagram. Each piece of text has a button that copies it. */
@Composable
internal fun Dues(app: App, list: List<Due>, copied: (Due) -> Unit = {}) {
    var last by remember(list.size) { mutableIntStateOf(-1) }
    list.forEachIndexed { index, due ->
        ItemRow(due.title, sub = due.value, subLines = 20, top = true) {
            if (due.text.isNotEmpty()) Word(if (last == index) "Copied" else "Copy") { app.carry(due.text); last = index; copied(due) }
        }
    }
}

/** Said beside what the reader writes, before the tap that copies it and opens Instagram. */
@Composable
internal fun Copying(shown: Boolean, modifier: Modifier = Modifier, word: String = "send") {
    AnimatedVisibility(shown, enter = Motion.open, exit = Motion.shut) { Label("Your words are copied, and Instagram opens for you to $word them.", modifier, 13, colors.quiet) }
}

/**
 * Shows what was changed here, then opens Instagram at [place], where the reader makes the same changes. Its page takes one
 * copied text at a time, so what they wrote stays on the screen below until they leave it.
 */
internal fun App.hand(effect: Effect, place: Place, title: String, list: List<Due>, hint: String, back: suspend () -> Unit = {}) = show {
    var copied by remember { mutableStateOf<Due?>(null) }
    val texts = list.filter { it.text.isNotEmpty() }
    SheetTitle(title)
    Dues(this@hand, list) { copied = it }
    Note("Nothing is changed yet. You make these changes on Instagram’s own page." + when {
        texts.isEmpty() -> ""
        copied != null -> " “${copied?.title}” is copied."
        else -> " “${texts[0].title}” is copied when it opens."
    } + if (texts.size > 1) " Come back here to copy the next one." else "")
    Button(OPEN, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), wide = true) { finish(effect, place, if (copied == null) texts.firstOrNull()?.text.orEmpty() else "", hint, back = back) }
}

/** [word] is what the reader chose for [line]. Its chat opens, with what to do there. The bar over Instagram's page never repeats a message. */
internal fun App.changeMessage(chat: ChatScreen, line: Line, word: String) = finish(Effect.MESSAGE_CHANGE, chat.place,
    hint = "Find the message from ${moment(line.at / 1000)} and press and hold it" + if (word == "react to") " to react." else ", then choose ${word.replaceFirstChar(Char::uppercase)}.")

/** Instagram's page of [post], opened at one comment. */
internal fun App.revealComment(post: Post, comment: String, title: String = "Comment", detail: String = "Look for this comment on Instagram’s own page. It may be further down.") =
    reveal(Site.comment(post.code, comment), title, detail)

/** [title] is what the reader chose: to edit, pin or delete one comment. */
internal fun App.changeComment(post: Post, comment: Said, title: String) = revealComment(post, comment.id, title,
    "Look for the comment by ${comment.by.handle} from ${moment(comment.at)}. Press and hold it, then choose ${title.substringBefore(' ')}. Close to come back.")

/** Says that [text] is only for Instagram's own app, and opens [place] there. */
internal fun App.elsewhere(title: String, text: String, place: Place) = show {
    SheetTitle(title)
    Note(text)
    Button("Open Instagram’s app", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), glyph = Icons.Open, wide = true) { outside(place) }
}
