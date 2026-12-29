package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val BIO = 150

/** The reader's own profile. The bio can be written here, and Instagram's own page saves it with everything else. */
@Stable
class EditProfileScreen(private val app: App) : Screen {
    override val key = "edit profile"
    override val place = Site.editProfile
    override val bare = true
    /** What Instagram has, or null while it is not known. */
    private var form by mutableStateOf<JSONObject?>(null)
    private val bio = TextFieldState()

    /** Instagram counts an emoji by its parts, as the text field does. */
    private val words get() = bio.text.toString().trim()
    private val before get() = form?.optString("bio").orEmpty().trim()
    private val changed by derivedStateOf { form != null && words != before }
    override val inner get() = changed

    override fun back(): Boolean {
        if (!changed) return false
        app.ask("Discard what you wrote?", "Your bio stays as it is on Instagram.", "Discard", no = "Keep editing") { if (app.visits.top === this) app.visits.pop() }
        return true
    }

    /** What Instagram has now. Words that were typed here and are not on Instagram yet stay. */
    private fun fill(next: JSONObject) {
        val typed = changed
        form = next
        if (!typed) bio.setTextAndPlaceCursorAtEnd(next.optString("bio"))
    }

    private fun open(live: Live, text: String, hint: String) = app.finish(Effect.PROFILE, place, text, hint) {
        live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
        live.feeds.info("form:edit").value = null
        live.actions.again(place)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val info = live.feeds.info("form:edit")
        LaunchedEffect(info.value) { info.value?.let(::fill) }
        val late = late(info)
        val self = live.account.self
        fun change(what: String) = open(live, "", "Change $what here, then close to come back.")
        Page(app, "Edit profile", {
            Button("Continue", Modifier.padding(end = 8.dp), enabled = changed && words.length <= BIO, small = true) { open(live, words, if (words.isEmpty()) "Empty the bio here and save it." else "Your bio is copied. Paste it here and save it.") }
        }, close = true) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(80.dp).clip(CircleShape)) { Avatar(self?.avatar.orEmpty(), 80.dp) }
                    Label("Change your picture in Instagram’s app or in a browser.", Modifier.padding(top = 10.dp, start = 24.dp, end = 24.dp), 13.5f, colors.quiet, align = TextAlign.Center)
                }
                val form = form
                if (form == null) {
                    if (late.value) Blank("This didn’t load", "Instagram didn’t say what your profile has.", action = AGAIN, site = { app.reveal(place, "Edit profile") }) { late.value = false; app.scope.launch { live.actions.again(place) } }
                    else Placeholders(Modifier.padding(16.dp)) { fill -> repeat(4) { Spacer(Modifier.padding(bottom = 8.dp).size(72.dp, 12.dp).background(fill, Control)); Spacer(Modifier.padding(bottom = 18.dp).fillMaxWidth().height(46.dp).background(fill, Control)) } }
                    return@Column
                }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Elsewhere("Name", self?.name.orEmpty()) { app.reveal(Site.settings, "Name") }
                    Elsewhere("Username", self?.handle.orEmpty()) { app.reveal(Site.settings, "Username") }
                    Field(bio, "Bio", hint = "Say something about yourself", most = BIO, lines = 6)
                    val said = live.feeds.info("profile:${self?.handle.orEmpty().lowercase()}").value
                    Elsewhere("Pronouns", said?.optString("pronouns").orEmpty()) { app.reveal(Site.settings, "Pronouns") }
                    Elsewhere("Links", said?.optJSONArray("links")?.optJSONObject(0)?.optString("url")?.let(::plain).orEmpty()) { app.reveal(Site.settings, "Links") }
                    Elsewhere("Gender", form.optString("gender")) { change("your gender") }
                    (form.opt("suggest") as? Boolean)?.let { Elsewhere("Account suggestions", if (it) "On" else "Off") { change("account suggestions") } }
                    (form.opt("ai") as? Boolean)?.let { Elsewhere("AI label", if (it) "On" else "Off") { change("the AI label") } }
                    Label("Changes are saved on Instagram’s own page.", Modifier.padding(bottom = 24.dp), 13, colors.quiet)
                }
            }
        }
    }

    /** Something Instagram only changes on its own page. */
    @Composable
    private fun Elsewhere(name: String, value: String, open: () -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).clickable(onClickLabel = OPENS, role = Role.Button, onClick = open)) {
        Label(name, Modifier.padding(bottom = 6.dp), 13, colors.strong, FontWeight.Bold)
        Row(Modifier.fillMaxWidth().border(1.dp, colors.edge, Control).heightIn(min = 46.dp).padding(horizontal = 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Label(value.ifEmpty { if (name == "Links") "Add a link" else "Optional" }, Modifier.weight(1f), 15, if (value.isEmpty()) colors.quiet else colors.text, lines = 1)
            Icon(Icons.Right, colors.quiet, size = 18.dp)
        }
    }
}
