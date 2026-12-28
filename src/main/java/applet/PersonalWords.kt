package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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

@Composable
internal fun WordSettings(app: App, owner: String) {
    val rules = app.library.words
    val input = remember(owner) { TextFieldState() }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    fun save(next: PersonalWords) {
        if (app.fronted) app.library.saveWords(owner, next)
    }
    fun add() {
        val text = input.text.toString().trim()
        error = rules.problem(text)
        if (error == null) {
            save(rules.copy(entries = rules.entries + text))
            input.clearText()
        }
    }
    Divider(Modifier.padding(vertical = 8.dp))
    Label("Personal word list", Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        17, colors.strong, FontWeight.Bold)
    Label("Add one word, phrase or emoji at a time. Matches ignore case. You can reveal each match without removing the word.",
        Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Typing(input, "Word or phrase", Modifier.weight(1f).background(colors.field, RoundedCornerShape(12.dp))
            .heightIn(min = 48.dp).padding(horizontal = 12.dp), action = ImeAction.Done, send = ::add)
        Button("Add", Modifier.padding(start = 8.dp), enabled = input.text.isNotBlank(), small = true) { add() }
    }
    error?.let { Label(it, Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.danger) }
    Toggle("Filter comments", "Includes replies and comment previews in Activity.", rules.comments) {
        save(rules.copy(comments = it))
    }
    Toggle("Filter message requests", "Hide matches in requests and until Instagram identifies a linked chat. Accepted chats stay unchanged.", rules.requests) {
        save(rules.copy(requests = it))
    }
    for (word in rules.entries.sortedBy(::wordKey)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(word, Modifier.weight(1f), 16)
            Tap(Icons.Close, "Remove $word") {
                error = null
                save(rules.copy(entries = rules.entries - word))
            }
        }
    }
    Step("Hidden words on Instagram", "", Icons.Block) { app.open(SettingScreen(Settings.WORDS)) }
}
