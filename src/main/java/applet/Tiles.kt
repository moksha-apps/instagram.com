package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

enum class Shelfful(val word: String, val label: String, val hint: String) {
    STICKER("sticker", "Stickers", "Search stickers"), GIF("gif", "GIFs", "Search GIFs"), SONG("song", "Songs", "Search songs")
}

/** One sticker, GIF or song to send, and where Instagram showed it. */
@Immutable
class Tile(val kind: Shelfful, val query: String, val row: Entry) {
    val id = row.key
    val file: String = row.data.optString("file")
    val url: String = row.data.optString("u")
    val alt: String = row.data.optString("alt")
    val ratio = row.data.optInt("w").toFloat().let { w -> row.data.optInt("h").let { h -> if (w > 0 && h > 0) (w / h).coerceIn(.4f, 2.5f) else 1f } }
    val song = if (kind == Shelfful.SONG) Song(row.data) else null
}

/** Instagram's stickers, GIFs and songs for one chat. [open] runs something with the website ready for that chat. */
@Composable
fun TileSheet(app: App, live: Live, chat: String, first: Shelfful, open: suspend (suspend () -> Boolean) -> Boolean?, send: (Tile) -> Unit) {
    var kind by remember { mutableStateOf(first) }
    val words = remember { TextFieldState() }
    var asked by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { app.speaker.stop() } }
    LaunchedEffect(kind, tries) {
        snapshotFlow { words.text.trim().toString().take(100) }.collectLatest { text ->
            failed = false
            if (text != asked) delay(400)
            asked = text
            val key = "tiles:${kind.word}:$text"
            val list = live.feeds.follow(key)
            if (list.known) return@collectLatest
            var found = false
            repeat(2) { if (!found) found = open { live.actions.view("deskTiles", "more $key", JSONObject().put("chat", chat).put("kind", kind.word).put("query", text), DESK) } == true }
            if (found) withTimeoutOrNull(2_000) { while (!list.known) delay(30) }
            failed = !list.known
        }
    }
    val kinds = listOf(Shelfful.GIF, Shelfful.STICKER, Shelfful.SONG)
    Segmented(kinds.map { it.label }, kinds.indexOf(kind), Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp)) { at -> if (kinds[at] != kind) { app.speaker.stop(); words.clearText(); asked = ""; kind = kinds[at] } }
    SearchField(words, kind.hint, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
    val list = live.feeds.follow("tiles:${kind.word}:$asked")
    val tiles = remember(list.rows, kind, asked) { list.rows.map { Tile(kind, asked, it) } }
    Box(Modifier.fillMaxWidth().height(380.dp)) {
        when {
            failed -> Blank("These didn’t load", "Instagram didn’t answer.", action = AGAIN) { tries++ }
            !list.known -> Ring(Modifier.align(Alignment.Center))
            tiles.isEmpty() -> Blank("Nothing found", "Try other words.")
            kind == Shelfful.SONG -> LazyColumn(Modifier.fillMaxSize()) {
                items(tiles, { it.id }) { tile -> SongRow(app.speaker, "tile ${tile.id}", tile.song!!, Modifier.fillMaxWidth().clickable(onClickLabel = "Send", role = Role.Button) { send(tile) }.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) }
            }
            else -> key(kind, asked) { LazyVerticalGrid(GridCells.Fixed(if (kind == Shelfful.GIF) 2 else 4), Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tiles, { it.id }) { tile ->
                    val label = tile.alt.ifEmpty { if (kind == Shelfful.GIF) "GIF" else "Sticker" }
                    val touch = Modifier.aspectRatio(if (kind == Shelfful.GIF) 1.5f else 1f).clip(Control).clickable(onClickLabel = "Send", role = Role.Button) { send(tile) }
                    if (kind == Shelfful.GIF) Flicker(tile.url, 240, touch, label)
                    else Picture(tile.url, 224, touch.padding(8.dp), label = label, back = Color.Transparent, fit = true)
                }
            } }
        }
    }
}
