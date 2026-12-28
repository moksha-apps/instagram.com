package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private const val BIO = 150
private const val SENT = "picture sent"
/** The files of the grey figures Instagram shows for a profile without a photo. */
private val NOBODY = listOf("44884218_345707102882519", "464760996_1254146839119862")
private const val CUSTOM = "Custom"
private const val UNSAID = "Prefer not to say"
private val GENDERS = listOf("Female", "Male", CUSTOM, UNSAID)

/** What Instagram's form says, before the reader changes anything. */
private class Form(json: JSONObject) {
    val bio: String = json.optString("bio")
    val ai = json.opt("ai") as? Boolean
    val suggest = json.opt("suggest") as? Boolean
    private val said: String = json.optString("gender")
    val gender = if (said in GENDERS) said else CUSTOM
    val custom = if (said in GENDERS) "" else said
}

/** The reader's own profile. The photo changes at once, and everything else when they press Save. */
@Stable
class EditProfileScreen(private val app: App) : Screen {
    override val key = "edit profile"
    override val place = Site.editProfile
    override val bare = true
    private var form by mutableStateOf<Form?>(null)
    private val bio = TextFieldState()
    private val custom = TextFieldState()
    private var gender by mutableStateOf("")
    private var ai by mutableStateOf(false)
    private var suggest by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var photo by mutableStateOf(false)
    private var problem by mutableStateOf("")

    /** Instagram counts an emoji by its parts, as the text field does. */
    private val words get() = bio.text.toString().trim()
    private val own get() = custom.text.toString().trim()
    private val changed by derivedStateOf { form?.let { words != it.bio.trim() || ai != (it.ai ?: ai) || suggest != (it.suggest ?: suggest) || gender != it.gender || gender == CUSTOM && own != it.custom } == true }

    override fun back(): Boolean {
        if (saving || !changed) return false
        app.ask("Discard your changes?", "Your profile stays as it was.", "Discard") { app.visits.pop() }
        return true
    }

    private fun fill(next: Form) {
        form = next
        bio.setTextAndPlaceCursorAtEnd(next.bio)
        custom.setTextAndPlaceCursorAtEnd(next.custom)
        gender = next.gender; ai = next.ai == true; suggest = next.suggest == true
    }

    private fun save(live: Live) {
        val before = form ?: return
        val args = JSONObject()
        if (words != before.bio.trim()) args.put("bio", words)
        if (before.ai != null && ai != before.ai) args.put("ai", ai)
        if (before.suggest != null && suggest != before.suggest) args.put("suggest", suggest)
        if (gender != before.gender || gender == CUSTOM && own != before.custom) { args.put("gender", gender); if (gender == CUSTOM) args.put("custom", own) }
        saving = true
        problem = ""
        live.actions.scope.launch {
            val result = try { live.actions.write("profileSave", "profile", args, place) } finally { saving = false }
            // The form on the website may hold half of the changes, so it is read anew before the next one.
            if (result != Outcome.DONE) live.web.outdate(place)
            when (result) {
                Outcome.DONE -> { stale(live); leave(); app.tell("Your profile is saved", glyph = Icons.Check) }
                Outcome.FAILED -> { problem = "Your changes aren’t saved."; if (app.visits.top !== this@EditProfileScreen) app.tell("Your profile isn’t saved", "Open") { app.open(this@EditProfileScreen) } }
                else -> { stale(live); live.feeds.info("form:edit").value = null; leave(); app.tell("Instagram didn’t confirm your changes", "Check on Instagram") { app.reveal(place, "Edit profile") } }
            }
        }
    }

    /** The profile is shown with what was just saved the next time it is opened. */
    private fun stale(live: Live) { live.account.self?.let { live.web.outdate(Site.profile(it.handle)) } }

    private fun leave() { if (app.visits.top === this) app.visits.pop() }

    private fun change(live: Live) {
        app.hide()
        live.actions.scope.launch {
            val uri = app.picker.photo() ?: return@launch
            val item = readItem(app.context, uri)?.takeIf { !it.film } ?: return@launch app.tell("This file can’t be opened. Use a JPEG, PNG, HEIC, AVIF or WebP photo.")
            if (live.actions.same()) app.open(CropScreen(item) { send(live, item) })
        }
    }

    private fun send(live: Live, item: Item) {
        photo = true
        live.actions.scope.launch {
            val export = Export(app.context)
            val room = export.room()
            val lent = Lent(live.session)
            val result = try {
                val file = export.photo(item, 1f, 0, Export.POST, room)
                live.web.compose(place) {
                    val handle = lent.give(PRIMARY, listOf(file)).single()
                    val since = System.currentTimeMillis()
                    // Instagram crops at an address of its own, so this step never hears how it ended. The next one finds out.
                    if (live.actions.submit("profilePhoto", "picture", JSONObject().put("files", org.json.JSONArray().put(handle))) == Outcome.FAILED || !live.account.prove()) return@compose Outcome.FAILED
                    val saved = live.actions.submit("profilePhotoSave", "picture", JSONObject())
                    if (saved == Outcome.DONE || saved == Outcome.FAILED) return@compose saved
                    // It also leaves that address once it has the picture, which can come before the answer.
                    when (withTimeoutOrNull(40_000) { snapshotFlow { live.feeds.info(SENT).value }.first { it != null && it.optLong("at") >= since } }?.optBoolean("ok")) {
                        true -> Outcome.DONE
                        false -> Outcome.FAILED
                        null -> saved
                    }
                } ?: Outcome.FAILED
            } catch (gone: CancellationException) { throw gone } catch (_: Exception) { Outcome.FAILED } catch (_: OutOfMemoryError) { Outcome.FAILED }
            finally { photo = false; lent.back(); room.deleteRecursively() }
            told(live, result, "Your profile photo is changed", "Couldn’t change your photo")
        }
    }

    private fun remove(live: Live) {
        app.hide()
        app.ask("Remove your profile photo?", "Your profile then has no picture.", "Remove") {
            photo = true
            live.actions.scope.launch {
                val result = try { live.actions.write("profilePhotoGone", "picture", JSONObject(), place) } finally { photo = false }
                live.actions.again(place)
                told(live, result, "Your profile photo is removed", "Couldn’t remove your photo")
            }
        }
    }

    private fun told(live: Live, result: Outcome, done: String, failed: String) {
        when (result) {
            Outcome.DONE -> { stale(live); app.tell(done, glyph = Icons.Check) }
            Outcome.FAILED -> app.tell(failed)
            else -> { stale(live); app.tell("Instagram didn’t confirm the photo", "Check on Instagram") { app.reveal(place, "Edit profile") } }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val info = live.feeds.info("form:edit")
        LaunchedEffect(info.value) { info.value?.let { if (form == null || !changed && !saving) fill(Form(it)) } }
        val late = late(info)
        val self = live.account.self
        val size = words.length
        Page(app, "Edit profile", {
            if (saving) Ring(Modifier.padding(end = 24.dp), 22.dp)
            else Button("Save", Modifier.padding(end = 8.dp), enabled = changed && !photo && size <= BIO && (gender != CUSTOM || own.isNotEmpty()), small = true) { save(live) }
        }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(80.dp).clip(CircleShape).clickable(enabled = !photo, role = Role.Button, onClickLabel = "Change photo") { app.show { PhotoSheet(live) } }) {
                        Avatar(self?.avatar.orEmpty(), 80.dp)
                        if (photo) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Ring(size = 28.dp) }
                    }
                    Column(Modifier.padding(start = 16.dp).weight(1f)) {
                        Label(self?.name?.ifEmpty { self.handle }.orEmpty(), size = 17, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                        Label(self?.handle.orEmpty(), size = 15, color = colors.quiet, lines = 1)
                    }
                    Button("Change photo", kind = Kind.LINE, enabled = !photo, small = true) { app.show { PhotoSheet(live) } }
                }
                if (problem.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(problem, Modifier.weight(1f), 15, colors.danger)
                    Button("Try again", kind = Kind.LINE, enabled = !saving, small = true) { save(live) }
                }
                val form = form
                if (form == null) {
                    if (late.value) Blank("This didn’t load", "Instagram didn’t say what your profile has.", action = "Try again") { late.value = false; app.scope.launch { live.actions.again(place) } }
                    else Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { Ring() }
                    return@Column
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Label("Bio", Modifier.weight(1f), 14, colors.quiet, FontWeight.Bold)
                    Label("${BIO - size}", size = 13, color = if (size > BIO) colors.danger else colors.quiet)
                }
                Field(bio, "Say something about yourself", 6)
                Step("Name, username, links and pronouns", "", Icons.Globe) { app.reveal(Site.settings, "Meta Account") }
                Label("Instagram changes these in your Meta Account or in its own app.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), 13, colors.quiet)
                Divider()
                Label("Gender", Modifier.padding(start = 16.dp, top = 16.dp), 14, colors.quiet, FontWeight.Bold)
                for (one in GENDERS) Option(one, gender == one, !saving) { gender = one }
                if (gender == CUSTOM) Field(custom, "Your gender", 1)
                Label("This isn’t part of your public profile.", Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp), 13, colors.quiet)
                Divider()
                if (form.suggest != null) Toggle("Suggest similar accounts", "People see accounts like yours on your profile, and yours can be suggested on others", suggest, !saving) { suggest = it }
                if (form.ai != null) Toggle("AI-generated profile", "For a profile that features a person made with AI", ai, !saving) { ai = it }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    @Composable
    private fun Field(text: TextFieldState, hint: String, lines: Int) =
        Typing(text, hint, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).heightIn(min = if (lines > 1) 96.dp else 48.dp).padding(12.dp), lines = lines, enabled = !saving, top = lines > 1)

    @Composable
    private fun PhotoSheet(live: Live) {
        SheetRow("Choose a photo", Icons.Photo) { change(live) }
        if (NOBODY.none { it in live.account.self?.avatar.orEmpty() }) SheetRow("Remove current photo", Icons.Trash, colors.danger) { remove(live) }
    }
}

/** Chooses the part of a photo that shows on the profile. */
@Stable
private class CropScreen(private val item: Item, private val use: () -> Unit) : Screen {
    override val key = "crop"
    override val place = null
    override val bare = true

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Profile photo", { Button("Use", Modifier.padding(end = 8.dp), small = true) { app.visits.pop(); use() } }) {
        LaunchedEffect(item) {
            if (item.still == null) item.still = withContext(Dispatchers.IO) { try { photo(app.context.contentResolver, item.uri, 1_440).first } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            Spacer(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds().framing(item, 1f, 1f) { }.semantics { contentDescription = "Preview" }.drawBehind {
                drawIntoCanvas { paint(it.nativeCanvas, item.still ?: item.thumb, item, 1f, size.width, 0) }
                // What the round picture leaves out is darker.
                drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(size.toRect()); addOval(size.toRect()) }, Color.Black.copy(alpha = .55f))
            })
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.Center, Alignment.CenterVertically) {
            Tap(Icons.Turn, "Rotate") { item.turn(); item.move(1f, 0f, 0f, 1f, 1f) }
            Label("Move and pinch the photo to fit", Modifier.padding(start = 8.dp), 14, colors.quiet)
        }
    }
}
