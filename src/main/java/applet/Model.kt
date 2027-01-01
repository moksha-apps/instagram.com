package applet

import android.text.format.DateFormat
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** [locked] is null while Instagram has not said whether the account is private. [story] is when their newest story was posted, or 0. [note] is why Instagram shows them. */
@Immutable
class Author(val id: String, val handle: String, val name: String, val avatar: String, val verified: Boolean, val locked: Boolean?, val story: Long, val note: String, val bond: JSONObject?)

/**
 * What the reader changed just now, by name. A list or page asked for before Instagram knew of the change can still arrive
 * after Instagram confirmed it, and says how things were. So only what was asked for later counts.
 */
class Recent {
    private val since = HashMap<String, Long>()
    /** Whether the reader's own change is newer than an answer that was [asked] for then. A clock that was set back ends this. */
    fun beats(name: String, asked: Long): Boolean {
        val changed = since[name] ?: return false
        return changed == Long.MAX_VALUE || asked <= changed && changed <= System.currentTimeMillis()
    }
    /** [on] while the answer is awaited, and then false. */
    fun set(names: List<String>, on: Boolean) = names.forEach { since[it] = if (on) Long.MAX_VALUE else System.currentTimeMillis() }
    /** Instagram did not confirm it, so whatever it says next counts. */
    fun drop(names: List<String>) = names.forEach(since::remove)
}

/** What the reader and another person are to each other. Every button for that person shows this one. */
@Stable
class Bond {
    var sendingFollow by mutableStateOf(false)
    /** What Instagram has said something about, by name. Anything else is unknown, and shows as off here without being a no. */
    private var told by mutableStateOf(emptySet<String>())
    fun knows(fact: String) = fact in told
    fun learn(vararg facts: String) { if (!told.containsAll(facts.asList())) told = told + facts }
    /** Whether it is known if the reader follows them. */
    val known get() = knows("following")
    /** Instagram said that the reader doesn't follow them. */
    val denied get() = !following && (known || requested)
    var following by mutableStateOf(false)
    var requested by mutableStateOf(false)
    var follower by mutableStateOf(false)
    var asks by mutableStateOf(false)
    var favorite by mutableStateOf(false)
    var close by mutableStateOf(false)
    var restricted by mutableStateOf(false)
    var blocking by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var mutedStories by mutableStateOf(false)
    /** Whether their account is private, or null while Instagram has not said so together with the time. */
    var locked by mutableStateOf<Boolean?>(null)
    /** When the website asked for the answer that each fact here is from, or 0 for an answer without a time. */
    private val dates = HashMap<String, Long>()
    /** Bind Undo to this change only, even when a newer relationship arrives for the same person. */
    internal val followedAt get() = confirmedFollow(dates["following"], following, requested, blocking)
    /**
     * When Instagram last said something that takes a story away: the reader blocked them, or their account isn't known to be public and the reader
     * doesn't follow them. The first time that is said counts as much as a change. Nothing of a story from before that is shown again.
     */
    internal var refused by mutableLongStateOf(0L)
        private set
    /** A private profile can already have a pending request even when the reader does not follow it. */
    fun canFollow(who: Author) = known && !following && !requested && !blocking &&
        (locks(who) == false || knows("requested"))

    /**
     * Takes what Instagram said. It says only some of it in each place, and the rest stays as it was. Answers come in any order, so for each
     * fact the one asked for last counts. Of two asked for at once the [strict] one does, which shows the reader less.
     */
    fun take(json: JSONObject) {
        val asked = json.optLong("at")
        val refusing = denied
        val closed = locked == true
        fun told(name: String, strict: Boolean? = null, set: (Boolean) -> Unit) {
            if (!json.has(name)) return
            val on = json.optInt(name) == 1 || json.optBoolean(name)
            // A clock that was set back ends an older time.
            val last = dates[name]?.takeIf { it <= System.currentTimeMillis() }
            if (last != null && (asked < last || asked == last && strict == !on)) return
            dates[name] = asked
            set(on)
            learn(name)
        }
        told("following", false) { following = it }; told("requested", true) { requested = it }
        told("blocking", true) { blocking = it }; told("private", true) { locked = it }
        told("follower") { follower = it }; told("asks") { asks = it }; told("favorite") { favorite = it }; told("close") { close = it }
        told("restricted") { restricted = it }; told("muted") { muted = it }; told("mutedStories") { mutedStories = it }
        // Nobody is followed and asked at once. The later of the two answers ended the other.
        if (following && requested) {
            val request = dates["requested"] ?: 0L
            val follow = dates["following"] ?: 0L
            if (request >= follow) { following = false; dates["following"] = request } else { requested = false; dates["requested"] = follow }
        }
        fun new(fact: String) = json.has(fact) && dates[fact] == asked
        val told = new("private") || new("following") || new("requested")
        // That an account is private is said with every row, so on its own only the first time counts.
        if (new("blocking") && blocking || locked == true && !following && (denied && told || !closed) || locked != false && denied && !refusing)
            refused = maxOf(refused, if (asked > 0) asked else System.currentTimeMillis(), if (denied) dates["following"] ?: 0L else 0L)
    }

    /** Whether [who] has a private account. A row or a profile read before may say otherwise than what Instagram said since. */
    fun locks(who: Author?) = locked ?: who?.locked
}

internal fun confirmedFollow(at: Long?, following: Boolean, requested: Boolean, blocking: Boolean) =
    at?.takeIf { it > 0L && following && !requested && !blocking }

/** Text with links in it. */
@Immutable
class Words(val text: String, val spans: List<Span>) {
    private var styled: AnnotatedString? = null
    private var styledFor: Pair<Color, Color>? = null

    /** The text with its links coloured. Kept, because a list asks for it again on every return to a row. */
    fun styled(link: Color, quiet: Color): AnnotatedString {
        styled?.takeIf { styledFor == link to quiet }?.let { return it }
        return buildAnnotatedString {
            append(text)
            for (span in spans) addStyle(when (span.kind) { "author" -> SpanStyle(fontWeight = FontWeight.Bold); "time" -> SpanStyle(quiet); else -> SpanStyle(link) }, span.start, span.end)
        }.also { styled = it; styledFor = link to quiet }
    }

    fun linkAt(offset: Int) = spans.find { it.to.isNotEmpty() && offset >= it.start && offset < it.end }

    companion object {
        private val marks = Regex("""(?<![\w@#/.])([@#])([\p{L}\p{N}_][\p{L}\p{N}_.]*)|https?://[^\s]+""")

        /** Instagram sends plain text, so names, tags and addresses are found here. [author] starts the text when given. */
        fun of(text: String, author: String = ""): Words {
            val lead = if (author.isEmpty()) "" else "$author "
            val found = marks.findAll(text).mapNotNull { match ->
                val mark = match.groupValues[1]
                val word = match.value.trimEnd('.', ',', ')', '!', '?', ':', ';')
                val to = word.drop(mark.length)
                if (mark == "@" && !Site.isName(to)) null
                else Span(lead.length + match.range.first, lead.length + match.range.first + word.length, when (mark) { "@" -> "person"; "#" -> "tag"; else -> "link" }, to)
            }.toList()
            return Words(lead + text, if (author.isEmpty()) found else listOf(Span(0, author.length, "author", author)) + found)
        }
    }
}

@Immutable
class Span(val start: Int, val end: Int, val kind: String, val to: String)

@Immutable
class Pic(val url: String, val width: Int, val height: Int)

@Immutable
class Tagged(val handle: String, val x: Float, val y: Float)

/** One picture or video of a post. */
@Immutable
data class Shot(val id: String, val width: Int, val height: Int, val alt: String, val pics: List<Pic>, val video: String, val seconds: Double, val silent: Boolean, val tags: List<Tagged>, val qualities: List<Pic> = emptyList()) {
    /** Some lists leave out the size of the original, while every picture made from it still has the same shape. */
    val ratio get() = if (width > 0 && height > 0) width.toFloat() / height
        else pics.firstOrNull { it.width > 0 && it.height > 0 }?.let { it.width.toFloat() / it.height } ?: 1f
    /** The smallest picture that covers [pixels], or the largest there is. */
    fun url(pixels: Int): String = (pics.lastOrNull { it.width >= pixels } ?: pics.firstOrNull())?.url.orEmpty()
}

@Immutable
class Offer(val id: String, val title: String, val label: String, val link: String, val action: String)

@Immutable
class Sound(val id: String, val title: String, val by: String, val cover: String) {
    /** The title, then who made it. */
    val line get() = listOf(title, by).filter(String::isNotEmpty).joinToString(" · ")
}

private val spaces = Regex("\\s+")

/** A post as the website sent it. What the reader changes since then lives in [Mark]. A [scant] one came without its date and without what the reader did with it. [asked] is when the website asked for it. */
@Immutable
data class Post(val id: String, val code: String, val kind: String, val author: Author, val at: Long, val caption: String, val shots: List<Shot>, val likes: Long, val comments: Long, val reposts: Long,
           val shares: Long, val plays: Long, val liked: Boolean, val saved: Boolean, val reposted: Boolean, val hidden: Boolean, val noComments: Boolean, val noShare: Boolean, val paid: Boolean,
           val ai: String, val pinned: Boolean, val suggested: Boolean, val edited: Boolean, val tall: Boolean, val place: String, val placeId: String, val sound: Sound?, val with: List<Author>, val invited: List<Author>,
           val known: List<String>, val likers: List<String>, val start: Int, val offer: Offer?, val scant: Boolean = false, val captionId: String = "", val foreign: Boolean = false, val asked: Long = 0, val followedLikers: List<String> = emptyList(), val viewerLimited: Boolean = false, val reusable: Boolean = false) {
    val words: Words by lazy(LazyThreadSafetyMode.NONE) { Words.of(caption, author.handle) }
    /** The caption on one line, so two lines of a list show as many of its words as fit. */
    val brief: Words by lazy(LazyThreadSafetyMode.NONE) { Words.of(caption.take(300).replace(spaces, " "), author.handle) }
    val cover get() = shots.firstOrNull()
    val film get() = shots.size == 1 && shots[0].video.isNotEmpty()
    /** Whether it is a video, also when its address is not known yet. */
    val moving get() = film || kind == "reel" || kind == "video"
    /** Width over height of the frame in a list, where a tall picture is cut to 4:5. An album keeps one frame for all. */
    val frame get() = (cover?.ratio ?: 1f).coerceIn(.8f, 1.91f)
}

/** What the reader sees on a post's buttons. It changes at once and goes back when Instagram refuses. */
@Stable
class Mark {
    var liked by mutableStateOf(false)
    var likes by mutableLongStateOf(0L)
    // A different list may omit the restriction on a partial copy of this post.
    var restricted by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
    /** Whether the reader saved it or took it out since the applet started. */
    var decided = false
    var reposted by mutableStateOf(false)
    var reposts by mutableLongStateOf(0L)
    var comments by mutableLongStateOf(0L)
    /** Counts likes made here, so the burst plays for a tap and never while scrolling. */
    var burst by mutableIntStateOf(0)
    /** Which picture of an album is shown, kept while the row is off screen. */
    var slide by mutableIntStateOf(0)
    var busy by mutableStateOf(emptySet<String>())
    val recent = Recent()
    /** Null while the post is in the feed. Empty once the reader does not want it, and then why. */
    var out by mutableStateOf<String?>(null)

    /** Instagram says so now, on the post's own page or in its answer to the reader. */
    fun saved(on: Boolean) { saved = on; decided = true; recent.set(listOf(SAVED), false) }

    fun take(post: Post) {
        if (post.hidden) restricted = true
        comments = maxOf(comments, post.comments)
        if (post.scant) {
            likes = maxOf(likes, post.likes)
            // Such a list can be older than what the reader did since.
            if (post.saved && !decided) saved = true
            return
        }
        if (!recent.beats("setLiked", post.asked)) { liked = post.liked; likes = post.likes }
        if (!recent.beats(SAVED, post.asked)) saved = post.saved
        if (!recent.beats("setReposted", post.asked)) { reposted = post.reposted; reposts = post.reposts }
    }
}

/** One row of any list. [data] is what only the drawing of its own kind understands. */
@Immutable
class Entry(val key: String, val kind: String, val post: Post?, val person: Author?, val data: JSONObject) {
    // Decode the inbox preview with the row off the UI thread. Timeline keys have no preview.
    internal val talk = if (kind == "chat" && data.has("users")) Talk(key, data) else null
    internal val message = if (kind == "message") Line(this) else null
}

object Read {
    private class Raw(val key: String, val kind: String, val data: JSONObject)

    fun rows(records: List<Pair<String, JSONObject>>): List<Entry> {
        val found = ArrayList<Raw>(records.size)
        for ((id, record) in records) {
            val value = record.optJSONObject("value") ?: record
            val data = value.optJSONObject("data") ?: JSONObject()
            // The last pages of an album that was too long for one row.
            if (value.optString("kind") == "rest") found.lastOrNull()?.data?.optJSONArray("items")?.let { pages -> data.optJSONArray("items").items { it }.forEach(pages::put) }
            else found += Raw(id, value.optString("kind"), data)
        }
        return found.mapNotNull { row ->
            runCatching {
                Entry(row.key, row.kind, if (row.kind == "post" || row.kind == "ad") post(row.data) else null, if (row.kind == "person") author(row.data) else row.data.optJSONObject("who")?.let(::author), row.data)
            }.getOrNull()
        }
    }

    fun post(json: JSONObject): Post {
        val offer = json.optJSONObject("ad")
        val sound = json.optJSONObject("sound")
        val place = json.optJSONObject("place")
        val shots = json.optJSONArray("items").items(::shot)
        return Post(
            id = json.getString("id"), code = json.optString("code"), kind = json.optString("kind"), author = author(json.getJSONObject("user")), at = json.optLong("at") * 1000,
            caption = json.optString("caption"), shots = shots, likes = json.optLong("likes"), comments = json.optLong("comments"), reposts = json.optLong("reposts"), shares = json.optLong("shares"),
            plays = json.optLong("plays"), liked = json.optBoolean("liked"), saved = json.optBoolean("saved"), reposted = json.optBoolean("reposted"), hidden = json.optBoolean("hidden"),
            noComments = json.optBoolean("noComments"), viewerLimited = json.optBoolean("viewerLimited"), noShare = json.optBoolean("noShare"), reusable = json.optBoolean("reusable"), paid = json.optBoolean("paid"), ai = json.optString("ai"), pinned = json.optBoolean("pinned"),
            suggested = json.optBoolean("suggested"), edited = json.optBoolean("edited"), tall = json.optBoolean("tall"),
            place = place?.optString("name").orEmpty(), placeId = place?.optString("id").orEmpty(),
            sound = sound?.let { Sound(it.optString("id"), it.optString("title"), it.optString("by"), it.optString("cover")) },
            with = json.optJSONArray("with").items(::author), invited = json.optJSONArray("invited").items(::author), known = json.optJSONArray("known").strings(), likers = json.optJSONArray("likers").strings(),
            start = shots.indexOfFirst { it.id == json.optString("start") }.coerceAtLeast(0),
            offer = offer?.let { Offer(it.optString("id"), it.optString("title"), it.optString("label"), it.optString("link"), it.optString("action")) }, scant = json.optBoolean("scant"),
            followedLikers = json.optJSONArray("followedLikers").strings().filter(Site::isName),
            captionId = json.optString("captionId"), foreign = json.optBoolean("foreign"), asked = json.optLong("asked"))
    }

    fun shot(json: JSONObject) = Shot(json.optString("id"), json.optInt("w"), json.optInt("h"), json.optString("alt"), json.optJSONArray("images").items { Pic(it.getString("u"), it.optInt("w"), it.optInt("h")) },
        json.optJSONObject("video")?.optString("u").orEmpty(), json.optDouble("seconds", .0), json.optBoolean("silent"),
        json.optJSONArray("tags").items { Tagged(it.getString("handle"), it.optDouble("x").toFloat(), it.optDouble("y").toFloat()) },
        json.optJSONObject("video")?.let { video ->
            val other = video.optJSONArray("other").items { Pic(it.optString("u"), it.optInt("w"), it.optInt("h")) }
            if (other.isEmpty()) emptyList() else (other + Pic(video.optString("u"), video.optInt("w"), video.optInt("h")))
                .filter { it.width > 0 && it.url.isNotBlank() }
        }.orEmpty())

    fun author(json: JSONObject) = Author(json.getString("id"), json.optString("handle"), json.optString("name"), json.optString("pic"), json.optBoolean("verified"), json.optBoolean("private").takeIf { json.has("private") },
        json.optLong("story"), json.optString("note"), json.optJSONObject("bond"))
}

fun <T> JSONArray?.items(read: (JSONObject) -> T): List<T> = if (this == null) emptyList() else (0 until length()).mapNotNull { index -> optJSONObject(index)?.let(read) }
fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }

/** 987, 1,234, 12.3K, 4.5M, as the website writes them. */
fun short(count: Long): String {
    fun cut(unit: Long, mark: String): String {
        val tenths = count * 10 / unit
        return if (tenths % 10 == 0L || tenths >= 1000) "${tenths / 10}$mark" else "${tenths / 10}.${tenths % 10}$mark"
    }
    return when {
        count < 10_000 -> "%,d".format(count)
        count < 1_000_000 -> cut(1_000, "K")
        count < 1_000_000_000 -> cut(1_000_000, "M")
        else -> cut(1_000_000_000, "B")
    }
}

fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
    val seconds = ((now - at) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "now"
        seconds < 3_600 -> "${seconds / 60}m"
        seconds < 86_400 -> "${seconds / 3_600}h"
        seconds < 604_800 -> "${seconds / 86_400}d"
        else -> date(if (now - at < 31_000_000_000) "dMMM" else "dMMMyyyy", at)
    }
}

/** 0:42, the length of a video. */
fun length(seconds: Double) = seconds.toLong().let { "%d:%02d".format(it / 60, it % 60) }

/** Day, month and hour in the order the reader's own language uses. */
fun date(parts: String, at: Long): String {
    val locale = Locale.getDefault()
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, parts), locale).format(Date(at))
}

/** An address as people write it. One that Instagram wrapped in its own shows where it really leads. */
fun plain(address: String): String {
    val uri = android.net.Uri.parse(address)
    val real = (if (uri.host == "l.instagram.com") uri.getQueryParameter("u") else null) ?: address
    return real.substringAfter("://").removePrefix("www.").trimEnd('/')
}
