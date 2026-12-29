package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val BIO = 150
private const val FACE_SHOTS = "face"

/** One part of the profile that is written here. [before] is what Instagram has, or null while that is not known. */
@Stable
private class Written(val title: String) {
    val text = TextFieldState()
    var before by mutableStateOf<String?>(null)
        private set
    val now get() = text.text.toString().trim()
    val changed get() = before.let { it != null && it != now }

    /** What Instagram has now. Words that were typed here and are not on Instagram yet stay. */
    fun fill(next: String) {
        val typed = changed
        before = next.trim()
        if (!typed) text.setTextAndPlaceCursorAtEnd(next.trim())
    }

    fun due() = if (now.isEmpty()) Due("Empty the ${title.lowercase()}", "") else Due(title, now, now)
}

/** The reader's own profile. Its words and picture are prepared here, and Instagram's own pages change them. */
@Stable
class EditProfileScreen(private val app: App) : Screen {
    override val key = "edit profile"
    override val place = Site.editProfile
    override val bare = true
    private var form by mutableStateOf<JSONObject?>(null)
    private val name = Written("Name")
    private val bio = Written("Bio")
    private val pronouns = Written("Pronouns")
    private val changed by derivedStateOf { name.changed || bio.changed || pronouns.changed }
    override val inner get() = changed

    override fun back(): Boolean {
        if (!changed) return false
        app.ask("Discard what you wrote?", "Your profile stays as it is on Instagram.", "Discard", no = "Keep editing") { if (app.visits.top === this) app.visits.pop() }
        return true
    }

    private suspend fun read(live: Live) {
        live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
        live.feeds.info("form:edit").value = null
        live.actions.again(place)
    }

    /** Instagram keeps the bio on one page and the names on another, so each has its own way there. */
    private fun next(live: Live) {
        val names = listOf(name, pronouns).filter { it.changed }.map { it.due() }
        val words = listOf(bio).filter { it.changed }.map { it.due() }
        fun first() = app.hand(Effect.PROFILE, Site.settings, "Your changes", names, "Open Accounts Center, choose this profile and make your changes there.") { read(live) }
        fun second() = app.hand(Effect.PROFILE, place, "Your changes", words, if (bio.now.isEmpty()) "Empty the bio here and save it." else "Paste your bio here and save it.") { read(live) }
        if (words.isEmpty()) first() else if (names.isEmpty()) second() else app.show {
            SheetTitle("Two pages to visit")
            Note("Instagram changes these on different pages. What you wrote stays here in between.")
            SheetRow(names.joinToString(" and ") { it.title }, Icons.Person) { first() }
            SheetRow("Bio", Icons.Text) { second() }
        }
    }

    private fun picture(live: Live, folder: File?, choose: suspend () -> android.net.Uri?) {
        app.hide()
        live.actions.scope.launch {
            val uri = choose() ?: return@launch
            val item = readItem(app.context, uri, if (folder == null) null else false)?.takeIf { !it.film } ?: return@launch app.tell("This file can’t be opened. Use a JPEG, PNG, HEIC, AVIF or WebP photo.")
            if (live.actions.same()) app.open(FaceScreen(app, item, uri.takeIf { folder != null }?.path?.let(::File)))
        }
    }

    @Composable
    private fun PhotoSheet(live: Live, change: (String) -> Unit) {
        SheetTitle("Profile picture")
        Note("You cut it to shape and save it here, then choose it in Instagram’s app.")
        SheetRow("Choose a picture", Icons.Photo) { picture(live, null) { app.picker.photo() } }
        val folder = app.shots(FACE_SHOTS)
        if (folder != null) {
            if (app.picker.camera) SheetRow("Take a picture", Icons.Camera) { picture(live, folder) { app.picker.take(folder)?.let(android.net.Uri::fromFile) } }
            // The applet was closed before that picture was saved or discarded.
            val last by produceState<File?>(null, folder) { value = taken(folder).lastOrNull() }
            last?.let { file -> SheetRow("Your last camera picture", Icons.Clock, note = "Not used yet") { picture(live, folder) { android.net.Uri.fromFile(file) } } }
        }
        SheetRow("Remove current picture", Icons.Trash, colors.danger, note = OPENS) { app.hide(); change("Tap your picture here to remove it, then close to come back.") }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val info = live.feeds.info("form:edit")
        LaunchedEffect(info.value) { info.value?.let { form = it; bio.fill(it.optString("bio")) } }
        val late = late(info)
        val self = live.account.self
        LaunchedEffect(self?.name) { self?.let { name.fill(it.name) } }
        val said = live.feeds.info("profile:${self?.handle.orEmpty().lowercase()}").value
        LaunchedEffect(said) { said?.let { if (it.has("pronouns")) pronouns.fill(it.optString("pronouns")) } }
        fun there(hint: String) = app.finish(Effect.PROFILE, place, hint = hint) { read(live) }
        fun change(what: String) = there("Change $what here, then close to come back.")
        Page(app, "Edit profile", {
            Button("Continue", Modifier.padding(end = 8.dp), enabled = changed && !(bio.changed && bio.now.codePointCount(0, bio.now.length) > BIO), small = true) { next(live) }
        }, close = true) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { app.show { PhotoSheet(live, ::there) } }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(80.dp).clip(CircleShape)) { Avatar(self?.avatar.orEmpty(), 80.dp) }
                    Label("Change picture", Modifier.heightIn(min = 44.dp).wrapContentHeight(), 14.5f, colors.action, FontWeight.Bold)
                }
                val form = form
                if (form == null) {
                    if (late.value) Blank("This didn’t load", "Instagram didn’t say what your profile has.", action = AGAIN, site = { app.reveal(place, "Edit profile") }) { late.value = false; app.scope.launch { live.actions.again(place) } }
                    else Placeholders(Modifier.padding(16.dp)) { fill -> repeat(4) { Spacer(Modifier.padding(bottom = 8.dp).size(72.dp, 12.dp).background(fill, Control)); Spacer(Modifier.padding(bottom = 18.dp).fillMaxWidth().height(46.dp).background(fill, Control)) } }
                    return@Column
                }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Field(name.text, "Name", hint = "Your name")
                    Elsewhere("Username", self?.handle.orEmpty()) { app.reveal(Site.settings, "Username", "Open Edit profile or Accounts Center. If the name is taken, Instagram offers others.") }
                    Field(bio.text, "Bio", hint = "Say something about yourself", most = BIO, lines = 6)
                    if (pronouns.before != null) Field(pronouns.text, "Pronouns", hint = "Optional")
                    else Elsewhere("Pronouns", "See on Instagram") { app.reveal(Site.settings, "Pronouns", "Open Edit profile to set them. Some countries don’t have this.") }
                    Elsewhere("Links", said?.optJSONArray("links")?.optJSONObject(0)?.optString("url")?.let(::plain).orEmpty()) { app.reveal(Site.settings, "Links", "Open Edit profile. If links can’t be changed here, Instagram’s app does it.") }
                    Elsewhere("Gender", form.optString("gender")) { change("your gender") }
                    (form.opt("suggest") as? Boolean)?.let { Elsewhere("Account suggestions", if (it) "On" else "Off") { change("account suggestions") } }
                    (form.opt("ai") as? Boolean)?.let { Elsewhere("AI label", if (it) "On" else "Off") { change("the AI label") } }
                    Label("What you write here is saved on Instagram’s own pages. Continue shows you the way.", Modifier.padding(bottom = 24.dp), 13, colors.quiet)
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

/** Chooses the part of a photo that shows on the profile, and saves that part to the gallery. [shot] is a picture the camera just took. */
@Stable
private class FaceScreen(private val app: App, private val item: Item, private val shot: File?) : Screen {
    override val key = "face"
    override val place = null
    override val bare = true
    private var saving by mutableStateOf(false)

    override fun back(): Boolean {
        if (shot == null || saving) return saving
        app.ask("Discard this picture?", "It was taken with the camera and isn’t in your gallery.", "Discard", no = "Keep editing") { app.picker.drop(shot); leave() }
        return true
    }

    private fun leave() { if (app.visits.top === this) app.visits.pop() }

    private fun save(live: Live) {
        if (saving) return
        saving = true
        live.actions.scope.launch {
            var room: File? = null
            var kept = false
            try {
                room = app.picker.folder()
                val file = Export(app.context).photo(item, 1f, 0, Export.POST, room)
                if (live.actions.same() && app.visits.top === this@FaceScreen) {
                    val saved = app.context.keepAll(listOf(file))
                    kept = saved.whole
                    if (!kept) app.tell(saved)
                }
            } catch (gone: CancellationException) { throw gone }
            catch (_: Exception) { app.tell("Couldn’t make this picture. Try another one.") }
            catch (_: OutOfMemoryError) { app.tell("This picture is too large. Try another one.") }
            finally { saving = false; room?.let(app.picker::drop) }
            if (!kept) return@launch
            shot?.let(app.picker::drop)
            leave()
            app.ask("Saved to your photos", "To use it, open Instagram’s app, go to your profile and choose Edit profile, then Edit picture. Check that it is signed in as ${live.account.self?.handle ?: "this account"}.", "OK", no = "", danger = false) { }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Profile picture", { if (saving) Ring(Modifier.padding(end = 24.dp), 22.dp) }, close = true) {
        LaunchedEffect(item) {
            if (item.still == null) item.still = withContext(Dispatchers.IO) { try { photo(app.context.contentResolver, item.uri, 1_440).first } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            Spacer(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds().then(if (saving) Modifier else Modifier.framing(item, 1f, 1f) { }).semantics { contentDescription = "Preview" }.drawBehind {
                drawIntoCanvas { paint(it.nativeCanvas, item.still ?: item.thumb, item, 1f, size.width, 0) }
                // What the round picture leaves out is darker.
                drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(size.toRect()); addOval(size.toRect()) }, Color.Black.copy(alpha = .55f))
            })
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.Center, Alignment.CenterVertically) {
            Tap(Icons.Turn, "Rotate") { if (!saving) { item.turn(); item.move(1f, 0f, 0f, 1f, 1f) } }
            Label("Move and pinch the photo to fit", Modifier.padding(start = 8.dp).weight(1f, false), 14, colors.quiet)
        }
        Foot { Button("Save to gallery", Modifier.fillMaxWidth(), enabled = !saving, wide = true) { save(live) } }
    }
}
