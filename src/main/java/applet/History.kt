package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** What the reader did on Instagram. Instagram shows these lists on its own pages only. */
internal class HistoryScreen : Screen {
    override val key = "your activity"

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Your activity") {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            @Composable
            fun row(label: String, glyph: Glyph, path: String, note: String = "") = Go(label, note = note, glyph = glyph) { app.reveal(Place(path), label) }
            Section("Interactions")
            row("Likes", Icons.Heart, "/your_activity/interactions/likes/")
            row("Comments", Icons.Comment, "/your_activity/interactions/comments/")
            row("Story replies", Icons.Reply, "/your_activity/interactions/story_replies/")
            row("Reviews", Icons.Star, "/your_activity/interactions/reviews/")
            Section("What you shared")
            row("Posts", Icons.Photo, "/your_activity/photos_and_videos/posts/")
            row("Reels", Icons.Reels, "/your_activity/photos_and_videos/reels/")
            row("Highlights", Icons.Album, "/your_activity/photos_and_videos/highlights/")
            row("Story archive", Icons.Archive, "/archive/stories/")
            Section("Account")
            row("Account history", Icons.Clock, "/your_activity/account_history/", "Changes to your account since you made it")
            row("Download your information", Icons.Download, "/download/request/")
            Note("Instagram keeps these lists on its own pages. Each one opens there.")
            Spacer(Modifier.navigationBarsPadding().height(DockHeight + 16.dp))
        }
    }
}
