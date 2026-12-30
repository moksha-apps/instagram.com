package applet

import android.content.ActivityNotFoundException
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** Only files explicitly chosen in Android's picker enter this gallery. */
@Stable
internal class PostPicker : Screen {
    override val key = "post picker"
    override val bare = true
    override val rises = true
    private val gallery = mutableStateListOf<Item>()
    private val selected = mutableStateListOf<Item>()
    private var busy by mutableStateOf(false)
    private var started = false

    private fun pick(app: App, live: Live) {
        if (busy || selected.size >= LIMIT || app.visits.top !== this || app.live !== live) return
        val owner = live.account.verifiedScope ?: return
        val room = LIMIT - selected.size
        busy = true
        live.actions.scope.launch {
            try {
                val uris = app.picker.pick(Make.POST, room)
                if (uris.isEmpty() || !live.actions.same() || app.visits.top !== this@PostPicker) return@launch
                val known = gallery.associateBy { it.uri }
                val read = uris.distinct().chunked(4).flatMap { group ->
                    if (app.visits.top !== this@PostPicker) return@launch
                    coroutineScope {
                        group.map { uri ->
                            async(Dispatchers.IO) {
                                val problem = app.trouble(uri)
                                val item = if (problem == null) known[uri] ?: readItem(app.context, uri) else null
                                item to problem
                            }
                        }.awaitAll()
                    }
                }
                val additions = read.mapNotNull { it.first }.filterNot { it in selected }
                val failures = read.filter { it.first == null }.map {
                    it.second ?: "The phone couldn’t open this file. Choose a JPG, PNG or MP4."
                }
                if (!live.actions.same() || app.live !== live || live.account.verifiedScope != owner ||
                    app.visits.top !== this@PostPicker) return@launch
                selected.addAll(additions)
                // Make room for new choices by dropping only older, unchecked thumbnails.
                gallery.addAll(additions.filterNot { it in gallery })
                while (gallery.size > LIMIT) gallery.removeAt(gallery.indexOfFirst { it !in selected })
                if (failures.isNotEmpty()) {
                    val title = if (failures.size == 1) "This file can’t be posted" else "${failures.size} files can’t be posted"
                    app.ask(title, failures.first(), "Choose another", no = "", danger = false) {
                        if (live.account.verifiedScope == owner) pick(app, live)
                    }
                } else if (additions.isEmpty()) app.tell("Already selected")
            } catch (_: ActivityNotFoundException) {
                app.warn("The phone couldn’t open the photo picker.")
            } catch (_: SecurityException) {
                app.warn("The phone didn’t allow access. Choose the files again.")
            } finally {
                busy = false
            }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val front = LocalFront.current
        LaunchedEffect(front, live) {
            if (front && !started && app.visits.top === this@PostPicker) {
                started = true
                pick(app, live)
            }
        }
        Page(app, "New post", close = true, end = {
            Button("Next", Modifier.padding(end = 6.dp), enabled = selected.isNotEmpty() && !busy, small = true) {
                if (selected.isNotEmpty() && !busy && app.visits.top === this@PostPicker) {
                    val draft = Draft(Make.POST, selected.toList())
                    app.visits.swap(if (selected.size > 1) OrderScreen(app, draft) else FrameScreen(app, draft))
                }
            }
        }) {
            if (gallery.isEmpty()) {
                if (busy) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Ring() }
                else Blank("Choose up to 20 photos or videos", "Only the files you choose appear here. Use JPG, PNG or MP4 up to 100 MB each.",
                    Modifier.weight(1f).verticalScroll(rememberScrollState()), "Choose files") { pick(app, live) }
                return@Page
            }
            val preview = selected.lastOrNull()
            Crossfade(preview, Modifier.fillMaxWidth().weight(1f).background(colors.fog), Motion.pick(), label = "Selected media") { item ->
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    if (item == null) Note("Tap a picture or video below to include it. Choose up to 20.")
                    else {
                        Sharp(app, item)
                        Image((item.still ?: item.thumb).asImageBitmap(), if (item.film) "Video preview" else "Picture preview",
                            Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().line().heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("${selected.size} of $LIMIT", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.strong)
                if (busy) Ring() else Button("Add more", kind = Kind.TEXT, glyph = Icons.Plus, enabled = selected.size < LIMIT) { pick(app, live) }
            }
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(gallery, { it.key }) { item ->
                    val order = selected.indexOf(item) + 1
                    val duration = if (item.film) length(item.length / 1000.0) else ""
                    Box(moving(Modifier.fillMaxWidth().aspectRatio(1f)).toggleable(order > 0, enabled = !busy, role = Role.Checkbox) { on ->
                        if (!busy && app.visits.top === this@PostPicker) {
                            if (on && item !in selected && selected.size < LIMIT) selected.add(item)
                            if (!on) selected.remove(item)
                        }
                    }.semantics {
                        contentDescription = if (item.film) "Video, $duration" else "Picture"
                        if (order > 0) stateDescription = "Selected, number $order"
                    }) {
                        Image(item.thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        val plate = Color.Black.copy(alpha = .65f)
                        val fill = if (order == 0) plate else colors.action
                        Box(Modifier.align(Alignment.TopEnd).padding(5.dp).sizeIn(minWidth = 24.dp, minHeight = 24.dp)
                            .background(fill, Control).border(2.dp, Color.White, Control), Alignment.Center) {
                            if (order > 0) Label(order.toString(), Modifier.padding(horizontal = 4.dp), 12, colors.onAction, FontWeight.Bold)
                        }
                        if (item.film) Label(duration, Modifier.align(Alignment.BottomStart).padding(4.dp).background(plate, Control)
                            .padding(horizontal = 4.dp), 12, Color.White)
                    }
                }
            }
        }
    }

    private companion object { const val LIMIT = 20 }
}
