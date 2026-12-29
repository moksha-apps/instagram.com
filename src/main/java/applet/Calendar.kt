package applet

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** How far ahead a time can be noted. */
private const val DAYS = 75L

/** A moment in seconds as this phone writes it, such as "Wed 20 Jan, 20:15". */
fun App.moment(at: Long) = "${date("EEEdMMM", at * 1000)}, ${clock(at)}"
fun App.clock(at: Long): String = DateFormat.getTimeFormat(context).format(Date(at * 1000))

fun dayOf(at: Long): LocalDate = Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate()
private fun LocalDate.said(skeleton: String) = date(skeleton, atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond() * 1000)

/** One month, from Monday to Sunday. Days outside [open] can be seen but not chosen, and those in [marked] carry a dot. */
@Composable
fun Month(chosen: LocalDate, open: ClosedRange<LocalDate>, modifier: Modifier = Modifier, marked: Set<LocalDate> = emptySet(), choose: (LocalDate) -> Unit) {
    var shown by remember { mutableStateOf(YearMonth.from(chosen)) }
    LaunchedEffect(chosen) { shown = YearMonth.from(chosen) }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Left, "Month before", enabled = shown > YearMonth.from(open.start)) { shown = shown.minusMonths(1) }
            Label(shown.atDay(1).said("MMMMy"), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite; heading() }, 15, colors.strong, FontWeight.Bold, 2, TextAlign.Center)
            Tap(Icons.Right, "Month after", enabled = shown < YearMonth.from(open.endInclusive)) { shown = shown.plusMonths(1) }
        }
        // Seven days share the width of a phone, so their short names and numbers grow only a little.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            for (one in DayOfWeek.entries) Tight { Label(one.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f).padding(vertical = 6.dp), 11, colors.quiet, lines = 1, align = TextAlign.Center, mono = true) }
        }
        val first = shown.atDay(1).let { it.minusDays(it.dayOfWeek.value - 1L) }
        for (week in 0L..5L) {
            val monday = first.plusWeeks(week)
            if (YearMonth.from(monday) > shown) break
            Row(Modifier.fillMaxWidth()) { for (one in 0L..6L) {
                val date = monday.plusDays(one)
                if (YearMonth.from(date) == shown) Day(date, date == chosen, date in open, date in marked, Modifier.weight(1f)) { choose(date) } else Spacer(Modifier.weight(1f))
            } }
        }
    }
}

@Composable
private fun Day(date: LocalDate, on: Boolean, open: Boolean, marked: Boolean, modifier: Modifier, choose: () -> Unit) {
    val ink = if (on) colors.onAction else if (open) colors.strong else colors.quiet.copy(alpha = .55f)
    val dot = if (on) colors.onAction else colors.note
    Box(modifier.heightIn(min = 48.dp).clip(Control).clickable(enabled = open, role = Role.RadioButton, onClick = choose).padding(1.dp).clip(Control).background(if (on) colors.action else Color.Transparent)
        .clearAndSetSemantics { contentDescription = date.said("EEEEdMMMM") + if (marked) ", has a scheduled post" else ""; selected = on; role = Role.RadioButton; if (open) onClick { choose(); true } else disabled() }
        .drawBehind { if (marked) drawCircle(dot, 2.dp.toPx(), Offset(size.width / 2, size.height - 6.dp.toPx())) }, Alignment.Center) {
        Tight { Label("${date.dayOfMonth}", size = 14.5f, color = ink, weight = if (on || marked) FontWeight.Bold else FontWeight.Normal, lines = 1) }
    }
}

/** Notes a day and a time to share a post at. Nothing shares it by itself. [none] is the way back to no time at all. */
@Composable
fun ColumnScope.LaterSheet(app: App, start: Long?, none: String? = null, choose: (Long?) -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val first = remember { start?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDateTime() } ?: LocalDateTime.now(zone).plusHours(2).withMinute(0) }
    var day by remember { mutableStateOf(first.toLocalDate()) }
    var hour by remember { mutableIntStateOf(first.hour) }
    var minute by remember { mutableIntStateOf(first.minute) }
    var turning by remember { mutableStateOf(false) }
    val at = day.atTime(hour, minute).atZone(zone).toEpochSecond()
    val today = remember { LocalDate.now(zone) }
    SheetTitle("Plan a time")
    Month(day, today..today.plusDays(DAYS - 1)) { day = it }
    Line("Time", Modifier.padding(top = 6.dp).clickable(role = Role.Button, onClickLabel = if (turning) "Close" else "Change") { turning = !turning }) {
        Label(app.clock(at), size = 15, color = colors.strong, weight = FontWeight.Medium)
        Icon(if (turning) Icons.Down else Icons.Right, colors.quiet, size = 18.dp)
    }
    AnimatedVisibility(turning, enter = Motion.open, exit = Motion.shut) { Clock(app, hour, minute, { hour = it }) { minute = it } }
    val good = at * 1000 > System.currentTimeMillis()
    Label(if (good) "This is a note for you. To have Instagram share it then, set this time in its app. That works up to 75 days ahead and needs a professional account." else "This time has passed. Choose a later one.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, 13.5f, if (good) colors.quiet else colors.danger)
    Button("Note ${day.said("dMMMM")}, ${app.clock(at)}", Modifier.fillMaxWidth().padding(horizontal = 16.dp), enabled = good, wide = true) { if (at * 1000 > System.currentTimeMillis()) { app.hide(); choose(at) } }
    if (none != null) Button(none, Modifier.fillMaxWidth().padding(horizontal = 16.dp), Kind.TEXT) { app.hide(); choose(null) }
}

@Composable
private fun Clock(app: App, hour: Int, minute: Int, hours: (Int) -> Unit, minutes: (Int) -> Unit) {
    val whole = DateFormat.is24HourFormat(app.context)
    // The rows of the wheel have one height, which the numbers must stay inside.
    Tight { Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Alignment.Center) {
        Spacer(Modifier.fillMaxWidth().height(ROW).clip(Control).background(colors.track))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (whole) Wheel("Hour", 24, hour, { "%02d".format(it) }, hours)
            else Wheel("Hour", 12, hour % 12, { "${if (it == 0) 12 else it}" }) { hours(hour / 12 * 12 + it) }
            Label(":", size = 20, color = colors.strong, weight = FontWeight.Bold)
            Wheel("Minute", 60, minute, { "%02d".format(it) }, minutes)
            if (!whole) { val halves = remember { java.text.DateFormatSymbols.getInstance().amPmStrings }; Wheel("Half of the day", 2, hour / 12, { halves[it] }) { hours(it * 12 + hour % 12) } }
        }
    } }
}

private val ROW = 44.dp

/** One part of the time. It turns under the finger and rests on a value. */
@Composable
private fun Wheel(name: String, count: Int, value: Int, text: (Int) -> String, change: (Int) -> Unit) {
    val scroll = rememberLazyListState(value)
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(change)
    val middle by remember { derivedStateOf { val high = scroll.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1; (scroll.firstVisibleItemIndex + (scroll.firstVisibleItemScrollOffset.toFloat() / high).roundToInt()).coerceIn(0, count - 1) } }
    LaunchedEffect(scroll) { snapshotFlow { middle }.collect { now(it) } }
    LazyColumn(Modifier.width(76.dp).height(ROW * 3).clearAndSetSemantics {
        contentDescription = name
        stateDescription = text(value)
        progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..(count - 1).toFloat(), count - 2)
        setProgress { wanted -> scope.launch { scroll.scrollToItem(wanted.roundToInt().coerceIn(0, count - 1)) }; true }
    }, scroll, PaddingValues(vertical = ROW), flingBehavior = rememberSnapFlingBehavior(scroll)) {
        items(count) { index ->
            Box(Modifier.fillMaxWidth().height(ROW).clickable(null, null) { scope.launch { scroll.animateScrollToItem(index) } }.graphicsLayer {
                val away = abs(index - scroll.firstVisibleItemIndex - scroll.firstVisibleItemScrollOffset / size.height)
                alpha = (1f - away * .32f).coerceAtLeast(.15f)
                val scale = (1f - away * .08f).coerceAtLeast(.8f)
                scaleX = scale; scaleY = scale
            }, Alignment.Center) { Label(text(index), size = 20, color = colors.strong, weight = FontWeight.Bold, lines = 1) }
        }
    }
}
