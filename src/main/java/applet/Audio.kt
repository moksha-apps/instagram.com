package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** One sound, with a part of it to listen to and the reels that use it. [seed] is what the post said about it. */
@Stable
class SoundScreen(private val seed: Sound) : Screen {
    override val key = "audio:${seed.id}"
    override val place = Site.sound(seed.id)
    private val scroll = LazyListState()
    /** What the reader chose here, until the website says the same. */
    private var kept by mutableStateOf<Boolean?>(null)

    override suspend fun top(app: App) = glide(scroll)
    override fun close(live: Live) = live.feeds.forget(key)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(key)
        val about = live.feeds.info(key).value
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val front = LocalFront.current && app.fronted
        LaunchedEffect(front) { if (!front && app.speaker.id == key) app.speaker.pause() }
        DisposableEffect(Unit) { onDispose { if (app.speaker.id == key) app.speaker.pause() } }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                if (listing.rows.isEmpty()) Column(Modifier.padding(top = top)) {
                    Head(app, live, about)
                    Stated(live, listing, place, Modifier, "No reels yet" to "Reels made with this audio show here.", { Tiles(ratio = .5625f) }) {}
                } else Mosaic(app, live, listing, scroll, place, PaddingValues(top = top, bottom = bottom), "Audio", .5625f, films = true) { item("about") { Head(app, live, about) } }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Audio") {
                val saved = kept ?: (about?.optBoolean("saved") == true)
                if (about != null) Tap(if (saved) Icons.BookmarkFill else Icons.Bookmark, if (saved) "Remove from saved audio" else "Save audio", tint = if (saved) colors.action else colors.text) {
                    save(app, live, !saved, about.optString("title").ifEmpty { seed.title }, about.optString("by").ifEmpty { seed.by })
                }
                Tap(Icons.Share, "Share audio") { app.send(place) }
            } }
        }
    }

    @Composable
    private fun Head(app: App, live: Live, about: JSONObject?) {
        val said = { name: String, other: String -> about?.optString(name).orEmpty().ifEmpty { other } }
        val title = said("title", seed.title).ifEmpty { "Original audio" }
        val by = said("by", seed.by)
        val handle = said("handle", "")
        val file = said("u", "")
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Picture(said("cover", seed.cover), 300, Modifier.size(100.dp), Control)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Label(title, Modifier.semantics { heading() }, 18, colors.strong, FontWeight.Bold, 2)
                    if (by.isNotEmpty()) Label(by, if (Site.isName(handle)) Modifier.clickable(onClickLabel = "Open profile", role = Role.Button) { app.person(handle) }.padding(vertical = 2.dp) else Modifier.padding(vertical = 2.dp), 14, colors.quiet, lines = 1)
                    val count = said("count", "")
                    if (count.isNotEmpty()) Label(count, size = 13, color = colors.quiet, lines = 1)
                    if (file.isNotEmpty()) {
                        val on = app.speaker.id == key && app.speaker.playing
                        val failed = app.speaker.failed && app.speaker.id == key
                        Button(if (failed) AGAIN else if (on) "Pause" else "Play", Modifier.padding(top = 8.dp), Kind.LINE, if (failed) Icons.Reload else if (on) Icons.Pause else Icons.Play, small = true) { app.speaker.press(key, file) }
                    }
                }
            }
        }
    }

    private fun save(app: App, live: Live, on: Boolean, title: String, by: String) {
        val owner = live.account.verifiedScope ?: return
        val sound = SavedSound.from(seed.id, title, by) ?: return
        if (!app.fronted) return
        live.actions.wish(key, on, {}, { kept = it }, { desired ->
            val result = live.actions.write("setAudioSaved", key, JSONObject().put("id", seed.id).put("on", desired), place)
            if (result == Outcome.DONE && live.account.verifiedScope == owner)
                app.library.keepSound(owner, sound, desired)
            result
        }) { result, held ->
            kept = held
            live.actions.tell(if (result == Outcome.UNSURE) "Not confirmed by Instagram" else if (on) "Couldn’t save the audio" else "Couldn’t remove the audio from saved", null) {}
        }
    }
}
