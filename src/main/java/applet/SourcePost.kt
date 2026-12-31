package applet

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import java.net.URI

internal fun outsideHost(address: String): String? {
    val uri = try { URI(address) } catch (_: java.net.URISyntaxException) { return null }
    return uri.host?.takeIf { uri.scheme == "https" && uri.userInfo == null && Site.inside(address) == null }
}

internal fun App.postLink(span: Span, post: Post, from: Place) {
    if (span.kind == "link") postLink(span.to, post, from) else link(span)
}

internal fun App.postLink(address: String, post: Post, from: Place) {
    if (Site.inside(address) != null) return link(address)
    val host = outsideHost(address) ?: return warn("This link can’t be opened")
    val owner = live?.account?.verifiedScope ?: return
    if (fronted) requestVisit("Open $host?", "This post links to a separate website. Close the page to return to this post.") {
        open(SourcePostScreen(post, from, address, host, owner, visits.top.grants(post)))
    }
}

/** Recomposition, Back from comments and a new account proof must never reopen a link. */
internal class LinkVisit {
    var opening by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var attempted = -1

    suspend fun open(request: Int, current: () -> Boolean, visit: suspend () -> Boolean) {
        if (opening || request <= attempted) return
        attempted = request
        if (!current()) return
        opening = true
        failed = false
        try {
            val opened = try { visit() } catch (_: ClientFailure) { false }
            failed = current() && !opened
        } finally {
            opening = false
        }
    }
}

/** The browser owns the article and its Back stack. Its return handle raises this screen. */
internal class SourcePostScreen(
    private val seed: Post,
    override val place: Place,
    private val address: String,
    private val host: String,
    private val owner: String,
    override val grant: Grant? = null
) : Screen {
    override val key = "source:${seed.id}"
    override val bare = true
    override val clear = true
    private val visit = LinkVisit()
    private var request by mutableIntStateOf(0)

    @Composable
    override fun Draw(app: App, live: Live) {
        val active = app.visits.top === this && app.fronted && live.account.verifiedScope == owner
        fun current() = app.live === live && app.fronted && live.account.verifiedScope == owner && app.visits.top === this
        LaunchedEffect(request, active) {
            visit.open(request, ::current) {
                val sheet = app.website(seed.author.handle, seed.caption.lineSequence().first().trim().take(120))
                live.session.openLink(PRIMARY, address, sheet)
            }
        }
        if (live.account.verifiedScope != owner || live.account.covered || !app.shown) return
        val post = live.feeds.now(seed)
        val open = app.library.showSource
        val mark = live.feeds.mark(post)
        fun act(what: () -> Unit) { if (current()) what() }
        fun reopen() = app.requestVisit("Open $host?", "The linked page opens outside Instagram. Close it to return to this post.") { if (current()) request++ }
        Box(Modifier.fillMaxSize()) {
            Spacer(Modifier.fillMaxSize().background(Scrim).clickable(onClickLabel = "Close link options", role = Role.Button) { act { app.back() } })
            Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().widthIn(max = 560.dp).fillMaxWidth()
                .clip(SheetShape).background(colors.card).border(1.dp, colors.edge, SheetShape)
                .pointerInput(Unit) { }.semantics { paneTitle = "Link options" }.navigationBarsPadding()
                .verticalScroll(rememberScrollState()).animateContentSize(Motion.quick())) {
                Row(Modifier.fillMaxWidth().line().padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Icon(Icons.Lock, colors.quiet, size = 16.dp)
                    Label(host, Modifier.weight(1f).semantics { heading() }, 16, colors.strong, FontWeight.Bold, 1)
                    Tap(Icons.Close, "Close link options") { act { app.back() } }
                }
                when {
                    visit.opening -> Row(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ring(size = 20.dp); Label("Opening the page", size = 15, color = colors.quiet) }
                    visit.failed -> Column(Modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
                        Label("This page didn’t load", size = 18, color = colors.strong, weight = FontWeight.Bold)
                        Label("The site may be down for a moment.", size = 15, color = colors.quiet)
                        Button(AGAIN, glyph = Icons.Reload) { act { reopen() } }
                    }
                    else -> SheetRow("Back to the page", Icons.Globe) { act { reopen() } }
                }
                SheetRow("Open in your browser", Icons.Open) { act { app.requestVisit("Open $host?", "This opens the link in your phone’s browser, which has its own sign-in.") { app.outside(address) } } }
                SheetRow("Copy link", Icons.Copy) { act { app.copy(address) } }
                SheetRow("Share this page", Icons.Share) { act { app.send(address) } }
                Row(Modifier.fillMaxWidth().line(top = true).clickable(onClickLabel = if (open) "Hide the post" else "Show the post", role = Role.Button) { act { app.library.showSource(owner, !open) } }
                    .heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Picture(post.author.avatar, 90, Modifier.size(28.dp), Control)
                    val said = post.caption.lineSequence().first().trim()
                    Column(Modifier.weight(1f)) {
                        Label(if (open || said.isEmpty()) post.author.handle else "${post.author.handle} · $said", size = 14.5f, color = colors.strong, weight = if (open) FontWeight.Bold else FontWeight.Medium, lines = 1)
                        if (open && said.isNotEmpty()) Label(said, size = 13, color = colors.quiet, lines = 1)
                    }
                    Icon(if (open) Icons.Down else Icons.Up, colors.quiet)
                }
                if (open && !visit.opening && Site.isCode(post.code) && !post.scant) ActionBar(app, live, post, mark, place) {
                    act { if (app.visits.stack.getOrNull(app.visits.stack.lastIndex - 1) is CommentsScreen) app.back() else app.comments(post) }
                }
            }
        }
    }
}

/** Hands an outside page to the browser of this phone. */
internal fun App.outside(address: String) {
    if (outsideHost(address) == null) return warn("This link can’t be opened")
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)) }
    catch (_: ActivityNotFoundException) { warn("No browser on this phone opens links", "Copy link", key = address) { copy(address) } }
}
