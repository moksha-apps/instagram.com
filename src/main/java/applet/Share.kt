package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*

/** What is sent: a post, or one slide of a story. The website shares it where [page] is, and knows it by [code]. */
@Immutable
class Shared(val id: String, val code: String, val page: Place, val story: Boolean) {
    constructor(post: Post) : this(post.id, post.code, Site.post(post.code), false)
    val word get() = if (story) "story" else "post"
}

/** Gives a post or a story to someone: in a message on Instagram's own page, or as a link anywhere else. */
@Stable
class ShareScreen(private val item: Shared) : Screen {
    override val key = "share:${item.id}"
    override val place = null
    override val bare = true
    override val rises = true
    override val clear = true
    private val panel = Panel()

    @Composable
    override fun Draw(app: App, live: Live) = Panel(app, this, panel, "Share") {
        SheetRow("Send in a message", Icons.Plane, note = OPENS) {
            app.back()
            app.finish(Effect.SHARE, item.page, hint = "Tap the paper plane under this ${item.word}, then choose who gets it.")
        }
        SheetRow("Copy link", Icons.Link) { app.copy(Site.address(item.page), "Link copied"); app.back() }
        SheetRow("More apps", Icons.Forward) { app.send(item.page) }
    }
}

internal enum class Delivery { COMPLETE, FAILED, POST_ONLY, TEXT_ONLY, CHECK_CHAT }

/** A single press may send two messages. Missing evidence is never a reason to resend either. */
internal fun delivery(result: Outcome, withText: Boolean, post: Boolean?, text: Boolean?): Delivery = when {
    result == Outcome.DONE -> Delivery.COMPLETE
    !withText -> if (result == Outcome.FAILED) Delivery.FAILED else Delivery.CHECK_CHAT
    post == null || text == null -> Delivery.CHECK_CHAT
    post && text -> Delivery.COMPLETE
    post -> Delivery.POST_ONLY
    result != Outcome.FAILED -> Delivery.CHECK_CHAT
    text -> Delivery.TEXT_ONLY
    else -> Delivery.FAILED
}
