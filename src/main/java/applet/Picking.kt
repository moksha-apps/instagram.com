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
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Android's own photo picker. It hands over only what the reader chose, so the applet needs no permission. */
class Picker(activity: ComponentActivity) {
    private var wait: CompletableDeferred<List<Uri>>? = null
    private val many = activity.registerForActivityResult(PickMultipleVisualMedia(20)) { wait?.complete(it) }
    private val one = activity.registerForActivityResult(PickVisualMedia()) { wait?.complete(listOfNotNull(it)) }

    suspend fun pick(make: Make, most: Int): List<Uri> {
        wait?.cancel()
        val next = CompletableDeferred<List<Uri>>().also { wait = it }
        val type = when (make) { Make.POST -> PickVisualMedia.ImageAndVideo; Make.REEL -> PickVisualMedia.VideoOnly; Make.STORY -> PickVisualMedia.ImageOnly }
        if (make == Make.POST && most > 1) many.launch(PickVisualMediaRequest(type, most, isOrderedSelection = true)) else one.launch(PickVisualMediaRequest(type))
        return next.await().take(most)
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

    private val room = File(activity.cacheDir, "camera")
    private val authority = activity.packageName + ".camera"
    private val context = activity.applicationContext
    private var shot: CompletableDeferred<Boolean>? = null
    private val snap = activity.registerForActivityResult(TakePicture()) { shot?.complete(it) }

    /** Whether the phone has a camera app that can take a picture for this one. */
    val camera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    /** A picture from the phone's own camera app, which this app never sees through itself. The one before it is forgotten. */
    suspend fun take(): Uri? {
        shot?.cancel()
        val file = withContext(Dispatchers.IO) { room.deleteRecursively(); room.mkdirs(); File(room, "${System.currentTimeMillis()}.jpg") }
        val uri = FileProvider.getUriForFile(context, authority, file)
        val next = CompletableDeferred<Boolean>().also { shot = it }
        try { snap.launch(uri) } catch (_: ActivityNotFoundException) { return null }
        return uri.takeIf { next.await() }
    }
}

/** Puts a picture among the phone's photos. False when the phone does not let the applet, or has no room. */
suspend fun Context.keep(name: String, type: String, write: (OutputStream) -> Boolean): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 29) return@withContext false
    val about = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, type)
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val files = contentResolver
    val file = try { files.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), about) } catch (_: Exception) { null } ?: return@withContext false
    try {
        val written = files.openOutputStream(file)?.use(write) == true
        if (written) files.update(file, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) else files.delete(file, null, null)
        written
    } catch (_: Exception) { files.delete(file, null, null); false }
}

/** Everything that can be made. */
@Composable
fun CreateSheet(app: App) {
    SheetTitle("New")
    val live = app.live ?: return
    for (make in Make.entries) SheetRow(make.label, make.glyph) { app.make(make) }
    live.account.self?.let { self -> SheetRow("Highlight", Icons.Star, note = OPENS) { app.reveal(Site.profile(self.handle), "Instagram") } }
    SheetRow("Note", Icons.Chat) { app.hide(); app.note() }
    SheetRow("Live", Icons.Globe, note = OPENS) { app.reveal(Site.home, "Instagram") }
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
    outbox.current?.let { last ->
        if (last.busy) return tell("Your last ${last.draft.name} is still being shared")
        if (last.asked) return ask("Discard the ${last.draft.name} that isn’t shared?", "Its pictures and what you wrote will be lost.", "Discard") { outbox.discard(); make(make) }
    }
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
