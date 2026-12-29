package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One post on its own. [seed] is the row it was opened from, so it is drawn at once. A post from a link is read first. */
@Stable
class PostScreen(private val code: String, private val seed: Post?) : Screen {
    override val key = "post:$code"
    override val place = Site.post(code, seed == null || seed.scant)
    private val scroll = LazyListState()

    override fun close(live: Live) = live.feeds.drop("whole:$code")

    @Composable
    override fun Draw(app: App, live: Live) {
        val post = seed ?: live.feeds.info("whole:$code").value?.let { json -> remember(json) { Read.post(json) } }
        if (post?.kind == "reel" && post.film) {
            LaunchedEffect(post, app.visits.top) {
                if (app.visits.top === this@PostScreen) {
                    app.visits.swap(ReelsScreen(title = "Reels", start = post.id, first = post))
                    close(live)
                }
            }
            return
        }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        Box(Modifier.fillMaxSize()) {
            if (seed?.scant == true) LaunchedEffect(live) { if (live.feeds.now(seed).scant) live.feeds.fill(seed) }
            val viewer = autoPlay(app, live, scroll) { post }
            var late by remember { mutableStateOf(false) }
            LaunchedEffect(post == null) { if (post == null) { kotlinx.coroutines.delay(20_000); late = true } }
            CompositionLocalProvider(LocalViewer provides viewer) { LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(top = top, bottom = bottom + 16.dp)) {
                item("post") {
                    if (post != null) PostRow(app, live, post, place, true)
                    else if (late) Blank("This post isn’t here", "It was deleted, or the account is private and you don’t follow it.", action = "Back to Home", broken = true, site = { app.reveal(place, "Post") }) { app.choose(Tab.HOME) }
                    else Bones(count = 1)
                }
            } }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Post", post?.author?.handle.orEmpty()) }
        }
    }
}
