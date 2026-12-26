package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Foreign words in the reader's language. Kept, so that turning back and forth asks Instagram only once. */
@Stable
class Version {
    var text by mutableStateOf<String?>(null)
    var shown by mutableStateOf(false)
    var busy by mutableStateOf(false)
    private var made: Words? = null

    /** Null while the words are shown as they were written. [author] starts them when given. */
    fun words(author: String = ""): Words? = if (!shown) null else made ?: Words.of(text.orEmpty(), author).also { made = it }
}

fun Actions.translate(post: Post, from: Place, caption: String = post.captionId) = translate(caption) { listOf(from, Site.comments(post.code, post.id)).distinct().any { !it.desk && asks(post, caption, null, it) } }
fun Actions.translate(post: Post, comment: Said, place: Place) = translate(comment.id) { asks(post, comment.id, comment.args(), place) }

private suspend fun Actions.asks(post: Post, id: String, comment: JSONObject?, place: Place) = web.at(place) {
    // The page draws its words a moment after it was opened.
    var came = false
    while (!came) { came = view("translate", "translate $id", JSONObject().put("id", id).put("code", post.code).put("comment", comment)); if (!came && !web.filling) break; if (!came) delay(400) }
    came
} == true

/** Turns the words of [id] to the reader's language or back. [ask] has the page fetch them, the first time only. Only a translation of the words [of] counts, for words that can change. */
fun Actions.translate(id: String, version: Version = feeds.version(id), of: String? = null, ask: suspend () -> Boolean) {
    if (version.busy) return
    if (version.text != null) { version.shown = !version.shown; return }
    version.busy = true
    scope.launch {
        try {
            val key = "translation:$id"
            val info = feeds.info(key)
            val text = if (ask()) withTimeoutOrNull(3_000) { while (info.value == null || of != null && info.value?.optString("of") != of) delay(30); info.value?.optString("text") } else null
            feeds.drop(key)
            when {
                text == null -> tell("Couldn’t translate this", null) {}
                text.isBlank() -> { version.text = ""; tell("Instagram has no translation for this", null) {} }
                else -> { version.text = text; version.shown = true }
            }
        } finally { version.busy = false }
    }
}

/** Under foreign words: turns them into the reader's language and back. */
@Composable
fun Translate(version: Version, modifier: Modifier = Modifier, action: () -> Unit) {
    // Instagram offers it for some words it then has no translation for.
    if (version.text != "") Label(if (version.busy) "Translating…" else if (version.shown) "See original" else "See translation",
        modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !version.busy, role = Role.Button, onClick = action).padding(vertical = 8.dp), 13, colors.quiet, FontWeight.SemiBold)
}
