package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

fun App.edit(post: Post) { if (live != null) open(EditPostScreen(this, live!!.feeds.now(post))) }

/**
 * Changes to a post that is already shared. Only what the reader changed is sent.
 *
 * Instagram's own editor is opened on the second page as soon as this screen is, so saving has little left to wait for.
 */
@Stable
class EditPostScreen(private val app: App, private val post: Post) : Screen, Placed {
    override val key = "edit:${post.id}"
    override val place = null
    override val bare = true
    private val words = TextFieldState(post.caption)
    private val before = post.place.ifEmpty { null }?.let { Venue(post.placeId, it, "", "") }
    override var spot by mutableStateOf(before)
    /** Everyone who is asked to share the post and hasn’t answered, those from before included. */
    private val mates = mutableStateListOf<Author>().apply { addAll(post.invited) }
    private val fresh get() = mates.filter { who -> post.invited.none { it.id == who.id } }
    private val gone get() = post.invited.filter { who -> mates.none { it.id == who.id } }
    private val alts = post.shots.map { TextFieldState(it.alt) }
    /** Whether Instagram labels it as made with AI. Known once its editor is open. */
    private var labelled by mutableStateOf<Boolean?>(null)
    private var ai by mutableStateOf(false)
    private var stage by mutableStateOf(Stage.PREPARING)
    private var problem by mutableStateOf("")
    private var wanted = CompletableDeferred<Unit>()
    private val turn = Mutex()
    private var job: Job? = null
    private var asked by mutableStateOf(false)

    private val caption get() = words.text.trim().toString()
    private val told get() = alts.mapIndexed { index, text -> text.text.trim().toString().take(1_000).takeIf { it != post.shots[index].alt } }
    private val changed by derivedStateOf { caption != post.caption.trim() || spot?.id != before?.id || fresh.isNotEmpty() || gone.isNotEmpty() || told.any { it != null } || labelled != null && ai != labelled }

    override fun close(live: Live) { if (!asked) job?.cancel() }

    override fun back(): Boolean {
        if (!changed || asked) return false
        app.ask("Discard your changes?", "The post stays as it was.", "Discard") { app.visits.pop() }
        return true
    }

    private fun start(live: Live) {
        problem = ""
        stage = Stage.PREPARING
        wanted = CompletableDeferred()
        if (asked) wanted.complete(Unit)
        val composer = Composer(live)
        job = live.actions.scope.launch {
            try {
                live.desk.use(Site.post(post.code)) {
                    if (!composer.step("postEdit", place = "last")) throw Stop("Couldn’t open this post for changes")
                    val now = live.desk.upload.value.optBoolean("ai")
                    if (labelled == null) { labelled = now; ai = now }
                    stage = Stage.READY
                    wanted.await()
                    turn.withLock { save(live, composer) }
                } ?: throw Stop("Couldn’t reach Instagram’s editor")
            } catch (gone: CancellationException) { throw gone }
            catch (stop: Stop) { fail(stop.message.orEmpty()) }
        }
    }

    private suspend fun save(live: Live, composer: Composer) {
        stage = Stage.SHARING
        val spot = spot
        if (spot?.id != before?.id) if (spot == null) composer.unplace() else composer.place(spot)
        composer.invite(fresh, gone)
        composer.describe(told)
        if (ai != labelled) composer.switch("", listOf("Add AI label"), ai)
        if (caption != post.caption.trim()) composer.write(caption)
        if (!live.desk.prove()) throw Stop("Couldn’t reach your account")
        if (live.actions.submit("postDone", "desk", org.json.JSONObject(), DESK) == Outcome.FAILED) throw Stop("Couldn’t save the changes")
        when (withTimeoutOrNull(30_000) { live.desk.upload.first { it.optString("stage") in setOf("done", "failed") } }?.optString("stage")) {
            "done" -> {
                stage = Stage.DONE
                val shots = post.shots.mapIndexed { index, shot -> told[index]?.let { shot.copy(alt = it) } ?: shot }
                live.feeds.change(live.feeds.now(post).copy(caption = caption, place = spot?.name.orEmpty(), placeId = spot?.id.orEmpty(), shots = shots, invited = mates.toList(), edited = post.edited || caption != post.caption.trim(),
                    ai = if (ai == labelled) post.ai else if (ai) post.ai.ifEmpty { "AI info" } else ""))
                live.web.outdate(Site.profile(post.author.handle))
                live.web.outdate(Site.post(post.code))
                leave()
                app.tell("Your changes are saved", glyph = Icons.Check)
            }
            "failed" -> throw Stop("Instagram refused the changes")
            else -> { stage = Stage.UNSURE; leave(); app.tell("Instagram didn’t confirm your changes", "Check on Instagram") { app.reveal(Site.post(post.code), "Post") } }
        }
    }

    private fun leave() { if (app.visits.top === this) app.visits.pop() }

    private fun fail(why: String) {
        problem = why
        stage = Stage.FAILED
        if (!asked) return
        asked = false
        // The reader may have left while it was being saved. Nothing they wrote is lost.
        if (app.visits.top !== this) app.tell("Your changes aren’t saved", "Open") { app.open(this) }
    }

    override suspend fun places(words: String): List<Venue>? {
        if (snapshotFlow { stage }.first { it != Stage.PREPARING } != Stage.READY) return null
        return turn.withLock { app.live?.let { Composer(it).places(words) } }
    }
    override val waiting get() = stage == Stage.PREPARING

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(live) { if (job?.isActive != true && stage != Stage.DONE) start(live) }
        val size = caption.length
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            TopBar(app, if (post.film) "Edit reel" else "Edit post") {
                if (asked) Ring(Modifier.padding(end = 24.dp), 22.dp)
                else Button("Save", Modifier.padding(end = 8.dp), enabled = changed && size <= WORDS, small = true) { asked = true; if (stage == Stage.FAILED) start(live) else wanted.complete(Unit) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Box(Modifier.width(72.dp)) {
                        Face(post.shots.firstOrNull())
                        if (post.shots.size > 1) Label("${post.shots.size}", Modifier.align(Alignment.TopEnd).padding(4.dp).background(Color.Black.copy(alpha = .6f), CircleShape).padding(horizontal = 7.dp, vertical = 1.dp), 12, Color.White, FontWeight.Bold)
                    }
                    Typing(words, "Write a caption", Modifier.weight(1f).padding(start = 12.dp, top = 4.dp).heightIn(min = 84.dp), lines = 12, enabled = !asked, top = true)
                }
                Label("${WORDS - size}", Modifier.align(Alignment.End).padding(end = 16.dp, bottom = 8.dp), 13, if (size > WORDS) colors.danger else colors.quiet)
                if (stage == Stage.FAILED) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(problem, Modifier.weight(1f), 15, colors.danger)
                    Button("Try again", kind = Kind.LINE, small = true) { start(live) }
                }
                Divider()
                Step(if (spot == null) "Add a location" else "Location", spot?.name.orEmpty(), Icons.Location) { if (!asked) app.open(SpotScreen(app, this@EditPostScreen)) }
                Step("Invite others to share it", (post.with.map { it.handle } + mates.map { it.handle }).joinToString(), Icons.PersonAdd) { if (!asked) app.open(MatesScreen(app, mates, post.with)) }
                val photos = post.shots.indices.filter { post.shots[it].video.isEmpty() }
                if (photos.isNotEmpty()) Step("Describe the photos", "", Icons.Eye) { if (!asked) app.open(AltScreen(app, photos.map { index -> Described(alts[index]) { Face(post.shots[index]) } })) }
                Divider(Modifier.padding(vertical = 8.dp))
                Toggle("Label as made with AI", if (labelled == null) "Reading the current choice" else "Instagram asks for this on realistic pictures or sound made with AI", ai, labelled != null && !asked) { ai = it }
                Label("People tagged in the photos can be changed on Instagram.", Modifier.padding(16.dp), 13, colors.quiet)
            }
        }
    }

    @Composable
    private fun Face(shot: Shot?) = Picture(shot?.url(220).orEmpty(), 220, Modifier.size(72.dp, 72.dp / (shot?.ratio ?: 1f).coerceIn(.6f, 1.91f)), RoundedCornerShape(6.dp))
}
