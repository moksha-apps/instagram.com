package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val LONGEST = 80

/** A few words over the reader's face in the Inbox of others, for a day. */
@Stable
class NoteScreen : Screen {
    override val key = "note"
    override val place = Site.inbox
    override val bare = true
    override val rises = true
    private val words = TextFieldState()
    private var close by mutableStateOf(false)
    private var busy by mutableStateOf(false)

    private fun share(app: App, live: Live) {
        busy = true
        live.actions.scope.launch {
            val result = live.actions.write("saveNote", "note ${live.account.self?.id}", JSONObject().put("text", words.text.trim().toString()).put("close", close), place)
            busy = false
            if (result != Outcome.FAILED && app.visits.top === this@NoteScreen) app.back()
            app.tell(when (result) { Outcome.DONE -> "Note shared"; Outcome.FAILED -> "Couldn’t share the note"; else -> "Not confirmed by Instagram" })
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = remember { FocusRequester() }
        val size by remember { derivedStateOf { words.text.trim().length } }
        val old = live.feeds.live("notes").rows.any { it.data.optBoolean("mine") }
        LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding().navigationBarsPadding().imePadding()) {
            TopBar(app, "New note") { if (busy) Ring(Modifier.padding(end = 16.dp)) else Pill("Share", Modifier.padding(end = 8.dp), enabled = size in 1..LONGEST) { share(app, live) } }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.widthIn(min = 160.dp, max = 280.dp).clip(RoundedCornerShape(20.dp)).background(colors.field).padding(horizontal = 18.dp, vertical = 14.dp), Alignment.Center) {
                    Typing(words, "Share a thought", lines = 4, focus = focus, enabled = !busy, size = 18)
                }
                Avatar(live.account.self?.avatar.orEmpty(), 112.dp, Modifier.padding(top = 0.dp).offset(y = (-6).dp))
                Label("${LONGEST - size}", size = 13, color = if (size > LONGEST) colors.danger else colors.quiet)
                Label(if (old) "It stays for a day and takes the place of the note you have." else "It stays for a day.", Modifier.padding(top = 8.dp), 14, colors.quiet, align = TextAlign.Center)
            }
            for ((label, on) in listOf("Followers you follow back" to false, "Close friends" to true)) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(close == on, !busy, Role.RadioButton) { close = on }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (on) Icons.Star else Icons.People, colors.strong)
                Label(label, Modifier.weight(1f).padding(start = 16.dp), 16, colors.text)
                Box(Modifier.size(20.dp).then(if (close == on) Modifier.background(colors.action, CircleShape) else Modifier.border(2.dp, colors.quiet, CircleShape)), Alignment.Center) { if (close == on) Icon(Icons.Check, colors.onAction, size = 14.dp) }
            }
        }
    }
}

/** What a note says, with the next step for it. */
@Composable
fun NoteSheet(app: App, live: Live, row: Entry) {
    val who = row.person ?: return
    val mine = row.data.optBoolean("mine")
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(who.avatar, 56.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Label(row.data.optString("text").ifEmpty { "A song" }, size = 17, color = colors.strong, weight = FontWeight.Medium)
            Label((if (mine) "Your note" else who.handle) + " · " + ago(row.data.optLong("at") * 1000) + if (row.data.optBoolean("close")) " · Close friends" else "", size = 13, color = colors.quiet)
        }
    }
    if (mine) {
        SheetRow("Leave a new note", Icons.Edit) { app.note() }
        SheetRow("Delete note", Icons.Trash, colors.danger) { app.ask("Delete your note?", "People will no longer see it.", "Delete") {
            live.actions.scope.launch {
                val result = live.actions.write("deleteNote", "note ${live.account.self?.id}", JSONObject(), Site.inbox)
                app.tell(when (result) { Outcome.DONE -> "Note deleted"; Outcome.FAILED -> "Couldn’t delete the note"; else -> "Not confirmed by Instagram" })
            }
        } }
    } else {
        SheetRow("Send a message", Icons.Reply) { app.hide(); app.write(who) }
        SheetRow("View profile", Icons.Person) { app.hide(); app.person(who.handle) }
    }
}
