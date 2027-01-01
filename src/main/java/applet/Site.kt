package applet

import java.net.URI
import java.net.URLEncoder

/** The website context every screen reads from. */
const val PRIMARY = "main"
const val ORIGIN = "https://www.instagram.com"

/**
 * Somewhere the hidden website can be: an address, and the list or record it brings. [desk] is for what only the second page has.
 * [until] is the second in which a story's address ends, and 0 for everything that stays.
 */
data class Place(val path: String, val list: String = "", val desk: Boolean = false, val until: Long = 0) {
    /** Private messages. Only a reader who is proven on both pages is taken there. */
    val direct get() = path.startsWith("/direct/")
    /** Being there tells somebody that their story was seen, so it takes an [Opening] to go. */
    val story get() = path.startsWith("/stories/")
    /** Past its time the address leads to somebody else's story. */
    val over get() = until > 0 && until <= System.currentTimeMillis() / 1000
}

/** The two parts of a reply link stay separate all the way to the discussion. */
data class CommentLink(val code: String, val parent: String, val reply: String = "") {
    val place get() = if (reply.isEmpty()) Site.comment(code, parent) else Site.comment(code, reply, thread = parent)
}

/** Addresses seen to work on the website. Nothing here is guessed. */
object Site {
    val home = Place("/", "home:home")
    val following = Place("/?variant=following", "home:following")
    val favorites = Place("/?variant=favorites", "home:favorites")
    val reels = Place("/reels/", "clips")
    val explore = Place("/explore/", "explore")
    val activity = Place("/notifications/", "activity")
    val inbox = Place("/direct/inbox/", "inbox")
    /** Chats from people the reader does not know. */
    val asks = Place("/direct/requests/", "asks")
    /** Where Instagram looks for someone to write to. */
    val writing = Place("/direct/new/", "recipients")
    val people = Place("/explore/people/", "suggested")
    /** Where Instagram's own search field is. It lists the last searches until something is typed. */
    val typing = Place("/explore/search/", "recent")
    val settings = Place("/accounts/settings/")
    val editProfile = Place("/accounts/edit/", "info form:edit")

    private val name = Regex("[A-Za-z0-9._]{1,30}")
    private val code = Regex("[A-Za-z0-9_-]{5,40}")
    private val number = Regex("[0-9]{1,30}")
    /** First parts of an address that are places of the website and never someone's name. */
    private val taken = setOf("p", "reel", "reels", "explore", "stories", "direct", "accounts", "notifications", "about", "legal", "developer", "web", "your_activity", "create", "tv", "ar", "api", "graphql", "archive", "emails", "qr")

    fun isCode(text: String) = code.matches(text)
    fun isName(text: String) = name.matches(text)

    /** A post. [whole] is asked for when nothing of it has been read yet. */
    fun post(shortcode: String, whole: Boolean = false): Place {
        require(code.matches(shortcode))
        return Place("/p/$shortcode/", if (whole) "info whole:$shortcode" else "")
    }

    /** A post with its comments, as a desktop gets it. */
    fun wide(shortcode: String): Place { require(code.matches(shortcode)); return Place("/p/$shortcode/", desk = true) }

    /** One comment on a page of its own. Laid out for a desktop, the number of every comment shows there. */
    fun comment(shortcode: String, comment: String, desk: Boolean = false, thread: String = ""): Place {
        require(code.matches(shortcode) && number.matches(comment) && (thread.isEmpty() || number.matches(thread) && thread != comment))
        val row = if (thread.isEmpty()) comment else "$thread/r/$comment"
        return Place("/p/$shortcode/c/$row/", desk = desk)
    }

    fun comments(shortcode: String, id: String): Place {
        require(code.matches(shortcode) && number.matches(id))
        return Place("/p/$shortcode/comments/", "comments:$id")
    }

    fun likers(shortcode: String, id: String): Place {
        require(code.matches(shortcode) && number.matches(id))
        return Place("/p/$shortcode/liked_by/", "likers:$id")
    }

    /** Who liked one comment of a post. */
    fun hearts(shortcode: String, comment: String, thread: String = ""): Place {
        val row = this.comment(shortcode, comment, thread = thread)
        return Place(row.path + "liked_by/", "hearts:$comment")
    }

    /** [part] is `followers` or `following`. */
    fun follows(handle: String, id: String, part: String): Place {
        require(name.matches(handle) && number.matches(id) && part in setOf("followers", "following"))
        return Place("/$handle/$part/", "$part:$id")
    }

    fun profile(handle: String, part: String = ""): Place {
        require(name.matches(handle))
        val key = handle.lowercase()
        return when (part) {
            "" -> Place("/$handle/", "posts:$key")
            "reels" -> Place("/$handle/reels/", "reels:$key")
            "tagged" -> Place("/$handle/tagged/", "tagged:$key")
            "reposts" -> Place("/$handle/reposts/", "reposts:$key")
            "saved" -> Place("/$handle/saved/", "saved")
            else -> throw IllegalArgumentException(part)
        }
    }

    /** The reader's collections. */
    /** Posts that wait for their time. */
    val planned = Place("/scheduled_content/", "planned", true)

    fun shelves(handle: String): Place {
        require(name.matches(handle))
        return Place("/$handle/saved/", "shelves", true)
    }

    /** One collection. The website finds it by its number and corrects the word before it. */
    fun shelf(handle: String, id: String): Place {
        require(name.matches(handle) && number.matches(id))
        return Place("/$handle/saved/x/$id/", "shelf:$id", true)
    }

    /** One sound and the reels made with it. */
    fun sound(id: String): Place { require(number.matches(id)); return Place("/reels/audio/$id/", "audio:$id") }
    fun hasSound(id: String) = number.matches(id)

    fun story(handle: String, id: String, until: Long = 0): Place {
        require(name.matches(handle) && number.matches(id))
        return Place("/stories/$handle/", "story:$id", until = until)
    }

    /** How often one of the reader's own stories was seen. Instagram's website does not say by whom. */
    fun insights(slide: String): Place {
        require(number.matches(slide))
        return Place("/insights/media/$slide/")
    }

    /** One slide of a story. Being there tells its owner that it was seen. */
    fun slide(handle: String, id: String, slide: String, until: Long = 0): Place {
        require(number.matches(slide))
        return Place("/stories/$handle/$slide/", story(handle, id).list, until = until)
    }

    fun highlight(id: String): Place {
        require(number.matches(id))
        return Place("/stories/highlights/$id/", "highlight:$id")
    }

    /** A place on the map. The word after its number is needed for all but the first part, and any word will do. */
    fun location(id: String, part: Around = Around.TOP): Place {
        require(number.matches(id))
        return when (part) {
            Around.TOP -> Place("/explore/locations/$id/", "place:$id:ranked")
            Around.RECENT -> Place("/explore/locations/$id/x/recent/", "place:$id:recent")
            Around.NEAR -> Place("/explore/locations/$id/x/nearby/", "near:$id")
        }
    }
    fun hasLocation(id: String) = number.matches(id)

    fun chat(thread: String): Place {
        require(number.matches(thread))
        return Place("/direct/t/$thread/", "chat:$thread")
    }

    fun search(words: String) = Place("/explore/search/keyword/?q=" + escape(words), "results:" + words.take(200).lowercase())

    private fun escape(words: String) = URLEncoder.encode(words.take(200), "UTF-8").replace("+", "%20")
    fun address(place: Place) = ORIGIN + place.path

    private fun instagram(address: String): URI? {
        val uri = try { URI(address) } catch (_: Exception) { return null }
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 || uri.host !in setOf("instagram.com", "www.instagram.com")) return null
        return uri
    }

    private val discussion = Regex("/p/([A-Za-z0-9_-]{5,40})/c/([0-9]{1,30})(?:/r/([0-9]{1,30}))?/?")
    internal fun commentLink(address: String): CommentLink? {
        val path = instagram(address)?.rawPath ?: return null
        val (code, parent, reply) = discussion.matchEntire(path)?.destructured ?: return null
        return if (parent == reply) null else CommentLink(code, parent, reply)
    }

    /** A Direct card can point to many things, including a comment under a post. */
    internal fun sharedPost(address: String): String? {
        val uri = instagram(address) ?: return null
        val path = uri.rawPath.orEmpty().removePrefix("/").removeSuffix("/").split('/')
        return path.getOrNull(1)?.takeIf { path.size == 2 && path.first() in setOf("p", "reel", "reels") && code.matches(it) }
    }

    /** The place an address on Instagram names, or null when it leads anywhere else. */
    fun inside(address: String): Place? {
        val uri = instagram(address) ?: return null
        val parts = uri.path.orEmpty().trim('/').split('/')
        return when {
            parts.size == 3 && parts[0] == "reels" && parts[1] == "audio" && number.matches(parts[2]) -> sound(parts[2])
            parts.size >= 2 && parts[0] in setOf("p", "reel", "reels", "tv") && code.matches(parts[1]) -> post(parts[1], true)
            parts.size >= 3 && parts[1] in setOf("p", "reel") && code.matches(parts[2]) -> post(parts[2], true)
            parts.size >= 3 && parts[0] == "explore" && parts[1] == "locations" && number.matches(parts[2]) -> location(parts[2], Around.entries.find { it.word == parts.getOrNull(4) } ?: Around.TOP)
            parts.size >= 3 && parts[0] == "explore" && parts[1] == "tags" -> search("#" + parts[2])
            parts.size == 3 && parts[0] == "direct" && parts[1] == "t" && number.matches(parts[2]) -> chat(parts[2])
            parts.size == 1 && name.matches(parts[0]) && parts[0] !in taken -> profile(parts[0])
            else -> null
        }
    }
}
