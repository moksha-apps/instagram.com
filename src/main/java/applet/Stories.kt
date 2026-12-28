package applet

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Something on a slide that leads somewhere. Its place is a part of the picture, from its middle, or nothing. */
@Immutable
private class Sticker(val kind: String, val to: String, val x: Float, val y: Float, val width: Float, val height: Float) {
    val placed get() = width > 0f
    val label get() = when (kind) {
        "person" -> "@$to"
        "place" -> "See location"
        "post" -> "See post"
        "reel" -> "Watch full reel"
        else -> "Visit " + plain(to).substringBefore('/')
    }
    val glyph get() = when (kind) { "person" -> Icons.Person; "place" -> Icons.Location; "post" -> Icons.Grid; "reel" -> Icons.Reels; else -> Icons.Link }
}

@Immutable
private class Slide(json: JSONObject) {
    val id: String = json.getString("id")
    val at = json.optLong("at")
    val until = json.optLong("until")
    val shot = Read.shot(json.getJSONObject("shot"))
    val film get() = shot.video.isNotEmpty()
    val stickers = json.optJSONArray("marks").items { Sticker(it.getString("kind"), it.getString("to"), it.optDouble("x", .0).toFloat(), it.optDouble("y", .0).toFloat(), it.optDouble("w", .0).toFloat(), it.optDouble("h", .0).toFloat()) }
    val liked = json.optBoolean("liked")
    val reply = json.optBoolean("reply")
    val noShare = json.optBoolean("noShare")
    val paid = json.optBoolean("paid")
    val ai: String = json.optString("ai")
    val credit: String = json.optString("credit")
    val music = json.optJSONObject("music")?.let { listOf(it.optString("by"), it.optString("title")).filter(String::isNotEmpty).joinToString(" · ") }.orEmpty()
}

/** The stories of one person, or one highlight. */
@Stable
class Reel(val name: String, val face: String, val handle: String, val place: Place, val seen: Long, val highlight: Boolean) {
    /** Which slide is shown. Below zero until the slides are known. */
    var spot by mutableIntStateOf(-1)
}

/** What the reader did with stories, shown everywhere at once and kept when a story is opened again. */
@Stable
class Looked {
    /** The time of the newest slide seen, for each person. */
    val seen = mutableStateMapOf<String, Long>()
    val hearts = mutableStateMapOf<String, Boolean>()
    fun see(person: String, at: Long) { if (at > (seen[person] ?: 0)) seen[person] = at }
    fun clear() { seen.clear(); hearts.clear() }
}

private fun Actions.heart(slide: String, on: Boolean, place: Place) =
    wish("story $slide", on, {}, { feeds.looked.hearts[slide] = it }, { now ->
        web.at(place) {
            when (find("story", slide)) {
                0 -> Outcome.FAILED
                if (now) 2 else 1 -> Outcome.DONE
                else -> submit("setStoryLiked", "story $slide", JSONObject().put("id", slide).put("on", now))
            }
        } ?: Outcome.FAILED
    }) { result, held ->
        feeds.looked.hearts[slide] = held
        tell(if (result == Outcome.FAILED) "Couldn’t like this story" else "Not confirmed by Instagram", null) {}
    }

private val QUICK = listOf("😂", "😮", "😍", "😢", "👏", "🔥", "🎉", "💯")
private const val PHOTO_MS = 5_000f

/**
 * Full screen stories. The website is brought to a slide's own address only once that slide is on screen, because that is
 * what tells its owner it was seen.
 */
@Stable
class StoriesScreen(private val reels: List<Reel>, first: Int) : Screen {
    override val key = "stories:${reels[first].place.list}"
    override val bare = true
    override val tall = true
    override val dark = true
    override val place get() = where
    override val clear get() = pull.value != 0f
    private var where by mutableStateOf(reels[first].place)
    /** Ends the website's visit to a story. It does not hang on what is drawn, so nothing can keep it from ending. */
    private var leaving: Job? = null
    private val pager = PagerState(first) { reels.size }
    private val pull = Animatable(0f)
    private var held by mutableStateOf(false)
    private var paused by mutableStateOf(false)
    /** A slide that is being deleted stays on the screen until Instagram has answered. */
    private var erasing by mutableStateOf(false)
    private var typing by mutableStateOf(false)
    private var bubble by mutableStateOf<Pair<Sticker, Offset>?>(null)
    /** What was begun for each slide. It belongs to that slide's owner and must never reach another. */
    private val drafts = HashMap<String, TextFieldState>()
    private var unfocus: () -> Unit = {}

    override fun back(): Boolean = when {
        typing -> { unfocus(); true }
        bubble != null -> { bubble = null; true }
        else -> false
    }

    /**
     * Brings the website to [place], where it says that this story was seen. After a photo it plays on by itself and would
     * report slides nobody has seen, so it leaves as soon as [done] returns, or a moment later in any case. Films are kept
     * from it, so there it stands still and may [stay].
     */
    private fun visit(app: App, live: Live, place: Place, stay: Boolean, most: Long = 3_000, done: suspend () -> Unit) {
        leaving?.cancel()
        where = place
        leaving = if (stay) null else live.actions.scope.launch {
            while (live.web.path != place.path && where == place) delay(50)
            withTimeoutOrNull(most) { done() }
            if (where == place) leave(app)
        }
    }

    private fun leave(app: App) { where = app.visits.stack.getOrNull(app.visits.stack.lastIndex - 1)?.place?.takeIf { !it.desk && !it.path.startsWith("/stories/") } ?: Site.home }

    private suspend fun next(app: App, reel: Reel, count: Int) {
        val page = reels.indexOf(reel)
        when {
            reel.spot < count - 1 -> reel.spot++
            page < reels.lastIndex -> pager.animateScrollToPage(page + 1)
            app.visits.top === this -> app.back()
        }
    }

    /** False when this is the first slide of all. */
    private suspend fun previous(reel: Reel): Boolean {
        val page = reels.indexOf(reel)
        return when {
            reel.spot > 0 -> { reel.spot--; true }
            page > 0 -> { pager.animateScrollToPage(page - 1); true }
            else -> false
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Draw(app: App, live: Live) = Night {
        LaunchedEffect(this) { if (!app.playback.muted) app.playback.sound() }
        val focus = LocalFocusManager.current
        val keys = WindowInsets.isImeVisible
        SideEffect { unfocus = { focus.clearFocus() } }
        LaunchedEffect(keys) { if (!keys) focus.clearFocus() }
        LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { bubble = null; paused = false; focus.clearFocus(); typing = false } }
        val front = LocalFront.current && app.fronted
        LaunchedEffect(front) { if (!front) { delay(200); if (app.playback.owner === this@StoriesScreen) app.playback.stop() } }
        DisposableEffect(this) { onDispose { if (app.playback.owner === this@StoriesScreen) app.playback.stop() } }
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 1f - (abs(pull.value) / size.height * 1.6f).coerceIn(0f, 1f)) }) {
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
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
                    }) { Pages(app, live, reels[page], front, pager.settledPage == page) }
                }
            }
        }
    }

    @Composable
    private fun Pages(app: App, live: Live, reel: Reel, front: Boolean, active: Boolean) {
        val listing = live.feeds.follow(reel.place.list)
        val slides = remember(listing.rows) {
            val now = System.currentTimeMillis() / 1000
            listing.rows.filter { it.kind == "slide" }.map { Slide(it.data) }.filter { reel.highlight || it.until == 0L || it.until > now }.also { slides ->
                if (slides.isNotEmpty() && reel.spot < 0) reel.spot = if (reel.highlight) 0 else {
                    val seen = maxOf(reel.seen, live.feeds.looked.seen[reel.place.list.substringAfter(':')] ?: 0)
                    slides.indexOfFirst { it.at > seen }.coerceAtLeast(0)
                }
                if (slides.isNotEmpty() && reel.spot > slides.lastIndex) reel.spot = slides.lastIndex
            }
        }
        val slide = slides.getOrNull(reel.spot.coerceIn(0, slides.lastIndex.coerceAtLeast(0)))
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(active, front, slide == null, late) {
            if (!active || !front || slide != null) return@LaunchedEffect
            // The website is asked for the slides here, and starts to play once it has them. A slide drawn soon takes over.
            visit(app, live, reel.place, false, 25_000) { snapshotFlow { listing.known }.first { it }; delay(1_000) }
            if (!late) { delay(25_000); late = true }
        }
        // Gone since the ring was drawn. The next person's story follows.
        LaunchedEffect(active, front, listing.known, slide == null) {
            if (!active || !front || !listing.known || slide != null || listing.problem.isNotEmpty()) return@LaunchedEffect
            if (reel.handle != live.account.self?.handle) app.tell("${reel.name}’s story is no longer available")
            delay(400)
            next(app, reel, 0)
        }
        // The bar below keeps its place when the keyboard comes, and only then moves up by itself.
        Box(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(bottom = 64.dp), Alignment.TopCenter) {
                val width = minOf(maxWidth, maxHeight * 9 / 16)
                val shape = RoundedCornerShape(12.dp)
                Box(Modifier.size(width, minOf(maxHeight, width * 16 / 9)).clip(shape).background(NIGHT)) {
                    if (slide != null) Stage(app, live, reel, slides, slide, front && active)
                    else {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (listing.problem.isNotEmpty() || late) {
                                Blank("This story didn’t load", problem(listing), action = "Try again") { listing.problem = ""; late = false; live.actions.scope.launch { live.web.again(reel.place) } }
                                Button("Open on Instagram", Modifier.align(Alignment.Start).padding(start = 24.dp), kind = Kind.LINE) { app.reveal(reel.place, reel.name) }
                            } else {
                                Ringed(reel.face, 92.dp, !reel.highlight)
                                Label(reel.name, Modifier.padding(top = 12.dp), 17, Color.White, FontWeight.Bold, 1)
                                if (!app.net.on) Label("There’s no connection", Modifier.padding(top = 4.dp), 15, Color.White.copy(alpha = .7f))
                            }
                        }
                        Head(app, live, reel, null, Modifier.align(Alignment.TopCenter))
                    }
                }
            }
            if (slide != null) Answer(app, live, reel, slide, active, Modifier.align(Alignment.BottomCenter))
        }
    }

    @Composable
    private fun Stage(app: App, live: Live, reel: Reel, slides: List<Slide>, slide: Slide, active: Boolean) {
        val playback = app.playback
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val aloud = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
        val shot = slide.shot
        var again by remember(slide.id) { mutableIntStateOf(0) }
        val clock = remember(slide.id) { mutableFloatStateOf(0f) }
        var picture by remember(slide.id) { mutableStateOf<Boolean?>(null) }
        /** The try whose film was started from its beginning. After a while away the film goes on where it was. */
        val begun = remember(slide.id) { intArrayOf(-1) }
        val film = if (slide.film) playback.slot(shot.id) else null
        val ready = if (slide.film) film?.drawn == true && !film.waiting else picture == true
        val failed = if (slide.film) film?.failed == true else picture == false
        val still = held || paused || erasing || typing || bubble != null || app.sheet != null || app.question != null || pull.value != 0f || pager.isScrollInProgress
        val place = if (reel.highlight) reel.place else Site.slide(reel.handle, reel.place.list.substringAfter(':'), slide.id)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val width = constraints.maxWidth
            val url = shot.url(width)
            LaunchedEffect(slide.id, active, again) {
                if (!active) return@LaunchedEffect
                playback.owner = this@StoriesScreen
                if (!slide.film) return@LaunchedEffect playback.hold(true)
                if (begun[0] != again) { begun[0] = again; playback.rewind(shot.id) }
                playback.play(shot.id, shot.video)
            }
            LaunchedEffect(slide.id, active, still, again) { if (active) playback.hold(still || !slide.film) }
            LaunchedEffect(slide.id, active, ready) {
                if (!active || !ready) return@LaunchedEffect
                if (!reel.highlight) live.feeds.looked.see(reel.place.list.substringAfter(':'), slide.at)
                // Only the first slide of a highlight has an address.
                if (!reel.highlight || slide === slides.first()) {
                    val since = System.currentTimeMillis()
                    val receipt = live.feeds.info("seen")
                    visit(app, live, place, slide.film) { snapshotFlow { receipt.value }.first { it != null && it.optString("id") == slide.id && it.optLong("at") >= since } }
                }
                // Only what the same person shows next. The next person's story would count as seen.
                slides.getOrNull(slides.indexOf(slide) + 1)?.let { next ->
                    app.images.soon(next.shot.url(width), width)
                    if (next.film) playback.prepare(next.shot.id, next.shot.video)
                }
            }
            LaunchedEffect(slide.id, active, still || !ready, again) {
                if (!active || still || !ready) return@LaunchedEffect
                var last = 0L
                while (true) {
                    val done = withFrameNanos { now ->
                        // A frame that took long, as after the phone slept, does not use up the slide.
                        val step = if (last == 0L) 0f else ((now - last) / 1_000_000f).coerceAtMost(100f)
                        last = now
                        if (slide.film) { clock.floatValue = playback.progress(shot.id); playback.ended(shot.id, Long.MAX_VALUE) }
                        else { clock.floatValue = (clock.floatValue + step / PHOTO_MS).coerceAtMost(1f); clock.floatValue >= 1f }
                    }
                    if (done) { if (!aloud) scope.launch { next(app, reel, slides.size) }; break }
                }
            }
            val forward = { scope.launch { next(app, reel, slides.size) }; Unit }
            val back = { scope.launch { if (!previous(reel)) { clock.floatValue = 0f; again++ } }; Unit }
            val frame = remember(slide.id, constraints) {
                val scale = minOf(constraints.maxWidth / shot.width.coerceAtLeast(1).toFloat(), constraints.maxHeight / shot.height.coerceAtLeast(1).toFloat())
                Size(shot.width * scale, shot.height * scale)
            }
            Box(Modifier.fillMaxSize().pointerInput(slide.id) {
                var pressed = 0L
                detectTapGestures(
                    onPress = {
                        pressed = System.nanoTime()
                        val hold = scope.launch { delay(200); held = true }
                        tryAwaitRelease()
                        hold.cancel()
                        held = false
                    },
                    onLongPress = { },
                    onTap = { spot ->
                        when {
                            typing -> unfocus()
                            bubble != null -> bubble = null
                            System.nanoTime() - pressed > 220_000_000 -> Unit
                            else -> {
                                val reach = with(density) { 22.dp.toPx() }
                                val hit = slide.stickers.firstOrNull { it.placed && abs(spot.x - it.middle(size.width, size.height, frame).x) < maxOf(it.width * frame.width / 2, reach) &&
                                    abs(spot.y - it.middle(size.width, size.height, frame).y) < maxOf(it.height * frame.height / 2, reach) }
                                if (hit != null) bubble = hit to spot else if (spot.x < size.width / 4) back() else forward()
                            }
                        }
                    })
            }.pointerInput(slide.id) {
                val speed = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = { speed.resetTracking(); bubble = null },
                    onDragCancel = { scope.launch { pull.animateTo(0f, Motion.quick()) } },
                    onDragEnd = {
                        val quick = speed.calculateVelocity().y
                        when {
                            pull.value > 110.dp.toPx() || quick > 1_000.dp.toPx() && pull.value > 0f -> app.back()
                            else -> {
                                if (pull.value <= 0f && quick < -200.dp.toPx() && slide.reply) asks?.invoke()
                                scope.launch { pull.animateTo(0f, Motion.quick()) }
                            }
                        }
                    }) { change, by ->
                    speed.addPointerInputChange(change)
                    scope.launch { pull.snapTo((pull.value + by).coerceAtLeast(0f)) }
                }
            }.semantics {
                contentDescription = "Story by ${reel.handle.ifEmpty { reel.name }}, ${slides.indexOf(slide) + 1} of ${slides.size}. ${shot.alt}"
                onClick("Next") { forward(); true }
                customActions = listOf(CustomAccessibilityAction("Previous") { back(); true })
            }) {
                Picture(url, width, Modifier.fillMaxSize(), fit = true, back = NIGHT, again = again) { picture = it }
                if (film != null) Film(playback, shot.id, Modifier.fillMaxSize().graphicsLayer { alpha = if (film.drawn) 1f else 0f }, false)
                if (typing) Spacer(Modifier.fillMaxSize().background(Color.Black.copy(.45f)))
            }
            val shown = remember { Animatable(1f) }
            LaunchedEffect(held) { shown.animateTo(if (held) 0f else 1f, Motion.quick()) }
            if (failed) Button("Try again", Modifier.align(Alignment.Center), small = true) { picture = null; again++ }
            else if (!ready && active) Late { Ring(Modifier.align(Alignment.Center), 36.dp) }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }) {
                Head(app, live, reel, slide, Modifier.align(Alignment.TopCenter), slides, clock, place)
                bubble?.let { (mark, spot) -> Go(mark, Modifier.layout { measurable, room ->
                    val pill = measurable.measure(room.copy(minWidth = 0, minHeight = 0))
                    val edge = 8.dp.roundToPx()
                    layout(room.maxWidth, room.maxHeight) {
                        pill.place((spot.x.roundToInt() - pill.width / 2).coerceIn(edge, maxOf(edge, room.maxWidth - pill.width - edge)), (spot.y.roundToInt() - pill.height - 16.dp.roundToPx()).coerceAtLeast(edge))
                    }
                }) { bubble = null; app.go(mark) } }
            }
        }
    }

    private var asks: (() -> Unit)? = null

    /** Progress, who it is and the buttons, over the top of the picture. */
    @Composable
    private fun Head(app: App, live: Live, reel: Reel, slide: Slide?, modifier: Modifier, slides: List<Slide> = emptyList(), clock: FloatState? = null, place: Place = reel.place) {
        val spot = slides.indexOf(slide)
        BoxWithConstraints(modifier.fillMaxWidth()) {
        // On a small phone, or one held sideways, what does not fit is among the options.
        val room = maxWidth
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(.6f), Color.Black.copy(.45f), Color.Transparent))).padding(top = 8.dp, bottom = 20.dp)) {
            if (clock != null) Spacer(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(3.dp).drawBehind {
                val gap = (if (slides.size > 30) 1 else 3).dp.toPx()
                val part = (size.width - gap * (slides.size - 1)) / slides.size
                val round = CornerRadius(size.height / 2)
                for (index in slides.indices) {
                    val start = Offset(index * (part + gap), 0f)
                    drawRoundRect(Color.White.copy(.35f), start, Size(part, size.height), round)
                    val done = if (index < spot) 1f else if (index == spot) clock.floatValue else 0f
                    if (done > 0f) drawRoundRect(Color.White, start, Size(part * done, size.height), round)
                }
            })
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, reel.handle.isNotEmpty(), "Open profile", Role.Button) { app.person(reel.handle) }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(reel.face, 34.dp)
                    Column(Modifier.padding(start = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label(reel.name, Modifier.weight(1f, false), 15, Color.White, FontWeight.Bold, 1)
                            if (slide != null && slide.at > 0) Label(ago(slide.at * 1000), Modifier.padding(start = 8.dp), 13, Color.White.copy(.8f), lines = 1)
                        }
                        val note = slide?.run { listOf(if (paid) "Paid partnership" else "", if (credit.isEmpty()) "" else "From @$credit", ai).filter(String::isNotEmpty).joinToString(" · ") }.orEmpty()
                        if (note.isNotEmpty()) Label(note, size = 12, color = Color.White.copy(.85f), lines = 1)
                        if (slide != null && slide.music.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Music, Color.White, size = 11.dp)
                            Label(slide.music, Modifier.padding(start = 4.dp), 12, Color.White.copy(.85f), lines = 1)
                        }
                    }
                }
                if (slide != null) {
                    if (room >= 360.dp && slide.film && !slide.shot.silent) Tap(if (app.playback.muted) Icons.SoundOff else Icons.SoundOn, if (app.playback.muted) "Turn sound on" else "Turn sound off", tint = Color.White, size = 22.dp) { app.playback.sound() }
                    if (room >= 300.dp) Tap(if (paused) Icons.Play else Icons.Pause, if (paused) "Play" else "Pause", tint = Color.White, size = 22.dp) { paused = !paused }
                    Tap(Icons.Dots, "Story options", tint = Color.White, size = 22.dp) { app.show { Options(app, live, reel, slide, place) } }
                }
                Tap(Icons.Close, "Close", tint = Color.White) { app.back() }
            }
        }
        }
    }

    @Composable
    private fun Options(app: App, live: Live, reel: Reel, slide: Slide, place: Place) {
        for (mark in slide.stickers.distinctBy { it.kind to it.to }) {
            SheetRow(mark.label, mark.glyph) { app.hide(); app.go(mark) }
        }
        if (slide.film && !slide.shot.silent) SheetRow(if (app.playback.muted) "Turn sound on" else "Turn sound off", if (app.playback.muted) Icons.SoundOff else Icons.SoundOn) { app.hide(); app.playback.sound() }
        SheetRow(if (paused) "Play" else "Pause", if (paused) Icons.Play else Icons.Pause) { app.hide(); paused = !paused }
        if (reel.handle.isNotEmpty()) SheetRow("Go to profile", Icons.PersonFill) { app.hide(); app.person(reel.handle) }
        if (!slide.noShare) SheetRow("Share", Icons.Share) { app.share(slide.id, reel, place) }
        SheetRow("Copy link", Icons.Link) { app.copy(Site.address(place), "Link copied") }
        if (reel.handle == live.account.self?.handle) {
            if (!reel.highlight) SheetRow("Insights on Instagram", Icons.Eye) { app.reveal(Site.insights(slide.id), "Insights") }
            SheetRow("Viewers and highlights on Instagram", Icons.Globe) { app.reveal(place, "Your story") }
            if (!reel.highlight) SheetRow("Delete story", Icons.Trash, colors.danger) {
                app.ask("Delete this ${if (slide.film) "video" else "photo"} from your story?", "It is removed for everyone who could see it.", "Delete") { live.actions.scope.launch {
                    erasing = true
                    try { if (app.remove(live, "deleteStory", slide.id, JSONObject().put("id", slide.id), place) { app.reveal(place, "Your story") }) live.web.outdate(reel.place) }
                    finally { erasing = false }
                } }
            }
        }
        else {
            SheetRow(if (reel.highlight) "Open on Instagram" else "Interactive stickers on Instagram", Icons.Globe) {
                app.reveal(place, reel.name)
            }
            if (!reel.highlight) {
                // The story says whose it is by number. The handle may be somebody else's by now.
                val who = remember(reel) { val id = reel.place.list.substringAfter(':'); live.feeds.person(reel.handle)?.takeIf { it.id == id } ?: Author(id, reel.handle, reel.name, reel.face, false, false, 0, "", null) }
                val bond = remember(who.id, live) { live.feeds.bond(who) }
                // The row over Home only has people the reader follows, and only those can be muted.
                if (bond.following || !bond.known) SheetRow(if (bond.mutedStories) "Unmute their stories" else "Mute their stories", if (bond.mutedStories) Icons.SoundOn else Icons.Mute) {
                    app.hide()
                    val on = !bond.mutedStories
                    live.actions.tie(who, Tie.STORIES, on)
                    if (on) app.tell("${who.handle}’s stories are muted", "Undo") { live.actions.tie(who, Tie.STORIES, false) }
                }
                TieRows(app, live, who)
            }
            SheetRow("Report on Instagram", Icons.Flag, colors.danger) { app.reveal(place, reel.name) }
        }
    }

    /** The row under the picture. Its field moves up with the keyboard while the picture stays. */
    @Composable
    private fun Answer(app: App, live: Live, reel: Reel, slide: Slide, active: Boolean, modifier: Modifier) {
        val focus = remember { FocusRequester() }
        if (active) SideEffect { asks = { focus.requestFocus() } }
        val self = live.account.self
        val own = reel.handle == self?.handle
        val place = if (reel.highlight) reel.place else Site.slide(reel.handle, reel.place.list.substringAfter(':'), slide.id)
        val field = remember(reel.place.list, slide.id) { drafts.getOrPut("${reel.place.list}/${slide.id}") { TextFieldState() } }
        Column(modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
            val written by remember(field) { derivedStateOf { field.text.isNotBlank() } }
            if (typing && active && !written) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(4.dp)) {
                for (face in QUICK) Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Send", role = Role.Button) { unfocus(); answer(app, live, slide, place, face, null) }, Alignment.Center) { Label(face, size = 28) }
            }
            // What the slide leads to without saying where on the picture. It stays off the picture where there is room.
            val lead = slide.stickers.firstOrNull { !it.placed && it.kind != "person" && it.kind != "place" }
            val answers = slide.reply && !own
            if (lead != null && answers && !typing) Go(lead, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp)) { app.go(lead) }
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (answers) Row(Modifier.weight(1f).height(48.dp).border(1.dp, Color.White.copy(.45f), CircleShape).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    key(field) { Typing(field, "Reply to ${reel.handle}…", Modifier.weight(1f).onFocusChanged { if (active) typing = it.isFocused }, action = ImeAction.Send, focus = focus) {
                        if (written) { val text = field.text.trim().toString(); field.clearText(); unfocus(); answer(app, live, slide, place, text, field) }
                    } }
                    if (written) Box(Modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { val text = field.text.trim().toString(); field.clearText(); unfocus(); answer(app, live, slide, place, text, field) }
                        .padding(horizontal = 12.dp), Alignment.Center) { Label("Send", size = 15, color = colors.action, weight = FontWeight.Bold) }
                } else {
                    if (own && !reel.highlight) Button("Insights", Modifier.padding(start = 8.dp), kind = Kind.LINE, small = true) { app.reveal(Site.insights(slide.id), "Insights") }
                    if (lead != null) Go(lead, Modifier.padding(start = 8.dp)) { app.go(lead) }
                    Spacer(Modifier.weight(1f))
                }
                if (!typing) {
                    // A later slide of a highlight has no address, so its heart cannot be named.
                    if (!own && !reel.highlight) {
                        val liked = live.feeds.looked.hearts[slide.id] ?: slide.liked
                        Tap(if (liked) Icons.HeartFill else Icons.Heart, if (liked) "Unlike story" else "Like story", tint = if (liked) colors.like else Color.White, size = 26.dp) { live.actions.heart(slide.id, !liked, place) }
                    }
                    if (!slide.noShare) Tap(Icons.Plane, "Share story", tint = Color.White, size = 26.dp) { app.share(slide.id, reel, place) }
                }
            }
        }
    }

    private fun answer(app: App, live: Live, slide: Slide, place: Place, text: String, draft: TextFieldState?) {
        val quick = draft == null
        live.actions.scope.launch {
            val args = JSONObject().put("id", slide.id).put("text", text)
            if (quick) args.put("quick", true)
            when (live.actions.write("replyStory", "reply ${slide.id}", args, place)) {
                Outcome.DONE -> app.tell(if (quick) "Reaction sent" else "Reply sent", glyph = Icons.Check)
                Outcome.FAILED -> { if (draft?.text?.isEmpty() == true) draft.setTextAndPlaceCursorAtEnd(text); app.tell("Couldn’t send your reply") }
                else -> app.tell("Not confirmed by Instagram", "Check on Instagram") { app.reveal(Site.inbox, "Messages") }
            }
        }
    }
}

private val NIGHT = Color(0xFF161616)

private fun Sticker.middle(width: Int, height: Int, frame: Size) = Offset((width - frame.width) / 2 + x * frame.width, (height - frame.height) / 2 + y * frame.height)

private fun App.go(mark: Sticker) = when (mark.kind) {
    "person" -> person(mark.to)
    "place" -> location(mark.to, "")
    "post", "reel" -> if (Site.isCode(mark.to)) open(PostScreen(mark.to, null)) else tell("This post isn’t available.")
    else -> link(mark.to)
}

@Composable
private fun Go(mark: Sticker, modifier: Modifier, action: () -> Unit) =
    Row(modifier.heightIn(min = 48.dp).clip(CircleShape).background(Color.White).clickable(role = Role.Button, onClick = action).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(mark.glyph, Color.Black, size = 18.dp)
        Label(mark.label, Modifier.padding(start = 8.dp).weight(1f, false), 15, Color.Black, FontWeight.Bold, 1)
        Icon(Icons.Right, Color.Black.copy(.6f), Modifier.padding(start = 6.dp), 16.dp)
    }
