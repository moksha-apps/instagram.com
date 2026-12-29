package applet

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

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
            Label(shown.atDay(1).said("MMMMy"), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite; heading() }, 15, colors.strong, FontWeight.Bold, 1, TextAlign.Center)
            Tap(Icons.Right, "Month after", enabled = shown < YearMonth.from(open.endInclusive)) { shown = shown.plusMonths(1) }
        }
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            for (one in DayOfWeek.entries) Label(one.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f).padding(vertical = 6.dp), 11, colors.quiet, lines = 1, align = TextAlign.Center, mono = true)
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
    Box(modifier.height(48.dp).clip(Control).clickable(enabled = open, role = Role.RadioButton, onClick = choose).padding(1.dp).clip(Control).background(if (on) colors.action else Color.Transparent)
        .clearAndSetSemantics { contentDescription = date.said("EEEEdMMMM") + if (marked) ", has a scheduled post" else ""; selected = on; role = Role.RadioButton; if (open) onClick { choose(); true } else disabled() }
        .drawBehind { if (marked) drawCircle(dot, 2.dp.toPx(), Offset(size.width / 2, size.height - 6.dp.toPx())) }, Alignment.Center) {
        Label("${date.dayOfMonth}", size = 14.5f, color = ink, weight = if (on || marked) FontWeight.Bold else FontWeight.Normal, lines = 1)
    }
}
