package applet

import androidx.compose.runtime.*
import java.util.Calendar
import org.json.JSONObject

/** Someone in a chat. [fbid] is the number Direct knows them by. */
@Immutable
class Mate(json: JSONObject) {
    val who = Read.author(json)
    val fbid: String = json.optString("fbid")
    val name: String = json.optString("nick").ifEmpty { who.name.ifEmpty { who.handle } }
}

/** A chat as a list of chats shows it. */
@Immutable
class Talk(val key: String, json: JSONObject) {
    constructor(row: Entry) : this(row.key, row.data)
    val mates: List<Mate> = json.optJSONArray("users").items(::Mate)
    val group = json.optBoolean("group")
    val title: String = json.optString("title").takeIf { group && it.isNotEmpty() } ?: mates.joinToString { it.name }.ifEmpty { "Chat" }
    val faces: List<String> = json.optString("image").let { if (it.isNotEmpty()) listOf(it) else mates.take(2).map { mate -> mate.who.avatar } }
    val muted = json.optBoolean("muted")
    val pinned = json.optBoolean("pin")
    val unread = json.optBoolean("unread")
    val folder = json.optString("folder")
    val mine = json.optBoolean("mine")
    val at = json.optLong("at")
    val text: String = json.optString("text")
    /** Why Instagram did not take the last message, as its own number. */
    val refused = json.optInt("refused")
    val seen: JSONObject? = json.optJSONObject("seen")
}

@Immutable
class Card(json: JSONObject) {
    val pic: String = json.optString("u")
    val width = json.optInt("w")
    val height = json.optInt("h")
    val icon: String = json.optString("icon")
    val title: String = json.optString("title")
    val about: String = json.optString("about")
    val label: String = json.optString("label")
    val to: String = json.optString("to")
    val blank get() = pic.isEmpty() && title.isEmpty() && about.isEmpty() && label.isEmpty()
}

/** One message. */
@Immutable
class Line(row: Entry) {
    val id = row.key
    val at = row.data.optLong("at")
    val by: String = row.data.optString("by")
    val mine = row.data.optBoolean("mine")
    val kind: String = row.data.optString("kind")
    val text: String = row.data.optString("text")
    val words = Words.of(text)
    val card = row.data.optJSONObject("card")?.let(::Card)
    val files = row.data.optJSONObject("files")
    val shots = shots(row.data)
    /** Photos of the same message that did not fit in the answer. */
    val left = row.data.optInt("left")
    val spoken = row.data.optJSONObject("voice")?.let(::Spoken)
    val moving = row.data.optJSONObject("moving")?.let(::Moving)
    val song = row.data.optJSONObject("song")?.let(::Song)
    val reactions: List<Pair<String, String>> = row.data.optJSONArray("reactions").items { it.optString("e") to it.optString("by") }
    val forwarded = row.data.optBoolean("forwarded")
    val pinned = row.data.optBoolean("pinned")
    val edited = row.data.optBoolean("edited")
    val gone = row.data.optBoolean("gone")
    val replyTo: String = row.data.optJSONObject("reply")?.optString("id").orEmpty()
    val replyBy: String = row.data.optJSONObject("reply")?.optString("by").orEmpty()
    val replyText: String = row.data.optJSONObject("reply")?.optString("text").orEmpty()
    /** What a quote of it says. */
    val brief get() = text.ifEmpty { card?.title.orEmpty().ifEmpty { when {
        shots.isNotEmpty() -> if (shots.size > 1) "${shots.size + left} photos and videos" else if (shots[0].video.isEmpty()) "Photo" else "Video"
        spoken != null -> "Voice message"
        moving != null -> if (moving.sticker) "Sticker" else "GIF"
        song != null -> "Song: ${song.title}"
        card?.blank == true -> "Unavailable"
        else -> "Attachment"
    } } }
}

/** A message on its way. [before] holds the messages that were there already when it was sent, to tell the new one from them. */
internal class Unsent(val key: String, val text: String, val to: Line?) {
    var before: Set<String>? = null
    var state by mutableStateOf(Outcome.CHANGED)
    val first = "Sending…"
    var stage by mutableStateOf(first)
}

/** One file chosen for a chat. [shot] is its own file from the camera. */
internal data class Staged(val item: Item, val shot: java.io.File?)

/** One set of files of one chat on its way to Instagram's app. [files] stays as the reader agreed to it: taking one away ends it. */
@androidx.compose.runtime.Stable
internal class Packet(val files: List<Staged>, val scope: String) {
    var stage by mutableStateOf(Stage.PREPARING)
    /** Instagram's app was not there, or took nothing. */
    var refused by mutableStateOf(false)
    var folder: java.io.File? = null
    var made = emptyList<java.io.File>()
    var job: kotlinx.coroutines.Job? = null

    fun end(picker: Picker) { job?.cancel(); folder?.let(picker::drop); folder = null; made = emptyList() }
}

/** The most files a chat takes at once. */
internal const val MOST = 10

/** A message in its place: whether it opens or ends a run by one person, and the time above it. */
internal class Held(val line: Line, val first: Boolean, val last: Boolean, val time: String)

internal val FACES = listOf("❤️", "😂", "😮", "😢", "😡", "👍")
/** What each of [FACES] is called aloud. */
internal val WORDED = listOf("a heart", "laughter", "surprise", "tears", "anger", "a thumbs up")
/** The longest message Instagram takes. */
internal const val MESSAGE_MOST = 1_000
private const val HOUR = 3_600_000L

internal fun sameFace(one: String, other: String) = one.replace("\uFE0F", "") == other.replace("\uFE0F", "")

/** How many of the others have read as far as [line]. */
internal fun Talk.saw(line: Line) = seen?.let { seen -> seen.keys().asSequence().count { seen.optLong(it) >= line.at } } ?: 0

/** One to three emoji alone are drawn large. */
internal fun big(text: String) = text.isNotEmpty() && text.length <= 12 && text.codePoints().allMatch { it > 0x2190 && !Character.isLetterOrDigit(it) || it == 0x200D || it == 0xFE0F } && text.codePoints().filter { it > 0x2190 && it != 0xFE0F && it !in 0x1F3FB..0x1F3FF }.count() <= 3

/** [lines] come newest first and stay so. */
internal fun arrange(lines: List<Line>): List<Held> = lines.mapIndexed { index, line ->
    val above = lines.getOrNull(index + 1)
    val below = lines.getOrNull(index - 1)
    val time = if (above == null || line.at - above.at > HOUR || day(line.at) != day(above.at)) stamp(line.at) else ""
    fun together(one: Line, other: Line) = one.by == other.by && one.kind != "system" && other.kind != "system" && other.at - one.at < HOUR / 12 && day(one.at) == day(other.at)
    Held(line, above == null || !together(above, line), below == null || !together(line, below), time)
}

private fun day(at: Long): Int = Calendar.getInstance().run { timeInMillis = at; get(Calendar.YEAR) * 1_000 + get(Calendar.DAY_OF_YEAR) }

private fun stamp(at: Long): String {
    val now = System.currentTimeMillis()
    return when {
        day(at) == day(now) -> "Today " + date("jmm", at)
        day(at) == day(now - 24 * HOUR) -> "Yesterday " + date("jmm", at)
        now - at < 6 * 24 * HOUR -> date("EEEEjmm", at)
        else -> date(if (now - at < 300 * 24 * HOUR) "dMMMjmm" else "dMMMyyyyjmm", at)
    }
}
