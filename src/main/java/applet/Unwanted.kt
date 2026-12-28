package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Hidden only in the applet, as Instagram could not be told: it no longer lists the post, or there is no connection. */
private const val HERE = "here"

/** What stands in the feed for a post the reader did not want. */
@Composable
fun Unwanted(live: Live, post: Post, from: Place) = Column(Modifier.fillMaxWidth().line().padding(horizontal = 16.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
    val why = live.feeds.mark(post).out.orEmpty()
    Label(when (why) { "author" -> "All posts from ${post.author.handle} hidden"; "snooze" -> "Suggested posts paused for 30 days"; else -> "Post hidden" }, size = 15, color = colors.strong, weight = FontWeight.Bold)
    Label(when (why) { "" -> "You’ll see fewer posts like this."; HERE -> "Only in this app. Instagram couldn’t be told."; else -> "Instagram will take it into account." }, Modifier.padding(top = 2.dp), 13.5f, colors.quiet)
    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
        Button("Undo", kind = Kind.LINE, small = true) { live.actions.unwanted(post, false, from) }
        if (why.isEmpty()) Button("Hide all from this account", kind = Kind.LINE, small = true) { live.actions.unwanted(post, "author", from) }
    }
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
