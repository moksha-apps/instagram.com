package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** What the page of a place shows: its posts in either order, or the places around it. */
enum class Around(val word: String, val label: String) { TOP("ranked", "Top"), RECENT("recent", "Recent"), NEAR("nearby", "Nearby") }

/** One place on the map with the posts made there. [name] is what the reader pressed. */
@Stable
class LocationScreen(private val id: String, private val name: String, private val start: Around = Around.TOP) : Screen {
    override val key = "place:$id"
    private var part by mutableStateOf(start)
    private val lists = Around.entries.associateWith { LazyListState() }
    override val place get() = Site.location(id, part)

    override suspend fun top(app: App) = glide(lists.getValue(part))
    override fun back(): Boolean = (part != start).also { part = start }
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
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val padding = PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val pull = rememberPull(listing) { live.actions.refresh(listing, here) }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                if (listing.rows.isEmpty()) Column(Modifier.padding(top = top)) {
                    Head(app, title, about)
                    val near = part == Around.NEAR
                    Stated(live, listing, here, Modifier, if (near) "Nothing around here" to "Instagram knows no other places close by." else "No posts yet" to "Posts made at this place show here.", { if (near) Lines(count = 6, face = 48.dp) else Tiles(ratio = .8f) }) {}
                } else if (part == Around.NEAR) LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                    item("about") { Head(app, title, about) }
                    items(listing.rows, { it.key }) { Near(app, it.data) }
                } else Mosaic(app, live, listing, scroll, here, padding, title, .8f) { item("about") { Head(app, title, about) } }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Location") {
                Tap(Icons.Dots, "Place options") {
                    app.show {
                        val saved = id in app.library.places
                        SheetRow(if (saved) "Remove from saved places" else "Save place on this phone", Icons.Bookmark) {
                            app.placeSaved(id, title, !saved)
                        }
                        SheetRow("Share place", Icons.Link) { app.send(Site.location(id)) }
                        SheetRow("Copy link", Icons.Copy) { app.copy(Site.address(Site.location(id))) }
                    }
                }
            } }
        }
    }

    @Composable
    private fun Head(app: App, title: String, about: JSONObject?) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp)) {
        val said = { word: String -> about?.optString(word).orEmpty() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).background(colors.field, CircleShape), Alignment.Center) { Icon(Icons.Location, colors.strong, size = 26.dp) }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                if (title.isNotEmpty()) Label(title, Modifier.semantics { heading() }, 20, colors.strong, FontWeight.Bold, 2, height = 26f)
                val posts = about?.optLong("posts") ?: 0
                Label(listOf(said("category"), if (posts > 0) short(posts) + " posts" else "").filter(String::isNotEmpty).joinToString(" · "), size = 14, color = colors.quiet, lines = 1, height = 20f)
            }
        }
        for (line in listOf(said("address"), listOf(said("hours"), said("phone")).filter(String::isNotEmpty).joinToString(" · "))) if (line.isNotEmpty()) Label(line, Modifier.padding(top = 8.dp), 14, colors.text, lines = 2, height = 20f)
        val at = said("at")
        val handle = said("handle")
        if (at.isNotEmpty()) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            Pill("Open in maps", Modifier.weight(1f), quiet = true, height = 40.dp, wide = true) { app.link("https://www.google.com/maps/search/?api=1&query=$at") }
            if (Site.isName(handle)) Pill("Profile", Modifier.weight(1f), quiet = true, height = 40.dp, wide = true) { app.person(handle) }
        }
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            for (one in Around.entries) {
                val on = one == part
                Box(Modifier.weight(1f).height(40.dp).clip(CircleShape).background(if (on) colors.action else colors.field).selectable(on, role = Role.Tab) { part = one }, Alignment.Center) {
                    Label(one.label, size = 14, color = if (on) colors.onAction else colors.strong, weight = FontWeight.SemiBold)
                }
            }
        }
    }

    /** A place close by, with the newest pictures from there. */
    @Composable
    private fun Near(app: App, spot: JSONObject) = Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open location", role = Role.Button) { app.location(spot.optString("id"), spot.optString("name")) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Label(spot.optString("name"), size = 16, color = colors.strong, weight = FontWeight.SemiBold, lines = 1)
        Label(listOf("category", "hours", "posts").map(spot::optString).filter(String::isNotEmpty).joinToString(" · "), size = 13, color = colors.quiet, lines = 1, height = 18f)
        val shots = spot.optJSONArray("shots").strings()
        if (shots.isNotEmpty()) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
            for (shot in shots) Picture(shot, 330, Modifier.weight(1f).aspectRatio(1f), RoundedCornerShape(8.dp))
            repeat(3 - shots.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
