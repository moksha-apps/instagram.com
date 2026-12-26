package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Hidden only in the applet, as Instagram could not be told: it no longer lists the post, or there is no connection. */
private const val HERE = "here"

/** What stands in the feed for a suggested post the reader did not want. */
@Composable
fun Unwanted(live: Live, post: Post, from: Place) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(colors.card).padding(vertical = 12.dp)) {
    val why = live.feeds.mark(post).out.orEmpty()
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(when (why) { "author" -> "No more suggestions from ${post.author.handle}"; "snooze" -> "Suggested posts are off for 30 days"; else -> "Post hidden" }, size = 17, color = colors.strong, weight = FontWeight.SemiBold)
            Label(when (why) { "" -> "You will see fewer posts like it. Tell Instagram why if you like."; HERE -> "Only in this app. Instagram couldn’t be told."; else -> "Thanks. Instagram will take it into account." }, Modifier.padding(top = 2.dp), 14, colors.quiet)
        }
        Pill("Undo", Modifier.padding(horizontal = 12.dp), quiet = true) { live.actions.unwanted(post, false, from) }
    }
    if (why.isEmpty()) for ((key, text) in listOf("author" to "Don’t suggest posts from ${post.author.handle}", "snooze" to "Snooze all suggested posts for 30 days", "uneasy" to "This post made me uncomfortable"))
        Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { live.actions.unwanted(post, key, from) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), Alignment.CenterStart) { Label(text, size = 15, color = colors.text) }
}

private fun args(post: Post) = JSONObject().put("id", post.id).put("code", post.code).put("handle", post.author.handle)

/** The website may be scrolled far from the post, so it is brought there first. */
private suspend fun Actions.near(post: Post, command: String, args: JSONObject, from: Place): Outcome = web.at(from) {
    if (submit("seekPost", "seek ${post.id}", args(post)) == Outcome.DONE) submit(command, "hide ${post.id}", args) else Outcome.FAILED
} ?: Outcome.FAILED

fun Actions.unwanted(post: Post, on: Boolean, from: Place) {
    val mark = feeds.mark(post)
    val before = mark.out
    if (!on && before == HERE) { mark.out = null; return }
    wish("hide ${post.id}", on, {}, { mark.out = if (it) "" else null }, { near(post, if (it) "hidePost" else "showPost", args(post), from) }) { result, held ->
        // The reader wants it gone, whether Instagram hears of it or not.
        if (on && result == Outcome.FAILED) { mark.out = HERE; return@wish }
        mark.out = if (held) before.orEmpty() else null
        tell(if (result == Outcome.UNSURE) "Not confirmed by Instagram" else "Couldn’t bring the post back", null) {}
    }
}

fun Actions.unwanted(post: Post, why: String, from: Place) {
    val mark = feeds.mark(post)
    mark.out = why
    scope.launch {
        val result = near(post, "hideWhy", args(post).put("why", why), from)
        if (result == Outcome.DONE) return@launch
        // Undo may have been pressed in the meantime.
        if (mark.out == why) mark.out = ""
        tell(if (result == Outcome.UNSURE) "Not confirmed by Instagram" else "Couldn’t send the reason", null) {}
    }
}
