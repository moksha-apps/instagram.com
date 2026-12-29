package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

fun App.edit(post: Post) { if (live != null) open(EditPostScreen(this, live!!.feeds.now(post))) }

/** Changes to a post that is already shared. The caption can be written here; Instagram's own page saves it with everything else. */
@Stable
class EditPostScreen(private val app: App, private val post: Post) : Screen {
    override val key = "edit:${post.id}"
    override val place = null
    override val bare = true
    private val words = TextFieldState(post.caption)
    private val caption get() = words.text.trim().toString()
    private val changed by derivedStateOf { caption != post.caption.trim() }
    override val inner get() = changed

    override fun back(): Boolean {
        if (!changed) return false
        app.ask("Discard your caption?", "The post stays as it was.", "Discard", no = "Keep editing") { if (app.visits.top === this) app.visits.pop() }
        return true
    }

    private fun open(live: Live, text: String, hint: String) = app.finish(Effect.OWN_POST, Site.post(post.code), text, hint) {
        live.web.outdate(Site.profile(post.author.handle))
        live.actions.again(Site.post(post.code, true))
    }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, if (post.film) "Edit reel" else "Edit post", {
        Button("Continue", Modifier.padding(end = 8.dp), enabled = changed && caption.length <= WORDS, small = true) {
            open(live, caption, "Open the three dots, then Edit. " + if (caption.isEmpty()) "Empty the caption there." else "Paste your caption there, it is copied.")
        }
    }) {
        fun change(what: String) = open(live, "", "Open the three dots, then Edit. You can change $what there.")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            val finding = CaptionBox(live, words) {
                Box {
                    Picture(post.shots.firstOrNull()?.url(220).orEmpty(), 220, Modifier.size(72.dp), Control)
                    if (post.shots.size > 1) Plated("${post.shots.size}", Modifier.align(Alignment.TopEnd).padding(4.dp))
                }
            }
            if (!finding) {
                Step("Place", post.place, Icons.Location) { change("the place") }
                Step("Collaborators", (post.with + post.invited).joinToString { it.handle }, Icons.PersonAdd) { change("who shares it with you") }
                if (post.shots.any { it.video.isEmpty() }) Step("Alt text", "", Icons.Access) { change("the alt text") }
                Step("AI label", "", Icons.Tag) { change("the AI label") }
                Note("Changes are saved on Instagram’s own page. What you write here goes along as a copy.")
            }
        }
    }
}
