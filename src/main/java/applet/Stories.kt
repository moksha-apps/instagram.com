package applet

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val PHOTO_MS = 5_000f
/** For how long, in milliseconds, an answer counts for stories that are opened after it came. */
private const val RECENT = 300_000L
/** For how long, in milliseconds, the slide before may stand in for one that has nothing to show yet. */
private const val STAND = 5_000L

/** The slide that stays on screen under the next one until that is there, so nothing goes black in between, and whether that time is [over]. */
@Stable
private class Under(val slide: Slide?) { var over by mutableStateOf(slide == null) }

/**
 * Full screen stories. The website is brought to a slide's own address only once that slide is on screen, because that is
 * what tells its owner it was seen.
 */
@Stable
class StoriesScreen(private val reels: List<Reel>, first: Int, private val from: Access? = null) : Screen {
    override val key = "stories:${reels[first].place.list}"
    override val bare = true
    override val tall = true
    override val dark = true
    override val grows get() = reels[pager.currentPage].takeIf { !it.highlight }?.let { "story:${it.place.list.substringAfter(':')}" } ?: "highlight:${reels[pager.currentPage].place.list.substringAfter(':')}"
    override val inner get() = typing || bubble != null
    /** A story only borrows the website, so the page below keeps its place there. */
    override val place get() = null
    override val clear get() = moving
    /** The reader's leave for the story in front. Without a good one the story stands still and the website is taken nowhere. */
    private var pass by mutableStateOf<Opening?>(null)
    /** The leave under which the website is being asked what the slides are, or has answered. One leave is worth one question, and a question that was given up may be asked again. */
    private var asked by mutableStateOf<Opening?>(null)
    /** The website's visit to a story. It does not hang on what is drawn, so nothing can keep it from ending. */
    private var visiting: Job? = null
    private var closed = false
    /** The reader heard that Instagram may not know what they saw. Once is enough. */
    private var warned = false
    private val reported = mutableSetOf<String>()
    private val pager = PagerState(first) { reels.size }
    private val pull = Animatable(0f)
    /** The story is off its place. Only the change is worth drawing the page again for, not each step of the finger. */
    private val moving by derivedStateOf { pull.value != 0f }
    /** Whose story has played to its end. The next person's would count as seen, so it waits for a tap or a swipe. */
    private var rested by mutableStateOf<Reel?>(null)
    private var held by mutableStateOf(false)
    /** One of the reader's own pictures is being copied. The story stands still meanwhile, so the choice stays the one that was made. */
    private var copying by mutableStateOf<Job?>(null)
    private var paused by mutableStateOf(false)
    private var typing by mutableStateOf(false)
    /** How often an answer was begun here. */
    private var visit by mutableIntStateOf(0)
    private var bubble by mutableStateOf<Pair<Sticker, Offset>?>(null)
    /** What was begun for each slide. It belongs to that slide's owner and must never reach another. */
    private val drafts = HashMap<Pair<Reel, String>, Writing>()
    override fun waits(live: Live) = typing || drafts.values.any { it.claimed } || reels.any { reel -> live.feeds.kept.keys.any { it.startsWith(reel.place.list + "/") } }

    /** The leave for each person's story, whose profile is followed until the last of the stories is off the screen. The page, whatever is opened over it and the page on its way out ask the same one. */
    private val leaves = HashMap<Reel, Grant>()
    private val opened = System.currentTimeMillis()
    override val facing get() = leaves[reels[pager.currentPage]]

    /** Only a story says by number whose it is. A highlight goes by the profile it was opened from, and only while the reader may see it on the shelf there. */
    private fun leave(live: Live, reel: Reel) = leaves.getOrPut(reel) {
        if (reel.handle.isNotEmpty()) live.feeds.hold("info profile:${reel.handle.lowercase()}", this)
        if (reel.highlight) {
            val access = Access(live.feeds, reel.handle, opened)
            val key = "highlights:${reel.handle.lowercase()}"
            live.feeds.hold(key, this)
            val shelf = live.feeds.follow(key)
            val id = reel.place.list.substringAfter(':')
            return@getOrPut Grant(access) { (from ?: access).of(shelf).any { it.data.optString("id") == id } }
        }
        val who = whose(reel)
        Grant(Access(live.feeds, reel.handle, opened) { who })
    }

    private fun whose(reel: Reel) = Author(reel.place.list.substringAfter(':'), reel.handle, reel.name, reel.face, false, null, 0, "", null)

    /**
     * What may be drawn of [reel], whoever the reader follows: only what Instagram sent since the account was last proven with nothing in
     * between, since it last refused something of theirs, and at most a few minutes before the stories were opened.
     */
    private fun rows(live: Live, reel: Reel): List<Entry> {
        val sure = live.account.sure
        if (sure == 0L || leave(live, reel).access.shut) return emptyList()
        val refused = (if (reel.highlight) live.feeds.tie(reel.handle) else live.feeds.bond(whose(reel)))?.refused ?: 0L
        return live.feeds.follow(reel.place.list).shown(false, maxOf(sure, refused, opened - RECENT))
    }

    override fun end(live: Live) { closed = true; pass?.end(); leave(); live.desk.endStories(); copying?.cancel(); for ((of, words) in drafts) words.close(live, !answers(live, of.first, of.second)) }

    override fun back(): Boolean = when {
        typing -> { typing = false; true }
        bubble != null -> { bubble = null; true }
        else -> false
    }

    /** The reader goes on with a story that stood still. */
    private fun resume(app: App, live: Live, reel: Reel) { if (reel.stale) again(app, live, reel) else begin(live, reel) }

    /** The reader wants to see [reel], by opening it, going to it or going on with it. */
    private fun begin(live: Live, reel: Reel) { if (!closed) pass = live.web.open(reel.place.list) }

    private fun visit(live: Live, work: suspend () -> Unit) {
        leave()
        visiting = live.actions.scope.launch { work() }
    }

    /** Gives up the visit on its way. A question without its answer is then open again. */
    private fun leave() {
        if (visiting?.isActive == true) { visiting?.cancel(); asked = null }
        visiting = null
    }

    private fun slides(rows: List<Entry>, reel: Reel) = rows.filter { it.kind == "slide" }.map { Slide(it.data, reel.highlight) }.filter { !it.over }
    private fun slides(live: Live, reel: Reel) = slides(rows(live, reel), reel)
    private fun place(reel: Reel, slide: Slide?) = if (slide == null || reel.highlight) reel.place else Site.slide(reel.handle, reel.place.list.substringAfter(':'), slide.id, slide.end)

    /** Whether slide [id] has a place to answer it. When Instagram took that away, the reader didn't leave the words written there. */
    private fun answers(live: Live, reel: Reel, id: String): Boolean {
        if (leaves[reel]?.allowed == false) return false
        val slides = slides(live, reel)
        val at = slides.indexOfFirst { it.id == id }
        return at >= 0 && slides[at].reply && (at == 0 || !reel.highlight)
    }

    /** A tray name can change hands. Only the matching numbered story author can receive a chat preview. */
    private fun replyAuthor(rows: List<Entry>, reel: Reel, self: String?): Author? {
        val raw = rows.singleOrNull { it.kind == "reel" }?.data?.optJSONObject("who") ?: return null
        if (raw.optString("id").isEmpty() || self == null) return null
        return Read.author(raw).takeIf { it.identifiable() && it.id != self && it.handle == reel.handle &&
            (reel.highlight || it.id == reel.place.list.substringAfter(':')) }
    }

    /** What can be done with slide [id], as Instagram describes it at that moment. The sheet goes with the slide. */
    private fun options(app: App, live: Live, reel: Reel, id: String) {
        fun now() = slides(live, reel).find { it.id == id }
        app.show(by = leave(live, reel), still = { now() != null }) { now()?.let { Options(app, live, reel, it, place(reel, it), own(live, reel)) } }
    }

    /** Brings the website to [place] so that it says there that [slide] was seen, and away again once it has, or after a moment. It would go on by itself and report slides nobody has seen. */
    private fun tell(app: App, live: Live, slide: Slide, place: Place) {
        if (slide.id in reported || !place.list.startsWith("highlight:") && slide.at > 0 &&
            slide.at <= (reels.getOrNull(pager.settledPage)?.seen ?: 0L)) return
        val pass = pass?.takeIf { it.grants(place) && it.once(slide.id) } ?: return
        val since = System.currentTimeMillis()
        val receipt = live.feeds.info("seen")
        visit(live) {
            val there = live.web.story(place, pass, true, 3_000) { snapshotFlow { receipt.value }.first { it != null && it.optString("id") == slide.id && it.optLong("at") >= since } }
            if (receipt.value?.let { it.optString("id") == slide.id && it.optLong("at") >= since } == true)
                reported += slide.id
            if (!there && pass.grants(place) && app.net.on && !warned) { warned = true; app.warn("Instagram may not count what you see here as seen") }
        }
    }

    /**
     * Brings the website to a story whose slides are not known, once for each time the reader opened it or asked again. Its pictures stay
     * away meanwhile. An answer that came with another person's story is as good. It does not stay for an answer that never comes, since left alone it goes on into the next person's story.
     */
    private fun ask(live: Live, reel: Reel, listing: Listing, anew: Boolean = false) {
        val pass = pass?.takeIf { it.grants(reel.place) } ?: return
        reel.stale = false
        listing.problem = ""
        val since = System.currentTimeMillis()
        reel.since = since
        visit(live) {
            fun enough() = listing.since(since) || !anew && slides(live, reel).isNotEmpty()
            // An answer that is here already may still have to be read.
            if (!anew && !listing.known) withTimeoutOrNull(200) { snapshotFlow { listing.known }.first { it } }
            // The website asks nobody for a story it read itself. Only from its first page does it ask again.
            if (!enough()) live.web.story(reel.place, pass, false, 8_000, anew || listing.known && listing.at > live.web.loaded, ::enough) { snapshotFlow { enough() }.first { it }; delay(300) }
            if (pass.good && !enough() && listing.problem.isEmpty()) listing.problem = "failed"
        }
        asked = pass
    }

    /** The reader asked again, which is a new leave. */
    private fun again(app: App, live: Live, reel: Reel) {
        if (app.visits.top !== this) return
        val listing = live.feeds.follow(reel.place.list)
        begin(live, reel)
        reel.tries++
        ask(live, reel, listing, true)
    }

    /** Goes on after a slide. Only with [asked], a tap of the reader, does it leave one person's story for another's. Highlights are all of one person. */
    private suspend fun next(app: App, live: Live, reel: Reel, count: Int, asked: Boolean) {
        val page = reels.indexOf(reel)
        when {
            reel.spot < count - 1 -> reel.spot++
            page < reels.lastIndex && (asked || reel.highlight) -> pager.animateScrollToPage(page + 1, animationSpec = Motion.page())
            asked || reel.highlight || own(live, reel) -> if (app.visits.top === this) app.back()
            else -> { rested = reel; viewer?.run { hold(true); hush() }; pass?.end() }
        }
    }

    private var viewer: Playback.Viewer? = null

    private fun own(live: Live, reel: Reel) = reel.mine(rows(live, reel), live.account.self?.id)

    /** Slide [id] as Instagram last described it, when it is the reader's own and may be used again. */
    private fun mine(live: Live, reel: Reel, id: String, owner: String): Slide? {
        val self = live.account.self?.id
        val rows = rows(live, reel)
        if (self != owner || !reel.mine(rows, self)) return null
        return rows.find { it.kind == "slide" && it.key == id }?.let { Slide(it.data, reel.highlight) }?.takeIf { it.reusable && !it.film }
    }

    /** Copies a picture of the reader's own story, for the gallery or for a new post. Whose it is and the choice are looked at again once the copy is there. */
    private fun reuse(app: App, live: Live, reel: Reel, slide: Slide, post: Boolean) {
        app.hide()
        val owner = live.account.self?.id ?: return
        if (copying != null) return
        if (mine(live, reel, slide.id, owner) == null) return app.warn("This picture can’t be used again.")
        if (post) app.outbox.current?.let { last -> return app.warn("Decide about your last ${last.draft.name} first. It is at the top of Home.") }
        val chosen: suspend () -> Boolean = {
            // The website may just be moving, which ends the proof for a moment.
            withTimeoutOrNull(20_000) { live.account.proof.first { it != 0L } } != null && app.visits.top === this && reels[pager.currentPage] === reel && !pager.isScrollInProgress && reel.now == slide.id && mine(live, reel, slide.id, owner)?.shot?.id == slide.shot.id
        }
        lateinit var job: Job
        job = live.actions.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try { if (post) app.repeatStory(slide.shot, chosen = chosen) else app.keepStory(slide.shot, chosen) }
            catch (left: CancellationException) { throw left }
            finally { if (copying === job) copying = null }
        }
        copying = job
        job.start()
    }

    /** Who comes after [reel], or null when that is the last one. */
    private fun after(reel: Reel) = reels.getOrNull(reels.indexOf(reel) + 1)

    /** The story that can be opened from the end of [reel], and what its button says. The highlights of somebody who can't be seen say nothing more, and the name of anyone else who can't be seen isn't told. */
    private fun follower(live: Live, reel: Reel): Pair<Reel, String>? {
        val next = after(reel) ?: return null
        val open = leave(live, next).allowed
        return if (reel.highlight && !open) null else next to if (open) "Next: ${next.name}" else "Next story"
    }

    /** False when this is the first slide of all. */
    private suspend fun previous(reel: Reel): Boolean {
        val page = reels.indexOf(reel)
        return when {
            reel.spot > 0 -> { reel.spot--; true }
            page > 0 -> { pager.animateScrollToPage(page - 1, animationSpec = Motion.page()); true }
            else -> false
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Draw(app: App, live: Live) {
        val paper = colors
        Night { Player(app, live, paper) }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Player(app: App, live: Live, paper: Palette) {
        val back = colors.page
        // Putting the keyboard away puts the reply away as well.
        val keys = WindowInsets.isImeVisible
        var had by remember { mutableStateOf(false) }
        LaunchedEffect(keys) { if (keys) had = true else if (had) { had = false; typing = false } }
        val viewer = rememberViewer(app.playback)
        SideEffect { this.viewer = viewer }
        LaunchedEffect(pager, viewer) { snapshotFlow { pager.settledPage }.collect { bubble = null; paused = false; typing = false; rested = null } }
        val front = LocalFront.current && app.fronted
        // A move inside the viewer briefly covers private content. Resume only when
        // the account is proven again. A real exit or loss of ownership stops the session.
        val checking = LocalFront.current && app.shown && app.resumed && !app.away &&
            live.account.covered && live.account.sure != 0L && live.account.phase == Phase.READY
        LaunchedEffect(front, checking, viewer) {
            if (checking) {
                viewer.hush()
                viewer.hold(true)
            } else if (!front) {
                viewer.forgetSequenceSound()
                viewer.left()
            }
        }
        // Whatever the reader does instead of watching ends the sound. A finger that only holds the film does not.
        val busy = paused || typing || bubble != null
        LaunchedEffect(busy, viewer) { if (busy) { viewer.forgetSequenceSound(); viewer.hush() } }
        // Under another page nobody looks at the story, so a visit on its way is given up.
        val top = LocalFront.current
        LaunchedEffect(top) { if (!top) leave() }
        Box(Modifier.fillMaxSize().drawBehind { drawRect(back, alpha = 1f - (abs(pull.value) / size.height * 1.6f).coerceIn(0f, 1f)) }) {
            CompositionLocalProvider(LocalOverscrollFactory provides null, LocalViewer provides viewer) {
                HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer {
                    translationY = pull.value
                    val scale = 1f - (pull.value / size.height * .3f).coerceIn(0f, .3f)
                    scaleX = scale
                    scaleY = scale
                }, userScrollEnabled = !typing, key = { reels[it].place.list }) { page ->
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        val away = abs((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                        alpha = 1f - .5f * away
                        scaleX = 1f - .08f * away
                        scaleY = scaleX
                    }) { One(app, live, paper, reels[page], front, pager.settledPage == page) }
                }
            }
        }
    }

    @Composable
    private fun One(app: App, live: Live, paper: Palette, reel: Reel, front: Boolean, active: Boolean) {
        val leave = leave(live, reel)
        if (!leave.allowed) return Shut(app, live, reel, leave.access, active)
        val listing = live.feeds.follow(reel.place.list)
        val rows by remember(listing, leave) { derivedStateOf { rows(live, reel) } }
        val slides = remember(rows) {
            slides(rows, reel).also { slides ->
                // A newer answer may have other slides before this one.
                slides.indexOfFirst { it.id == reel.now }.let { if (it >= 0) reel.spot = it }
                if (slides.isNotEmpty() && reel.spot < 0) reel.spot = if (reel.highlight) 0 else {
                    val seen = maxOf(reel.seen, live.feeds.looked.seen[reel.place.list.substringAfter(':')] ?: 0)
                    slides.indexOfFirst { it.at > seen }.coerceAtLeast(0)
                }
                if (slides.isNotEmpty() && reel.spot > slides.lastIndex) reel.spot = slides.lastIndex
            }
        }
        val slide = slides.getOrNull(reel.spot.coerceIn(0, slides.lastIndex.coerceAtLeast(0)))
        SideEffect { reel.now = slide?.id }
        val asking = asked != null && asked === pass
        val ended = slide == null && (reel.place.over || listing.problem.isEmpty() && !(asking && !listing.since(reel.since)) && reel.gone(listing))
        // The reader's leave ended while this story was in front, as when they left the applet. Only their tap goes on.
        val stopped = pass?.let { !it.good && it.list == reel.place.list } == true
        // The answer came, and then something other than the applet moved the website. What it said doesn't count any more.
        val void = slide == null && !ended && asking && listing.problem.isEmpty() && listing.since(reel.since) && live.account.sure != 0L
        LaunchedEffect(active, front, slide == null, pass, asked == null, void) {
            if (!active || !front || closed) return@LaunchedEffect
            // A story comes to the front because the reader opened it or went to it.
            if (pass?.list != reel.place.list) begin(live, reel)
            // What came with this person's answer about the next one is read by the time the reader goes there.
            if (!reel.highlight) after(reel)?.let { live.feeds.follow(it.place.list) }
            if (slide == null && !ended && asked !== pass) ask(live, reel, listing)
            // Asking once more is enough. After that the reader says when.
            else if (void) if (pass?.once("") == true) ask(live, reel, listing, true) else listing.problem = "failed"
        }
        // How long the answer takes only decides what is said here. It never moves the website.
        var late by remember(reel.tries) { mutableStateOf(false) }
        val waiting = active && front && slide == null && !ended
        LaunchedEffect(waiting, reel.tries) { if (waiting) { delay(4_000); late = true } }
        val resting = rested === reel
        val self = live.account.self?.id
        val own = remember(rows, self) { reel.mine(rows, self) }
        val place = place(reel, slide)
        // The address of a highlight opens its first slide. A later one has none, so an answer to it would end up at the first.
        val reached = !reel.highlight || slide === slides.firstOrNull()
        // Rapid skips must keep the last visible slide, never an intermediate blank one.
        val last = remember { arrayOfNulls<Slide>(1) }
        val stand = remember(slide?.id) { Under(last[0]?.takeUnless { it.id == slide?.id }) }
        SideEffect { if (slide == null || resting) last[0] = null }
        // Its time runs also while the story stands still or its film waits.
        LaunchedEffect(stand) { delay(STAND); stand.over = true }
        val drawn = slide != null && slide.film && LocalViewer.current.slot(slide.clip)?.run { drawn || failed } == true
        val under = stand.slide?.takeIf { one -> !stand.over && !drawn && slides.any { it.id == one.id } }
        // Until then the buttons would be about a slide that nobody sees.
        val early = under != null
        // A finger that is down and a reply that is open go by this as it is when they are done.
        val answers by rememberUpdatedState(slide != null && slide.reply && reached && !own && !resting && !early)
        val write = { if (answers) { visit++; typing = true } }
        LaunchedEffect(active, answers) { if (active && !answers) typing = false }
        // The bar below keeps its place when the keyboard comes. The reply then rises over it.
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (resting) Rest(app, live, reel)
                else if (slide != null) Stage(app, live, reel, slides, slide, under, { visible -> if (visible) last[0] = slide; stand.over = true }, front && active && !stopped, stopped, place, own, reached, write)
                else if (ended) Ended(app, live, reel)
                else {
                    if (stopped && listing.problem.isEmpty()) Button("Go on", Modifier.align(Alignment.Center), kind = Kind.GOLD, glyph = Icons.Play) { resume(app, live, reel) }
                    else if (asking && listing.problem.isNotEmpty() || stopped) Blank("This story didn’t load", problem(listing), Modifier.align(Alignment.Center), action = AGAIN, broken = true, site = { app.reveal(reel.place, reel.name) }) { again(app, live, reel) }
                    else Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(reel.face, 76.dp)
                        Late { Ring(Modifier.padding(top = 12.dp), 26.dp, OnPlate) }
                        if (!app.net.on) Label("You’re offline", Modifier.padding(top = 12.dp), 14, colors.quiet)
                        else if (late) Label("Still loading", Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.soft)
                        if (late) Button(AGAIN, Modifier.padding(top = 10.dp), kind = Kind.LINE, glyph = Icons.Reload) { again(app, live, reel) }
                    }
                    Head(app, live, reel, null, Modifier.align(Alignment.TopCenter))
                }
            }
            if (slide != null && !resting) Box(Modifier.early(early)) {
                if (own) OwnBar(app, reel, slide, place, leave) { options(app, live, reel, slide.id) }
                else AnswerBar(app, live, reel, slide, place, leave, reached, write)
            } else Spacer(Modifier.navigationBarsPadding().height(64.dp))
        }
        if (slide != null && active && answers) {
            val key = "${reel.place.list}/${slide.id}"
            val words = remember(key) { drafts.getOrPut(reel to slide.id) { Writing(key) } }
            val owners = LocalOwners.current
            val author = remember(rows, reel, self) { replyAuthor(rows, reel, self) }
            Reply(paper, typing, visit, reel.handle, words, author != null, { typing = false }, { KeptWords(live, key, words) }) { reaction, chat ->
                if (!typing || !answers || !app.fronted || app.live !== live || app.visits.top !== this@StoriesScreen ||
                    pager.isScrollInProgress || reels[pager.currentPage] !== reel || reel.now != slide.id ||
                    !answers(live, reel, slide.id) || reaction == null && !words.free(owners)) return@Reply
                if (chat) {
                    if (!owners.holds() || author == null || replyAuthor(rows(live, reel), reel, live.account.self?.id)?.id != author.id)
                        return@Reply app.warn("Couldn’t verify the story author. Try again.")
                    val before = words.field.text.toString()
                    val text = reaction ?: before.trim()
                    if (text.length !in 1..MESSAGE_MOST) return@Reply
                    typing = false
                    // The address checks expiry only. The preview contains plain text and never attaches the story.
                    app.offerMessage(text, "Message to @${author.handle}", place, author, permitted = {
                        answers(live, reel, slide.id) && replyAuthor(rows(live, reel), reel, live.account.self?.id)?.id == author.id
                    }) {
                        if (reaction == null && words.field.text.toString() == before) words.field.clearText()
                    }
                } else {
                    typing = false
                    if (reaction != null) app.finish(Effect.STORY_REPLY, place, reaction)
                    else words.hand(app, this@StoriesScreen, Effect.STORY_REPLY, place, "reply")
                }
            }
        }
    }

    /** What belongs to a slide that is not on screen yet can't be pressed. It only looks so when the wait is long enough to notice. */
    @Composable
    private fun Modifier.early(on: Boolean): Modifier {
        val part by animateFloatAsState(if (on) OFF else 1f, if (on) tween(200, 400) else Motion.quick())
        return off(guard = false) { on }.graphicsLayer { alpha = part }
    }

    /** Instagram says now that the reader may not see this person. Nothing of the story is drawn, played or asked for, and what was typed under it is out of sight. */
    @Composable
    private fun Shut(app: App, live: Live, reel: Reel, access: Access, active: Boolean) {
        val viewer = LocalViewer.current
        SideEffect { reel.now = null }
        LaunchedEffect(active) {
            if (!active) return@LaunchedEffect
            viewer.hush()
            viewer.stop()
            leave()
            copying?.cancel()
            // The ended leave of this story stays, so that it goes on only when the reader says so.
            pass?.end()
            if (pass?.list != reel.place.list) pass = null
            typing = false
            bubble = null
        }
        val (glyph, title, text) = closed(access)
        Pause(app, live, reel, title, text, { Icon(glyph, colors.text, size = 34.dp) }) {
            if (reel.handle.isNotEmpty() && !access.wrong) Button("See their profile", Modifier.padding(top = 10.dp), kind = if (follower(live, reel) == null) Kind.GOLD else Kind.LINE) { app.person(reel.handle) }
        }
    }

    /** Shown for a story that is gone since its ring was drawn. */
    @Composable
    private fun Ended(app: App, live: Live, reel: Reel) = Pause(app, live, reel, "This story has ended", "Stories disappear after 24 hours.", { Icon(Icons.Clock, colors.text, size = 34.dp) }) {
        if (reel.handle.isNotEmpty()) Button("See their profile", Modifier.padding(top = 10.dp), kind = if (follower(live, reel) == null) Kind.GOLD else Kind.LINE) { app.person(reel.handle) }
    }

    /** One person's story is over. Whose comes next is said before it is opened. */
    @Composable
    private fun Rest(app: App, live: Live, reel: Reel) = Pause(app, live, reel, "That’s all from ${reel.name}", if (after(reel) == null) "This was the last story in the row." else "The next story opens when you tap or swipe.", { Avatar(reel.face, 64.dp) }) {
        Button("Watch again", Modifier.padding(top = 10.dp), kind = Kind.LINE) { reel.spot = 0; begin(live, reel); rested = null }
        if (after(reel) == null) Button("Close", Modifier.padding(top = 10.dp), kind = Kind.GOLD) { app.back() }
    }

    @Composable
    private fun Pause(app: App, live: Live, reel: Reel, title: String, text: String, lead: @Composable () -> Unit, more: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
        val scope = rememberCoroutineScope()
        Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            lead()
            Label(title, Modifier.padding(top = 18.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite }, 21, colors.strong, FontWeight.Bold, align = androidx.compose.ui.text.style.TextAlign.Center)
            Label(text, Modifier.padding(top = 10.dp, bottom = 16.dp), 15, colors.soft, align = androidx.compose.ui.text.style.TextAlign.Center)
            follower(live, reel)?.let { (next, name) -> Button(name, Modifier.padding(top = 10.dp), kind = Kind.GOLD) { scope.launch { pager.animateScrollToPage(reels.indexOf(next), animationSpec = Motion.page()) } } }
            more()
        }
        Tap(Icons.Close, "Close", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(4.dp)) { app.back() }
    }

    @Composable
    private fun Stage(app: App, live: Live, reel: Reel, slides: List<Slide>, slide: Slide, under: Slide?, shown: (Boolean) -> Unit, active: Boolean, stopped: Boolean, place: Place, own: Boolean, reached: Boolean, write: () -> Unit) {
        val viewer = LocalViewer.current
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val aloud = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
        val shot = slide.shot
        val clip = slide.clip
        // Instagram can put another film or picture in the place of this one. That begins anew.
        val still = remember(shot.pics) { Images.name(shot.url(0)) }
        var again by remember(slide.id, clip) { mutableIntStateOf(0) }
        val clock = remember(slide.id, clip, still) { mutableFloatStateOf(0f) }
        var picture by remember(slide.id, still) { mutableStateOf<Boolean?>(null) }
        /** The try whose film was started from its beginning. After a while away the film goes on where it was. */
        val begun = remember(slide.id, clip) { intArrayOf(-1) }
        val film = if (slide.film) viewer.slot(clip) else null
        val ready = if (slide.film) film?.drawn == true && !film.waiting else picture == true
        val failed = if (slide.film) film?.failed == true else picture == false
        // The slide before this one makes way for the first frame of a film and not for its cover, or for a picture once it has faded in.
        val there = if (slide.film) film?.drawn == true || failed || picture == true else picture != null
        LaunchedEffect(slide.id, there, film?.drawn) {
            if (there) {
                if (picture == true && film?.drawn != true) delay(250)
                shown(!failed || picture == true)
            }
        }
        val stands = stopped || held || paused || typing || bubble != null || app.sheet != null || app.question != null || app.offer != null || copying != null || moving || pager.isScrollInProgress
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val width = constraints.maxWidth
            // Wait for the actual frame and a stationary mute button, even after a swipe.
            val run = film?.run
            val audible = active && ready && !shot.silent && !stands && run != null && viewer.held(run)
            LaunchedEffect(run, audible) {
                if (audible) viewer.continueSequence(run)
            }
            LaunchedEffect(slide.id, clip, active, again, viewer) {
                if (!active) return@LaunchedEffect
                viewer.take()
                if (!slide.film) return@LaunchedEffect viewer.run { hold(true); hush() }
                if (begun[0] != again) { begun[0] = again; viewer.rewind(clip) }
                viewer.play(clip, shot.video)
            }
            LaunchedEffect(slide.id, clip, active, stands, again, viewer) { if (active) viewer.hold(stands || !slide.film) }
            LaunchedEffect(slide.id, active, ready, pass) {
                if (!active || !ready) return@LaunchedEffect
                if (!reel.highlight) live.feeds.looked.see(reel.place.list.substringAfter(':'), slide.at)
                // Only the first slide of a highlight has an address.
                if (!own && reached) tell(app, live, slide, place)
            }
            // Warm only media already supplied for this author. Never navigate or send a view.
            val index = slides.indexOf(slide)
            val next = slides.getOrNull(index + 1)
            val following = slides.getOrNull(index + 2)
            val pixels = app.wide(width)
            LaunchedEffect(active, next?.shot?.url(pixels), width) {
                if (active && next != null) app.images.soon(next.shot.url(pixels), width)
            }
            // Keep the spare decoder for the nearest video, even across an intervening photo.
            // Wait for the foreground frame before competing for bandwidth.
            val upcoming = next?.takeIf { it.film } ?: following?.takeIf { it.film }
            LaunchedEffect(active, ready, upcoming?.clip, following?.id, pixels, viewer) {
                if (!active || !ready) return@LaunchedEffect
                if (upcoming != null) viewer.prepare(upcoming.clip, upcoming.shot.video)
                if (following != null && app.net.wifi) app.images.soon(following.shot.url(pixels), width)
            }
            LaunchedEffect(slide.id, clip, still, active, stands || !ready, again) {
                if (!active || stands || !ready) return@LaunchedEffect
                var last = 0L
                while (true) {
                    val done = withFrameNanos { now ->
                        // A frame that took long, as after the phone slept, does not use up the slide.
                        val step = if (last == 0L) 0f else ((now - last) / 1_000_000f).coerceAtMost(100f)
                        last = now
                        if (slide.film) { clock.floatValue = viewer.progress(clip); viewer.ended(clip, Long.MAX_VALUE) }
                        else { clock.floatValue = (clock.floatValue + step / PHOTO_MS).coerceAtMost(1f); clock.floatValue >= 1f }
                    }
                    if (done) { if (!aloud) scope.launch { next(app, live, reel, slides.size, false) }; break }
                }
            }
            // The slide can be described anew while a finger is on it. What it does then goes by the slide as it is when the finger leaves.
            val now by rememberUpdatedState(slide)
            val below by rememberUpdatedState(under)
            val many by rememberUpdatedState(slides.size)
            val forward = { scope.launch { next(app, live, reel, many, true) }; Unit }
            // Where an opened sticker leads is only offered while the slide has that sticker.
            val gone = bubble.let { it != null && it.first !in slide.stickers }
            SideEffect { if (active && gone) bubble = null }
            val back = { scope.launch { if (!previous(reel)) { clock.floatValue = 0f; again++ } }; Unit }
            fun fill(shot: Shot): Size {
                val wide = constraints.maxWidth / shot.width.coerceAtLeast(1).toFloat()
                val high = constraints.maxHeight / shot.height.coerceAtLeast(1).toFloat()
                // A picture that nearly has the shape of the screen fills it. Any other is shown whole.
                val scale = if (maxOf(wide, high) / minOf(wide, high) < 1.16f) maxOf(wide, high) else minOf(wide, high)
                return Size(shot.width * scale, shot.height * scale)
            }
            fun whole(frame: Size) = frame.width <= constraints.maxWidth + 1f && frame.height <= constraints.maxHeight + 1f
            val frame by rememberUpdatedState(fill(shot))
            Box(Modifier.fillMaxSize().clipToBounds().pointerInput(slide.id, stopped) {
                var pressed = 0L
                detectTapGestures(
                    onPress = {
                        pressed = System.nanoTime()
                        val hold = scope.launch { delay(200); held = true }
                        try { tryAwaitRelease() } finally { hold.cancel(); held = false }
                    },
                    onLongPress = { },
                    onTap = { spot ->
                        when {
                            stopped -> resume(app, live, reel)
                            typing -> typing = false
                            bubble != null -> bubble = null
                            System.nanoTime() - pressed > 220_000_000 -> Unit
                            else -> {
                                val reach = with(density) { 22.dp.toPx() }
                                val hit = if (below != null) null else now.stickers.firstOrNull { it.placed && abs(spot.x - it.middle(size.width, size.height, frame).x) < maxOf(it.width * frame.width / 2, reach) &&
                                    abs(spot.y - it.middle(size.width, size.height, frame).y) < maxOf(it.height * frame.height / 2, reach) }
                                if (hit != null) bubble = hit to spot else if (spot.x < size.width / 4) back() else forward()
                            }
                        }
                    })
            }.pointerInput(slide.id) {
                val speed = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = { speed.resetTracking(); bubble = null },
                    onDragCancel = { scope.launch { pull.animateTo(0f, Motion.settle()) } },
                    onDragEnd = {
                        val quick = speed.calculateVelocity().y
                        when {
                            pull.value > 110.dp.toPx() || quick > 1_000.dp.toPx() && pull.value > 0f -> { app.back(); scope.launch { pull.animateTo(0f, Motion.back()) } }
                            else -> {
                                if (pull.value <= 0f && quick < -200.dp.toPx()) write()
                                scope.launch { pull.animateTo(0f, Motion.settle(), quick) }
                            }
                        }
                    }) { change, by ->
                    speed.addPointerInputChange(change)
                    scope.launch { pull.snapTo((pull.value + by).coerceAtLeast(0f)) }
                }
            }.semantics {
                contentDescription = "Story by ${reel.handle.ifEmpty { reel.name }}, ${slides.indexOf(slide) + 1} of ${slides.size}. ${shot.alt}"
                onClick(if (stopped) "Go on" else "Next") { if (stopped) resume(app, live, reel) else forward(); true }
                customActions = listOf(CustomAccessibilityAction("Previous") { back(); true })
            }) {
                // By its number a slide keeps its place here when it goes under the next one, and a film its last picture.
                for (one in listOfNotNull(under, slide)) key(one.id) {
                    val top = one === slide
                    val fit = whole(if (top) frame else fill(one.shot))
                    val film = if (one.film) viewer.slot(one.clip) else null
                    Picture(one.shot.url(app.wide(width)), width, Modifier.fillMaxSize().graphicsLayer { alpha = if (top && one.film && under != null && picture != true) 0f else 1f }, fit = fit, back = if (under != null && top) Color.Transparent else colors.page, again = if (top) again else 0) { if (top) picture = it }
                    if (film != null) Film(viewer, one.clip, Modifier.fillMaxSize().graphicsLayer { alpha = if (film.drawn) 1f else 0f }, !fit, app.mediaSettings.captions)
                }
                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.4f).background(Brush.verticalGradient(listOf(Color.Transparent, colors.page.copy(.55f)))))
            }
            val shown = remember { Animatable(1f) }
            LaunchedEffect(held) { shown.animateTo(if (held) 0f else 1f, Motion.quick()) }
            if (failed) Button("Try again", Modifier.align(Alignment.Center), small = true) { picture = null; again++ }
            else if (stopped) Button("Go on", Modifier.align(Alignment.Center), kind = Kind.GOLD, glyph = Icons.Play) { resume(app, live, reel) }
            else if (!ready && active) {
                key(slide.id, again) { Late { Ring(Modifier.align(Alignment.Center), 34.dp, OnPlate) } }
            }
            // Out of sight there is nothing to press either.
            val seen by remember { derivedStateOf { shown.value > 0f } }
            if (seen) Box(Modifier.fillMaxSize().off(guard = false) { shown.targetValue == 0f }.graphicsLayer { alpha = shown.value }) {
                Head(app, live, reel, slide, Modifier.align(Alignment.TopCenter), slides, clock, under != null)
                bubble?.takeIf { !gone }?.let { (mark, spot) -> Pointer(mark, Modifier.layout { measurable, room ->
                    val pill = measurable.measure(room.copy(minWidth = 0, minHeight = 0))
                    val edge = 8.dp.roundToPx()
                    layout(room.maxWidth, room.maxHeight) {
                        pill.place((spot.x.roundToInt() - pill.width / 2).coerceIn(edge, maxOf(edge, room.maxWidth - pill.width - edge)), (spot.y.roundToInt() - pill.height - 16.dp.roundToPx()).coerceAtLeast(edge))
                    }
                }) { bubble = null; if (mark in now.stickers) app.go(mark) } }
            }
        }
    }

    /** Progress, who it is and the buttons, over the top of the picture. */
    @Composable
    private fun Head(app: App, live: Live, reel: Reel, slide: Slide?, modifier: Modifier, slides: List<Slide> = emptyList(), clock: FloatState? = null, early: Boolean = false) {
        val spot = slides.indexOf(slide)
        BoxWithConstraints(modifier.fillMaxWidth()) {
        // On a small phone, or one held sideways, what does not fit is among the options.
        val room = maxWidth
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(colors.page.copy(.72f), colors.page.copy(.5f), Color.Transparent))).statusBarsPadding().padding(top = 8.dp, bottom = 32.dp)) {
            if (clock != null) Spacer(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(3.dp).drawBehind {
                val gap = (if (slides.size > 30) 1 else 3).dp.toPx()
                val part = (size.width - gap * (slides.size - 1)) / slides.size
                val round = CornerRadius(size.height / 2)
                for (index in slides.indices) {
                    val start = Offset(index * (part + gap), 0f)
                    drawRoundRect(OnPlate.copy(.35f), start, Size(part, size.height), round)
                    val done = if (index < spot) 1f else if (index == spot) clock.floatValue else 0f
                    if (done > 0f) drawRoundRect(OnPlate, start, Size(part * done, size.height), round)
                }
            })
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, reel.handle.isNotEmpty(), "Open profile", Role.Button) { app.person(reel.handle) }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(reel.face, 36.dp)
                    Column(Modifier.padding(start = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label(reel.handle.ifEmpty { reel.name }, Modifier.weight(1f, false), 14.5f, colors.strong, FontWeight.Bold, 1)
                            if (slide != null && slide.at > 0) Label(ago(slide.at * 1000), Modifier.padding(start = 5.dp), 13.5f, colors.soft, lines = 1)
                        }
                        val note = slide?.run { listOf(if (reel.highlight) "Highlight: ${reel.name}" else "", if (paid) "Paid partnership" else "", music, if (credit.isEmpty()) "" else "From $credit", ai, if (film && shot.seconds > 0) length(shot.seconds) else "").filter(String::isNotEmpty).joinToString(" · ") }.orEmpty()
                        if (note.isNotEmpty()) Label(note, size = 12, color = colors.soft, lines = 1)
                    }
                }
                if (slide != null) {
                    if (room >= 300.dp) Tap(if (paused) Icons.Play else Icons.Pause, if (paused) "Play" else "Pause") { paused = !paused }
                    Tap(Icons.More, "Story options", Modifier.early(early)) { options(app, live, reel, slide.id) }
                }
                Tap(Icons.Close, "Close") { app.back() }
            }
            if (slide != null && slide.film && !slide.shot.silent) SoundTap(LocalViewer.current, slide.clip, Modifier.align(Alignment.End).padding(end = 2.dp).early(early), { moving || pager.isScrollInProgress }, sequence = true) { paused = false; typing = false; bubble = null }
        }
        }
    }

    @Composable
    private fun Options(app: App, live: Live, reel: Reel, slide: Slide, place: Place, own: Boolean) {
        for (mark in slide.stickers.distinctBy { it.kind to it.to }) SheetRow(mark.label, mark.glyph) { app.hide(); app.go(mark) }
        if (!reel.highlight && !slide.noShare && !slide.over)
            SheetRow("Send link in Direct", Icons.Plane, note = "Review a link to this story in a chat") {
                if (!slide.over) app.offerLink(place, "Story link")
            }
        if (own) {
            if (!reel.highlight) SheetRow("Add to highlight", Icons.Star, note = OPENS) { app.reveal(place, "Your story", "Tap Highlight under this story, then choose where it goes.") }
            if (!slide.film && slide.reusable) {
                if (android.os.Build.VERSION.SDK_INT >= 29) SheetRow("Save picture", Icons.Download) { reuse(app, live, reel, slide, false) }
                SheetRow("Share as a post", Icons.Create) { reuse(app, live, reel, slide, true) }
            }
            if (!slide.noShare) SheetRow("Copy link", Icons.Link) { app.copy(Site.address(place), "Link copied") }
            if (!reel.highlight) SheetRow("Insights", Icons.Stats, note = OPENS) { app.reveal(Site.insights(slide.id), "Insights") }
            SheetRow("Story settings", Icons.Settings, note = OPENS) { app.reveal(place, "Story settings", "Open the three dots on this story, then Story settings.") }
            if (!reel.highlight) SheetRow("Turn off replies", Icons.Comment, note = OPENS) { app.reveal(place, "Turn off replies", "Open the three dots on this story, then Story settings. Replies are set there for all your stories.") }
            if (reel.highlight) {
                val menu = { title: String, choice: String -> app.reveal(place, title, "Open the three dots on this highlight, then choose $choice.") }
                SheetRow("Edit highlight", Icons.Edit, note = OPENS) { menu("Edit highlight", "Edit highlight. Its name, cover and stories are there") }
                SheetRow("Remove this ${if (slide.film) "video" else "picture"}", Icons.Close, note = OPENS) { menu("Remove from highlight", "Remove from highlight. The story stays in your archive") }
                SheetRow("Delete highlight", Icons.Trash, colors.danger) {
                    app.ask("Delete ${reel.name.ifEmpty { "this highlight" }}?", "The stories stay in your archive. You confirm it on Instagram.", "Delete") { menu("Delete highlight", "Delete highlight") }
                }
            }
            if (!reel.highlight) SheetRow("Delete", Icons.Trash, colors.danger) {
                app.ask("Delete this ${if (slide.film) "video" else "picture"}?", "It disappears for everyone now, and isn’t kept in your archive. You confirm it on Instagram.", "Delete") {
                    app.finish(Effect.STORY, place, hint = "Open the three dots on this story, then choose Delete.") { reel.stale = true }
                }
            }
            return
        }
        // The story says whose it is by number. The handle may be somebody else's by now.
        val who = remember(reel) { val id = reel.place.list.substringAfter(':'); live.feeds.person(reel.handle)?.takeIf { it.id == id } ?: Author(id, reel.handle, reel.name, reel.face, false, null, 0, "", null) }
        if (!reel.highlight) {
            val bond = remember(who.id, live) { live.feeds.bond(who) }
            if (slide.reply && Site.isName(who.handle)) SheetRow("Message ${who.handle}", Icons.Comment,
                note = "Open a separate conversation") { app.hide(); app.write(who) }
            // The row over Home only has people the reader follows, and only those can be muted.
            if (bond.following || !bond.known) {
                if (bond.mutedStories) SheetRow("Unmute ${who.handle}", Icons.SoundOn) { app.tie(live, who, Tie.STORIES, false) }
                else SheetRow("Mute ${who.handle}", Icons.SoundOff) { app.mute(live, who, true) }
            }
        }
        if (reel.handle.isNotEmpty()) SheetRow("Go to profile", Icons.PersonTab) { app.hide(); app.person(reel.handle) }
        if (!slide.noShare) SheetRow("Copy link", Icons.Link) { app.copy(Site.address(place), "Link copied") }
        if (reel.handle.isNotEmpty()) SheetRow("About this account", Icons.Info, note = OPENS) { app.reveal(Site.profile(reel.handle), "About this account", ABOUT) }
        SheetRow("Answer polls and questions", Icons.Poll, note = OPENS) { app.reveal(place, reel.name, "Tap the poll or question on this story, then close to come back.") }
        SheetRow("Report", Icons.Flag, colors.danger, note = OPENS) { app.reveal(place, "Report", "Open the three dots on this story, then Report. Instagram asks for the reason next.") }
    }
}
