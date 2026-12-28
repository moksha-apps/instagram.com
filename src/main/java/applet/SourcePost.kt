package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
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
    val host = outsideHost(address) ?: return tell("This link can’t be opened")
    val owner = live?.account?.verifiedScope ?: return
    if (fronted) open(SourcePostScreen(post, from, address, host, owner))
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
    private val owner: String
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
                val sheet = app.website("Source post").copy(detail = "Tap to close the page and return")
                live.session.openLink(PRIMARY, address, sheet)
            }
        }
        if (live.account.verifiedScope != owner || live.account.covered || !app.shown) return
        val post = live.feeds.now(seed)
        val expanded = app.library.showSource
        val mark = live.feeds.mark(post)
        Box(Modifier.fillMaxSize()) {
            Spacer(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f))
                .clickable(onClickLabel = "Close link options", role = Role.Button) { if (current()) app.back() })
            Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().widthIn(max = 560.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(colors.card)
                .pointerInput(Unit) { }.semantics { paneTitle = "Link options" }.navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SheetTitle(host, Modifier.weight(1f))
                    Tap(Icons.Close, "Close link options") { if (current()) app.back() }
                }
                if (visit.failed) Label("This browser couldn’t open the link. You can copy it or return to the post.",
                    Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, 15, colors.quiet)
                if (visit.opening) Label("Opening link…", Modifier.padding(16.dp), 16)
                else SheetRow(if (visit.failed) "Try again" else "Reopen link", Icons.Globe) {
                    if (current()) request++
                }
                SheetRow("Copy link", Icons.Copy) { if (current()) app.copy(address) }
                Divider()
                SheetRow(if (expanded) "Hide source post" else "Show source post", if (expanded) Icons.Down else Icons.ArrowUp) {
                    if (current()) app.library.showSource(owner, !expanded)
                }
                if (expanded) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        post.shots.getOrNull(mark.slide)?.let {
                            Picture(it.url(180), 180, Modifier.padding(end = 12.dp).size(64.dp), RoundedCornerShape(8.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Named(post.author)
                            if (post.caption.isNotBlank()) Label(post.caption, size = 15, lines = 3)
                        }
                    }
                    if (!visit.opening && Site.isCode(post.code) && !post.scant) {
                        SheetRow(if (mark.liked) "Unlike" else "Like", if (mark.liked) Icons.HeartFill else Icons.Heart) {
                            if (current()) live.actions.like(post, place)
                        }
                        if (!post.noComments) SheetRow("Comments", Icons.Comment) {
                            if (current()) {
                                if (app.visits.stack.getOrNull(app.visits.stack.lastIndex - 1) is CommentsScreen) app.back()
                                else app.comments(post)
                            }
                        }
                    }
                }
            }
        }
    }
}
