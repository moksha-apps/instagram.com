package applet

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.*

/** Android's own photo picker. It hands over only what the reader chose, so the applet needs no permission. */
class Picker(activity: ComponentActivity) {
    private var wait: CompletableDeferred<List<Uri>>? = null
    private val many = activity.registerForActivityResult(PickMultipleVisualMedia(20)) { wait?.complete(it) }
    private val one = activity.registerForActivityResult(PickVisualMedia()) { wait?.complete(listOfNotNull(it)) }

    suspend fun pick(make: Make, most: Int): List<Uri> {
        wait?.cancel()
        val next = CompletableDeferred<List<Uri>>().also { wait = it }
        val type = when (make) { Make.POST -> PickVisualMedia.ImageAndVideo; Make.REEL -> PickVisualMedia.VideoOnly; Make.STORY -> PickVisualMedia.ImageOnly }
        if (make == Make.POST && most > 1) many.launch(PickVisualMediaRequest(type, most, isOrderedSelection = true)) else one.launch(PickVisualMediaRequest(type))
        return next.await().take(most)
    }

    private var answer: CompletableDeferred<Boolean>? = null
    private val permit = activity.registerForActivityResult(RequestPermission()) { answer?.complete(it) }

    /** Asks the reader for a permission of the phone, which answers by itself when it was given before. */
    suspend fun allow(permission: String): Boolean {
        answer?.cancel()
        val next = CompletableDeferred<Boolean>().also { answer = it }
        permit.launch(permission)
        return next.await()
    }

    suspend fun photo(): Uri? = pick(Make.STORY, 1).firstOrNull()
}

/** What to make, then at once the phone's photos. */
@Composable
fun CreateSheet(app: App) {
    SheetTitle("Create")
    val live = app.live
    if (live != null && app.outbox.current == null) {
        Choice("Drafts", "Resume a saved or interrupted edit", Icons.Edit) { app.show { DraftList(app, live) } }
    }
    for (make in Make.entries) Choice(make.label, make.note, make.glyph) { app.make(make) }
    Choice("Live on Instagram", "Check broadcast availability on Instagram", Icons.Globe) { app.reveal(Site.home, "Create on Instagram") }
    Choice("Note", "A few words over your picture in messages", Icons.Smile) { app.hide(); app.note() }
}

@Composable
private fun Choice(title: String, note: String, glyph: Glyph, action: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(colors.field, CircleShape), Alignment.Center) { Icon(glyph, colors.strong) }
        Column(Modifier.padding(start = 16.dp)) {
            Label(title, size = 16, color = colors.strong, weight = FontWeight.Medium)
            Label(note, size = 14, color = colors.quiet, height = 19f)
        }
    }

/** Reads the chosen files, a few at a time, and says which kinds work when one does not open. */
suspend fun App.items(make: Make, most: Int): List<Item> {
    val uris = picker.pick(make, most)
    val problem = withContext(Dispatchers.IO) {
        uris.firstNotNullOfOrNull { uri ->
            try {
                val resolver = context.contentResolver
                val bytes = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                fileProblem(resolver.getType(uri), bytes)
            } catch (_: java.io.IOException) { "This file couldn’t be opened." }
              catch (_: SecurityException) { "Choose the file again to give access." }
        }
    }
    if (problem != null) { tell(problem); return emptyList() }
    val read = uris.chunked(4).flatMap { part -> coroutineScope { part.map { async { readItem(context, it) } }.awaitAll() } }
    val lost = read.count { it == null }
    if (lost > 0) tell(if (lost == 1 && read.size == 1) "This file can’t be opened. Use a JPEG or PNG photo, or an MP4 video." else "$lost of ${read.size} files can’t be opened")
    return if (lost == 0) read.filterNotNull() else emptyList()
}

fun App.make(make: Make) {
    hide()
    outbox.current?.let { last ->
        if (last.busy) return tell("Your last ${last.draft.name} is still being shared")
        if (last.asked) return ask("Discard the ${last.draft.name} that isn’t shared?", "Its pictures and what you wrote will be lost.", "Discard") { outbox.discard(); make(make) }
    }
    val actions = live?.actions ?: return
    actions.scope.launch {
        val items = items(make, 20)
        if (items.isNotEmpty() && actions.same()) open(EditScreen(this@make, Draft(make, items)))
    }
}

private enum class Tool(val label: String, val glyph: Glyph) {
    FRAME("Frame", Icons.Crop), LOOK("Filters", Icons.Filters), LEVELS("Adjust", Icons.Settings), TRIM("Trim", Icons.Cut), COVER("Cover", Icons.Photo), SOUND("Sound", Icons.SoundOn),
    TEXT("Text", Icons.Edit), DRAW("Draw", Icons.Edit)
}

/** Everything that changes the pictures themselves. */
@Stable
class EditScreen(private val app: App, val draft: Draft) : Screen {
    override val key = "edit"
    override val place = null
    override val bare = true
    override val rises = true
    private var tool by mutableStateOf(Tool.FRAME)
    private var level by mutableStateOf(Level.LIGHT)

    private var saving by mutableStateOf(false)

    override fun back(): Boolean {
        val live = app.live ?: return true
        if (saving) return true
        app.show {
            SheetTitle("Keep this ${draft.name}?")
            Label("A copy of the media and edits stays on this phone for this account until you share it, delete the draft or remove the account.",
                Modifier.padding(horizontal = 16.dp), 15, colors.quiet)
            SheetRow("Save draft", Icons.Bookmark) {
                app.hide()
                saving = true
                live.actions.scope.launch {
                    try {
                        val result = live.drafts.save(draft, submitting = false)
                        if (app.visits.top !== this@EditScreen) return@launch
                        if (result == null) app.tell("Couldn’t save the draft. Check storage and file access.")
                        else {
                            app.visits.pop()
                            app.tell("Draft saved")
                        }
                    } finally { saving = false }
                }
            }
            SheetRow("Discard changes", Icons.Trash, colors.danger) {
                app.ask("Discard changes?", "Unsaved edits will be lost.", "Discard") { app.visits.pop() }
            }
            SheetRow("Keep editing", Icons.Edit) { app.hide() }
        }
        return true
    }

    private val tools get() = when {
        draft.item.film -> listOfNotNull(Tool.FRAME, Tool.TRIM, Tool.COVER.takeIf { draft.reel }, Tool.SOUND)
        draft.make == Make.STORY -> listOf(Tool.FRAME, Tool.LOOK, Tool.LEVELS, Tool.TEXT, Tool.DRAW)
        else -> listOf(Tool.FRAME, Tool.LOOK, Tool.LEVELS)
    }

    private fun next() {
        val problem = draft.problem
        when {
            problem != null -> app.tell(problem)
            draft.make == Make.STORY -> app.show { StorySheet(app, draft) }
            else -> app.open(DetailsScreen(app, draft))
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val item = draft.item
        if (saving) {
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Ring()
                Label("Saving draft…", Modifier.padding(16.dp), 16, colors.strong)
            }
            return
        }
        if (tool !in tools) tool = Tool.FRAME
        LaunchedEffect(item) {
            if (item.film) return@LaunchedEffect
            try {
                item.still = withContext(Dispatchers.IO) { try { photo(app.context.contentResolver, item.uri, 1_440).first } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
                awaitCancellation()
            } finally { item.still = null }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopBar(app, if (draft.make == Make.STORY) "Your story" else if (draft.reel) "New reel" else "New post") { Pill("Next", Modifier.padding(end = 8.dp)) { next() } }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
                val ratio = draft.ratio
                val wide = minOf(maxWidth, maxHeight * ratio)
                Box(Modifier.size(wide, wide / ratio).clip(RoundedCornerShape(if (draft.make == Make.STORY) 12.dp else 4.dp))) {
                    key(item.key) { if (item.film) Scene(app, item, ratio, tool == Tool.COVER) else Photo(item, ratio) }
                }
            }
            if (draft.make == Make.POST) Strip(app)
            Box(Modifier.fillMaxWidth().height(132.dp), Alignment.Center) { key(item.key) { when (tool) {
                Tool.TEXT, Tool.DRAW -> ArtControls(app, item.art, tool == Tool.DRAW)
                Tool.FRAME -> Frame(item)
                Tool.LOOK -> Looks(item)
                Tool.LEVELS -> Levels(item)
                Tool.TRIM -> Trim(item)
                Tool.COVER -> Cover(item)
                Tool.SOUND -> Toggle("Keep the sound", if (item.sound) "" else "The video is shared without sound", item.sound) { item.sound = it }
            } } }
            Row(Modifier.fillMaxWidth().height(60.dp), Arrangement.SpaceEvenly) {
                for (one in tools) Column(Modifier.weight(1f).fillMaxHeight().selectable(tool == one, role = Role.Tab) { tool = one }, Arrangement.Center, Alignment.CenterHorizontally) {
                    val tint = if (tool == one) colors.action else colors.quiet
                    if (one == Tool.TEXT) Label("Aa", size = 19, color = tint, weight = FontWeight.Bold)
                    else Icon(if (one == Tool.SOUND && !item.sound) Icons.SoundOff else one.glyph, tint, size = 22.dp)
                    Label(one.label, Modifier.padding(top = 3.dp), 12, tint, FontWeight.Medium, 1)
                }
            }
        }
    }

    @Composable
    private fun Photo(item: Item, ratio: Float) {
        var touched by remember { mutableStateOf(false) }
        val least = if (draft.make == Make.STORY) .4f else 1f
        val drawing = tool == Tool.DRAW
        val gestures = if (drawing) Modifier.sketch(item.art) else Modifier.framing(item, ratio, least) { touched = it }
        Spacer(Modifier.fillMaxSize().then(gestures).semantics {
            contentDescription = if (draft.make == Make.STORY && item.art.words.isNotEmpty()) "Story preview. " + item.art.words else "Preview"
        }.drawBehind {
            drawIntoCanvas { paint(it.nativeCanvas, item.still ?: item.thumb, item, ratio, size.width, draft.back) }
            if (touched && !drawing) thirds()
        })
        if (draft.make == Make.STORY) Spacer(Modifier.fillMaxSize().drawBehind {
            drawIntoCanvas { item.art.draw(it.nativeCanvas, size.width, size.height) }
        })
    }

    /** The shape of the whole post, and which way up this one is. */
    @Composable
    private fun Frame(item: Item) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (draft.make == Make.STORY) {
            for ((name, value) in BACKS) Box(Modifier.size(48.dp).clip(CircleShape).selectable(draft.back == value, role = Role.RadioButton) { draft.back = value }.semantics { contentDescription = "$name behind the photo" }, Alignment.Center) {
                Box(Modifier.size(34.dp).background(Color(value), CircleShape).border(if (draft.back == value) 3.dp else 1.dp, if (draft.back == value) colors.action else colors.divider, CircleShape))
            }
        } else for (shape in draft.shapes) Chip(shape.label, draft.shape == shape) { draft.shape = shape; draft.items.forEach { it.move(draft.ratio, 0f, 0f, 1f, 1f) } }
        Tap(Icons.Turn, "Rotate") { item.turn(); item.move(draft.ratio, 0f, 0f, 1f, if (draft.make == Make.STORY) .4f else 1f) }
    }

    @Composable
    private fun Looks(item: Item) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            for (look in Filter.entries) Column(Modifier.width(60.dp).selectable(item.filter == look, role = Role.RadioButton) { if (item.filter != look) { item.filter = look; item.strength = 1f } }, horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).drawBehind {
                    drawIntoCanvas { canvas -> paint(canvas.nativeCanvas, item.thumb, item, 1f, size.width, 0, look, 1f) }
                }.then(if (item.filter == look) Modifier.border(2.dp, colors.action, RoundedCornerShape(8.dp)) else Modifier))
                Label(look.label, Modifier.padding(top = 2.dp), 11, if (item.filter == look) colors.action else colors.quiet, FontWeight.Medium, 1)
            }
        }
        if (item.filter != Filter.NONE) Slide("Strength", item.strength, 0f..1f, Modifier.padding(horizontal = 24.dp)) { item.strength = it }
    }

    @Composable
    private fun Levels(item: Item) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            for (one in Level.entries) Chip(one.label + (item.levels[one]?.takeIf { it != 0f }?.let { " ${(it * 100).roundToInt()}" } ?: ""), level == one) { level = one }
        }
        Slide(level.label, item.levels[level] ?: 0f, (if (level.both) -1f else 0f)..1f, Modifier.padding(horizontal = 24.dp)) { item.levels[level] = if (level.both && it in -.04f..(.04f)) 0f else it }
    }

    @Composable
    private fun Trim(item: Item) = Column(Modifier.padding(horizontal = 24.dp)) {
        val context = LocalContext.current
        val least = 3_000L.coerceAtMost(item.length)
        val from = item.from.toFloat() / item.length
        val until = item.until.toFloat() / item.length
        var held by remember { mutableIntStateOf(0) }
        Label("${length((item.kept / 1000f).roundToInt().toDouble())} of ${length((item.length / 1000f).roundToInt().toDouble())}", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp), 13, colors.quiet)
        // The edges lie where the phone listens for Back.
        Box(Modifier.fillMaxWidth().height(56.dp).systemGestureExclusion().pointerInput(item) {
            detectHorizontalDragGestures(onDragStart = { at ->
                val x = at.x / size.width
                held = if (kotlin.math.abs(x - item.from.toFloat() / item.length) <= kotlin.math.abs(x - item.until.toFloat() / item.length)) -1 else 1
            }, onDragEnd = { held = 0; item.scrub = -1 }, onDragCancel = { held = 0; item.scrub = -1 }) { change, _ ->
                change.consume()
                val at = (change.position.x / size.width * item.length).roundToLong()
                if (held < 0) item.from = at.coerceIn(0, (item.until - least).coerceAtLeast(0)) else item.until = at.coerceIn((item.from + least).coerceAtMost(item.length), item.length)
                item.scrub = if (held < 0) item.from else item.until
                if (item.cover >= 0) item.cover = item.cover.coerceIn(item.from, item.until)
            }
        }) {
            Frames(context, item)
            val edge = colors.action
            Spacer(Modifier.fillMaxSize().drawBehind {
                val left = from * size.width; val right = until * size.width; val bar = 10.dp.toPx()
                drawRect(Color.Black.copy(alpha = .55f), size = androidx.compose.ui.geometry.Size(left, size.height))
                drawRect(Color.Black.copy(alpha = .55f), androidx.compose.ui.geometry.Offset(right, 0f), androidx.compose.ui.geometry.Size(size.width - right, size.height))
                drawRect(edge, androidx.compose.ui.geometry.Offset(left, 0f), androidx.compose.ui.geometry.Size(right - left, size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                for (x in listOf(left, right - bar)) {
                    drawRect(edge, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Size(bar, size.height))
                    drawRect(Color.White, androidx.compose.ui.geometry.Offset(x + bar / 2 - 1.dp.toPx(), size.height * .35f), androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height * .3f))
                }
            })
            // The same two edges for a reader who does not see them.
            Row(Modifier.matchParentSize()) {
                Spacer(Modifier.weight(1f).fillMaxHeight().adjustable("Start", from, 0f..1f) { item.from = (it * item.length).roundToLong().coerceIn(0, (item.until - least).coerceAtLeast(0)) })
                Spacer(Modifier.weight(1f).fillMaxHeight().adjustable("End", until, 0f..1f) { item.until = (it * item.length).roundToLong().coerceIn((item.from + least).coerceAtMost(item.length), item.length) })
            }
        }
    }

    @Composable
    private fun Cover(item: Item) = Column(Modifier.padding(horizontal = 24.dp)) {
        val at = (if (item.cover >= 0) item.cover else item.from).toFloat() / item.length
        fun choose(part: Float) { item.cover = (part.coerceIn(0f, 1f) * item.length).roundToLong().coerceIn(item.from, (item.until - 1).coerceAtLeast(item.from)) }
        Label("Slide to the picture that stands for the reel", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp), 13, colors.quiet)
        Box(Modifier.fillMaxWidth().height(56.dp).systemGestureExclusion().adjustable("Cover", at, 0f..1f, ::choose).pointerInput(item) {
            awaitEachGesture {
                val down = awaitFirstDown()
                choose(down.position.x / size.width)
                horizontalDrag(down.id) { it.consume(); choose(it.position.x / size.width) }
            }
        }) {
            Frames(LocalContext.current, item)
            val edge = colors.action
            Spacer(Modifier.fillMaxSize().drawBehind {
                drawRect(Color.Black.copy(alpha = .35f))
                val wide = 34.dp.toPx()
                drawRoundRect(edge, androidx.compose.ui.geometry.Offset((at * size.width - wide / 2).coerceIn(0f, size.width - wide), 0f), androidx.compose.ui.geometry.Size(wide, size.height),
                    androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
            })
        }
    }

    /** The post's pictures in their order. Hold one to move it. */
    @Composable
    private fun Strip(app: App) {
        val step = with(LocalDensity.current) { 64.dp.toPx() }
        var held by remember { mutableStateOf<Item?>(null) }
        var away by remember { mutableFloatStateOf(0f) }
        fun shift(item: Item, by: Int): Boolean {
            val from = draft.items.indexOf(item)
            if (from + by !in draft.items.indices) return false
            val shown = draft.item
            draft.items.add(from + by, draft.items.removeAt(from))
            draft.current = draft.items.indexOf(shown)
            return true
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            draft.items.forEachIndexed { index, item -> key(item.key) {
                val shown = draft.item === item
                Box(Modifier.zIndex(if (held === item) 1f else 0f).graphicsLayer { if (held === item) { translationX = away; scaleX = 1.08f; scaleY = 1.08f } }.size(56.dp)
                    .pointerInput(item) {
                        detectDragGesturesAfterLongPress({ held = item; away = 0f; draft.current = draft.items.indexOf(item) }, { held = null }, { held = null }) { change, by ->
                            change.consume()
                            away += by.x
                            if (away > step / 2) { if (shift(item, 1)) away -= step } else if (away < -step / 2) { if (shift(item, -1)) away += step }
                        }
                    }
                    .clip(RoundedCornerShape(8.dp)).selectable(shown, role = Role.Tab) { draft.current = index }
                    .semantics {
                        contentDescription = "${if (item.film) "Video" else "Photo"} ${index + 1} of ${draft.items.size}"
                        customActions = listOf(CustomAccessibilityAction("Move earlier") { shift(item, -1) }, CustomAccessibilityAction("Move later") { shift(item, 1) }, CustomAccessibilityAction("Remove") { remove(app, item); true })
                    }) {
                    Spacer(Modifier.fillMaxSize().drawBehind { drawIntoCanvas { paint(it.nativeCanvas, item.thumb, item, 1f, size.width, 0) } })
                    if (item.film) Icon(Icons.Play, Color.White, Modifier.align(Alignment.BottomStart).padding(4.dp), 14.dp)
                    if (shown) Spacer(Modifier.fillMaxSize().border(3.dp, colors.action, RoundedCornerShape(8.dp)))
                }
            } }
            if (draft.items.size < 20) Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(colors.field).clickable(role = Role.Button) { add(app) }, Alignment.Center) { Icon(Icons.Plus, colors.strong, label = "Add more") }
            if (draft.items.size > 1) Tap(Icons.Trash, "Remove this one", tint = colors.quiet, size = 22.dp) { remove(app, draft.item) }
        }
    }

    private fun add(app: App) {
        val actions = app.live?.actions ?: return
        actions.scope.launch {
            val added = app.items(Make.POST, 20 - draft.items.size)
            if (actions.same() && app.visits.top === this@EditScreen && draft.items.size + added.size <= 20)
                draft.items.addAll(added)
        }
    }

    private fun remove(app: App, item: Item) {
        val at = draft.items.indexOf(item)
        if (at < 0 || draft.items.size < 2) return
        draft.items.removeAt(at)
        draft.current = draft.current.coerceAtMost(draft.items.lastIndex)
        app.tell("Removed", "Undo") { if (draft.items.size < 20 && item !in draft.items) { val to = at.coerceAtMost(draft.items.size); draft.items.add(to, item); draft.current = to } }
    }

    private companion object {
        val BACKS = listOf("Black" to 0xFF000000.toInt(), "White" to 0xFFFFFFFF.toInt(), "Sand" to 0xFFEBDCC0.toInt(), "Orange" to 0xFFE07A3F.toInt(), "Maroon" to 0xFF7B2D32.toInt(), "Green" to 0xFF3F6B52.toInt(), "Blue" to 0xFF2F5D8C.toInt())
    }
}

/** The last step of a story. */
@Composable
private fun StorySheet(app: App, draft: Draft) {
    val live = app.live ?: return
    SheetTitle("Share to your story")
    Label("People can see it for a day. A recovery copy stays on this phone until Instagram confirms your upload.", Modifier.padding(horizontal = 16.dp), 15, colors.quiet)
    Toggle("Label as made with AI", "", draft.ai) { draft.ai = it }
    Pill("Share", Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), height = 48.dp, wide = true) {
        if (!app.fronted || app.outbox.current != null || (app.visits.top as? EditScreen)?.draft !== draft) return@Pill
        app.hide()
        app.outbox.begin(live, draft).share()
        app.visits.pop()
    }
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
            event.changes.forEach { if (it.positionChanged()) it.consume() }
        } while (event.changes.any { it.pressed })
        touched(false)
    }
}

private fun androidx.compose.ui.input.pointer.PointerInputChange.positionChanged() = position != previousPosition

fun androidx.compose.ui.graphics.drawscope.DrawScope.thirds() {
    val line = Color.White.copy(alpha = .6f)
    for (part in 1..2) {
        drawLine(line, androidx.compose.ui.geometry.Offset(size.width * part / 3, 0f), androidx.compose.ui.geometry.Offset(size.width * part / 3, size.height), 1.dp.toPx())
        drawLine(line, androidx.compose.ui.geometry.Offset(0f, size.height * part / 3), androidx.compose.ui.geometry.Offset(size.width, size.height * part / 3), 1.dp.toPx())
    }
}

/** Eight moments of a video side by side. They come in one after another. */
@Composable
private fun Frames(context: android.content.Context, item: Item) {
    LaunchedEffect(item) {
        if (item.moments.isEmpty()) withContext(Dispatchers.IO) {
            try { reader(context, item.uri) { film ->
                for (index in 0 until 8) { ensureActive(); shot(film, item.length * (index * 2 + 1) / 16, 200, item.length < 90_000)?.let { item.moments[index] = it } }
            } } catch (gone: CancellationException) { throw gone } catch (_: Exception) { }
        }
    }
    Row(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(colors.field)) {
        for (index in 0 until 8) Box(Modifier.weight(1f).fillMaxHeight()) {
            val picture: Bitmap = item.moments[index] ?: item.thumb
            Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
fun Chip(text: String, on: Boolean, action: () -> Unit) =
    Box(Modifier.heightIn(min = 48.dp).selectable(on, remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.RadioButton, onClick = action), Alignment.Center) {
        Box(Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(12.dp)).background(if (on) colors.action else colors.field).padding(horizontal = 14.dp, vertical = 6.dp), Alignment.Center) {
            Label(text, size = 14, color = if (on) colors.onAction else colors.strong, weight = FontWeight.Medium, lines = 1)
        }
    }

/** Something that is on or off. */
@Composable
fun Toggle(label: String, detail: String, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().semantics(true) { }.clickable(enabled = enabled, role = Role.Switch) { change(!on) }.semantics { toggleableState = androidx.compose.ui.state.ToggleableState(on) }
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Label(label, size = 16, color = if (enabled) colors.text else colors.quiet)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet, height = 18f)
        }
        val part by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "toggle")
        val off = colors.divider; val fill = colors.action; val dot = colors.onAction
        Spacer(Modifier.size(46.dp, 28.dp).drawBehind {
            val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
            drawRoundRect(androidx.compose.ui.graphics.lerp(off, fill, part), cornerRadius = round)
            drawCircle(dot, size.height / 2 - 3.dp.toPx(), androidx.compose.ui.geometry.Offset(size.height / 2 + part * (size.width - size.height), size.height / 2))
        })
    }

private fun Modifier.adjustable(name: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = semantics {
    contentDescription = name
    progressBarRangeInfo = ProgressBarRangeInfo(value, range)
    setProgress { set(it.coerceIn(range)); true }
}

/** A line to slide along. A range on both sides of nothing fills from its middle. */
@Composable
fun Slide(name: String, value: Float, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, set: (Float) -> Unit) {
    val now by rememberUpdatedState(set)
    val line = colors.divider; val fill = colors.action
    Spacer(modifier.fillMaxWidth().height(48.dp).systemGestureExclusion().adjustable(name, value, range, set).pointerInput(range) {
        fun at(x: Float) = range.start + (x / size.width).coerceIn(0f, 1f) * (range.endInclusive - range.start)
        awaitEachGesture {
            val down = awaitFirstDown()
            now(at(down.position.x))
            horizontalDrag(down.id) { it.consume(); now(at(it.position.x)) }
        }
    }.drawBehind {
        fun x(of: Float) = (of - range.start) / (range.endInclusive - range.start) * size.width
        val middle = size.height / 2
        drawLine(line, androidx.compose.ui.geometry.Offset(0f, middle), androidx.compose.ui.geometry.Offset(size.width, middle), 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(fill, androidx.compose.ui.geometry.Offset(x(0f.coerceIn(range)), middle), androidx.compose.ui.geometry.Offset(x(value), middle), 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(fill, 10.dp.toPx(), androidx.compose.ui.geometry.Offset(x(value), middle))
    })
}
