package applet

import android.content.ActivityNotFoundException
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

    /** A new folder whose files another app can be given one by one. */
    suspend fun folder(): File = withContext(Dispatchers.IO) { File(room, UUID.randomUUID().toString()).apply { mkdirs() } }

    fun address(file: File): Uri = FileProvider.getUriForFile(context, authority, file)

    fun drop(folder: File) { io.launch { folder.deleteRecursively() } }

    private val room = File(activity.cacheDir, "camera")
    private val authority = activity.packageName + ".camera"
    private val context = activity.applicationContext
    private var shot: CompletableDeferred<Boolean>? = null
    private val snap = activity.registerForActivityResult(TakePicture()) { shot?.complete(it) }

    /** Whether the phone has a camera app that can take a picture for this one. */
    val camera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    /** A picture from the phone's own camera app, which this app never sees through itself. Each has a file of its own until [drop]. */
    suspend fun take(): Uri? {
        shot?.cancel()
        val file = withContext(Dispatchers.IO) { room.mkdirs(); File(room, "${UUID.randomUUID()}.jpg") }
        val uri = FileProvider.getUriForFile(context, authority, file)
        val next = CompletableDeferred<Boolean>().also { shot = it }
        try { snap.launch(uri) } catch (_: ActivityNotFoundException) { return null }
        val done = try { next.await() } catch (gone: CancellationException) { drop(uri); throw gone }
        if (!done) drop(uri)
        return uri.takeIf { done }
    }

    /** Deletes a picture of the camera that nothing needs any more. */
    fun drop(uri: Uri) { uri.lastPathSegment?.let { name -> io.launch { File(room, File(name).name).delete() } } }

    /** Deletes every one. Nothing that is still open was made with them. */
    /** What a day ago was given away or left behind. Anything newer may still be read by the app that got it. */
    fun sweep() { io.launch { room.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000) it.deleteRecursively() } } }
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

/** Puts a finished picture or video in the phone's gallery. False when the phone does not let the applet, or has no room. */
internal suspend fun Context.keep(file: File): Boolean =
    keep("Instagram ${System.currentTimeMillis()}.${file.extension}", if (file.extension == "mp4") "video/mp4" else "image/jpeg") { to -> file.inputStream().use { it.copyTo(to) } == file.length() }

/** [write] says whether all of it was written. The phone shows the file only once its row says that it is whole. */
suspend fun Context.keep(name: String, type: String, write: (OutputStream) -> Boolean): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 29) return@withContext false
    val files = contentResolver
    val about = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, type)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
    val made = try { files.insert(if (type.startsWith("video/")) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume), about) } catch (_: Exception) { null } ?: return@withContext false
    val done = try {
        files.openOutputStream(made)?.use(write) == true && files.update(made, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1
    } catch (_: Exception) { false }
    if (!done) runCatching { files.delete(made, null, null) }
    done
}

/** Everything that can be made. */
@Composable
fun CreateSheet(app: App) {
    SheetTitle("New")
    val live = app.live ?: return
    for (make in Make.entries) SheetRow(make.label, make.glyph) { app.make(make) }
    live.account.self?.let { self -> SheetRow("Highlight", Icons.Star, note = OPENS) { app.reveal(Site.profile(self.handle), "Instagram") } }
    SheetRow("Note", Icons.Chat) { app.hide(); app.note() }
    val drafts by produceState(0) { value = live.drafts.list()?.size ?: 0 }
    SheetRow("Drafts", Icons.Draft, value = if (drafts > 0) "$drafts" else "") { app.hide(); app.open(DraftsScreen(app)) }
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
private fun App.trouble(uri: Uri): String? = try {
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
    outbox.current?.let { last -> return tell("Decide about your last ${last.draft.name} first. It is at the top of Home.") }
    if (make == Make.STORY) return show { StoryStart(this@make) }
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
fun App.edit(draft: Draft) = open(when {
    draft.make == Make.STORY -> StoryEditor(this, draft)
    draft.reel -> ReelScreen(this, draft)
    draft.items.size > 1 -> OrderScreen(this, draft)
    else -> FrameScreen(this, draft)
})

/** Where the picture of a story comes from. */
@Composable
private fun StoryStart(app: App) {
    SheetTitle("New story")
    SheetRow("Choose a photo", Icons.Photo) { app.hide(); app.begin(Make.STORY) { app.items(Make.STORY, 1) } }
    if (app.picker.camera) SheetRow("Camera", Icons.Camera) { app.hide(); app.begin(Make.STORY) { listOfNotNull(app.picker.take()?.let { readItem(app.context, it, false) }) } }
    SheetRow("Text only", Icons.Text) { app.hide(); app.begin(Make.STORY) { listOfNotNull(app.blank()) } }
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
