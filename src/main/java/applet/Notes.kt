package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val LONGEST = 80
private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** A few words over the reader's face in the Inbox of others, for a day. */
@Stable
class NoteScreen : Screen {
    override val direct = true
    override val key = "note"
    override val place = Site.inbox
    override val bare = true
    override val rises = true
    private val words = TextFieldState()
    private var close by mutableStateOf(false)
    private var busy by mutableStateOf(false)

    /** [old] is the note this one was announced to replace. If there is another by now, nothing is shared. */
    private fun share(app: App, live: Live, old: String) {
        if (!Effect.NOTE.on) return app.finish(Effect.NOTE, place, words.text.trim().toString(), "Tap your picture, paste your words, check who sees them and share. Close to come back.") { live.actions.renew(live.feeds.follow(place.list), place) }
        busy = true
        live.actions.scope.launch {
            val result = live.actions.write("saveNote", "note ${live.account.self?.id}", JSONObject().put("text", words.text.trim().toString()).put("close", close).put("note", old), place)
            busy = false
            if (result == Outcome.FAILED) { live.web.outdate(place); return@launch app.tell("Your note wasn’t shared") }
            if (app.visits.top === this@NoteScreen) app.back()
            app.tell(when (result) { Outcome.DONE -> "Note shared for 24 hours"; else -> "Not confirmed by Instagram" })
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = remember { FocusRequester() }
        val size by remember { derivedStateOf { words.text.trim().length } }
        val old = live.feeds.live("notes").rows.firstOrNull { it.data.optBoolean("mine") }?.key.orEmpty()
        LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            TopBar(app, "New note", close = true) { if (busy) Ring(Modifier.padding(end = 14.dp), 20.dp) else Button(if (Effect.NOTE.on) "Share" else "Continue", Modifier.padding(end = 10.dp), enabled = size in 1..LONGEST, small = true) { share(app, live, old) } }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 24.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    WriteField(words, "Share a thought", Modifier.widthIn(max = 300.dp).fillMaxWidth(), focus, 4, !busy)
                    Label("$size/$LONGEST", Modifier.padding(top = 8.dp), 13, if (size > LONGEST) colors.danger else colors.quiet)
                    Avatar(live.account.self?.avatar.orEmpty(), 80.dp, Modifier.padding(vertical = 14.dp))
                }
                Copying(Effect.NOTE, size > 0, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), "share")
                Section("Who can see it")
                for ((label, on) in listOf("Followers you follow back" to false, "Close friends" to true)) ChoiceRow(label, close == on, !busy) { close = on }
                Label("Notes disappear after 24 hours." + if (old.isNotEmpty()) " This one takes the place of the note you have." else "", Modifier.padding(16.dp), 13.5f, colors.quiet)
            }
        }
    }
}

/** What a note says, with the next step for it. */
@Composable
fun NoteSheet(app: App, live: Live, row: Entry) {
    val who = row.person ?: return
    val mine = row.data.optBoolean("mine")
    val text = row.data.optString("text").ifEmpty { "A song" }
    val left = DAY - (System.currentTimeMillis() - row.data.optLong("at") * 1_000)
    val about = listOfNotNull(when { left >= HOUR -> "${left / HOUR}h left"; left > 0 -> "Less than an hour left"; else -> null }, "Close friends".takeIf { row.data.optBoolean("close") }).joinToString(" · ")
    SheetTitle(if (mine) text else who.handle)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (!mine) Label(text, size = 17, color = colors.strong, weight = FontWeight.Bold)
        if (about.isNotEmpty()) Label(about, Modifier.padding(top = if (mine) 0.dp else 3.dp), 12.5f, colors.quiet)
    }
    if (mine) {
        SheetRow("Leave a new note", Icons.Edit) { app.note() }
        SheetRow("Delete note", Icons.Trash, colors.danger, note = if (Effect.NOTE.on) "" else OPENS) { if (!Effect.NOTE.on) app.finish(Effect.NOTE, Site.inbox, hint = "Tap your note, then choose Delete note. Close to come back.") { live.actions.renew(live.feeds.follow(Site.inbox.list), Site.inbox) } else app.ask("Delete this note?", "People will no longer see it.", "Delete") {
            live.actions.scope.launch {
                val note = { JSONObject().put("note", row.key) }
                val result = live.web.at(Site.inbox) {
                    if (live.actions.view("noteMenu", "open note", note())) live.actions.submit("deleteNote", "note ${live.account.self?.id}", note()) else Outcome.FAILED
                } ?: Outcome.FAILED
                if (result != Outcome.DONE) live.web.outdate(Site.inbox)
                if (result == Outcome.FAILED) app.tell("Nothing was deleted")
                else app.tell(when (result) { Outcome.DONE -> "Note deleted"; else -> "Not confirmed by Instagram" })
            }
        } }
    } else {
        SheetRow("Send a message", Icons.Comment) { app.hide(); app.write(who) }
        SheetRow("View profile", Icons.Person) { app.hide(); app.person(who.handle) }
    }
}
