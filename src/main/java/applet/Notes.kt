package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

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

    private fun share(app: App, live: Live) = app.finish(Effect.NOTE, place, words.text.trim().toString(),
        "Tap your picture, paste your words, choose ${if (close) "Close friends" else "Followers you follow back"} and share. Close to come back.") { live.actions.renew(live.feeds.follow(place.list), place) }

    @Composable
    override fun Draw(app: App, live: Live) {
        val size by remember { derivedStateOf { words.text.trim().length } }
        val old = live.feeds.live("notes").rows.firstOrNull { it.data.optBoolean("mine") }?.key.orEmpty()
        Begin(words, 250)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            TopBar(app, "New note", close = true) { Button("Continue", Modifier.padding(end = 10.dp), enabled = size in 1..LONGEST, small = true) { share(app, live) } }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 24.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    WriteField(words, "Share a thought", Modifier.widthIn(max = 300.dp).fillMaxWidth(), 4)
                    Label("$size/$LONGEST", Modifier.padding(top = 8.dp), 13, if (size > LONGEST) colors.danger else colors.quiet)
                    Avatar(live.account.self?.avatar.orEmpty(), 80.dp, Modifier.padding(vertical = 14.dp))
                }
                Copying(size > 0, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), "share")
                Go("Add a song", glyph = Icons.Music) { app.elsewhere("Add a song", "Songs in a note are only in Instagram’s app. Tap your picture at the top of the messages there.", place) }
                Section("Who can see it")
                for ((label, on) in listOf("Followers you follow back" to false, "Close friends" to true)) ChoiceRow(label, close == on) { close = on }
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
        SheetRow("Delete note", Icons.Trash, colors.danger, note = OPENS) {
            app.finish(Effect.NOTE, Site.inbox, hint = "Tap your note, then choose Delete note. Close to come back.") { live.actions.renew(live.feeds.follow(Site.inbox.list), Site.inbox) }
        }
    } else {
        val draft = remember(live, row.key, who.id) {
            live.feeds.drafts.getOrPut("note ${who.id} ${row.key}") { TextFieldState() }
        }
        val length by remember(draft) { derivedStateOf { draft.text.trim().length } }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            WriteField(draft, "Reply in chat", Modifier.weight(1f), 4)
            Tap(Icons.Plane, "Review message to ${who.handle}", tint = colors.action, enabled = length in 1..MESSAGE_MOST) {
                val body = draft.text.toString()
                val current = live.feeds.live("notes").rows.singleOrNull { it.key == row.key }
                if (app.live !== live || current?.person?.id != who.id || current.person.handle != who.handle ||
                    current.data.optLong("at") * 1_000 + DAY <= System.currentTimeMillis()) {
                    app.warn("That note is no longer available.", paired = true)
                } else app.offerMessage(body.trim(), "Message to ${who.handle}", recipient = who) {
                    if (draft.text.toString() == body) draft.clearText()
                }
            }
        }
        Note(if (length > MESSAGE_MOST) "Use up to $MESSAGE_MOST characters."
            else "Review in chat before sending. The note won’t be attached.")
        SheetRow("Open chat", Icons.Comment) { app.hide(); app.write(who) }
        SheetRow("View profile", Icons.Person) { app.hide(); app.person(who.handle) }
    }
}
