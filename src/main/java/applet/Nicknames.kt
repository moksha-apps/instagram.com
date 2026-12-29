package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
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

    private fun allow(app: App, live: Live, who: String) {
        if (choosing != null) return
        if (!Effect.NICKNAME.on) return leave(app, live, hint = "Open the details at the top of this chat, then Nicknames, and choose who can change yours.")
        choosing = who
        live.actions.scope.launch {
            val result = live.actions.write("setNicknameEditors", "nicknames $chat", JSONObject().put("chat", chat).put("who", who), Site.chat(chat))
            choosing = null
            if (result != Outcome.DONE) live.actions.tell(if (result == Outcome.FAILED) "Couldn’t change who can edit your nickname" else "Not confirmed by Instagram", null) {}
        }
    }

    private fun leave(app: App, live: Live, words: String = "", hint: String) =
        app.finish(Effect.NICKNAME, Site.chat(chat), words, hint) { live.feeds.info("nicknames:$chat").value = null; ask(live) }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Nicknames") {
        val known = live.feeds.info("nicknames:$chat").value
        // The names arrive before the page has closed its window again, so neither they nor leaving this screen may end the work.
        LaunchedEffect(live) { if (known == null) live.actions.scope.launch { ask(live) } }
        when {
            known != null -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                Label("Only people in this chat see them.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13.5f, colors.quiet)
                val self = live.account.self?.id
                for (one in known.optJSONArray("people").items { it }) {
                    val who = Read.author(one)
                    val nick = one.optString("nick")
                    val locked = one.optBoolean("locked")
                    ItemRow(who.handle + if (who.id == self) " · You" else "", Modifier.clickable(onClickLabel = "Change the nickname", role = Role.Button) {
                        if (locked) app.tell("${who.handle} doesn’t let you change their nickname") else name(app, live, who, nick)
                    }, nick.ifEmpty { "None" }, lead = { Avatar(who.avatar, 44.dp) }) { Icon(if (locked) Icons.Lock else Icons.Edit, colors.quiet, size = 20.dp) }
                }
                Section("Who can change your nickname")
                val now = choosing ?: known.optString("setting")
                for ((label, word) in listOf("Everyone in this chat" to "EVERYONE", "People you follow" to "PEOPLE_YOU_FOLLOW", "Only you" to "ONLY_YOU")) ChoiceRow(label, now == word, choosing == null) { if (now != word) allow(app, live, word) }
            }
            failed -> Blank("The nicknames didn’t load", "Check your connection and try again.", action = AGAIN) { live.actions.scope.launch { ask(live) } }
            else -> Lines(face = 44.dp)
        }
    }

    private fun name(app: App, live: Live, who: Author, old: String) {
        val words = TextFieldState(old)
        fun save(now: String) {
            if (!Effect.NICKNAME.on) return leave(app, live, now, "Open the details at the top of this chat, then Nicknames and ${who.handle}. " + if (now.isEmpty()) "Clear the name there." else "Your nickname is copied.")
            live.actions.scope.launch {
                val args = JSONObject().put("chat", chat).put("id", who.id).put("handle", who.handle).put("text", now)
                val result = live.actions.write("setNickname", "nickname $chat ${who.id}", args, Site.chat(chat))
                live.actions.tell(when (result) {
                    Outcome.DONE -> if (now.isEmpty()) "Nickname removed" else "Nickname changed"
                    Outcome.FAILED -> "Couldn’t change the nickname"
                    else -> "Not confirmed by Instagram. Look at the chat before you try again."
                }, null) {}
            }
        }
        app.ask("Nickname for ${who.handle}", "Only people in this chat see it." + if (Effect.NICKNAME.on) "" else " What you type is copied, and the chat opens on Instagram to set it.", if (Effect.NICKNAME.on) "Save" else "Continue", danger = false, other = if (old.isEmpty()) "" else "Clear", also = { save("") },
            ready = { words.text.trim().let { it.isNotEmpty() && it.length <= LONGEST && it.toString() != old } }, body = {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
                Field(words, "Nickname", hint = who.name.ifEmpty { who.handle }, most = LONGEST, focus = focus)
            }) { save(words.text.trim().toString()) }
    }
}
