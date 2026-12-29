package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.text.Normalizer

private val spacing = Regex("""[\s\p{Z}]+""")
private val invisible = Regex("[\u00AD\u200B\uFE0E\uFE0F\uFEFF]")
internal fun wordKey(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .replace(invisible, "").replace(spacing, " ").trim().lowercase()

private fun wordPart(point: Int) = Character.isLetterOrDigit(point) || point == '_'.code ||
    Character.getType(point) == Character.NON_SPACING_MARK.toInt()

/** Literal phrases, including punctuation and emoji. A short word must not match inside a longer one. */
private fun String.hasPhrase(phrase: String): Boolean {
    var start = indexOf(phrase)
    while (start >= 0) {
        val end = start + phrase.length
        if ((start == 0 || !wordPart(codePointAt(start)) || !wordPart(codePointBefore(start))) &&
            (end == length || !wordPart(codePointBefore(end)) || !wordPart(codePointAt(end)))) return true
        start = indexOf(phrase, start + 1)
    }
    return false
}

internal data class PersonalWords(
    val entries: Set<String> = emptySet(),
    val comments: Boolean = true,
    val requests: Boolean = true
) {
    private val phrases = entries.map(::wordKey).filter(String::isNotBlank).toSet()

    fun problem(input: String): String? {
        val key = wordKey(input)
        return when {
            key.isEmpty() -> "Enter a word or phrase."
            input.codePointCount(0, input.length) > 80 -> "Use up to 80 characters."
            key in phrases -> "Already on your list."
            entries.size >= 100 -> "Remove a word before adding another."
            else -> null
        }
    }

    private fun matches(text: String?): Boolean {
        if (phrases.isEmpty() || text.isNullOrBlank()) return false
        val normalized = wordKey(text)
        return phrases.any { normalized.hasPhrase(it) }
    }

    fun comment(mine: Boolean, text: String, translation: String? = null) =
        comments && !mine && (matches(text) || matches(translation))

    fun request(mine: Boolean, vararg parts: String?) = requests && !mine && parts.any(::matches)

    fun preview(mine: Boolean, text: String): String? = text.takeUnless { request(mine, it) }
}

internal enum class Mailbox {
    INBOX, REQUEST, UNKNOWN;

    fun rules(words: PersonalWords) = words.takeIf { this != INBOX && it.requests && it.entries.isNotEmpty() }

    fun preview(words: PersonalWords, mine: Boolean, text: String): String? =
        if (this == INBOX) text else words.preview(mine, text)
}

internal fun mailbox(folder: String?, request: Boolean = false): Mailbox = when {
    request || folder == "asks" || folder == "hidden" -> Mailbox.REQUEST
    folder == "inbox" -> Mailbox.INBOX
    else -> Mailbox.UNKNOWN
}

internal fun matchesRequest(term: String, names: List<String>, preview: String?) =
    term.isBlank() || names.any { it.contains(term, true) } || preview?.contains(term, true) == true

/** Keep the original list key and position. Never compose hidden text, links or copy actions. */
@Composable
internal fun Filtered(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        SheetRow(if (open) "Hide $label again" else "Show $label hidden by your word list",
            if (open) Icons.EyeOff else Icons.Eye) { open = !open }
        if (open) content()
    }
}

/** The list kept on this phone. It works on what Instagram already sent, and tells Instagram nothing. */
@Composable
internal fun WordList(app: App, owner: String) {
    val rules = app.library.words
    val input = remember(owner) { TextFieldState() }
    var error by remember(owner) { mutableStateOf("") }
    fun save(next: PersonalWords) = app.fronted && app.library.saveWords(owner, next)
    fun add() {
        var next = rules
        val left = mutableListOf<String>()
        var problem = ""
        for (word in input.text.split(',').map(String::trim).filter(String::isNotEmpty)) {
            val wrong = next.problem(word)
            if (wrong == null) next = next.copy(entries = next.entries + word) else { left += word; problem = wrong }
        }
        // What was typed stays in the field when it was not kept.
        if (next !== rules && !save(next)) return
        error = problem
        input.setTextAndPlaceCursorAtEnd(left.joinToString(", "))
    }
    Section("Your own words on this phone")
    Field(input, "Add words", Modifier.padding(horizontal = 16.dp), "Separate with commas", help = "Capital letters don’t matter. You can always show one hidden comment or request.", wrong = error, action = ImeAction.Done, send = ::add)
    if (input.text.isNotBlank()) Button("Add", Modifier.padding(start = 16.dp, bottom = 12.dp), Kind.LINE, small = true) { add() }
    if (rules.entries.isNotEmpty()) FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).animateContentSize(Motion.quick()), Arrangement.spacedBy(8.dp)) {
        for (word in rules.entries.sortedBy(::wordKey)) key(word) {
            Chip(word, false, Modifier.clearAndSetSemantics { contentDescription = "Remove $word"; role = Role.Button; onClick { save(rules.copy(entries = rules.entries - word)); true } }, cross = true) {
                error = ""
                save(rules.copy(entries = rules.entries - word))
            }
        }
    }
    Spacer(Modifier.fillMaxWidth().line().height(1.dp))
    Toggle("Hide comments with these words", "Also in replies and in Notifications", rules.comments) { save(rules.copy(comments = it)) }
    Toggle("Hide message requests with these words", "Chats you accepted stay as they are", rules.requests) { save(rules.copy(requests = it)) }
}
