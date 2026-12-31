package applet

import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.launch

/*
 * Every way from one part of the applet into another. A part that gets its screen changes its own function here from
 * `reveal`, which shows Instagram itself, to `open`. Callers stay as they are.
 */

// People
fun App.person(handle: String) { if (Site.isName(handle)) open(ProfileScreen(handle)) }
fun App.suggestions() = open(PeopleScreen("People to follow", Site.people, "No suggestions right now"))
fun App.follows(handle: String, id: String, part: String) = open(FollowsScreen(handle, id, part, live?.account?.self?.id == id))
fun App.requests() = open(RequestsScreen())
fun App.likers(post: Post) = open(PeopleScreen("Likes", Site.likers(post.code, post.id), "No likes yet", total = if (hideCounts(post)) "" else live?.feeds?.mark(post)?.likes?.takeIf { it > 0 }?.let { if (it == 1L) "1 like" else "%,d likes".format(it) }.orEmpty(), search = true, grant = visits.top.grants(post)))
fun App.hearts(post: Post, comment: Said) = open(PeopleScreen("Likes", Site.hearts(post.code, comment.id, comment.thread), "No likes yet", grant = visits.top.grants(post)))
fun App.message(who: Author) = write(who)
fun App.editProfile() = open(EditProfileScreen(this))
fun App.settings() = open(SettingsScreen())

// Posts
fun App.post(post: Post) = open(PostScreen(post.code, post, visits.top.grants(post)))
fun App.options(post: Post, from: Place) { val live = live ?: return; show(about = post) { PostSheet(this@options, live, live.feeds.now(post), from) } }
fun App.media(post: Post, index: Int) = open(MediaScreen(post, index, keep = true, grant = visits.top.grants(post)))
fun App.comments(post: Post, over: Boolean = false) = open(CommentsScreen(live?.feeds?.now(post) ?: post, over, visits.top.grants(post)))
fun App.share(post: Post) = open(ShareScreen(Shared(post), visits.top.grants(post)))

/** The reels made with a sound. A sound without a number has no page. */
fun App.sound(sound: Sound) { if (Site.hasSound(sound.id)) open(SoundScreen(sound)) }

/** The posts made at a place. */
fun App.location(id: String, name: String, part: Around = Around.TOP) { if (Site.hasLocation(id)) open(LocationScreen(id, name, part)) }

// Stories
/** Shares one slide, for as long as the [leave] of the story it is from lasts. Instagram sends other people's stories only. One's own, and those of a highlight, which have no address each, go out as a link. */
fun App.share(slide: String, reel: Reel, place: Place, leave: Grant) {
    hide()
    if (reel.highlight || reel.place.list.substringAfter(':') == live?.account?.self?.id) send(place) else open(ShareScreen(Shared(slide, slide, place, true), leave))
}
/** Opens one story of the tray. The others follow in the tray's order, but the reader's own stands alone. When the one that was tapped has gone from the tray, nobody else's opens in its place. */
fun App.story(tray: Listing, row: Entry) {
    val self = live?.account?.self?.id
    val who = row.person?.id ?: return
    if (tray.rows.none { it.key == row.key && it.person?.id == who }) return
    // Rings past their time are left out, but the one that was tapped says so.
    val rows = if (row.key == self) listOf(row) else tray.rows.filter { it.key != self && (it.key == row.key || !it.past) }
    val reels = rows.mapNotNull { one -> one.person?.let { Reel(it.handle, it.avatar, it.handle, Site.story(it.handle, it.id, one.data.optLong("until")), one.data.optLong("seen"), false, one.data.optLong("latest"), tray.at) } }
    val first = reels.indexOfFirst { it.place.list == "story:$who" }
    if (first >= 0) open(StoriesScreen(reels, first))
}
/** The ring on a picture only says when the newest story came. */
fun App.stories(who: Author) = open(StoriesScreen(listOf(Reel(who.handle, who.avatar, who.handle, Site.story(who.handle, who.id, if (who.story > 0) who.story + LASTING else 0), 0, false, who.story)), 0))
/** Whether the story behind a ring over Home has ended. */
internal val Entry.past get() = data.optLong("until").let { it > 0 && it <= System.currentTimeMillis() / 1000 }
/** Opens [row] of [shelf], the highlights that the reader may see by [access]. */
fun App.highlight(shelf: List<Entry>, row: Entry, access: Access) {
    val rows = shelf.filter { one -> one.data.optString("id").let { it.isNotEmpty() && it.all(Char::isDigit) } }
    val reels = rows.map { Reel(it.data.optString("title"), it.data.optString("cover"), access.handle, Site.highlight(it.data.getString("id")), 0, true) }
    val first = rows.indexOf(row)
    if (first >= 0) open(StoriesScreen(reels, first, access))
}

// Messages
fun App.chat(talk: Talk, ask: Boolean = false) = open(ChatScreen(talk.key, talk, ask))

/** A group preview can name the same person. Only reuse one exact direct chat. */
internal fun Author.matchesPeer(group: Boolean, person: String?, name: String?) =
    !group && identifiable() && person == id && name == handle

internal fun Live.conversation(who: Author): ChatScreen? {
    val match = feeds.live("inbox").rows.asSequence().mapNotNull(Entry::talk).singleOrNull { talk ->
        val peer = talk.mates.singleOrNull()?.who
        talk.folder == "inbox" && who.matchesPeer(talk.group, peer?.id, peer?.handle)
    } ?: return null
    return ChatScreen(match.key, match, recipient = who)
}

/** Opens the chat with [who]. When none is known, Instagram is asked for the number it writes to them by. */
fun App.write(who: Author) {
    open(live?.conversation(who) ?: NewChatScreen(who))
}
fun App.newChat() = open(NewChatScreen(null))
fun App.asks() = open(AsksScreen())
fun App.note() = open(NoteScreen())

// The rest
fun App.create() { if (live != null) show { CreateSheet(this@create) } }
fun App.activity() = open(ActivityScreen())
/** Shows what Instagram has for [words]. A tag has a page of its own. */
fun App.search(words: String) {
    if (words.isBlank()) return
    library.looked(words)
    tagName(words)?.let { tag(it, library.postsFor(it)) } ?: open(ResultsScreen(words.trim()))
}
/** The posts with a tag. [posts] is how many there are, when that is known. */
fun App.tag(name: String, posts: Long = 0) = open(HashtagScreen(name.lowercase(), posts))

// Links
fun App.link(span: Span) = when (span.kind) {
    "person", "author" -> person(span.to)
    "tag" -> tag(span.to)
    else -> link(span.to)
}

fun App.link(address: String) {
    val inside = Site.inside(address)
    when {
        inside == null -> {
            val session = live?.session ?: return
            if (!address.startsWith("https://")) return warn("This link can’t be opened")
            val host = outsideHost(address) ?: return warn("This link can’t be opened")
            requestVisit("Open $host?", "This link goes outside Instagram. The page opens separately from your account.") {
                live?.actions?.scope?.launch {
                    val opened = try { session.openLink(PRIMARY, address, website("Instagram")) } catch (_: ClientFailure) { false }
                    if (!opened) warn("This browser couldn’t open the link", "Copy link", key = address) { copy(address) }
                }
            }
        }
        inside.list.startsWith("info whole:") -> open(PostScreen(inside.list.substringAfter(':'), null, linked = Site.commentLink(address)))
        inside.list.startsWith("chat:") -> open(ChatScreen(inside.list.substringAfter(':'), null))
        inside.list.startsWith("audio:") -> sound(Sound(inside.list.substringAfter(':'), "", "", ""))
        inside.path.startsWith("/explore/locations/") -> inside.path.split('/')[3].let { id -> location(id, "", Around.entries.first { Site.location(id, it) == inside }) }
        inside.list.startsWith("results:") -> tag(android.net.Uri.decode(address.substringAfter("/tags/", "").trim('/')))
        else -> person(inside.path.trim('/'))
    }
}
