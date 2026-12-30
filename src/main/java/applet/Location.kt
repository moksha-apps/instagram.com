package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Straight-line distance from the selected place. No device location is required. */
private fun distanceFrom(origin: String, destination: String): String {
    fun coordinates(pair: String): Pair<Double, Double>? {
        val lat = pair.substringBefore(',').toDoubleOrNull() ?: return null
        val lng = pair.substringAfter(',', "").toDoubleOrNull() ?: return null
        return if (lat in -90.0..90.0 && lng in -180.0..180.0) lat to lng else null
    }
    val from = coordinates(origin) ?: return ""
    val to = coordinates(destination) ?: return ""
    val result = FloatArray(1)
    android.location.Location.distanceBetween(from.first, from.second, to.first, to.second, result)
    val meters = result[0]
    return when {
        !meters.isFinite() -> ""
        meters < 10f -> "Less than 10 m from this place"
        meters < 1000f -> "%.0f m from this place".format(meters)
        else -> java.text.DecimalFormat("0.#").format(meters / 1000f) + " km from this place"
    }
}

/** What the page of a place shows: its posts in either order, or the places around it. */
enum class Around(val word: String, val label: String) { TOP("ranked", "Top"), RECENT("recent", "Recent"), NEAR("nearby", "Nearby") }

/** One place on the map with the posts made there. [name] is what the reader pressed. */
@Stable
class LocationScreen(private val id: String, private val name: String, start: Around = Around.TOP) : Screen {
    override val key = "place:$id"
    private var part by mutableStateOf(start)
    private val lists = Around.entries.associateWith { LazyListState() }
    override val place get() = Site.location(id, part)

    override suspend fun top(app: App) = glide(lists.getValue(part))
    override fun close(live: Live) {
        for (one in Around.entries) live.feeds.forget(Site.location(id, one).list)
        live.feeds.drop(key)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val here = place
        val scroll = lists.getValue(part)
        val listing = live.feeds.follow(here.list)
        val about = live.feeds.info(key).value
        val title = about?.optString("name").orEmpty().ifEmpty { name }
        val pull = rememberPull(listing) { live.actions.refresh(listing, here) }
        Headed({
            TopBar(app, title.ifEmpty { "Place" }) {
                val saved = id in app.library.places
                Tap(if (saved) Icons.BookmarkFill else Icons.Bookmark, if (saved) "Remove from saved places" else "Save this place", tint = if (saved) colors.action else colors.strong) { app.placeSaved(id, title, !saved) }
                Tap(Icons.Plane, "Share this place") { app.send(Site.location(id)) }
            }
        }) { above ->
            val padding = above.space(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
            Pulled(pull, above) {
                if (listing.rows.isEmpty()) Column(Modifier.padding(above.space())) {
                    Head(app, about)
                    val near = part == Around.NEAR
                    Stated(live, listing, here, Modifier, if (near) "Nothing around here" to "Instagram knows no other places close by." else "No posts yet" to "Posts made at this place show here.", { if (near) Lines(count = 6, face = 48.dp) else Tiles(ratio = TILE) }) {}
                } else if (part == Around.NEAR) LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                    item("about") { Head(app, about) }
                    items(listing.rows, { it.key }) { Near(app, it.data, about?.optString("at").orEmpty()) }
                } else Mosaic(app, live, listing, scroll, here, padding, title, TILE) { item("about") { Head(app, about, listing.rows.firstOrNull()?.post?.small.orEmpty()) } }
            }
        }
    }

    @Composable
    private fun Head(app: App, about: JSONObject?, cover: String = "") = Column(Modifier.fillMaxWidth().padding(top = if (cover.isEmpty()) 12.dp else 0.dp)) {
        if (cover.isNotEmpty()) Picture(cover, 1080, Modifier.fillMaxWidth().padding(bottom = 14.dp).aspectRatio(2.4f))
        val said = { word: String -> about?.optString(word).orEmpty() }
        val posts = about?.optLong("posts") ?: 0
        val lines = listOf(listOf(said("category"), if (posts > 0) short(posts) + " posts" else ""), listOf(said("address")), listOf(said("hours"), said("phone")))
            .map { it.filter(String::isNotEmpty).joinToString(" · ") }.filter(String::isNotEmpty)
        lines.forEachIndexed { index, line -> Label(line, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp), 14, if (index == 0) colors.quiet else colors.text, lines = 2) }
        val at = said("at")
        val handle = said("handle")
        if (at.isNotEmpty() || Site.isName(handle)) Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(8.dp)) {
            if (at.isNotEmpty()) Button("Open in maps", Modifier.weight(1f), Kind.LINE, Icons.Location, wide = true) { app.link("https://www.google.com/maps/search/?api=1&query=$at") }
            if (Site.isName(handle)) Button("See profile", Modifier.weight(1f), Kind.LINE, wide = true) { app.person(handle) }
        }
        Tabs(Around.entries.map { it.label }, part.ordinal, Modifier.padding(top = 8.dp), fit = true) { part = Around.entries[it] }
    }

    /** A place close by, with the newest pictures from there. */
    @Composable
    private fun Near(app: App, spot: JSONObject, origin: String) {
        val distance = remember(origin, spot) { distanceFrom(origin, spot.optString("at")) }
        val shots = spot.optJSONArray("shots").strings().take(3)
        ItemRow(spot.optString("name"), Modifier.clickable(onClickLabel = "Open place", role = Role.Button) { app.location(spot.optString("id"), spot.optString("name")) },
            (listOf(distance) + listOf("category", "hours", "posts").map(spot::optString)).filter(String::isNotEmpty).joinToString(" · "), top = shots.isNotEmpty(), lead = { Sign(Icons.Location) }, extra = {
                if (shots.isNotEmpty()) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(2.dp)) {
                    for (shot in shots) Picture(shot, 330, Modifier.weight(1f).aspectRatio(1f))
                    repeat(3 - shots.size) { Spacer(Modifier.weight(1f)) }
                }
            })
    }
}
