package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val DAY = java.time.temporal.ChronoUnit.DAYS

/** How long ago, in the few steps a reader thinks in. */
private fun band(at: Long, today: LocalDate, zone: ZoneId): String {
    if (at !in 1..253402300799L) return ""
    val days = DAY.between(Instant.ofEpochSecond(at).atZone(zone).toLocalDate(), today)
    return when { days < 1 -> "Today"; days < 7 -> "This week"; days < 31 -> "This month"; else -> "Earlier" }
}

/** Who liked, followed, tagged or answered, newest first. */
@Stable
class ActivityScreen : Screen {
    override val key = "activity"
    override val place = Site.activity
    /** The kinds that show. None chosen means all of them. */
    private var kinds by mutableStateOf(emptySet<EventType>())
    /** Whether only the people the reader follows show. */
    private var near by mutableStateOf(false)
    private val all get() = kinds.isEmpty() && !near
    private val scroll = LazyListState()

    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val zone = ZoneId.systemDefault()
        val rows = remember(listing.rows, kinds, near, zone) { derivedStateOf {
            val today = LocalDate.now(zone)
            listing.rows.filter { it.kind == "event" && (kinds.isEmpty() || eventType(it.data.optString("name")) in kinds) && (!near || known(live, it)) }.groupBy { band(it.data.optLong("at"), today, zone) }
        } }.value
        val requests = listing.rows.firstOrNull { it.kind == "requests" }?.takeIf { !near && kinds.isEmpty() || EventType.FOLLOWS in kinds }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val padding = PaddingValues(top = top, bottom = bottom)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                Stated(live, listing, place, Modifier.padding(padding), "No activity yet" to "Likes, comments and new followers show up here.", { Lines(face = 44.dp) }) {
                    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                        if (requests != null) item(requests.key, "requests") { Requests(app, requests, moving()) }
                        if (rows.isEmpty() && !all) item("none") { Blank("Nothing of this kind", "Other notifications are hidden by your choice.", small = true, action = "Show all") { kinds = emptySet(); near = false } }
                        for ((name, events) in rows) {
                            if (name.isNotEmpty()) item("band $name", "band") { Section(name, moving()) }
                            items(events, { it.key }, { it.kind }) { row -> Event(app, live, row, moving()) }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) {
                TopBar(app, "Notifications") {
                    Tap(Icons.Filters, if (all) "Choose what shows" else "Choose what shows, some are hidden", tint = if (all) colors.strong else colors.action) { app.show { KindSheet(kinds, near) { some, close -> kinds = some; near = close; app.hide() } } }
                }
            }
        }
    }
}

/** Whether somebody the reader follows did this, as far as Instagram has said whom they follow. */
internal fun known(live: Live, row: Entry): Boolean = (row.data.optJSONArray("links").items { it.optString("handle") } + row.data.optString("person"))
    .any { name -> name.isNotEmpty() && live.feeds.person(name)?.let { live.feeds.bond(it).following } == true }

/** Ticks change nothing until Apply. */
@Composable
private fun KindSheet(now: Set<EventType>, near: Boolean, apply: (Set<EventType>, Boolean) -> Unit) {
    var close by remember { mutableStateOf(near) }
    var picked by remember { mutableStateOf(now) }
    SheetTitle("Show")
    for (kind in listOf(EventType.MENTIONS, EventType.COMMENTS, EventType.LIKES, EventType.FOLLOWS)) CheckRow(if (kind == EventType.MENTIONS) "Tags and mentions" else if (kind == EventType.COMMENTS) "Comments" else if (kind == EventType.FOLLOWS) "Follows" else kind.label, kind in picked) { on -> picked = if (on) picked + kind else picked - kind }
    CheckRow("People you follow", close, note = "Only those Instagram has told the applet about") { close = it }
    Note("With nothing ticked, everything shows.")
    Button("Apply", Modifier.fillMaxWidth().padding(horizontal = 16.dp), wide = true) { apply(picked, close) }
}

/** People who ask to follow. Instagram's own page takes the answer. */
@Stable
class RequestsScreen : Screen {
    override val key = "requests"
    override val place = Site.activity.copy(list = "requests")
    private val scroll = LazyListState()

    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        val more = live.feeds.follow(Site.people.list)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val padding = PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight)
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                Stated(live, listing, place, Modifier.padding(padding), "No follow requests" to "When someone asks to follow you, they show up here.", { Lines(face = 44.dp) }) {
                    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                        people(app, live, listing.rows) { who -> Button("Answer", kind = Kind.WINE, small = true) { app.reveal(place, "Follow requests", "Answer ${who.handle} in this list, then close to come back.") } }
                        item("how") { Note("Accept or delete a request on Instagram’s own page.") }
                        if (more.rows.isNotEmpty()) item("more") { Heading("Suggested for you", action = "See all") { app.suggestions() } }
                        people(app, live, more.rows.take(8))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Follow requests") }
        }
    }
}

@Composable
private fun Requests(app: App, row: Entry, modifier: Modifier) {
    val people = remember(row) { row.data.optJSONArray("people").items(Read::author) }
    val others = row.data.optInt("count") - 1
    ItemRow("Follow requests", modifier.clickable(role = Role.Button) { app.requests() }, people.firstOrNull()?.let { if (others > 1) "${it.handle} and $others others" else if (others == 1) "${it.handle} and 1 other" else it.handle }.orEmpty(),
        lead = { Faces(people.map { it.avatar }, Icons.People) }) { Icon(Icons.Right, colors.quiet, size = 18.dp) }
}

/** One face, or two that overlap. */
@Composable
private fun Faces(faces: List<String>, none: Glyph = Icons.Info) = Box(Modifier.size(44.dp)) {
    // Some of Instagram's own notices are about nobody.
    if (faces.isEmpty()) Sign(none, size = 44.dp)
    else if (faces.size < 2) Avatar(faces[0], 44.dp)
    else {
        Avatar(faces[1], 30.dp)
        Avatar(faces[0], 32.dp, Modifier.align(Alignment.BottomEnd).border(2.dp, colors.page, CircleShape))
    }
}

@Composable
private fun Event(app: App, live: Live, row: Entry, modifier: Modifier) {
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
            else -> app.reveal(Site.activity, "Activity on Instagram", "Open the heart to find this one. Close to come back.")
        }
    }
    val fresh = data.optBoolean("fresh")
    val rules = app.library.words
    val covered = remember(row, rules) { eventType(data.optString("name")).let { it == EventType.COMMENTS || it == EventType.MENTIONS } && rules.comment(false, said.text) }
    Row(modifier.fillMaxWidth().background(if (fresh) colors.cream else colors.page).line().clickable(role = Role.Button) { open() }.heightIn(min = 66.dp).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Faces(listOf(data.optString("pic"), data.optString("second")).filter(String::isNotEmpty))
        val time = ago(data.optLong("at") * 1000)
        if (covered) key(row, rules) { Filtered("activity preview", Modifier.weight(1f)) { Linked(said, 14.5f, 20.5f, lines = 4) { app.person(it.to) } } }
        else Column(Modifier.weight(1f)) {
            Linked(remember(said, time) { Words("${said.text} $time", said.spans + Span(said.text.length + 1, said.text.length + 1 + time.length, "time", "")) }, 14.5f, 20.5f, lines = 5) { app.person(it.to) }
            if (follow != null && roomy) FollowButton(app, live, follow)
        }
        if (follow != null) { if (!roomy || covered) FollowButton(app, live, follow) }
        else data.optString("thumb").takeIf(String::isNotEmpty)?.let { Picture(it, 160, Modifier.size(46.dp), Control) }
    }
}
