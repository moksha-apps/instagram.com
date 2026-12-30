package applet

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.json.JSONObject

/** How many seconds a story lasts. */
internal const val LASTING = 86_400L

/** Something on a slide that leads somewhere. Its place is a part of the picture, from its middle, or nothing. */
@Immutable
internal data class Sticker(val kind: String, val to: String, val x: Float, val y: Float, val width: Float, val height: Float) {
    val placed get() = width > 0f
    val label get() = when (kind) {
        "person" -> to
        "place" -> "See place"
        "post" -> "See post"
        "reel" -> "Watch full reel"
        else -> "Visit " + plain(to).substringBefore('/')
    }
    val glyph get() = when (kind) { "person" -> Icons.At; "place" -> Icons.Location; "post" -> Icons.Grid; "reel" -> Icons.Reels; else -> Icons.Link }
}

@Immutable
internal class Slide(json: JSONObject, lasting: Boolean = false) {
    val id: String = json.getString("id")
    val at = json.optLong("at")
    private val until = json.optLong("until")
    /** The second in which it goes, a day after it came when Instagram does not say. 0 for a slide of a highlight, which stays. */
    val end = if (lasting) 0 else until.takeIf { it > 0 } ?: if (at > 0) at + LASTING else 0
    val over get() = end > 0 && end <= System.currentTimeMillis() / 1000
    val shot = Read.shot(json.getJSONObject("shot"))
    val film get() = shot.video.isNotEmpty()
    /** The film itself, by its number and its file. An address that was only signed again is the same film, and another file under the same number is another one. */
    val clip = shot.id + " " + Images.name(shot.video)
    val stickers = json.optJSONArray("marks").items { Sticker(it.getString("kind"), it.getString("to"), it.optDouble("x", .0).toFloat(), it.optDouble("y", .0).toFloat(), it.optDouble("w", .0).toFloat(), it.optDouble("h", .0).toFloat()) }
    val liked = json.optBoolean("liked")
    val reply = json.optBoolean("reply")
    val noShare = json.optBoolean("noShare")
    /** Instagram says that it may be used again. Saying nothing is no permission. */
    val reusable = json.optBoolean("reusable")
    val paid = json.optBoolean("paid")
    val ai: String = json.optString("ai")
    val credit: String = json.optString("credit")
    val music = json.optJSONObject("music")?.let { listOf(it.optString("by"), it.optString("title")).filter(String::isNotEmpty).joinToString(" · ") }.orEmpty()
}

/**
 * The stories of one person, or one highlight. [latest] is the second of the newest one, as far as the ring that was tapped knows, and
 * [told] the millisecond in which Instagram drew that ring. Both are 0 when unknown. Its place says until when there is one.
 */
@Stable
class Reel(val name: String, val face: String, val handle: String, val place: Place, val seen: Long, val highlight: Boolean, val latest: Long = 0, internal val told: Long = 0) {
    /** Which slide is shown. Below zero until the slides are known. */
    var spot by mutableIntStateOf(-1)
    /** The slide on the screen, by its number. */
    internal var now: String? = null
    /** When it was asked for last, in milliseconds. */
    internal var since by mutableLongStateOf(0L)
    /** The reader may have changed it on Instagram, so it is asked for again when they go on. */
    internal var stale = false
    /** How often the reader asked. Each time starts the wait for an answer again. */
    internal var tries by mutableIntStateOf(0)
}

/**
 * Whether there is nothing to see any more, so that Instagram is not asked. That is certain past the time on the ring. It is also so when
 * Instagram had nothing the last time, unless the ring is newer than that answer.
 */
internal fun Reel.gone(listing: Listing): Boolean {
    if (place.over) return true
    val slides = listing.rows.filter { it.kind == "slide" }.map { Slide(it.data, highlight) }
    if (!listing.known || slides.any { !it.over }) return false
    if (since > 0 && listing.since(since)) return true
    return if (slides.isEmpty()) latest * 1000 <= listing.at && told <= listing.at else latest <= slides.maxOf { it.at }
}

/** Whether this is [self]'s own, by the number Instagram gives for the owner. A name can belong to somebody else by now, so without the number it is not. */
internal fun Reel.mine(rows: List<Entry>, self: String?): Boolean {
    if (self.isNullOrEmpty()) return false
    val owner = rows.find { it.kind == "reel" }?.data?.optJSONObject("who")?.optString("id")
    return owner == self && (highlight || place.list.substringAfter(':') == self)
}

/** What the reader did with stories, shown everywhere at once and kept when a story is opened again. */
@Stable
class Looked {
    /** The time of the newest slide seen, for each person. */
    val seen = mutableStateMapOf<String, Long>()
    fun see(person: String, at: Long) { if (at > (seen[person] ?: 0)) seen[person] = at }
    fun clear() { seen.clear() }
}

internal fun Sticker.middle(width: Int, height: Int, frame: Size) = Offset((width - frame.width) / 2 + x * frame.width, (height - frame.height) / 2 + y * frame.height)

internal fun App.go(mark: Sticker) = when (mark.kind) {
    "person" -> person(mark.to)
    "place" -> location(mark.to, "")
    "post", "reel" -> if (Site.isCode(mark.to)) open(PostScreen(mark.to, null)) else warn("This post isn’t available.")
    else -> link(mark.to)
}
