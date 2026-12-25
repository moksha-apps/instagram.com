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

fun Actions.translate(post: Post, from: Place, caption: String = post.captionId) = translate(feeds.version(caption), post, caption, null, listOf(from, Site.comments(post.code, post.id)).distinct().filter { !it.desk })
fun Actions.translate(post: Post, comment: Said, place: Place) = translate(feeds.version(comment.id), post, comment.id, comment.args(), listOf(place))

private fun Actions.translate(version: Version, post: Post, id: String, comment: JSONObject?, places: List<Place>) {
    if (version.busy) return
    if (version.text != null) { version.shown = !version.shown; return }
    version.busy = true
    scope.launch {
        try {
            val key = "translation:$id"
            val info = feeds.info(key)
            val asked = places.any { place -> web.at(place) {
                // The page draws its words a moment after it was opened.
                var came = false
                while (!came) { came = view("translate", "translate $id", JSONObject().put("id", id).put("code", post.code).put("comment", comment)); if (!came && !web.filling) break; if (!came) delay(400) }
                came
            } == true }
            val text = if (asked) withTimeoutOrNull(3_000) { while (info.value == null) delay(30); info.value?.optString("text") } else null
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
