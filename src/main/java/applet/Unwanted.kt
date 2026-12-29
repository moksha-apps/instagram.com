package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What stands in the feed for a post the reader did not want. It is gone here at once. Instagram hears of it only from the reader. */
@Composable
fun Unwanted(app: App, live: Live, post: Post) = Column(Modifier.fillMaxWidth().line().padding(horizontal = 16.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
    Label("Post hidden", size = 15, color = colors.strong, weight = FontWeight.Bold)
    Label("Only in this app. Instagram doesn’t know yet.", Modifier.padding(top = 2.dp), 13.5f, colors.quiet)
    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
        Button("Undo", kind = Kind.LINE, small = true) { live.actions.unwanted(post, false) }
        Button("Tell Instagram", kind = Kind.LINE, small = true) { app.finish(Effect.HIDE, Site.post(post.code)) }
    }
}

fun Actions.unwanted(post: Post, on: Boolean) { feeds.mark(post).out = if (on) "" else null }
