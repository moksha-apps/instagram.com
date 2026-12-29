package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject


/** The people Instagram finds for a name while it is typed. */
@Stable
class Finding {
    var rows by mutableStateOf<List<Author>>(emptyList())
    var failed by mutableStateOf(false)
    var waiting by mutableStateOf(false)
    var asked by mutableStateOf("")
}

@Composable
fun rememberPeople(live: Live, words: () -> String): Finding {
    val found = remember(live) { Finding() }
    val now by rememberUpdatedState(words)
    LaunchedEffect(live) {
        snapshotFlow { now().trim().trimStart('@').take(100) }.collectLatest { text ->
            found.failed = false
            if (text.isEmpty()) { found.rows = emptyList(); found.asked = ""; found.waiting = false; return@collectLatest }
            found.waiting = true
            delay(300)
            val before = found.asked
            found.asked = text
            val list = live.feeds.follow("search:$text")
            if (!list.known) {
                val came = live.web.at(Site.typing) { live.actions.view("search", "more search:$text", JSONObject().put("query", text)) } == true
                if (came) withTimeoutOrNull(2_000) { while (!list.known) delay(30) }
                found.failed = !list.known
            }
            // The last names stay in sight until the next ones are there.
            found.rows = list.rows.mapNotNull { it.person }.distinctBy { it.id }
            found.waiting = false
            if (before.isNotEmpty() && before != text) live.feeds.forget("search:$before")
        }
    }
    return found
}

/** A person who can be chosen. */
@Composable
private fun PersonLine(who: Author, modifier: Modifier, sub: String = who.name, end: @Composable RowScope.() -> Unit = {}) =
    ItemRow(who.handle, modifier, sub, verified = who.verified, subLines = 1, lead = { Avatar(who.avatar, 44.dp) }, end = end)

@Composable
private fun Nobody(found: Finding) = when {
    found.failed -> Blank("Couldn’t search", "Check your connection, then type again.", small = true)
    found.waiting && found.rows.isEmpty() -> Lines(count = 4, face = 44.dp)
    found.asked.isNotEmpty() && found.rows.isEmpty() -> Blank("Nobody found", "Try another name.", small = true)
    else -> Unit
}

/** The first [most] of them, on a page or a sheet that scrolls by itself. */
@Composable
fun People(found: Finding, most: Int, choose: (Author) -> Unit) = Column(Modifier.fillMaxWidth()) {
    for (who in found.rows.take(most)) key(who.id) { PersonLine(who, Modifier.clickable(role = Role.Button) { choose(who) }) }
    Nobody(found)
}
