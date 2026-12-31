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

/** Changes to a post that is already shared. They are prepared here, and the reader makes them on Instagram's own page. */
@Stable
class EditPostScreen(private val app: App, private val post: Post) : Screen {
    override val key = "edit:${post.id}"
    override val place = null
    override val bare = true
    private val words = TextFieldState(post.caption)
    private val caption get() = words.text.trim().toString()
    private val before = post.place.ifEmpty { null }?.let { Venue(post.placeId, it, "", "") }
    private var spot by mutableStateOf(before)
    /** Everyone who is asked to share the post and hasn’t answered, those from before included. */
    private val mates = mutableStateListOf<Author>().apply { addAll(post.invited) }
    private val alts = post.shots.map { TextFieldState(it.alt) }
    private val changed by derivedStateOf { dues().isNotEmpty() }
    override val inner get() = changed

    override fun back(): Boolean {
        if (!changed) return false
        app.ask("Discard your changes?", "The post stays as it was.", "Discard", no = "Keep editing") { if (app.visits.top === this) app.visits.pop() }
        return true
    }

    private fun open(live: Live, hint: String) = app.finish(Effect.OWN_POST, Site.post(post.code), hint = hint) { read(live) }

    private suspend fun read(live: Live) {
        live.web.outdate(Site.profile(post.author.handle))
        live.actions.again(Site.post(post.code, true))
    }

    /** Only what the reader changed. */
    private fun dues(): List<Due> = buildList {
        if (caption != post.caption.trim()) add(if (caption.isEmpty()) Due("Empty the caption", "") else Due("Caption", caption, caption))
        spot.let { now -> if (now?.id != before?.id || now?.name != before?.name) add(if (now == null) Due("Remove the place", before?.name.orEmpty()) else Due("Place", listOf(now.name, now.note).filter(String::isNotBlank).joinToString("\n"), now.name)) }
        mates.filter { who -> post.invited.none { it.id == who.id } }.takeIf { it.isNotEmpty() }?.let { add(Due("Invite collaborators", it.joinToString("\n") { who -> who.handle })) }
        post.invited.filter { who -> mates.none { it.id == who.id } }.takeIf { it.isNotEmpty() }?.let { add(Due("Take back the invitation", it.joinToString("\n") { who -> who.handle })) }
        alts.forEachIndexed { index, text ->
            val now = text.text.trim().toString()
            val which = if (alts.size == 1) "" else ", picture ${index + 1}"
            if (now != post.shots[index].alt.trim()) add(if (now.isEmpty()) Due("Empty the alt text$which", "") else Due("Alt text$which", now, now))
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, if (post.film) "Edit reel" else "Edit post", {
        Button("Continue", Modifier.padding(end = 8.dp), enabled = changed && caption.length <= WORDS, small = true) {
            app.hand(Effect.OWN_POST, Site.post(post.code), "Your changes", dues(), "Open the three dots, then Edit. Make your changes there and save them.") { read(live) }
        }
    }) {
        fun change(what: String) = open(live, "Open the three dots, then Edit. You can change $what there.")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            val finding = CaptionBox(live, words) {
                Box {
                    Picture(post.shots.firstOrNull()?.url(220).orEmpty(), 220, Modifier.size(72.dp), Control)
                    if (post.shots.size > 1) Plated("${post.shots.size}", Modifier.align(Alignment.TopEnd).padding(4.dp))
                }
            }
            if (!finding) {
                Step("Add a place", spot?.name.orEmpty(), Icons.Location) { app.open(SpotScreen(app, spot, false) { spot = it }) }
                Step("Invite collaborators", (post.with + mates).joinToString { it.handle }, Icons.PersonAdd) { app.open(MatesScreen(app, mates, post.with, post.invited)) }
                val photos = post.shots.indices.filter { post.shots[it].video.isEmpty() }
                if (photos.isNotEmpty()) Step("Alt text", "", Icons.Access) { app.open(AltScreen(app, photos.map { index -> val shot = post.shots[index]; Described(alts[index], shot.ratio.coerceIn(.6f, 1.91f)) { Picture(shot.url(720), 720, it, Control) } })) }
                Step("Tagged people", "", Icons.Person) { change("who is tagged") }
                Step("AI label", "", Icons.Tag) { change("the AI label") }
                Note("You save these changes on Instagram’s own page. You get a list of them to follow there.")
            }
        }
    }
}
