package applet

import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Instagram plans a post for the next 30 days, today included, and not for the next few minutes. */
private const val DAYS = 30L
fun soonest() = System.currentTimeMillis() / 1000 + 20 * 60

/** A moment in seconds as this phone writes it, such as "Wed 20 Jan, 20:15". */
fun App.moment(at: Long) = "${date("EEEdMMM", at * 1000)}, ${DateFormat.getTimeFormat(context).format(Date(at * 1000))}"

fun App.planned() { if (live != null) open(PlannedScreen()) }

/** A post that waits for its time. */
@Immutable
data class Plan(val id: String, val at: Long, val caption: String, val cover: String, val film: Boolean, val count: Int) {
    val name get() = if (film) "reel" else "post"
    fun entry() = Entry("$id $at ${caption.hashCode()}", "plan", null, null, JSONObject().put("id", id).put("at", at).put("caption", caption).put("cover", cover).put("film", film).put("count", count))
}

private val Entry.plan get() = Plan(data.optString("id"), data.optLong("at"), data.optString("caption"), data.optString("cover"), data.optBoolean("film"), data.optInt("count"))

/** Changes planned posts in Instagram's own calendar. */
private class Planner(live: Live) : Changer(live, "your planned posts") {
    private suspend fun open(plan: Plan) {
        if (!composer.step("planOpen", JSONObject().put("at", plan.at).put("file", fileOf(plan.cover)))) throw Stop("Couldn’t find it among your planned posts")
    }

    private fun put(old: Plan, new: Plan?) {
        val listing = live.feeds.follow(Site.planned.list)
        listing.rows = (listing.rows.map { it.plan }.filter { it.id != old.id } + listOfNotNull(new)).sortedBy { it.at }.map { it.entry() }
    }

    suspend fun change(old: Plan, at: Long, caption: String) = on(Site.planned, anew = true) {
        open(old)
        if (at != old.at) composer.time(at)
        if (caption != old.caption) composer.write(caption)
        // Instagram sends the two changes apart, and each has an answer of its own.
        finish("planSave", listOfNotNull("time".takeIf { at != old.at }, "words".takeIf { caption != old.caption }).joinToString(" "))
        put(old, old.copy(at = at, caption = caption))
    }

    suspend fun share(plan: Plan) = on(Site.planned, anew = true) { open(plan); finish("planNow", "now"); put(plan, null) }
    suspend fun remove(plan: Plan) = on(Site.planned, anew = true) { open(plan); finish("planDelete", "delete"); put(plan, null) }
}

/** Everything that waits for its time. */
@Stable
class PlannedScreen : Screen {
    override val key = "planned"
    override val place = Site.planned
    private val scroll = LazyListState()
    private var fresh = false

    override suspend fun top(app: App) = glide(scroll)

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = live.feeds.follow(place.list)
        // Posts leave this list by themselves when their time comes, so it is read again whenever it is opened.
        LaunchedEffect(live) { if (!fresh) { fresh = true; if (listing.known) live.actions.refresh(listing, place) } }
        Fetch(live, listing, place)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DockHeight
        val pull = rememberPull(listing) { live.actions.refresh(listing, place) }
        Box(Modifier.fillMaxSize()) {
            Pulled(pull, top) {
                Stated(live, listing, place, Modifier.padding(top = top), "Nothing planned" to "Choose “Share later” when you make a post or a reel, and it waits here.", { Lines(count = 6, face = 56.dp) }) {
                    LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(top = top, bottom = bottom)) {
                        items(listing.rows, { it.key }) { row ->
                            val plan = remember(row) { row.plan }
                            Row(Modifier.animateItem().fillMaxWidth().clickable(role = Role.Button) { app.show { PlanSheet(app, live, plan) } }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Picture(plan.cover, 200, Modifier.size(56.dp, 70.dp), RoundedCornerShape(6.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                    Label(if (plan.at * 1000 > System.currentTimeMillis()) app.moment(plan.at) else "On its way now", size = 16, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                                    Label(plan.caption.ifEmpty { "No caption" }, Modifier.padding(top = 2.dp), 14, colors.quiet, lines = 2)
                                }
                                if (plan.film || plan.count > 1) Icon(if (plan.film) Icons.Reels else Icons.Album, colors.quiet, size = 20.dp, label = if (plan.film) "Reel" else "${plan.count} pictures")
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Planned posts") }
        }
    }

    @Composable
    private fun PlanSheet(app: App, live: Live, plan: Plan) {
        SheetTitle(app.moment(plan.at))
        SheetRow("Change time or caption", Icons.Edit) { app.hide(); app.open(PlanScreen(app, plan)) }
        SheetRow("Share now", Icons.Share) { app.ask("Share it now?", "Your ${plan.name} becomes visible at once.", "Share now") { run(app, live, plan, "Sharing…", "Your ${plan.name} is shared", "Not shared") {
            Planner(live).share(plan)
            live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
        } } }
        SheetRow("Delete", Icons.Trash, colors.danger) { app.ask("Delete this ${plan.name}?", "It will not be shared, and it can’t be brought back.", "Delete") { run(app, live, plan, "Deleting…", "Deleted", "Not deleted") { Planner(live).remove(plan) } } }
    }

    private fun run(app: App, live: Live, plan: Plan, busy: String, done: String, not: String, work: suspend () -> Unit) {
        app.tell(busy)
        live.actions.scope.launch {
            // It may have gone through all the same, so the list is read again before anything is tried twice.
            try { work(); app.tell(done, glyph = Icons.Check) } catch (stop: Stop) { app.tell("$not. ${stop.message}"); live.actions.again(place) }
        }
    }
}

/** Changes one planned post. */
@Stable
private class PlanScreen(app: App, private val plan: Plan) : Shelving(app) {
    override val key = "plan:${plan.id}"
    override val place = null
    private val words = TextFieldState(plan.caption)
    private var at by mutableLongStateOf(plan.at)
    private val changed get() = at != plan.at || words.text.trim().toString() != plan.caption.trim()

    override fun back(): Boolean {
        if (!changed || busy) return false
        app.ask("Discard your changes?", "The ${plan.name} stays planned as it was.", "Discard") { app.visits.pop() }
        return true
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val caption = words.text.trim().toString()
        Page(app, "Planned ${plan.name}", {
            Send("Save", caption.length <= WORDS && changed) {
                if (at != plan.at && at < soonest()) app.tell("That time is too close now. Choose a later one.")
                else send(live, "Saved for ${app.moment(at)}") { Planner(live).change(plan, at, if (caption == plan.caption.trim()) plan.caption else caption) }
            }
        }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Picture(plan.cover, 260, Modifier.size(72.dp, 90.dp), RoundedCornerShape(6.dp))
                Typing(words, "Write a caption", Modifier.weight(1f).padding(start = 12.dp, top = 4.dp).heightIn(min = 90.dp), lines = 9, top = true, enabled = !busy)
            }
            Label("${WORDS - caption.length}", Modifier.align(Alignment.End).padding(horizontal = 16.dp).padding(bottom = 8.dp), 13, if (caption.length > WORDS) colors.danger else colors.quiet)
            Problem()
            Divider()
            Step("Time", app.moment(at), Icons.Clock) { if (!busy) app.open(WhenScreen(app, at) { chosen -> chosen?.let { at = it } }) }
        }
    }
}

/** Chooses a day and a time. [none] is the way back to no time at all. */
@Stable
class WhenScreen(private val app: App, start: Long?, private val none: String? = null, private val choose: (Long?) -> Unit) : Screen {
    override val key = "when"
    override val place = null
    override val bare = true
    private val zone = ZoneId.systemDefault()
    private val first = start?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDateTime() } ?: LocalDateTime.now(zone).plusHours(2).withMinute(0)
    private var day by mutableStateOf(first.toLocalDate())
    private var hour by mutableIntStateOf(first.hour)
    private var minute by mutableIntStateOf(first.minute)
    private val at get() = day.atTime(hour, minute).atZone(zone).toEpochSecond()

    @Composable
    override fun Draw(app: App, live: Live) {
        val good = at >= soonest()
        Page(app, "Share later", { Button("Done", Modifier.padding(end = 8.dp), enabled = good, small = true) { choose(at); app.back() } }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Label(app.moment(at), Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, 22, colors.strong, FontWeight.Bold)
                Label(if (good) "Instagram shares it by itself then." else "Choose a time at least 20 minutes from now.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), 14, if (good) colors.quiet else colors.danger)
                Days()
                Clock()
                if (none != null) Button(none, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp), kind = Kind.LINE, small = true) { choose(null); app.back() }
            }
        }
    }

    /** The days Instagram takes, as whole weeks. The first of a month carries its name. */
    @Composable
    private fun Days() {
        val locale = Locale.getDefault()
        val today = remember { LocalDate.now(zone) }
        val start = remember { today.with(WeekFields.of(locale).dayOfWeek(), 1) }
        val last = today.plusDays(DAYS - 1)
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) {
            Row { for (one in 0L..6L) Label(start.plusDays(one).dayOfWeek.getDisplayName(TextStyle.SHORT, locale), Modifier.weight(1f).clearAndSetSemantics { }, 12, colors.quiet, align = androidx.compose.ui.text.style.TextAlign.Center, lines = 1) }
            var week = start
            while (week <= last) {
                Row(Modifier.padding(top = 4.dp)) {
                    for (one in 0L..6L) {
                        val date = week.plusDays(one)
                        val open = date in today..last
                        val on = date == day
                        Column(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) colors.action else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable(enabled = open, role = Role.RadioButton) { day = date }
                            .clearAndSetSemantics { contentDescription = date("EEEEdMMMM", date.atStartOfDay(zone).toEpochSecond() * 1000); selected = on; role = Role.RadioButton; if (open) onClick { day = date; true } else disabled() },
                            Arrangement.Center, Alignment.CenterHorizontally) {
                            val ink = if (on) colors.onAction else if (!open) colors.divider else if (date == today) colors.action else colors.strong
                            if (date.dayOfMonth == 1 || date == today) Label(if (date == today) "Today" else date.month.getDisplayName(TextStyle.SHORT, locale), size = 10, color = ink, weight = FontWeight.Bold, lines = 1)
                            Label("${date.dayOfMonth}", size = 16, color = ink, weight = if (on || date == today) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                week = week.plusDays(7)
            }
        }
    }

    @Composable
    private fun Clock() {
        val whole = DateFormat.is24HourFormat(app.context)
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Alignment.Center) {
            Spacer(Modifier.fillMaxWidth().height(ROW).clip(RoundedCornerShape(12.dp)).background(colors.field))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (whole) Wheel("Hour", 24, hour, { "%02d".format(it) }) { hour = it }
                else Wheel("Hour", 12, hour % 12, { "${if (it == 0) 12 else it}" }) { hour = hour / 12 * 12 + it }
                Label(":", size = 22, color = colors.strong, weight = FontWeight.Bold)
                Wheel("Minute", 60, minute, { "%02d".format(it) }) { minute = it }
                if (!whole) { val halves = remember { java.text.DateFormatSymbols.getInstance().amPmStrings }; Wheel("Half of the day", 2, hour / 12, { halves[it] }) { hour = it * 12 + hour % 12 } }
            }
        }
    }

    /** One part of the time. It turns under the finger and rests on a value. */
    @Composable
    private fun Wheel(name: String, count: Int, value: Int, text: (Int) -> String, change: (Int) -> Unit) {
        val scroll = rememberLazyListState(value)
        val scope = rememberCoroutineScope()
        val now by rememberUpdatedState(change)
        val middle by remember { derivedStateOf { val high = scroll.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1; (scroll.firstVisibleItemIndex + (scroll.firstVisibleItemScrollOffset.toFloat() / high).roundToInt()).coerceIn(0, count - 1) } }
        LaunchedEffect(scroll) { snapshotFlow { middle }.collect { now(it) } }
        LazyColumn(Modifier.width(76.dp).height(ROW * 5).clearAndSetSemantics {
            contentDescription = name
            stateDescription = text(value)
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..(count - 1).toFloat(), count - 2)
            setProgress { wanted -> scope.launch { scroll.scrollToItem(wanted.roundToInt().coerceIn(0, count - 1)) }; true }
        }, scroll, PaddingValues(vertical = ROW * 2), flingBehavior = rememberSnapFlingBehavior(scroll)) {
            items(count) { index ->
                Box(Modifier.fillMaxWidth().height(ROW).clickable(null, null) { scope.launch { scroll.animateScrollToItem(index) } }.graphicsLayer {
                    val away = abs(index - scroll.firstVisibleItemIndex - scroll.firstVisibleItemScrollOffset / size.height)
                    alpha = (1f - away * .32f).coerceAtLeast(.15f)
                    val scale = (1f - away * .08f).coerceAtLeast(.8f)
                    scaleX = scale; scaleY = scale
                }, Alignment.Center) { Label(text(index), size = 22, color = colors.strong, weight = FontWeight.Bold, lines = 1) }
            }
        }
    }

    private companion object { val ROW = 44.dp }
}
