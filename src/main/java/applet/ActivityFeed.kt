package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Who liked, followed, tagged or answered, newest first. */
@Stable
class ActivityScreen : Screen {
    override val key = "activity"
    override val place = Site.activity
    private var filter by mutableStateOf(EventType.ALL)
    private val lists = EventType.entries.associateWith { LazyListState() }
    private val scroll get() = lists.getValue(filter)

    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val zone = ZoneId.systemDefault()
        val formatter = remember(java.util.Locale.getDefault()) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
        val rows = remember(listing.rows, filter, zone) {
            val events = listing.rows.filter { row ->
                when (row.kind) {
                    "requests" -> filter == EventType.ALL || filter == EventType.FOLLOWS
                    "event" -> filter == EventType.ALL || eventType(row.data.optString("name")) == filter
                    else -> false
                }
            }
            events.groupBy { row ->
                val at = row.data.optLong("at")
                if (at in 1..253402300799L) Instant.ofEpochSecond(at).atZone(zone).toLocalDate() else null
            }
        }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val padding = PaddingValues(top = top, bottom = bottom)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                Stated(live, listing, place, Modifier.padding(padding), "No activity yet" to "Likes, comments and new followers will show here.", { Lines(face = 44.dp) }) {
                    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                        if (rows.isEmpty()) item {
                            Blank("No matching activity", "Try another filter.", action = "Show all") { filter = EventType.ALL }
                        }
                        for ((day, events) in rows) {
                            if (day != null) item("day $day") {
                                Label(day.format(formatter), Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp).semantics { heading() }, 17, colors.strong, FontWeight.Bold)
                            }
                            items(events, { it.key }, { it.kind }) { row ->
                                if (row.kind == "requests") Requests(app, row) else Event(app, live, row)
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) {
                TopBar(app, filter.label) {
                    Tap(Icons.Filters, "Filter activity") {
                        app.show {
                            SheetTitle("Filter activity")
                            for (choice in EventType.entries) ChoiceRow(choice.label, filter == choice) {
                                filter = choice
                                app.hide()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Requests(app: App, row: Entry) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { app.requests() }.heightIn(min = 68.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    val people = remember(row) { row.data.optJSONArray("people").items(Read::author) }
    Faces(people.map { it.avatar }, Icons.People)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Label("Follow requests", size = 16, color = colors.strong, weight = FontWeight.SemiBold)
        if (people.isNotEmpty()) Label(people[0].handle + if (row.data.optInt("count") > 1) " and ${row.data.optInt("count") - 1} more" else "", size = 13, color = colors.quiet, lines = 1)
    }
    Badge(row.data.optInt("count"), Modifier.padding(end = 8.dp))
    Icon(Icons.Right, colors.quiet, size = 18.dp)
}

/** One face, or two that overlap. */
@Composable
private fun Faces(faces: List<String>, none: Glyph = Icons.Info) = Box(Modifier.size(46.dp)) {
    // Some of Instagram's own notices are about nobody.
    if (faces.isEmpty()) Icon(none, colors.text, Modifier.align(Alignment.Center).size(44.dp).background(colors.field, CircleShape).padding(11.dp), 22.dp)
    else if (faces.size < 2) Avatar(faces.firstOrNull().orEmpty(), 44.dp, Modifier.align(Alignment.Center))
    else {
        Avatar(faces[1], 31.dp)
        Avatar(faces[0], 33.dp, Modifier.align(Alignment.BottomEnd).border(2.dp, colors.page, CircleShape))
    }
}

@Composable
private fun Event(app: App, live: Live, row: Entry) {
    val data = row.data
    val said = remember(row) {
        val text = data.optString("text")
        val spans = data.optJSONArray("links").items { Span(it.optInt("start"), it.optInt("end"), "author", it.optString("handle")) }
        Words(text, spans.filter { it.start in 0 until it.end && it.end <= text.length }.sortedBy { it.start })
    }
    val follow = remember(row) { data.optJSONObject("follow")?.let(Read::author) }
    val code = data.optString("post")
    val destination = data.optString("to").let { if (it.startsWith("/")) ORIGIN + it else it }
    val person = said.spans.firstOrNull()?.to ?: data.optString("person")
    val open = {
        when {
            Site.inside(destination) != null -> app.link(destination)
            Site.isCode(code) -> app.link("$ORIGIN/p/$code/")
            Site.isName(person) -> app.person(person)
            else -> app.reveal(Site.activity, "Activity on Instagram")
        }
    }
    Row(Modifier.fillMaxWidth().background(if (data.optBoolean("fresh")) colors.card else colors.page).clickable(role = Role.Button) { open() }.heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Faces(listOf(data.optString("pic"), data.optString("second")).filter(String::isNotEmpty))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            val rules = app.library.words
            val covered = remember(row, rules) {
                val kind = data.optString("name")
                (kind.contains("comment", true) || kind.contains("reply", true) || kind.contains("mention", true)) &&
                    rules.comment(false, said.text)
            }
            if (covered) key(row, rules) {
                Filtered("activity preview") { Linked(said, 15, 20f, lines = 4) { app.person(it.to) } }
            } else Linked(said, 15, 20f, lines = 4) { app.person(it.to) }
            Label(ago(data.optLong("at") * 1000), size = 13, color = colors.quiet, height = 18f)
        }
        if (follow != null) FollowButton(app, live, follow)
        else data.optString("thumb").takeIf(String::isNotEmpty)?.let { Picture(it, 160, Modifier.size(46.dp), RoundedCornerShape(6.dp)) }
    }
}
