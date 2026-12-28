package applet

import android.app.TimePickerDialog
import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalTime

internal enum class Alert(val label: String) {
    MESSAGES("Messages"), COMMENTS("Comments and replies"), MENTIONS("Mentions and tags"),
    FOLLOWERS("Followers"), LIKES("Likes")
}

internal fun activityAlert(name: String): Alert? = when (eventType(name)) {
    EventType.LIKES -> Alert.LIKES
    EventType.MENTIONS -> Alert.MENTIONS
    EventType.COMMENTS -> Alert.COMMENTS
    EventType.FOLLOWS -> Alert.FOLLOWERS
    else -> null
}

internal data class AlertRules(
    val enabled: Set<Alert> = emptySet(),
    val quiet: Boolean = false,
    val until: Long = 0,
    val start: Int = 22 * 60,
    val end: Int = 8 * 60
) {
    // Local minutes since midnight. The end is the first minute with alerts.
    fun allows(kind: Alert, hour: Int, now: Long, minute: Int = 0): Boolean {
        if (kind !in enabled || now < until) return false
        val time = hour * 60 + minute
        return !quiet || if (start < end) time !in start until end else time in end until start
    }

    fun validWindow() = start in 0..1439 && end in 0..1439 && start != end
}

/** Only banners inside the running applet. No background browser or notification content. */
internal class Alerts(private val store: SharedPreferences) {
    constructor(context: Context, profile: String) :
        this(context.getSharedPreferences(mediaFile(profile), Context.MODE_PRIVATE))
    private var key = ""
    var rules by mutableStateOf(AlertRules())
        private set
    var offered by mutableStateOf(true)
        private set

    fun bind(owner: String?) {
        key = owner?.let(::ownerKey).orEmpty()
        offered = key.isEmpty() || store.getBoolean("$key.offered", false)
        val choices = store.getStringSet("$key.alerts", emptySet()).orEmpty()
        rules = if (key.isEmpty()) AlertRules() else AlertRules(
            Alert.entries.filterTo(mutableSetOf()) { it.name in choices },
            store.getBoolean("$key.quiet", false), store.getLong("$key.paused", 0),
            store.getInt("$key.quietStart", 22 * 60), store.getInt("$key.quietEnd", 8 * 60)
        ).let { if (it.validWindow()) it else it.copy(start = 22 * 60, end = 8 * 60) }
    }

    fun save(owner: String, next: AlertRules = rules) {
        if (key != ownerKey(owner) || !next.validWindow()) return
        rules = next
        offered = true
        store.edit().putBoolean("$key.offered", true)
            .putStringSet("$key.alerts", next.enabled.map { it.name }.toSet())
            .putInt("$key.quietStart", next.start).putInt("$key.quietEnd", next.end)
            .putBoolean("$key.quiet", next.quiet).putLong("$key.paused", next.until).apply()
    }
}

/** Asks once which news may show, over the first page that has something to read. */
@Composable
internal fun OfferAlerts(app: App) {
    val owner = app.live?.account?.verifiedScope ?: return
    val free = app.fronted && app.sheet == null && app.question == null && app.toast == null
    LaunchedEffect(owner, free) {
        if (!free || app.alerts.offered) return@LaunchedEffect
        kotlinx.coroutines.delay(1_500)
        if (app.live?.account?.verifiedScope != owner) return@LaunchedEffect
        app.alerts.save(owner)
        app.show { AlertOffer(app, owner) }
    }
}

@Composable
internal fun AlertOffer(app: App, owner: String) {
    var kinds by remember { mutableStateOf(setOf(Alert.MESSAGES, Alert.COMMENTS, Alert.MENTIONS, Alert.FOLLOWERS)) }
    @Composable
    fun Choice(label: String, vararg of: Alert) = Toggle(label, "", of.all { it in kinds }) { on -> kinds = if (on) kinds + of else kinds - of.toSet() }
    SheetTitle("Turn on notifications?")
    Note("Choose what may reach you while this account is open. You can change this later in Settings.")
    Choice("Messages", Alert.MESSAGES)
    Choice("Comments and mentions", Alert.COMMENTS, Alert.MENTIONS)
    Choice("Likes", Alert.LIKES)
    Choice("New followers", Alert.FOLLOWERS)
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(10.dp)) {
        Button("Allow notifications", wide = true) { app.alerts.save(owner, app.alerts.rules.copy(enabled = kinds)); app.hide() }
        Button("Not now", kind = Kind.LINE, wide = true) { app.hide() }
    }
}

@Composable
internal fun AlertSheet(app: App) {
    val owner = app.live?.account?.verifiedScope ?: return
    val settings = app.alerts
    val rules = settings.rules
    SheetTitle("In-app alerts")
    Label("While this account is open, show a banner when Instagram sends an update. Some events only arrive when you visit Activity or Messages. Banners hide message text.", Modifier.padding(16.dp), 15, colors.quiet)
    for (kind in Alert.entries) Toggle(kind.label, "", kind in rules.enabled) { on ->
        settings.save(owner, rules.copy(enabled = if (on) rules.enabled + kind else rules.enabled - kind))
    }
    Toggle("Quiet hours", "Pause banners every day at local time.", rules.quiet) { settings.save(owner, rules.copy(quiet = it)) }
    if (rules.quiet) QuietTimes(app, owner, rules)
    var paused by remember(rules.until) { mutableStateOf(rules.until > System.currentTimeMillis()) }
    LaunchedEffect(rules.until) {
        if (paused) {
            kotlinx.coroutines.delay((rules.until - System.currentTimeMillis()).coerceAtLeast(0))
            paused = false
        }
    }
    SheetRow(if (paused) "Resume alerts now" else "Pause for one hour", Icons.Clock) {
        settings.save(owner, rules.copy(until = if (paused) 0L else System.currentTimeMillis() + 3_600_000L))
    }
}

@Composable
private fun QuietTimes(app: App, owner: String, rules: AlertRules) {
    var changingStart by remember(owner) { mutableStateOf<Boolean?>(null) }
    var invalid by remember(owner) { mutableStateOf(false) }
    val use24 = DateFormat.is24HourFormat(app.context)
    val format = remember(use24) { java.time.format.DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a") }
    fun label(minutes: Int) = LocalTime.ofSecondOfDay(minutes * 60L).format(format)
    Step("Start", label(rules.start), Icons.Clock) { changingStart = true }
    Step(if (rules.end < rules.start) "End next day" else "End", label(rules.end), Icons.Clock) { changingStart = false }
    if (invalid) Label("Choose different start and end times.", Modifier.padding(horizontal = 16.dp), 15, colors.danger)
    val start = changingStart ?: return
    val selected = if (start) rules.start else rules.end
    DisposableEffect(owner, start, rules) {
        val picker = TimePickerDialog(app.context, { _, hour, minute ->
            val time = hour * 60 + minute
            val next = if (start) rules.copy(start = time) else rules.copy(end = time)
            invalid = !next.validWindow()
            if (!invalid && app.fronted && app.live?.account?.verifiedScope == owner) app.alerts.save(owner, next)
        }, selected / 60, selected % 60, use24)
        picker.setOnDismissListener { changingStart = null }
        picker.show()
        onDispose { picker.setOnDismissListener(null); picker.dismiss() }
    }
}

@Composable
internal fun WatchAlerts(app: App, live: Live) {
    val rules = app.alerts.rules
    if (!app.fronted || rules.enabled.isEmpty()) return
    val owner = live.account.verifiedScope ?: return
    fun banner(kind: Alert) {
        val now = LocalTime.now()
        if (!rules.allows(kind, now.hour, System.currentTimeMillis(), now.minute) ||
            !app.fronted || app.live !== live || live.account.verifiedScope != owner || app.toast != null ||
            app.sheet != null || app.question != null || app.visits.top.bare || live.actions.pending != null) return
        val messages = kind == Alert.MESSAGES
        if (messages && app.visits.tab == Tab.INBOX || !messages && app.visits.top is ActivityScreen) return
        app.tell(if (messages) "Unread messages" else kind.label, "Open", Icons.Bell) {
            if (app.fronted && app.live === live && live.account.verifiedScope == owner) {
                if (messages) app.choose(Tab.INBOX) else app.activity()
            }
        }
    }
    if (Alert.MESSAGES in rules.enabled) {
        LaunchedEffect(live, owner, rules) {
            var last = live.account.self?.messages ?: 0
            snapshotFlow { live.account.self?.messages ?: 0 }.collect { count ->
                if (count > last) banner(Alert.MESSAGES)
                last = count
            }
        }
    }
    if (rules.enabled.any { it != Alert.MESSAGES }) {
        LaunchedEffect(live, owner, rules) {
            val started = System.currentTimeMillis() / 1000
            val listing = live.feeds.follow(Site.activity.list)
            var seen = listing.rows.mapTo(hashSetOf()) { it.key }
            snapshotFlow { listing.rows }.collect { rows ->
                rows.firstNotNullOfOrNull { row ->
                    if (row.kind != "event" || !row.data.optBoolean("fresh") || row.key in seen ||
                        row.data.optLong("at") < started) null
                    else activityAlert(row.data.optString("name"))?.takeIf { it in rules.enabled }
                }?.let(::banner)
                seen = rows.mapTo(hashSetOf()) { it.key }
            }
        }
    }
}
