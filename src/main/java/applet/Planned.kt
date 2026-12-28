package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.*
import kotlinx.coroutines.launch
import org.json.JSONObject

fun App.planned() { if (live != null) open(PlannedScreen()) }

/** A post that waits for its time. */
@Immutable
data class Plan(val id: String, val at: Long, val caption: String, val cover: String, val film: Boolean, val count: Int) {
    val name get() = if (film) "reel" else "post"
    fun entry() = Entry("$id $at ${caption.hashCode()}", "plan", null, null, JSONObject().put("id", id).put("at", at).put("caption", caption).put("cover", cover).put("film", film).put("count", count))
}

private val Entry.plan get() = Plan(data.optString("id"), data.optLong("at"), data.optString("caption"), data.optString("cover"), data.optBoolean("film"), data.optInt("count"))

/** Changes planned posts in Instagram's own calendar. */
private class Planner(live: Live) : Changer(live, "your scheduled posts") {
    private suspend fun open(plan: Plan) {
        if (!composer.step("planOpen", JSONObject().put("at", plan.at).put("file", fileOf(plan.cover)))) throw Stop("Couldn’t find it among your scheduled posts")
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
    private var fresh = false
    /** Those with a change on its way, by their id. */
    private val working = HashSet<String>()
    private var chosen by mutableStateOf<LocalDate?>(null)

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
                Stated(live, listing, place, Modifier.padding(top = top), "Nothing scheduled" to "Choose “Schedule” when you make a post or a reel, and it waits here.", { Lines(count = 6, face = 44.dp) }) {
                    val plans = remember(listing.rows) { listing.rows.map { it.plan }.sortedBy { it.at } }
                    val days = remember(plans) { plans.mapTo(HashSet()) { dayOf(it.at) } }
                    val today = LocalDate.now()
                    val shown = chosen ?: days.minOrNull() ?: today
                    val last = maxOf(today.plusDays(30), days.maxOrNull() ?: today)
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = top, bottom = bottom)) {
                        item("month") { Month(shown, minOf(today, days.minOrNull() ?: today)..last, marked = days) { chosen = it } }
                        item("day") { Eyebrow(date("EEEEdMMMM", shown.atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond() * 1000), Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp)) }
                        val here = plans.filter { dayOf(it.at) == shown }
                        if (here.isEmpty()) item("none") { Label("Nothing is scheduled on this day.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet) }
                        items(here, { it.id }) { plan ->
                            val open = { app.show { PlanSheet(app, live, plan) } }
                            val kind = if (plan.film) "Reel" else "Post"
                            ItemRow(plan.caption.ifEmpty { "No caption" }, moving(Modifier).clickable(role = Role.Button, onClick = open), "$kind · ${if (plan.at * 1000 > System.currentTimeMillis()) app.clock(plan.at) else "On its way now"}" + if (plan.count > 1) " · ${plan.count} pictures" else "",
                                lead = { Picture(plan.cover, 160, Modifier.size(44.dp), Control) }) { Tap(Icons.Dots, "More about this $kind", action = open) }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, "Scheduled") }
        }
    }

    @Composable
    private fun ColumnScope.PlanSheet(app: App, live: Live, plan: Plan) {
        SheetTitle(plan.caption.lineSequence().first().take(80).ifEmpty { "Scheduled ${plan.name}" })
        SheetRow("Share now", Icons.Plane) { app.ask("Share it now?", "Your ${plan.name} becomes visible at once.", "Share now", danger = false) { run(app, live, plan, "Sharing…", "Your ${plan.name} is shared", "Not shared") {
            Planner(live).share(plan)
            live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
        } } }
        SheetRow("Change time", Icons.Clock) { app.show { LaterSheet(app, plan.at) { at -> if (at != null && at != plan.at) run(app, live, plan, "Changing the time…", "Now on ${app.moment(at)}", "The time isn’t changed") { Planner(live).change(plan, at, plan.caption) } } } }
        SheetRow("Edit", Icons.Edit) { app.hide(); app.open(PlanScreen(app, plan)) }
        SheetRow("Delete", Icons.Trash, colors.danger) { app.ask("Delete this ${plan.name}?", "It will not be shared, and it can’t be brought back.", "Delete") { run(app, live, plan, "Deleting…", "Deleted", "Not deleted") { Planner(live).remove(plan) } } }
    }

    private fun run(app: App, live: Live, plan: Plan, busy: String, done: String, not: String, work: suspend () -> Unit) {
        app.hide()
        if (!working.add(plan.id)) return app.tell("Instagram is still busy with this ${plan.name}")
        app.tell(busy)
        live.actions.scope.launch {
            // It may have gone through all the same, so the list is read again before anything is tried twice.
            try { work(); app.tell(done, glyph = Icons.Check) } catch (stop: Stop) { app.tell("$not. ${stop.message}"); live.actions.again(place) }
            finally { working.remove(plan.id) }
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

    override val inner get() = changed && !busy

    override fun back(): Boolean {
        if (!changed || busy) return false
        app.ask("Discard your changes?", "The ${plan.name} stays scheduled as it was.", "Discard", no = "Keep editing") { app.visits.pop() }
        return true
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val caption = words.text.trim().toString()
        Page(app, "Edit scheduled ${plan.name}", {
            Send("Save", caption.length <= WORDS && changed) {
                if (at != plan.at && at < soonest()) app.tell("That time is too close now. Choose a later one.")
                else send(live, "Saved for ${app.moment(at)}") { Planner(live).change(plan, at, if (caption == plan.caption.trim()) plan.caption else caption) }
            }
        }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                val finding = CaptionBox(live, words, !busy) { Picture(plan.cover, 260, Modifier.size(72.dp), Control) }
                Problem()
                if (!finding) Step("Time", app.moment(at), Icons.Clock) { if (!busy) app.show { LaterSheet(app, at) { chosen -> chosen?.let { at = it } } } }
            }
        }
    }
}
