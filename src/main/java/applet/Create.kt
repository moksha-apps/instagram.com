package applet

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.*

/** One page of making a post, a reel or a story. Leaving the first one asks what to do with the work. */
@Stable
abstract class Making(protected val app: App, val draft: Draft, private val first: Boolean) : Screen {
    final override val place = null
    final override val bare = true
    /** What was kept on this phone shows only to the person who kept it. */
    final override val direct = draft.private
    override val rises get() = first
    override val inner get() = first
    private var saving by mutableStateOf(false)

    override fun back(): Boolean {
        if (!first) return false
        // What is kept on this phone is still the same, so there is nothing to ask and nothing to write.
        if (!saving && draft.unchanged) return false
        if (!saving) app.ask("Keep this as a draft?", "Drafts stay on this phone only.", "Save draft", no = "", danger = false, other = "Discard", also = { discard() }, loss = true) { save() }
        return true
    }

    /** The reader said that nothing of it is to stay. */
    protected fun discard() { leave(); draft.shot?.let(app.picker::drop) }

    protected fun leave() { if (app.visits.top === this) app.visits.pop() }

    protected fun save() {
        val live = app.live ?: return
        if (saving) return
        saving = true
        app.tell("Saving…")
        live.actions.scope.launch {
            try {
                val kept = live.drafts.save(draft)
                if (kept == null) app.warn("Couldn’t save the draft. Check storage and file access.") else { leave(); draft.shot?.let(app.picker::drop); app.tell("Draft saved", glyph = Icons.Check) }
            } finally { saving = false }
        }
    }

    /** On to what goes with the pictures, unless Instagram would refuse them. */
    protected fun details() {
        val problem = draft.problem
        if (problem != null) app.warn(problem) else app.open(DetailsScreen(app, draft))
    }

    /** The first page goes on, and one opened from the order of the pictures goes back there. */
    @Composable
    protected fun Onward(nested: Boolean, next: () -> Unit) =
        Button(if (nested) "Done" else "Next", Modifier.padding(end = 6.dp), enabled = !saving, small = true) { if (nested) app.back() else next() }
}

/** Keeps the larger picture of [item] for as long as a page shows it. */
@Composable
fun Sharp(app: App, item: Item) = LaunchedEffect(item) {
    if (item.film) return@LaunchedEffect
    item.viewers++
    try {
        if (item.still == null) item.still = withContext(Dispatchers.IO) { try { photo(app.context.contentResolver, item.uri, 1_440).first } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
        awaitCancellation()
    } finally { if (--item.viewers == 0) item.still = null }
}

/** What is kept of [item], as large as its place allows. */
@Composable
private fun Preview(app: App, draft: Draft, item: Item, modifier: Modifier = Modifier, still: Boolean = true, content: @Composable BoxScope.() -> Unit = {}) =
    BoxWithConstraints(modifier.fillMaxWidth().background(colors.fog), Alignment.Center) {
        val ratio = draft.ratio
        val wide = minOf(maxWidth, maxHeight * ratio)
        Box(Modifier.size(wide, wide / ratio).clipToBounds()) {
            key(item.key) {
                if (item.film) Scene(app, item, ratio, still)
                else {
                    Sharp(app, item)
                    Spacer(Modifier.fillMaxSize().semantics { contentDescription = "Preview" }.drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.still ?: item.thumb, item, ratio, size.width, draft.back) } })
                }
            }
            content()
        }
    }

/** Which part of the picture is kept. */
@Stable
class FrameScreen(app: App, draft: Draft, private val item: Item = draft.items[0], private val nested: Boolean = false) : Making(app, draft, !nested) {
    override val key = "crop"

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Crop", {
        Tap(Icons.Turn, "Rotate") { item.turn(); item.move(draft.ratio, 0f, 0f, 1f, 1f) }
        Onward(nested) { app.open(LookScreen(app, draft, item)) }
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            var touched by remember { mutableStateOf(false) }
            Preview(app, draft, item, Modifier.aspectRatio(1f), false) {
                if (!item.film) Spacer(Modifier.fillMaxSize().framing(item, draft.ratio, 1f) { touched = it }.drawBehind { thirds(if (touched) .9f else .5f) })
            }
            Chips { for (shape in Format.entries) Chip(shape.label, draft.shape == shape) { draft.shape = shape; draft.items.forEach { it.move(draft.ratio, 0f, 0f, 1f, 1f) } } }
            Amount("Zoom", "${(item.zoom * 10).roundToInt() / 10f}x", item.zoom, 1f..5f) { item.move(draft.ratio, 0f, 0f, it / item.zoom, 1f) }
            Label("Drag the ${if (item.film) "video" else "picture"} to move it.", Modifier.padding(16.dp), 13.5f, colors.quiet)
            if (!nested && draft.make == Make.POST) Row(Modifier.padding(start = 4.dp)) { More(app, draft, this@FrameScreen) }
        }
    }
}

/** Adds more pictures to a post that has one, which then has an order. */
@Composable
private fun More(app: App, draft: Draft, page: Screen) = Button("Add more pictures", kind = Kind.TEXT, glyph = Icons.Plus) {
    add(app, draft, page) { app.visits.swap(OrderScreen(app, draft)) }
}

private fun add(app: App, draft: Draft, page: Screen, done: () -> Unit = {}) {
    val actions = app.live?.actions ?: return
    actions.scope.launch {
        val added = app.items(Make.POST, 20 - draft.items.size)
        if (added.isEmpty() || !actions.same() || app.visits.top !== page || draft.items.size + added.size > 20) return@launch
        draft.items.addAll(added)
        done()
    }
}

/** A name, its value and the line that changes it. */
@Composable
private fun Amount(name: String, now: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Column(Modifier.fillMaxWidth().line().padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(name, Modifier.weight(1f), 15, colors.strong, FontWeight.Medium)
        Label(now, size = 13, color = colors.quiet, mono = true)
    }
    Slide(name, value, range, set = set)
}

/** The colours of a photo: a ready look, or each part by hand. */
@Stable
class LookScreen(app: App, draft: Draft, private val item: Item, private val nested: Boolean = false) : Making(app, draft, false) {
    override val key = "look"
    private var tab by mutableIntStateOf(0)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Edit", { Onward(nested, ::details) }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Preview(app, draft, item, Modifier.aspectRatio(1f))
            Tabs(listOf("Filters", "Adjust"), tab, fit = true) { tab = it }
            if (tab == 0) Looks() else for (one in Level.entries) {
                val value = item.levels[one] ?: 0f
                val shown = (value * 100).roundToInt()
                Amount(one.label, if (shown > 0) "+$shown" else if (shown < 0) "−${-shown}" else "0", value, (if (one.both) -1f else 0f)..1f) { item.levels[one] = if (one.both && it in -.04f..(.04f)) 0f else it }
            }
        }
    }

    @Composable
    private fun Looks() = Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
        for (row in Filter.entries.chunked(4)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            for (look in row) {
                val on = item.filter == look
                val frame = colors.action
                Column(Modifier.weight(1f).clip(Control).selectable(on, role = Role.RadioButton) { if (!on) { item.filter = look; item.strength = 1f } }.padding(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1.1f).then(if (on) Modifier.border(2.dp, frame, Control) else Modifier).padding(4.dp)) {
                        Spacer(Modifier.fillMaxSize().clip(RoundedCornerShape(2.dp)).drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.thumb, item, 1.1f, size.width, 0, look, 1f) } })
                    }
                    Label(look.label, Modifier.padding(top = 2.dp, bottom = 2.dp), 12.5f, if (on) colors.action else colors.text, if (on) FontWeight.Bold else FontWeight.Normal, 1, TextAlign.Center)
                }
            }
        }
        if (item.filter != Filter.NONE) Column(Modifier.padding(horizontal = 4.dp)) {
            Row { Label("Strength", Modifier.weight(1f), 15, colors.strong, FontWeight.Medium); Label("${(item.strength * 100).roundToInt()}", size = 13, color = colors.quiet, mono = true) }
            Slide("Strength", item.strength, 0f..1f) { item.strength = it }
        }
    }
}

/** The pictures of a post in their order, and what can be done with each. */
@Stable
class OrderScreen(app: App, draft: Draft) : Making(app, draft, true) {
    override val key = "order"

    private fun shift(item: Item, by: Int): Boolean {
        val from = draft.items.indexOf(item)
        if (from < 0 || from + by !in draft.items.indices) return false
        val shown = draft.item
        draft.items.add(from + by, draft.items.removeAt(from))
        draft.current = draft.items.indexOf(shown)
        return true
    }

    private fun remove(item: Item) {
        val at = draft.items.indexOf(item)
        if (at < 0 || draft.items.size < 2) return
        draft.items.removeAt(at)
        draft.current = draft.current.coerceAtMost(draft.items.lastIndex)
        draft.removed = Removed(item, at, draft.content())
    }

    /** Puts back what was removed last. */
    private fun restore(last: Removed) {
        if (draft.removed !== last) return
        draft.removed = null
        if (draft.items.size >= 20 || last.item in draft.items) return
        val to = last.at.coerceAtMost(draft.items.size)
        draft.items.add(to, last.item)
        draft.current = to
    }

    /** It stands beside the pictures until the reader changes something else. */
    @Composable
    private fun Restore() {
        val last = draft.removed ?: return
        val still by remember(last) { derivedStateOf { draft.content() == last.left } }
        LaunchedEffect(last, still) { if (!still && draft.removed === last) draft.removed = null }
        if (still) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Label(if (last.item.film) "Video removed" else "Picture removed", Modifier.weight(1f), 14, colors.soft)
            Button("Undo", kind = Kind.LINE, small = true) { restore(last) }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val item = draft.item
        val kind = if (item.film) "video" else "picture"
        Page(app, if (draft.items.size == 1) "1 $kind" else "${draft.items.size} pictures", {
            Onward(false) {
                // Removing the other items can leave a single video. Allow Undo until Next.
                if (draft.reel) app.visits.swap(app.editor(draft)) else details()
            }
        }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Preview(app, draft, item, Modifier.aspectRatio(1f), false)
                Label("Drag to change the order. The first one is the cover.", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), 13.5f, colors.quiet)
                Strip()
                Restore()
                SheetRow("Crop this $kind", Icons.Crop) { app.open(FrameScreen(app, draft, item, true)) }
                if (item.film) SheetRow("Trim this video", Icons.Cut, value = length((item.kept / 1000f).roundToInt().toDouble())) { app.open(TrimScreen(app, draft, item)) }
                else SheetRow("Filters and light", Icons.Filters, value = if (item.filter == Filter.NONE) "" else item.filter.label) { app.open(LookScreen(app, draft, item, true)) }
                if (draft.items.size > 1) SheetRow("Remove this $kind", Icons.Trash, colors.danger) { remove(item) }
            }
        }
    }

    @Composable
    private fun Strip() {
        val step = with(LocalDensity.current) { 80.dp.toPx() }
        val haptic = LocalHapticFeedback.current
        var held by remember { mutableStateOf<Item?>(null) }
        var away by remember { mutableFloatStateOf(0f) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            draft.items.forEachIndexed { index, item -> key(item.key) {
                val shown = draft.item === item
                Box(Modifier.zIndex(if (held === item) 1f else 0f).graphicsLayer { if (held === item) { translationX = away; scaleX = 1.06f; scaleY = 1.06f } }.size(72.dp)
                    .pointerInput(item) {
                        detectDragGesturesAfterLongPress({ held = item; away = 0f; draft.current = draft.items.indexOf(item); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, { held = null }, { held = null }) { change, by ->
                            change.consume()
                            away += by.x
                            if (away > step / 2) { if (shift(item, 1)) away -= step } else if (away < -step / 2) { if (shift(item, -1)) away += step }
                        }
                    }
                    .clip(Control).selectable(shown, role = Role.Tab) { draft.current = index }
                    .semantics {
                        contentDescription = "${if (item.film) "Video" else "Picture"} ${index + 1} of ${draft.items.size}"
                        customActions = listOf(CustomAccessibilityAction("Move earlier") { shift(item, -1) }, CustomAccessibilityAction("Move later") { shift(item, 1) }, CustomAccessibilityAction("Remove") { remove(item); true })
                    }) {
                    Spacer(Modifier.fillMaxSize().drawBehind { drawIntoCanvas { item.small(it.nativeCanvas, 1f, size.width) } })
                    if (item.film) Icon(Icons.Play, Color.White, Modifier.align(Alignment.BottomEnd).padding(5.dp), 14.dp)
                    if (shown) Spacer(Modifier.fillMaxSize().border(2.dp, colors.action, Control))
                    Label("${index + 1}", Modifier.padding(4.dp).background(colors.action, RoundedCornerShape(2.dp)).widthIn(min = 18.dp).padding(horizontal = 4.dp, vertical = 1.dp), 11, colors.onAction, FontWeight.Bold, 1, TextAlign.Center)
                }
            } }
            if (draft.items.size < 20) Box(Modifier.size(72.dp).clip(Control).border(1.dp, colors.rim, Control).clickable(role = Role.Button) { add(app, draft, this@OrderScreen) }, Alignment.Center) { Icon(Icons.Plus, colors.strong, label = "Add more") }
        }
    }
}

/** The part of one video that is kept, when a post has several things. */
@Stable
class TrimScreen(app: App, draft: Draft, private val item: Item) : Making(app, draft, false) {
    override val key = "trim"

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Trim", { Onward(true) { } }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Preview(app, draft, item, Modifier.aspectRatio(1f), false)
            Spacer(Modifier.height(12.dp)); Trim(item)
            Toggle("Sound", if (item.sound) "" else "The video is shared without sound", item.sound) { item.sound = it }
        }
    }
}

/** The cover, the length and the sound of a reel. */
@Stable
class ReelScreen(app: App, draft: Draft) : Making(app, draft, true) {
    override val key = "reel"
    /** The cover is being chosen, so the preview shows it instead of playing. */
    private var covering by mutableStateOf(false)

    private fun choose(app: App, item: Item) {
        val actions = app.live?.actions ?: return
        actions.scope.launch {
            val uri = app.items(Make.STORY, 1).firstOrNull() ?: return@launch
            if (actions.same()) { item.poster = Poster(uri.uri, uri.thumb); covering = true }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val item = draft.items[0]
        Page(app, "Edit reel", { Onward(false, ::details) }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Preview(app, draft, item, Modifier.background(Color(0xff231a1d)).height(300.dp), covering) {
                    if (covering) {
                        item.poster?.let { own -> Spacer(Modifier.fillMaxSize().drawBehind { drawIntoCanvas { fill(it.nativeCanvas, own.thumb, draft.ratio, size.width) } }) }
                        Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = "Play") { covering = false })
                    }
                }
                Heading("Cover")
                Covers(item) { covering = true }
                Button("Choose from phone", kind = Kind.TEXT, modifier = Modifier.padding(start = 4.dp)) { choose(app, item) }
                Heading("Trim")
                Trim(item) { covering = false }
                Toggle("Sound", if (item.sound) "" else "The reel is shared without sound", item.sound) { item.sound = it }
                SheetRow("Crop this video", Icons.Crop, value = draft.shape.label) { app.open(FrameScreen(app, draft, item, true)) }
            }
        }
    }

    @Composable
    private fun Heading(text: String) = Label(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp).semantics { heading() }, 14, colors.strong, FontWeight.Bold)

    /** Moments of the video to stand for it. A tap or a slide chooses one. */
    @Composable
    private fun Covers(item: Item, touched: () -> Unit) {
        val at = (if (item.cover >= 0) item.cover else item.from).toFloat() / item.length.coerceAtLeast(1)
        fun choose(part: Float) {
            item.poster = null
            item.cover = (part.coerceIn(0f, 1f) * item.length).roundToLong().coerceIn(item.from, (item.until - 1).coerceAtLeast(item.from))
            touched()
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp).systemGestureExclusion().adjustable("Cover", at, 0f..1f, ::choose).sliding { choose(it) }) {
            Frames(LocalContext.current, item)
            val edge = colors.action
            if (item.poster == null) Spacer(Modifier.fillMaxSize().drawBehind {
                val wide = size.width / MOMENTS
                val line = 3.dp.toPx()
                drawRect(edge, Offset((at * size.width - wide / 2).coerceIn(0f, size.width - wide) + line / 2, line / 2), Size(wide - line, size.height - line), style = Stroke(line))
            })
        }
    }
}

/** Two edges to pull, with the times they stand for. */
@Composable
private fun Trim(item: Item, touched: () -> Unit = {}) = Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
    val least = 3_000L.coerceAtMost(item.length)
    fun from(at: Long) { item.from = at.coerceIn(0, (item.until - least).coerceAtLeast(0)) }
    fun until(at: Long) { item.until = at.coerceIn((item.from + least).coerceAtMost(item.length), item.length) }
    val whole = colors.track; val part = colors.mark; val edge = colors.action; val on = colors.onAction
    // The edges lie where the phone listens for Back.
    Box(Modifier.fillMaxWidth().height(44.dp).systemGestureExclusion().pointerInput(item) {
        var left = false
        detectHorizontalDragGestures(onDragStart = { at ->
            val x = at.x / size.width * item.length
            left = abs(x - item.from) <= abs(x - item.until)
            touched()
        }, onDragEnd = { item.scrub = -1 }, onDragCancel = { item.scrub = -1 }) { change, _ ->
            change.consume()
            val at = (change.position.x / size.width * item.length).roundToLong()
            if (left) from(at) else until(at)
            item.scrub = if (left) item.from else item.until
            if (item.cover >= 0) item.cover = item.cover.coerceIn(item.from, item.until)
        }
    }.drawBehind {
        val left = size.width * item.from / item.length.coerceAtLeast(1); val right = size.width * item.until / item.length.coerceAtLeast(1); val bar = 12.dp.toPx()
        drawRect(whole)
        drawRect(part, Offset(left, 0f), Size(right - left, size.height))
        for (x in listOf(left, right - bar)) {
            drawRect(edge, Offset(x, 0f), Size(bar, size.height))
            drawRect(on, Offset(x + bar / 2 - 1.dp.toPx(), size.height * .35f), Size(2.dp.toPx(), size.height * .3f))
        }
    }) {
        // The same two edges for a reader who does not see them.
        Row(Modifier.matchParentSize()) {
            Spacer(Modifier.weight(1f).fillMaxHeight().adjustable("Start", item.from.toFloat() / item.length, 0f..1f) { from((it * item.length).roundToLong()) })
            Spacer(Modifier.weight(1f).fillMaxHeight().adjustable("End", item.until.toFloat() / item.length, 0f..1f) { until((it * item.length).roundToLong()) })
        }
    }
    fun at(time: Long) = length((time / 1000f).roundToInt().toDouble())
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) { Eyebrow(at(item.from)); Eyebrow("${at(item.kept)} chosen"); Eyebrow(at(item.until)) }
}

/** Two fingers zoom and one moves what is inside the frame. */
fun Modifier.framing(item: Item, ratio: Float, least: Float, touched: (Boolean) -> Unit) = pointerInput(item, ratio) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        touched(true)
        do {
            val event = awaitPointerEvent()
            val pan = event.calculatePan()
            item.move(ratio, pan.x / size.width, pan.y / size.height, event.calculateZoom(), least)
            event.changes.forEach { if (it.moved()) it.consume() }
        } while (event.changes.any { it.pressed })
        touched(false)
    }
}

internal fun PointerInputChange.moved() = position != previousPosition

fun DrawScope.thirds(strength: Float = .6f) {
    val line = Color.White.copy(alpha = strength)
    for (part in 1..2) {
        drawLine(line, Offset(size.width * part / 3, 0f), Offset(size.width * part / 3, size.height), 1.dp.toPx())
        drawLine(line, Offset(0f, size.height * part / 3), Offset(size.width, size.height * part / 3), 1.dp.toPx())
    }
}

/** Moments of a video side by side. They come in one after another. */
@Composable
private fun Frames(context: android.content.Context, item: Item) {
    LaunchedEffect(item) {
        if (item.moments.isEmpty()) withContext(Dispatchers.IO) {
            try { reader(context, item.uri) { film ->
                for (index in 0 until MOMENTS) { ensureActive(); shot(film, item.length * (index * 2 + 1) / (MOMENTS * 2), 200, item.length < 90_000)?.let { item.moments[index] = it } }
            } } catch (gone: CancellationException) { throw gone } catch (_: Exception) { }
        }
    }
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(2.dp)) {
        for (index in 0 until MOMENTS) {
            val picture: Bitmap = item.moments[index] ?: item.thumb
            Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)), contentScale = ContentScale.Crop)
        }
    }
}

private fun Modifier.adjustable(name: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = semantics {
    contentDescription = name
    progressBarRangeInfo = ProgressBarRangeInfo(value, range)
    setProgress { set(it.coerceIn(range)); true }
}

/** Follows a tap or a slide to the side, from 0 to 1. A finger that goes up or down belongs to the page. */
@Composable
private fun Modifier.sliding(set: (Float) -> Unit): Modifier {
    val now by rememberUpdatedState(set)
    return pointerInput(Unit) {
        fun at(x: Float) = now((x / size.width).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown()
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (drag != null) { at(drag.position.x); horizontalDrag(drag.id) { it.consume(); at(it.position.x) } }
            else currentEvent.changes.firstOrNull { it.id == down.id }?.let { if (!it.pressed && !it.isConsumed) at(it.position.x) }
        }
    }
}

/** A line to slide along. */
@Composable
fun Slide(name: String, value: Float, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, set: (Float) -> Unit) {
    val line = colors.fog; val fill = colors.action
    val whole = range.endInclusive - range.start
    Spacer(modifier.fillMaxWidth().height(44.dp).systemGestureExclusion().adjustable(name, value, range, set).sliding { set(range.start + it * whole) }.drawBehind {
        val thumb = Size(12.dp.toPx(), 18.dp.toPx()); val high = 4.dp.toPx()
        val x = (value - range.start) / whole * (size.width - thumb.width)
        val top = (size.height - high) / 2
        drawRect(line, Offset(0f, top), Size(size.width, high))
        drawRect(fill, Offset(0f, top), Size(x, high))
        drawRoundRect(fill, Offset(x, (size.height - thumb.height) / 2), thumb, androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    })
}
