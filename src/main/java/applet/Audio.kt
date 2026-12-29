package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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

    override suspend fun top(app: App) = glide(scroll)
    override fun close(live: Live) = live.feeds.forget(key)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(key)
        val about = live.feeds.info(key).value
        val owner = live.account.verifiedScope
        val saved = about?.opt("saved") as? Boolean
        // The list of saved audio on this phone follows what Instagram says.
        LaunchedEffect(owner, saved) {
            if (owner == null || saved == null) return@LaunchedEffect
            SavedSound.from(seed.id, about.optString("title").ifEmpty { seed.title }, about.optString("by").ifEmpty { seed.by })?.let { app.library.keepSound(owner, it, saved) }
        }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        val front = LocalFront.current && app.fronted
        LaunchedEffect(front) { if (!front && app.speaker.id == key) app.speaker.pause() }
        DisposableEffect(Unit) { onDispose { if (app.speaker.id == key) app.speaker.pause() } }
        // Once the file is gone or another one has come, no button on this page belongs to what plays.
        val file = about?.optString("u").orEmpty()
        DisposableEffect(Images.name(file)) { onDispose { if (app.speaker.id == key) app.speaker.pause() } }
        // Scrolled away with its row, the button can't stop the sound any more.
        LaunchedEffect(scroll) { snapshotFlow { scroll.firstVisibleItemIndex > 0 }.collect { if (it && app.speaker.id == key) app.speaker.pause() } }
        val bar = with(LocalDensity.current) { top.roundToPx() }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                if (listing.rows.isEmpty()) Column(Modifier.padding(top = top)) {
                    Head(app, live, about, bar)
                    Stated(live, listing, place, Modifier, "No reels yet" to "Reels made with this audio show here.", { Tiles(ratio = .5625f) }) {}
                } else Mosaic(app, live, listing, scroll, place, PaddingValues(top = top, bottom = bottom), "Audio", .5625f, films = true) { item("about") { Head(app, live, about, bar) } }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Audio") {
                if (saved != null) Tap(if (saved) Icons.BookmarkFill else Icons.Bookmark, if (saved) "Remove from saved audio" else "Save audio", tint = if (saved) colors.action else colors.text) {
                    app.finish(Effect.AUDIO, place) { live.actions.again(place) }
                }
                Tap(Icons.Share, "Share audio") { app.send(place) }
            } }
        }
    }

    @Composable
    private fun Head(app: App, live: Live, about: JSONObject?, bar: Int) {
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
                        val on = app.speaker.on(key)
                        val failed = app.speaker.failed && app.speaker.id == key
                        Button(if (failed) AGAIN else if (on) "Pause" else "Play", Modifier.padding(top = 8.dp).heard(app.speaker, key, bar, moves = true), Kind.LINE, if (failed) Icons.Reload else if (on) Icons.Pause else Icons.Play, small = true) { app.speaker.press(key, file) }
                    }
                }
            }
            Button("Use this audio", Modifier.fillMaxWidth().padding(top = 14.dp), Kind.LINE, Icons.Music, wide = true) {
                app.elsewhere("Use this audio", "Instagram’s website can’t add this audio to a reel, but Instagram’s app can. Open the audio there and tap Use audio.", place)
            }
        }
    }
}
