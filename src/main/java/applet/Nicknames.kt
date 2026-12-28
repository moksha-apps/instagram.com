package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val LONGEST = 32

/** What people are called in one chat, and who else may change that for the reader. */
@Stable
class NicknamesScreen(private val chat: String) : Screen {
    override val direct = true
    override val key = "nicknames:$chat"
    override val bare = true
    private var failed by mutableStateOf(false)
    private var choosing by mutableStateOf<String?>(null)

    private suspend fun ask(live: Live) {
        failed = false
        val came = live.web.at(Site.chat(chat)) {
            var came = false
            // The page draws its words a moment after it was opened.
            while (!came) { came = live.actions.view("openNicknames", "nicknames $chat", JSONObject().put("chat", chat)); if (!came && !live.web.filling) break; if (!came) delay(400) }
            came
        }
        failed = came != true
    }

    private fun allow(live: Live, who: String) {
        if (choosing != null) return
        choosing = who
        live.actions.scope.launch {
            val result = live.actions.write("setNicknameEditors", "nicknames $chat", JSONObject().put("chat", chat).put("who", who), Site.chat(chat))
            choosing = null
            if (result != Outcome.DONE) live.actions.tell(if (result == Outcome.FAILED) "Couldn’t change who can edit your nickname" else "Not confirmed by Instagram", null) {}
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Nicknames") {
        val known = live.feeds.info("nicknames:$chat").value
        // The names arrive before the page has closed its window again, so neither they nor leaving this screen may end the work.
        LaunchedEffect(live) { if (known == null) live.actions.scope.launch { ask(live) } }
        when {
            known != null -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Label("They show only in this chat.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet)
                val self = live.account.self?.id
                for (one in known.optJSONArray("people").items { it }) {
                    val who = Read.author(one)
                    val nick = one.optString("nick")
                    val locked = one.optBoolean("locked")
                    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Change the nickname", role = Role.Button) {
                        if (locked) app.tell("${who.handle} doesn’t let you change their nickname") else app.open(NicknameScreen(app, chat, who, nick))
                    }.heightIn(min = 64.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(who.avatar, 44.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Label(nick.ifEmpty { who.name.ifEmpty { who.handle } }, size = 16, color = colors.strong, weight = FontWeight.Medium, lines = 1)
                            Label(who.handle + if (who.id == self) " · You" else "", size = 13, color = colors.quiet, lines = 1)
                        }
                        Icon(if (locked) Icons.Lock else Icons.Edit, colors.quiet, size = 20.dp)
                    }
                }
                Label("Who can change your nickname", Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() }, 15, colors.strong, FontWeight.Bold)
                val now = choosing ?: known.optString("setting")
                for ((label, word) in listOf("Everyone in this chat" to "EVERYONE", "People you follow" to "PEOPLE_YOU_FOLLOW", "Only you" to "ONLY_YOU")) ChoiceRow(label, now == word, choosing == null) { if (now != word) allow(live, word) }
            }
            failed -> Blank("The nicknames didn’t load", "Check your connection and try again.", action = "Try again") { live.actions.scope.launch { ask(live) } }
            else -> Lines(face = 44.dp)
        }
    }
}

@Stable
private class NicknameScreen(app: App, private val chat: String, private val who: Author, private val old: String) : Shelving(app) {
    override val direct = true
    override val key = "nickname:$chat:${who.id}"
    private val name = TextFieldState(old)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Nickname", {
        val now = name.text.trim().toString()
        Send(if (now.isEmpty() && old.isNotEmpty()) "Remove" else "Save", now != old && now.length <= LONGEST) {
            send(live, if (now.isEmpty()) "Nickname removed" else "Nickname changed") {
                val args = JSONObject().put("chat", chat).put("id", who.id).put("handle", who.handle).put("text", now)
                when (live.actions.write("setNickname", "nickname $chat ${who.id}", args, Site.chat(chat))) {
                    Outcome.DONE -> {}
                    Outcome.FAILED -> throw Stop("Couldn’t change the nickname. Try again.")
                    else -> throw Stop("Not confirmed by Instagram. Look at the chat before you try again.")
                }
            }
        }
    }) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(who.avatar, 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Typing(name, who.name.ifEmpty { who.handle }, Modifier.fillMaxWidth().padding(vertical = 6.dp), focus = focus, enabled = !busy, size = 18)
                Label(who.handle, size = 13, color = colors.quiet, lines = 1)
            }
            val left = LONGEST - name.text.trim().length
            Label("$left", size = 13, color = if (left < 0) colors.danger else colors.quiet)
        }
        Label("Everyone in the chat sees this name, and that you changed it.", Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
        Problem()
    }
}
