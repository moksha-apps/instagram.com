package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/*
 * Changes that Instagram makes from a menu or a question that does not say which one it is about. Nothing on the page proves
 * that such a menu belongs to the item that was chosen here, so the applet presses nothing: it opens Instagram at the item
 * and says what to tap.
 */

/**
 * After a visit to Instagram, only the reader knows whether what they wrote went out. [clear] runs when they say that it may go, [keep]
 * when they say that it stays, and only while the words are the [same] as before.
 */
internal fun App.release(from: Screen, word: String, same: () -> Boolean, keep: () -> Unit = {}, clear: () -> Unit) {
    if (visits.top !== from || !fronted || !same()) return
    ask("Clear your $word here?", "The applet can’t tell whether Instagram sent it. Keep it if you’re not sure.", "Clear it", "Keep it", danger = false, refuse = keep) { if (same()) clear() }
}

/** Words that were not sent when their page had to close. [to] is the comment they answer, by [name], or nothing. */
@Immutable
internal class Unsent(val text: String, val to: String, val name: String)

/**
 * Words being written about one post or story, in one [field] that always begins empty. When their page has to close because the
 * reader may not see that any more, they are kept by [key] for this owner until the reader uses or throws them away: see [KeptWords].
 */
@Stable
internal class Writing(private val key: String) {
    val field = TextFieldState()
    /** What went to Instagram's page. It isn't kept as unsent unless the reader says that it stays. */
    private var handed: Pair<String, String?>? = null
    /** Words that were kept stand in the field. Until it is empty they are shown and used only while both pages are the reader's: see [Proven]. */
    var claimed by mutableStateOf(false)
        private set

    /** Lets kept words into the field by [fill]. */
    fun claim(fill: () -> Unit) { claimed = true; fill() }

    fun emptied() { claimed = false }

    /** Whether what stands in the field may be used at this moment. */
    fun free(owners: Owners) = !claimed || owners.holds()

    private fun now(to: Said?) = field.text.trim().toString() to to?.id

    /** Nothing is written. The name in front of an answer to [to] came by itself. */
    fun bare(to: Said? = null) = field.text.trim().let { it.isEmpty() || to != null && it.toString() == "@${to.by.handle}" }

    /** Copies the words and opens Instagram at [place]. Once the reader is back, they say whether the words may go. */
    fun hand(app: App, from: Screen, effect: Effect, place: Place, word: String, hint: String = effect.hint, to: () -> Said? = { null }, then: suspend () -> Unit = {}, clear: () -> Unit = { field.clearText() }) {
        val what = now(to())
        app.finish(effect, place, what.first, hint, went = { handed = if (it) what else null }) {
            then()
            app.release(from, word, { now(to()) == what }, { handed = null }, clear)
        }
    }

    /** The page is gone. Only when it was [forced] to go are the words kept, since the reader didn't leave them. */
    fun close(live: Live, forced: Boolean, to: Said? = null) {
        if (forced && !bare(to) && now(to) != handed) live.feeds.kept[key] = listOf(Unsent(field.text.toString(), to?.id.orEmpty(), to?.by?.handle.orEmpty())) + live.feeds.kept[key].orEmpty()
    }
}

/** Draws the field of [writing] and what belongs to it. With kept words in it, it isn't there at all until both pages are the reader's. */
@Composable
internal fun Proven(writing: Writing, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val owners = LocalOwners.current
    LaunchedEffect(writing) { snapshotFlow { writing.field.text.isEmpty() }.collect { if (it) writing.emptied() } }
    if (!writing.claimed || owners.matched) content()
    else FlowRow(modifier.fillMaxWidth().heightIn(min = 48.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Label(if (owners.failed) "Couldn’t check whose words these are" else "Checking your account", Modifier.padding(end = 6.dp), 13.5f, colors.soft)
        if (owners.failed) Word(AGAIN) { owners.tries++ }
    }
}

/**
 * Says that words were kept by [key], over the field of [writing] they came from. Only while both pages are the reader's, and each time
 * asked anew. It says how many there are and how the latest begin, so the reader knows what they use or throw away. They can be used
 * while nothing is written there, apart from the name of the one [to] answers.
 * [aim] is the comment they would answer now: "" for none, null when that one isn't here. [note] and [action] say it, and the button
 * does what it said or, if that changed since it was drawn, nothing.
 */
@Composable
internal fun KeptWords(live: Live, key: String, writing: Writing, modifier: Modifier = Modifier, to: () -> Said? = { null }, aim: (Unsent) -> String? = { "" }, note: (String?) -> String = { "You have unsent words" }, action: (String?) -> String = { "Use them" },
                       use: (Unsent, String?) -> Unit = { it, _ -> writing.field.setTextAndPlaceCursorAtEnd(it.text) }) {
    val owners = LocalOwners.current
    if (!owners.matched) return
    val all = live.feeds.kept[key].orEmpty()
    val words = all.firstOrNull() ?: return
    val target = aim(words)
    val empty by remember(writing) { derivedStateOf { writing.bare(to()) } }
    val drop = { live.feeds.kept[key].orEmpty().minus(words).let { if (it.isEmpty()) live.feeds.kept.remove(key) else live.feeds.kept[key] = it } }
    FlowRow(modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.padding(end = 6.dp)) {
            Label(note(target) + if (all.size > 1) " (1 of ${all.size})" else "", size = 13.5f, color = colors.soft)
            Label("“${remember(words) { words.text.trim().take(200).replace(Regex("\\s+"), " ") }}”", size = 14f, color = colors.text, lines = 1)
        }
        // A button is never kept for other words or another comment, not even under a finger.
        key(words, target) {
            if (empty) Word(action(target)) { if (owners.holds() && writing.bare(to()) && aim(words) == target) { writing.claim { use(words, target) }; drop() } }
            Word("Throw away", color = colors.quiet) { if (owners.holds()) drop() }
        }
    }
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
internal fun App.revealComment(post: Post, comment: String, title: String = "Comment", detail: String = "Look for this comment on Instagram’s own page. It may be further down.", thread: String = "") =
    reveal(Site.comment(post.code, comment, thread = thread), title, detail)

/** [title] is what the reader chose: to edit, pin or delete one comment. */
internal fun App.changeComment(post: Post, comment: Said, title: String) = revealComment(post, comment.id, title,
    "Look for the comment by ${comment.by.handle} from ${moment(comment.at)}. Press and hold it, then choose ${title.substringBefore(' ')}. Close to come back.", comment.thread)

/** Says that [text] is only for Instagram's own app, and opens [place] there. */
internal fun App.elsewhere(title: String, text: String, place: Place) = show {
    SheetTitle(title)
    Note(text)
    Button("Open Instagram’s app", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), glyph = Icons.Open, wide = true) { outside(place) }
}
