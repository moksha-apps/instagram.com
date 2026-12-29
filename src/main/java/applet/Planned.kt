package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.*
import org.json.JSONObject

fun App.planned() { if (live != null) open(PlannedScreen()) }

/** A post that waits for its time. */
@Immutable
data class Plan(val id: String, val at: Long, val caption: String, val cover: String, val film: Boolean, val count: Int) {
    val name get() = if (film) "reel" else "post"
    fun entry() = Entry("$id $at ${caption.hashCode()}", "plan", null, null, JSONObject().put("id", id).put("at", at).put("caption", caption).put("cover", cover).put("film", film).put("count", count))
}

private val Entry.plan get() = Plan(data.optString("id"), data.optLong("at"), data.optString("caption"), data.optString("cover"), data.optBoolean("film"), data.optInt("count"))

/** Everything that waits for its time. */
@Stable
class PlannedScreen : Screen {
    override val key = "planned"
    override val place = Site.planned
    private var fresh = false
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

    /** Every change is made in Instagram's own calendar, which is read again afterwards. */
    @Composable
    private fun PlanSheet(app: App, live: Live, plan: Plan) {
        fun change(what: String) = app.finish(Effect.PLANNED, place, hint = "Find your ${plan.name} for ${app.moment(plan.at)}. $what") {
            live.account.self?.let { live.web.outdate(Site.profile(it.handle)) }
            live.actions.refresh(live.feeds.follow(place.list), place)
        }
        SheetTitle(plan.caption.lineSequence().first().take(80).ifEmpty { "Scheduled ${plan.name}" })
        SheetRow("Share now", Icons.Plane, note = OPENS) { change("Its menu lets you share it at once.") }
        SheetRow("Change time", Icons.Clock, note = OPENS) { change("Its menu lets you change the time.") }
        SheetRow("Edit", Icons.Edit, note = OPENS) { change("Its menu lets you edit it.") }
        SheetRow("Delete", Icons.Trash, colors.danger, note = OPENS) { change("Its menu lets you delete it.") }
    }
}
