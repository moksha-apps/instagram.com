package applet

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.text.input.ImeAction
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
        app.ask("Discard your changes?", "Your profile stays as it was.", "Discard", no = "Keep editing") { app.visits.pop() }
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
                Outcome.DONE -> { stale(live); leave(); app.tell("Profile saved", glyph = Icons.Check) }
                Outcome.FAILED -> { problem = "Your changes aren’t saved."; if (app.visits.top !== this@EditProfileScreen) app.tell("Your profile isn’t saved", "Open") { app.open(this@EditProfileScreen) } }
                else -> { stale(live); live.feeds.info("form:edit").value = null; leave(); app.tell("Instagram didn’t confirm your changes", "Check on Instagram") { app.reveal(place, "Edit profile") } }
            }
        }
    }

    /** The profile is shown with what was just saved the next time it is opened. */
    private fun stale(live: Live) { live.account.self?.let { live.web.outdate(Site.profile(it.handle)) } }

    private fun leave() { if (app.visits.top === this) app.visits.pop() }

    private fun change(live: Live, choose: suspend () -> android.net.Uri?) {
        app.hide()
        live.actions.scope.launch {
            val uri = choose() ?: return@launch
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
            told(live, result, "Profile picture changed", "Couldn’t change your picture")
        }
    }

    private fun remove(live: Live) {
        app.hide()
        app.ask("Remove your profile picture?", "Your profile then has no picture.", "Remove") {
            photo = true
            live.actions.scope.launch {
                val result = try { live.actions.write("profilePhotoGone", "picture", JSONObject(), place) } finally { photo = false }
                live.actions.again(place)
                told(live, result, "Profile picture removed", "Couldn’t remove your picture")
            }
        }
    }

    private fun told(live: Live, result: Outcome, done: String, failed: String) {
        when (result) {
            Outcome.DONE -> { stale(live); app.tell(done, glyph = Icons.Check) }
            Outcome.FAILED -> app.tell(failed)
            else -> { stale(live); app.tell("Instagram didn’t confirm the picture", "Check on Instagram") { app.reveal(place, "Edit profile") } }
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
        }, close = true) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp).clickable(remember { MutableInteractionSource() }, null, !photo, role = Role.Button) { app.show { PhotoSheet(live) } }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(80.dp).clip(CircleShape)) {
                        Avatar(self?.avatar.orEmpty(), 80.dp)
                        if (photo) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Ring(size = 28.dp, color = OnPlate) }
                    }
                    Label(if (photo) "Changing your picture…" else "Change picture", Modifier.heightIn(min = 44.dp).wrapContentHeight(), 14.5f, if (photo) colors.quiet else colors.action, FontWeight.Bold)
                }
                AnimatedVisibility(problem.isNotEmpty(), enter = Motion.open, exit = Motion.shut) { Banner(problem, Icons.Warn, action = "Try again") { if (!saving) save(live) } }
                val form = form
                if (form == null) {
                    if (late.value) Blank("This didn’t load", "Instagram didn’t say what your profile has.", action = AGAIN, site = { app.reveal(place, "Edit profile") }) { late.value = false; app.scope.launch { live.actions.again(place) } }
                    else Placeholders(Modifier.padding(16.dp)) { fill -> repeat(4) { Spacer(Modifier.padding(bottom = 8.dp).size(72.dp, 12.dp).background(fill, Control)); Spacer(Modifier.padding(bottom = 18.dp).fillMaxWidth().height(46.dp).background(fill, Control)) } }
                    return@Column
                }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Elsewhere("Name", self?.name.orEmpty()) { app.reveal(Site.settings, "Name") }
                    Elsewhere("Username", self?.handle.orEmpty()) { app.reveal(Site.settings, "Username") }
                    Field(bio, "Bio", hint = "Say something about yourself", most = BIO, lines = 6, enabled = !saving)
                    val said = live.feeds.info("profile:${self?.handle.orEmpty().lowercase()}").value
                    Elsewhere("Pronouns", said?.optString("pronouns").orEmpty()) { app.reveal(Site.settings, "Pronouns") }
                    Elsewhere("Links", said?.optJSONArray("links")?.optJSONObject(0)?.optString("url")?.let(::plain).orEmpty()) { app.reveal(Site.settings, "Links") }
                    Label("Instagram opens its own page to change your name, username, pronouns and links.", Modifier.padding(bottom = 8.dp), 13, colors.quiet)
                }
                Go("Gender", if (gender == CUSTOM && own.isNotEmpty()) own else gender) { if (!saving) app.show { GenderSheet() } }
                if (form.suggest != null) Toggle("Show account suggestions", "Let your profile be suggested to others", suggest, !saving) { suggest = it }
                if (form.ai != null) Toggle("Show AI label on your profile", "For a profile that features a person made with AI", ai, !saving) { ai = it }
                Spacer(Modifier.height(24.dp))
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

    @Composable
    private fun GenderSheet() {
        SheetTitle("Gender")
        for (one in GENDERS) ChoiceRow(one, gender == one) { gender = one; if (one != CUSTOM) app.hide() }
        AnimatedVisibility(gender == CUSTOM, enter = Motion.open, exit = Motion.shut) { Field(custom, "Your gender", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), action = ImeAction.Done) { app.hide() } }
        Note("This isn’t shown on your profile.")
    }

    @Composable
    private fun PhotoSheet(live: Live) {
        SheetTitle("Profile picture")
        SheetRow("Choose a picture", Icons.Photo) { change(live) { app.picker.photo() } }
        if (app.picker.camera) SheetRow("Take a picture", Icons.Camera) { change(live) { app.picker.take() } }
        if (NOBODY.none { it in live.account.self?.avatar.orEmpty() }) SheetRow("Remove current picture", Icons.Trash, colors.danger) { remove(live) }
    }
}

/** Chooses the part of a photo that shows on the profile. */
@Stable
private class CropScreen(private val item: Item, private val use: () -> Unit) : Screen {
    override val key = "crop"
    override val place = null
    override val bare = true

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Profile picture", { Button("Use", Modifier.padding(end = 8.dp), small = true) { app.visits.pop(); use() } }, close = true) {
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
