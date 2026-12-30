package applet

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

private val hashtag = Regex("""#[\p{L}\p{N}_][\p{L}\p{N}_.]{0,99}""")

internal fun tagName(text: String) = text.trim().takeIf(hashtag::matches)?.drop(1)?.lowercase()
internal fun hiddenCaption(caption: String, hidden: Set<String>) = hidden.isNotEmpty() && '#' in caption &&
    Words.of(caption).spans.any { it.kind == "tag" && it.to.lowercase() in hidden }

/** Private shortcuts and filters. No website change is implied. */
internal class Library(private val store: Store) {
    constructor(prefs: SharedPreferences) : this(Store(prefs))
    private var scope = ""
    var counts by mutableStateOf(CountRules())
        private set

    fun localCounts(owner: String, hide: Boolean) {
        if (scope != ownerKey(owner) || !store.free()) return
        counts = counts.copy(local = hide)
        store.write { putBoolean("$scope.localCounts", hide) }
    }

    /** Separate from the switch on this phone. Only a site read or confirmed write can change this. */
    fun instagramCounts(owner: String, hide: Boolean) {
        if (scope != ownerKey(owner) || counts.instagram == hide || !store.free(asked = false)) return
        counts = counts.copy(instagram = hide)
        store.write { putBoolean("$scope.instagramCounts", hide) }
    }

    var words by mutableStateOf(PersonalWords())
        private set

    /** False when it was not kept. */
    fun saveWords(owner: String, next: PersonalWords): Boolean {
        if (scope != ownerKey(owner) || !store.free()) return false
        words = next
        store.write {
            putStringSet("$scope.words", next.entries)
            putBoolean("$scope.filterComments", next.comments)
            putBoolean("$scope.filterRequests", next.requests)
        }
        return true
    }

    var showSource by mutableStateOf(true)
        private set

    /** The panel itself always moves. Only what it does next time may not be kept. */
    fun showSource(owner: String, expanded: Boolean) {
        if (scope != ownerKey(owner)) return
        showSource = expanded
        if (!store.free()) return
        store.write { putBoolean("$scope.showSource", expanded) }
    }

    var sounds by mutableStateOf<List<SavedSound>>(emptyList())
        private set

    fun keepSound(owner: String, sound: SavedSound, saved: Boolean) {
        if (scope != ownerKey(owner) || !store.free(asked = false)) return
        val rest = sounds.filterNot { it.id == sound.id }
        sounds = if (saved) (listOf(sound) + rest).take(100) else rest
        store.write {
            putStringSet("$scope.sounds", sounds.mapIndexed { index, item -> "$index:${item.encode()}" }.toSet())
        }
    }

    /** What was searched for on this phone, the newest first. Instagram keeps only the people. */
    var searched by mutableStateOf<List<String>>(emptyList())
        private set

    private var tagCounts by mutableStateOf<Map<String, Long>>(emptyMap())
    fun postsFor(tag: String) = tagCounts[tag.lowercase()] ?: 0L

    private fun searched(next: List<String>, posts: Long = 0L) {
        if (scope.isEmpty() || !store.free(asked = false)) return
        searched = next
        val tags = next.mapNotNull(::tagName).toSet()
        tagCounts = tagCounts.filterKeys { it in tags }.toMutableMap().apply {
            if (posts > 0) next.firstOrNull()?.let(::tagName)?.let { put(it, posts) }
        }
        store.write {
            putStringSet("$scope.searched", next.mapIndexed { index, words -> "$index:$words" }.toSet())
            putStringSet("$scope.tagCounts", tagCounts.map { (tag, count) -> "$tag:$count" }.toSet())
        }
    }

    fun looked(words: String, posts: Long = 0L) = words.trim().take(200).let { new -> if (new.isNotEmpty()) searched((listOf(new) + searched.filterNot { it.equals(new, true) }).take(20), posts) }
    fun unlook(words: String) = searched(searched - words)
    fun unlook() = searched(emptyList())

    var places by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var followed by mutableStateOf<Set<String>>(emptySet())
        private set
    var hidden by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Accounts whose posts stay out of Home and Discover, by number. The value is the handle they had. */
    var away by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    /** Posts the reader did not want, the newest first. */
    var aside by mutableStateOf<List<Aside>>(emptyList())
        private set
    /** The same by number, since every row asks. */
    val asides by derivedStateOf { aside.mapTo(HashSet()) { it.id } }

    fun away(owner: String, who: Author, hide: Boolean): Boolean {
        if (scope != ownerKey(owner) || who.id.isEmpty() || !store.free()) return false
        away = if (hide) away + (who.id to who.handle) else away - who.id
        store.write { putStringSet("$scope.away", away.map { (id, handle) -> "$id:$handle" }.toSet()) }
        return true
    }

    fun aside(owner: String, post: Aside, hide: Boolean): Boolean {
        if (scope != ownerKey(owner) || !store.free()) return false
        val rest = aside.filterNot { it.id == post.id }
        aside = if (hide) (listOf(post) + rest).take(300) else rest
        store.write { putStringSet("$scope.aside", aside.mapIndexed { index, item -> "$index:${item.encode()}" }.toSet()) }
        return true
    }

    var pausedUntil by mutableLongStateOf(0L)
        private set

    fun pause(until: Long): Boolean {
        if (scope.isEmpty() || !store.free()) return false
        pausedUntil = until
        store.write { putLong("$scope.suggestions", until) }
        return true
    }

    fun bind(owner: String?) {
        scope = owner?.let(::ownerKey).orEmpty()
        fun on(name: String, usual: Boolean) = store.read(usual) { getBoolean("$scope.$name", usual) }
        fun read(name: String) = if (scope.isEmpty()) emptySet() else store.read(null) { getStringSet("$scope.$name", emptySet()) }.orEmpty().toSet()
        words = if (scope.isEmpty()) PersonalWords() else PersonalWords(
            entries = read("words"),
            comments = on("filterComments", true),
            requests = on("filterRequests", true)
        )
        counts = if (scope.isEmpty()) CountRules() else CountRules(
            local = on("localCounts", false),
            instagram = on("instagramCounts", false)
        )
        pausedUntil = if (scope.isEmpty()) 0L else store.read(0L) { getLong("$scope.suggestions", 0L) }
        showSource = scope.isEmpty() || on("showSource", true)
        sounds = read("sounds").sortedBy { it.substringBefore(':').toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { SavedSound.decode(it.substringAfter(':', "")) }.distinctBy { it.id }.take(100)
        searched = read("searched").sortedBy { it.substringBefore(':').toIntOrNull() ?: Int.MAX_VALUE }.map { it.substringAfter(':') }.filter(String::isNotBlank).take(20)
        val tags = searched.mapNotNull(::tagName).toSet()
        tagCounts = read("tagCounts").mapNotNull { record ->
            val tag = record.substringBefore(':')
            val count = record.substringAfter(':', "").toLongOrNull() ?: return@mapNotNull null
            if (tag in tags && count > 0) tag to count else null
        }.toMap()
        followed = read("followed")
        hidden = read("hidden")
        away = read("away").filter { it.substringBefore(':').isNotEmpty() }.associate { it.substringBefore(':') to it.substringAfter(':', "") }
        aside = read("aside").sortedBy { it.substringBefore(':').toIntOrNull() ?: Int.MAX_VALUE }.mapNotNull { Aside.decode(it.substringAfter(':', "")) }.distinctBy { it.id }
        places = read("places").mapNotNull { saved ->
            val id = saved.substringBefore(':')
            if (Site.hasLocation(id)) id to saved.substringAfter(':', "") else null
        }.toMap()
    }

    fun place(id: String, title: String?): Boolean {
        if (scope.isEmpty() || !Site.hasLocation(id) || !store.free()) return false
        places = if (title == null) places - id else places + (id to title.take(120))
        store.write { putStringSet("$scope.places", places.map { (key, value) -> "$key:$value" }.toSet()) }
        return true
    }

    fun tag(tag: String, follow: Boolean, hide: Boolean): Boolean {
        if (scope.isEmpty() || !hashtag.matches("#$tag") || !store.free()) return false
        followed = if (follow && !hide) followed + tag else followed - tag
        hidden = if (hide) hidden + tag else hidden - tag
        store.write { putStringSet("$scope.followed", followed); putStringSet("$scope.hidden", hidden) }
        return true
    }
}

internal const val PAUSE_LENGTH = 30L * 24 * 60 * 60 * 1000
internal fun suggestionsPaused(until: Long, now: Long) = until > now && until - now <= PAUSE_LENGTH

@Composable
internal fun SuggestionAction(app: App) {
    val before = app.library.pausedUntil
    val paused = suggestionsPaused(before, System.currentTimeMillis())
    SheetRow(if (paused) "Show suggested posts again" else "Pause suggested posts for 30 days", if (paused) Icons.Eye else Icons.Clock, note = "On this phone") {
        app.hide()
        if (app.fronted) {
            val until = if (paused) 0L else System.currentTimeMillis() + PAUSE_LENGTH
            val owner = app.live?.account?.verifiedScope
            if (app.library.pause(until)) app.undo(if (paused) "Suggested posts are back" else "Suggested posts paused until " + android.text.format.DateFormat.format("d MMMM", until)) {
                if (app.fronted && owner != null && app.live?.account?.verifiedScope == owner && app.library.pausedUntil == until)
                    app.library.pause(before)
            }
        }
    }
}

/** The places and tags kept on this phone. */
@Composable
internal fun LibrarySheet(app: App) {
    val library = app.library
    SheetTitle("Places and tags")
    if (!app.store.sound) return Unread(app)
    if (library.places.isEmpty() && library.followed.isEmpty() && library.hidden.isEmpty())
        return Note("Save a place or follow a tag and it shows here. The list stays on this phone.")
    if (library.places.isNotEmpty()) Section("Saved places")
    for ((id, title) in library.places.entries.sortedBy { it.value })
        Kept(title.ifBlank { "Place" }, Icons.Location, "Remove $title", { app.placeSaved(id, title, false) }) { app.hide(); app.location(id, title) }
    for ((name, tags) in listOf("Tags you follow" to library.followed, "Tags not shown on Home" to library.hidden)) {
        if (tags.isNotEmpty()) Section(name)
        for (tag in tags.sorted()) Kept(tag, Icons.Hash, "Remove #$tag", { app.changeTag(tag, false, false) }) { app.hide(); app.tag(tag) }
    }
    Note("Kept for this account on this phone.")
}

@Composable
private fun Kept(title: String, glyph: Glyph, drop: String, remove: () -> Unit, open: () -> Unit) =
    ItemRow(title, Modifier.clickable(role = Role.Button, onClick = open), lead = { Sign(glyph) }) { Tap(Icons.Close, drop, tint = colors.quiet, action = remove) }

internal fun App.placeSaved(id: String, title: String, save: Boolean) {
    hide()
    if (!fronted) return
    if (library.place(id, if (save) title else null)) undo(if (save) "Place saved on this phone" else "Place removed") {
        if (fronted) library.place(id, if (save) null else title)
    }
}

/** Following and hiding a tag are kept on this phone. Instagram isn’t told. */
internal fun App.changeTag(tag: String, follow: Boolean, hideTag: Boolean) {
    hide()
    if (!fronted) return
    val wasFollowed = tag in library.followed
    val wasHidden = tag in library.hidden
    if (library.tag(tag, follow, hideTag)) undo(when {
        hideTag -> "Posts with #$tag won’t show on Home"
        wasHidden -> "Posts with #$tag show on Home again"
        follow -> "Following #$tag on this phone"
        else -> "Unfollowed #$tag"
    }) { if (fronted) library.tag(tag, wasFollowed, wasHidden) }
}
