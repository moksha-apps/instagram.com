package applet

import android.content.ActivityNotFoundException
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Android's own photo picker. It hands over only what the reader chose, so the applet needs no permission. */
class Picker(activity: ComponentActivity) {
    private var wait: CompletableDeferred<List<Uri>>? = null
    private val many = activity.registerForActivityResult(PickMultipleVisualMedia(20)) { wait?.complete(it) }
    private val one = activity.registerForActivityResult(PickVisualMedia()) { wait?.complete(listOfNotNull(it)) }

    /** Told how many files can be taken when the phone's picker hands over more. */
    var excess: (Int) -> Unit = {}

    suspend fun pick(make: Make, most: Int): List<Uri> {
        wait?.cancel()
        val next = CompletableDeferred<List<Uri>>().also { wait = it }
        val type = when (make) { Make.POST -> PickVisualMedia.ImageAndVideo; Make.REEL -> PickVisualMedia.VideoOnly; Make.STORY -> PickVisualMedia.ImageOnly }
        if (make == Make.POST && most > 1) many.launch(PickVisualMediaRequest(type, most, isOrderedSelection = true)) else one.launch(PickVisualMediaRequest(type))
        return next.await().also { if (it.size > most) excess(most) }.take(most)
    }

    private var answer: CompletableDeferred<Boolean>? = null
    private val permit = activity.registerForActivityResult(RequestPermission()) { answer?.complete(it) }

    /** Asks the reader for a permission of the phone, which answers by itself when it was given before. */
    suspend fun allow(permission: String): Boolean {
        answer?.cancel()
        val next = CompletableDeferred<Boolean>().also { answer = it }
        permit.launch(permission)
        return next.await()
    }

    suspend fun photo(): Uri? = pick(Make.STORY, 1).firstOrNull()

    /** A new folder whose files another app can be given one by one. It is in use until [drop]. */
    suspend fun folder(): File = File(room, UUID.randomUUID().toString()).also { used += it; withContext(Dispatchers.IO) { it.mkdirs() } }

    /**
     * Prepared files that nothing here uses any more. All of them are copies. One of an earlier run may still be open in
     * another app, so those count only after a while.
     */
    fun loose(): List<File> = (room.listFiles().orEmpty().toList() + File(context.cacheDir, "outgoing").listFiles().orEmpty())
        .filter { it.isDirectory && it !in used && it.lastModified() < System.currentTimeMillis() - 3_600_000 }

    fun address(file: File): Uri = FileProvider.getUriForFile(context, authority, file)

    /** Deletes a folder of [folder], or a picture of the camera that the reader sent or discarded. */
    fun drop(file: File) { used -= file; io.launch { file.deleteRecursively() } }

    private val used: MutableSet<File> = java.util.Collections.synchronizedSet(HashSet())
    private val room = File(activity.cacheDir, "camera")
    private val authority = activity.packageName + ".camera"
    private val context = activity.applicationContext
    private var shot: CompletableDeferred<Boolean>? = null
    private val snap = activity.registerForActivityResult(TakePicture()) { shot?.complete(it) }

    /** Whether the phone has a camera app that can take a picture for this one. */
    val camera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    /**
     * A picture from the phone's own camera app, which this app never sees through itself. It goes straight to [folder], where it
     * outlives the applet's own process, and stays there until [drop].
     */
    suspend fun take(folder: File): File? {
        shot?.cancel()
        val file = withContext(Dispatchers.IO) { folder.mkdirs(); File(folder, "${UUID.randomUUID()}.jpg") }
        val uri = FileProvider.getUriForFile(context, authority, file)
        val next = CompletableDeferred<Boolean>().also { shot = it }
        try { snap.launch(uri) } catch (_: ActivityNotFoundException) { return null }
        val done = try { next.await() } catch (gone: CancellationException) { throw gone }
        if (!done) drop(file)
        return file.takeIf { done }
    }

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

private fun Context.shots() = filesDir.resolve("shots")

/** Everything [owner] took with the camera in one account's place and neither sent nor discarded. */
internal fun Context.shotFolder(profile: String, owner: String): File = draftRoot(shots(), profile, owner)

/** The same for one chat, or for [STORY_SHOTS]. Null while nobody is proven. */
internal fun App.shots(use: String): File? = live?.account?.verifiedScope?.let { context.shotFolder(accounts.current, it).resolve(ownerKey(use)) }
internal const val STORY_SHOTS = "story"

/** The pictures in [folder] that the camera finished, the oldest first. */
internal suspend fun taken(folder: File): List<File> = withContext(Dispatchers.IO) { folder.listFiles().orEmpty().filter { it.isFile && it.length() > 0 }.sortedBy { it.lastModified() } }

/** One file for the gallery. [write] says whether all of it was written. */
internal class Piece(val name: String, val type: String, val write: (OutputStream) -> Boolean)

/** What became of [all] files that were to go in the gallery: [shown] are there, and of [unsure] the phone did not say. */
internal class Placed(val all: Int, val shown: Int, val unsure: Int) {
    val whole get() = shown == all
    /** What the reader is told. */
    val said get() = when {
        whole -> if (all == 1) "Saved to your photos" else "$all items saved to your photos"
        unsure > 0 -> "It isn’t certain what was saved. Look in your photos before you save again."
        shown > 0 -> "Only $shown of $all were saved to your photos."
        else -> "Couldn’t save to the gallery. Nothing was added to it."
    }
}

/** Puts finished pictures and videos in the phone's gallery. */
internal suspend fun Context.keepAll(files: List<File>): Placed {
    val now = System.currentTimeMillis()
    return keep(files.mapIndexed { index, file -> Piece("Instagram $now ${index + 1}.${file.extension}", if (file.extension == "mp4") "video/mp4" else "image/jpeg") { to -> file.inputStream().use { it.copyTo(to) } == file.length() } })
}

/**
 * Writes all of [pieces] before any of them shows, so a full phone or a lost file leaves nothing behind. Then the
 * phone shows them all in one step, or none of them, and is asked afterwards what it did.
 */
internal suspend fun Context.keep(pieces: List<Piece>): Placed = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 29) return@withContext Placed(pieces.size, 0, 0)
    val files = contentResolver
    val made = ArrayList<Uri>()
    var whole = false
    // A row that may still be there after this is one the reader has to look for.
    fun away(uri: Uri): Boolean = runCatching { files.delete(uri, null, null) }.getOrDefault(0) > 0 || pending(uri) == GONE
    try {
        for (piece in pieces) {
            ensureActive()
            val uri = stage(piece) ?: break
            made += uri
            if (runCatching { files.openOutputStream(uri)?.use(piece.write) }.getOrNull() != true) break
            if (made.size == pieces.size) whole = true
        }
    } finally { if (!whole) made.removeAll { pending(it) != SHOWN && away(it) } }
    if (!whole) return@withContext Placed(pieces.size, 0, made.size)
    // From here on some may show, so it is finished even if the page is gone.
    withContext(NonCancellable) {
        runCatching { files.applyBatch(MediaStore.AUTHORITY, ArrayList(made.map { ContentProviderOperation.newUpdate(it).withValue(MediaStore.MediaColumns.IS_PENDING, 0).withExpectedCount(1).build() })) }
        val after = made.map { pending(it) }
        if (after.all { it == SHOWN }) return@withContext Placed(pieces.size, pieces.size, 0)
        // Some of a set would look like all of it. These are copies made just now, so they go again. What the phone won't answer for stays, and is said.
        val left = made.indices.filter { after[it] != GONE && (after[it] == null || !away(made[it])) }
        val shown = left.count { after[it] == SHOWN }
        Placed(pieces.size, shown, left.size - shown)
    }
}

private const val SHOWN = 0
private const val WAITING = 1
private const val GONE = 2

/** A row for [piece] that no gallery shows yet. */
@androidx.annotation.RequiresApi(29)
private fun Context.stage(piece: Piece): Uri? {
    val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
    val about = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, piece.name)
        put(MediaStore.MediaColumns.MIME_TYPE, piece.type)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    return runCatching { contentResolver.insert(if (piece.type.startsWith("video/")) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume), about) }.getOrNull()
}

/** Whether [uri] shows, waits or is gone. Null when the phone doesn't say. */
@androidx.annotation.RequiresApi(29)
private fun Context.pending(uri: Uri): Int? = runCatching {
    contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_PENDING), null, null, null)?.use { if (it.moveToFirst()) if (it.getInt(0) == 0) SHOWN else WAITING else GONE }
}.getOrNull()

/** Everything that can be made. */
@Composable
fun CreateSheet(app: App) {
    SheetTitle("New")
    val live = app.live ?: return
    for (make in Make.entries) SheetRow(make.label, make.glyph) { app.make(make) }
    live.account.self?.let { self -> SheetRow("Highlight", Icons.Star, note = OPENS) { app.reveal(Site.profile(self.handle), "New highlight", "Press New under your profile details to start a highlight.") } }
    SheetRow("Note", Icons.Chat) { app.hide(); app.note() }
    SheetRow("Live", Icons.Video, note = "In Instagram’s app") { app.elsewhere("Go live", "A live video needs the camera window of Instagram’s own app. Press the plus there, then Live.", Site.home) }
    // How many there are says something about the reader too, so it waits for both pages, as the drafts themselves do.
    val owners = rememberOwners(app, live)
    var kept by remember(live, owners.matched) { mutableStateOf<Int?>(0) }
    LaunchedEffect(live, owners.matched) { if (owners.matched) kept = live.drafts.count() }
    SheetRow("Drafts", Icons.Draft, value = kept?.takeIf { it > 0 }?.toString().orEmpty(), note = if (kept == null) "Couldn’t read how many there are" else "") { app.hide(); app.open(DraftsScreen(app)) }
}

/** Reads the chosen files, a few at a time. When one cannot be posted, it says why and offers to choose again. */
suspend fun App.items(make: Make, most: Int): List<Item> {
    while (true) {
        val uris = picker.pick(make, most)
        val problem = withContext(Dispatchers.IO) { uris.firstNotNullOfOrNull(::trouble) }
        if (problem == null) {
            val read = uris.chunked(4).flatMap { part -> coroutineScope { part.map { async { readItem(context, it) } }.awaitAll() } }
            val lost = read.count { it == null }
            if (lost == 0) return read.filterNotNull()
            if (!again(if (read.size == 1) "This file can’t be opened" else "$lost of ${read.size} files can’t be opened", "The phone can’t read it. Use a JPG or PNG photo, or an MP4 video.")) return emptyList()
        } else if (!again("This file can’t be posted", problem)) return emptyList()
    }
}

/** What is wrong with a file before it is read, in words, or null. */
internal fun App.trouble(uri: Uri): String? = try {
    val files = context.contentResolver
    val type = files.getType(uri)
    val bytes = files.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    if (fileProblem(type, bytes) == null) null else {
        val kind = type?.substringAfter('/')?.uppercase()?.let { if (it == "QUICKTIME") "MOV" else it }.orEmpty()
        val size = if (bytes >= 1_000_000) "${bytes / 1_000_000} MB " else ""
        "Instagram takes JPG, PNG and MP4 up to 100 MB." + if (bytes <= 0) " This one is empty, or it isn’t on the phone yet." else if (kind.isEmpty()) "" else " This one is a $size$kind."
    }
} catch (_: java.io.IOException) { "It couldn’t be opened. It may have been moved or deleted." }
catch (_: SecurityException) { "The phone no longer lets the applet read it. Choose it again." }

private suspend fun App.again(title: String, text: String): Boolean {
    var chosen = false
    ask(title, text, "Choose another", no = "", danger = false) { chosen = true }
    val asked = question
    // A tap beside it or Back closes it too, and that means no.
    snapshotFlow { question }.first { it !== asked }
    return chosen
}

fun App.make(make: Make) {
    hide()
    outbox.current?.let { last -> return warn("Decide about your last ${last.draft.name} first. It is at the top of Home.") }
    if (make == Make.STORY) return show { StoryStart(this@make) }
    if (make == Make.POST) return open(PostPicker())
    begin(make) { items(make, 20) }
}

private fun App.begin(make: Make, read: suspend () -> List<Item>) {
    val actions = live?.actions ?: return
    actions.scope.launch {
        val items = read()
        if (items.isNotEmpty() && actions.same()) edit(Draft(make, items))
    }
}

/** Opens the first page for [draft], with everything that was already chosen in it. */
fun App.edit(draft: Draft) = open(editor(draft))

internal fun App.editor(draft: Draft): Making = when {
    draft.make == Make.STORY -> StoryEditor(this, draft)
    draft.reel -> ReelScreen(this, draft)
    draft.items.size > 1 -> OrderScreen(this, draft)
    else -> FrameScreen(this, draft)
}

/** Where the picture of a story comes from. */
@Composable
private fun StoryStart(app: App) {
    SheetTitle("New story")
    SheetRow("Choose a photo", Icons.Photo) { app.hide(); app.begin(Make.STORY) { app.items(Make.STORY, 1) } }
    val folder = app.shots(STORY_SHOTS)
    if (app.picker.camera && folder != null) SheetRow("Camera", Icons.Camera) { app.hide(); app.snapped { app.picker.take(folder) } }
    // The applet was closed before that picture became a story or was discarded.
    val last by produceState<File?>(null, folder) { value = folder?.let { taken(it) }?.lastOrNull() }
    last?.let { file -> SheetRow("Your last camera picture", Icons.Clock, note = "Not used yet") { app.hide(); app.snapped(true) { file } } }
    SheetRow("Text only", Icons.Text) { app.hide(); app.begin(Make.STORY) { listOfNotNull(app.blank()) } }
}

/** Begins a story with a picture of the camera, which stays on this phone until the story is kept or discarded. */
private fun App.snapped(held: Boolean = false, take: suspend () -> File?) {
    val actions = live?.actions ?: return
    actions.scope.launch {
        val file = take() ?: return@launch
        val item = readItem(context, Uri.fromFile(file), false) ?: return@launch warn("That picture couldn’t be read. It is kept on this phone.")
        if (actions.same()) edit(Draft(Make.STORY, listOf(item)).also { it.shot = file; it.held = held })
    }
}

/** A copy of a picture from the reader's own story. Copies that an earlier run left are cleared on the way. */
private suspend fun App.storyCopy(shot: Shot): File? {
    val folder = File(context.cacheDir, "own")
    withContext(Dispatchers.IO) { folder.listFiles()?.forEach { if (it.lastModified() < System.currentTimeMillis() - 86_400_000) it.delete() } }
    val file = File(folder, "${java.util.UUID.randomUUID()}.jpg")
    val url = (shot.pics.maxByOrNull { it.width } ?: return null).url
    return file.takeIf { images.copy(url, it) }
}

private const val COPY_MS = 60_000L

/** Puts a picture of the reader's own story in the gallery, while [chosen] still holds. */
internal suspend fun App.keepStory(shot: Shot, chosen: suspend () -> Boolean) {
    val file = withTimeoutOrNull(COPY_MS) { storyCopy(shot) } ?: return warn("Couldn’t load the picture. Nothing was saved.")
    try { if (chosen()) toGallery(listOf(file)) else warn("Nothing was saved. The story changed meanwhile.") }
    finally { withContext(NonCancellable + Dispatchers.IO) { file.delete() } }
}

/** Begins a post, or with [make] a story, with a picture the reader shared before. The editor opens only while [chosen] still holds, and never over another page. */
internal suspend fun App.repeatStory(shot: Shot, make: Make = Make.POST, chosen: suspend () -> Boolean) {
    val file = withTimeoutOrNull(COPY_MS) { storyCopy(shot) } ?: return warn("Couldn’t load the picture. Try again.")
    var given = false
    try {
        val item = readItem(context, Uri.fromFile(file), false) ?: return warn("That picture couldn’t be read")
        if (!chosen()) return
        given = true
        edit(Draft(make, listOf(item)).also { it.shot = file })
    } finally { if (!given) picker.drop(file) }
}

/** An empty picture, so that a story of words alone goes the same way as one with a photo. */
private suspend fun App.blank(): Item? {
    val file = withContext(Dispatchers.IO) {
        try {
            File(context.cacheDir, "blank.png").also { file ->
                val empty = Bitmap.createBitmap(Export.STORY, Export.STORY * 16 / 9, Bitmap.Config.ARGB_8888)
                file.outputStream().use { empty.compress(Bitmap.CompressFormat.PNG, 100, it) }
                empty.recycle()
            }
        } catch (_: java.io.IOException) { null }
    } ?: return null
    return readItem(context, Uri.fromFile(file), false)
}
