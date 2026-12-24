package applet

import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.launch

/*
 * Every way from one part of the applet into another. A part that gets its screen changes its own function here from
 * `reveal`, which shows Instagram itself, to `open`. Callers stay as they are.
 */

// People
fun App.person(handle: String) { if (Site.isName(handle)) reveal(Site.profile(handle), handle) }
fun App.suggestions() = reveal(Site.people, "People")

// Posts
fun App.post(post: Post) = open(PostScreen(post.code, post))
fun App.options(post: Post, from: Place) { val live = live ?: return; show { PostSheet(this@options, live, post, from) } }
fun App.media(post: Post, index: Int) {}
fun App.comments(post: Post) = reveal(Site.comments(post.code, post.id), "Comments")
fun App.share(post: Post) = send(Site.post(post.code))

// Stories
fun App.story(tray: Listing, row: Entry) { row.person?.let { reveal(Place("/stories/${it.handle}/"), it.handle) } }

// The rest
fun App.create() = reveal(Site.home, "Create")
fun App.activity() = reveal(Site.activity, "Activity")
fun App.search(words: String) = reveal(Site.search(words), words)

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
        inside.list == "results" -> reveal(inside, "Search")
        else -> person(inside.path.trim('/'))
    }
}
