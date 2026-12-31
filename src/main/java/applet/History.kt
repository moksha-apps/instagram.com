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
            fun row(label: String, glyph: Glyph, path: String, hint: String, note: String = "") = Go(label, note = note, glyph = glyph) { app.reveal(Place(path), label, hint) }
            Section("Interactions")
            row("Likes", Icons.Heart, "/your_activity/interactions/likes/", "Choose Select to unlike several at once. You can like them again later, one by one.")
            row("Comments", Icons.Comment, "/your_activity/interactions/comments/", "Choose Select to delete several at once. Deleted comments don’t come back.")
            // Instagram lists these on the reader's own profile.
            live.account.self?.let { row("Reposts", Icons.Repost, Site.profile(it.handle, "reposts").path, "Here are the posts and reels you reposted.") }
            row("Story replies", Icons.Reply, "/your_activity/interactions/story_replies/", "Here are your replies to stories, with your votes and answers.")
            row("Reviews", Icons.Star, "/your_activity/interactions/reviews/", "Reviews you write for shops and places show up here.")
            Section("What you shared")
            row("Posts", Icons.Photo, "/your_activity/photos_and_videos/posts/", "Choose Select to archive or delete several posts at once.")
            row("Reels", Icons.Reels, "/your_activity/photos_and_videos/reels/", "Choose Select to archive or delete several reels at once.")
            row("Highlights", Icons.Album, "/your_activity/photos_and_videos/highlights/", "Deleting a highlight here leaves its stories in your archive.")
            row("Story archive", Icons.Archive, "/archive/stories/", "Only you can see these. A story moves here after 24 hours.")
            Section("Account")
            row("Account history", Icons.Clock, "/your_activity/account_history/", "Here are changes to your name, bio and privacy, newest first.", "Changes to your account since you made it")
            row("Download your information", Icons.Download, "/download/request/", "Instagram writes to you when the copy is ready.")
            Note("Instagram keeps these lists on its own pages. Each one opens there.")
            Spacer(Modifier.navigationBarsPadding().height(DockHeight + 16.dp))
        }
    }
}
