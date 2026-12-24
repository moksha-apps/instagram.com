package applet

import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.launch

/*
 * Every way from one part of the applet into another. A part that gets its screen changes its own function here from
 * `reveal`, which shows Instagram itself, to `open`. Callers stay as they are.
 */

// People
fun App.person(handle: String) { if (Site.isName(handle)) open(ProfileScreen(handle)) }
fun App.suggestions() = open(PeopleScreen("Find people", Site.people, "No suggestions right now"))
fun App.follows(handle: String, id: String, part: String) = open(PeopleScreen(if (part == "followers") "Followers" else "Following", Site.follows(handle, id, part), if (part == "followers") "No followers yet" else "Not following anyone yet"))
fun App.requests() = open(PeopleScreen("Follow requests", Site.activity.copy(list = "requests"), "No requests", "People who ask to follow you will show here."))
fun App.likers(post: Post) = open(PeopleScreen("Likes", Site.likers(post.code, post.id), "No likes yet"))
fun App.message(who: Author) = reveal(Site.profile(who.handle), who.handle)
fun App.editProfile() = reveal(Site.editProfile, "Edit profile")
fun App.settings() = reveal(Site.settings, "Settings")

// Posts
fun App.post(post: Post) = open(PostScreen(post.code, post))
fun App.options(post: Post, from: Place) { val live = live ?: return; show { PostSheet(this@options, live, post, from) } }
fun App.media(post: Post, index: Int) {}
fun App.comments(post: Post) = open(CommentsScreen(post))
fun App.share(post: Post) = send(Site.post(post.code))

// Stories
fun App.story(tray: Listing, row: Entry) { row.person?.let(::stories) }
fun App.stories(who: Author) = reveal(Place("/stories/${who.handle}/"), who.handle)
fun App.highlight(shelf: Listing, row: Entry) { val id = row.data.optString("id"); if (id.isNotEmpty() && id.all(Char::isDigit)) reveal(Place("/stories/highlights/$id/"), row.data.optString("title")) }

// The rest
fun App.create() = reveal(Site.home, "Create")
fun App.activity() = open(ActivityScreen())
fun App.search(words: String) = open(ResultsScreen(words))

// Links
fun App.link(span: Span) = when (span.kind) {
    "person", "author" -> person(span.to)
    "tag" -> search("#" + span.to)
    else -> link(span.to)
}

fun App.link(address: String) {
    val inside = Site.inside(address)
    when {
        inside == null -> {
            val session = live?.session ?: return
            if (!address.startsWith("https://")) return tell("This link can’t be opened")
            scope.launch { try { session.openLink(PRIMARY, address, website("")) } catch (_: ClientFailure) { tell("Couldn’t open the link") } }
        }
        inside.list.startsWith("info whole:") -> open(PostScreen(inside.list.substringAfter(':'), null))
        inside.list.startsWith("results:") -> search(address.substringAfter("/tags/", "").trim('/').let { "#" + android.net.Uri.decode(it) })
        else -> person(inside.path.trim('/'))
    }
}
