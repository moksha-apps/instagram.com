package applet

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.json.JSONObject

/** Something on a slide that leads somewhere. Its place is a part of the picture, from its middle, or nothing. */
@Immutable
internal class Sticker(val kind: String, val to: String, val x: Float, val y: Float, val width: Float, val height: Float) {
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
internal class Slide(json: JSONObject) {
    val id: String = json.getString("id")
    val at = json.optLong("at")
    val until = json.optLong("until")
    val shot = Read.shot(json.getJSONObject("shot"))
    val film get() = shot.video.isNotEmpty()
    val stickers = json.optJSONArray("marks").items { Sticker(it.getString("kind"), it.getString("to"), it.optDouble("x", .0).toFloat(), it.optDouble("y", .0).toFloat(), it.optDouble("w", .0).toFloat(), it.optDouble("h", .0).toFloat()) }
    val liked = json.optBoolean("liked")
    val reply = json.optBoolean("reply")
    val noShare = json.optBoolean("noShare")
    val paid = json.optBoolean("paid")
    val ai: String = json.optString("ai")
    val credit: String = json.optString("credit")
    val music = json.optJSONObject("music")?.let { listOf(it.optString("by"), it.optString("title")).filter(String::isNotEmpty).joinToString(" · ") }.orEmpty()
}

/** The stories of one person, or one highlight. */
@Stable
class Reel(val name: String, val face: String, val handle: String, val place: Place, val seen: Long, val highlight: Boolean) {
    /** Which slide is shown. Below zero until the slides are known. */
    var spot by mutableIntStateOf(-1)
}

/** What the reader did with stories, shown everywhere at once and kept when a story is opened again. */
@Stable
class Looked {
    /** The time of the newest slide seen, for each person. */
    val seen = mutableStateMapOf<String, Long>()
    val hearts = mutableStateMapOf<String, Boolean>()
    fun see(person: String, at: Long) { if (at > (seen[person] ?: 0)) seen[person] = at }
    fun clear() { seen.clear(); hearts.clear() }
}

internal fun Actions.heart(slide: String, on: Boolean, place: Place) =
    wish("story $slide", on, {}, { feeds.looked.hearts[slide] = it }, { now ->
        web.at(place) {
            when (find("story", slide)) {
                0 -> Outcome.FAILED
                if (now) 2 else 1 -> Outcome.DONE
                else -> submit("setStoryLiked", "story $slide", JSONObject().put("id", slide).put("on", now))
            }
        } ?: Outcome.FAILED
    }) { result, held ->
        feeds.looked.hearts[slide] = held
        tell(if (result == Outcome.FAILED) "Couldn’t ${if (on) "like" else "unlike"} this story" else "Not confirmed by Instagram", null) {}
    }

internal fun Sticker.middle(width: Int, height: Int, frame: Size) = Offset((width - frame.width) / 2 + x * frame.width, (height - frame.height) / 2 + y * frame.height)

internal fun App.go(mark: Sticker) = when (mark.kind) {
    "person" -> person(mark.to)
    "place" -> location(mark.to, "")
    "post", "reel" -> if (Site.isCode(mark.to)) open(PostScreen(mark.to, null)) else tell("This post isn’t available.")
    else -> link(mark.to)
}
