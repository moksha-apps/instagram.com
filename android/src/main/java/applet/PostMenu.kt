package applet

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable

/** Everything else that can be done with a post. */
@Composable
fun ColumnScope.PostSheet(app: App, live: Live, post: Post, from: Place) {
    val mark = live.feeds.mark(post)
    SheetRow(if (mark.saved) "Remove from saved" else "Save", if (mark.saved) Icons.BookmarkFill else Icons.Bookmark) { app.hide(); live.actions.save(post, !mark.saved, from) {} }
    if (post.offer == null && !post.hidden && mark.likes > 0) SheetRow("See who liked it", Icons.Heart) { app.hide(); app.likers(post) }
    SheetRow("Copy link", Icons.Link) { app.copy(Site.address(Site.post(post.code))) }
    SheetRow("Share with another app", Icons.Share) { app.send(Site.post(post.code)) }
    SheetRow("Open profile", Icons.Person) { app.hide(); app.person(post.author.handle) }
    SheetRow("Report and more on Instagram", Icons.Globe) { app.reveal(Site.post(post.code), "Post") }
}
