package applet

import android.app.TimePickerDialog
import android.content.SharedPreferences
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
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

/** The kinds of news that can be left to the people the reader follows. */
private val CLOSER = listOf(Alert.LIKES, Alert.COMMENTS)

internal data class AlertRules(
    val enabled: Set<Alert> = emptySet(),
    val quiet: Boolean = false,
    val until: Long = 0,
    val start: Int = 22 * 60,
    val end: Int = 8 * 60,
    /** Kinds that only count when somebody the reader follows did it. */
    val near: Set<Alert> = emptySet()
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
internal class Alerts(private val store: Store) {
    constructor(prefs: SharedPreferences) : this(Store(prefs))
    private var key = ""
    var rules by mutableStateOf(AlertRules())
        private set
    var offered by mutableStateOf(true)
        private set

    fun bind(owner: String?) {
        key = owner?.let(::ownerKey).orEmpty()
        // The offer itself writes, so it never comes before a clean read.
        offered = key.isEmpty() || store.read(true) { getBoolean("$key.offered", false) }
        val choices = store.read(null) { getStringSet("$key.alerts", emptySet()) }.orEmpty()
        rules = if (key.isEmpty()) AlertRules() else AlertRules(
            Alert.entries.filterTo(mutableSetOf()) { it.name in choices },
            store.read(false) { getBoolean("$key.quiet", false) }, store.read(0L) { getLong("$key.paused", 0) },
            store.read(22 * 60) { getInt("$key.quietStart", 22 * 60) }, store.read(8 * 60) { getInt("$key.quietEnd", 8 * 60) },
            store.read(null) { getStringSet("$key.near", emptySet()) }.orEmpty().let { names -> CLOSER.filterTo(mutableSetOf()) { it.name in names } }
        ).let { if (it.validWindow()) it else it.copy(start = 22 * 60, end = 8 * 60) }
    }

    fun save(owner: String, next: AlertRules = rules) {
        if (key != ownerKey(owner) || !next.validWindow() || !store.free()) return
        rules = next
        offered = true
        store.write {
            putBoolean("$key.offered", true)
            putStringSet("$key.alerts", next.enabled.map { it.name }.toSet())
            putStringSet("$key.near", next.near.map { it.name }.toSet())
            putInt("$key.quietStart", next.start)
            putInt("$key.quietEnd", next.end)
            putBoolean("$key.quiet", next.quiet)
            putLong("$key.paused", next.until)
        }
    }
}

/** Asks once which news may show, over the first page that has something to read. */
@Composable
internal fun OfferAlerts(app: App) {
    val owner = app.live?.account?.verifiedScope ?: return
    val free = LocalFront.current && app.fronted && app.sheet == null && app.question == null && app.toast == null
    LaunchedEffect(owner, free) {
        if (!free || app.alerts.offered) return@LaunchedEffect
        kotlinx.coroutines.delay(1_500)
        if (app.live?.account?.verifiedScope != owner || app.alerts.offered) return@LaunchedEffect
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

/** Which news shows as a banner while the applet is open. */
@Composable
internal fun AlertPage(app: App, owner: String) {
    val settings = app.alerts
    val rules = settings.rules
    var paused by remember(rules.until) { mutableStateOf(rules.until > System.currentTimeMillis()) }
    LaunchedEffect(rules.until) {
        if (paused) {
            kotlinx.coroutines.delay((rules.until - System.currentTimeMillis()).coerceAtLeast(0))
            paused = false
        }
    }
    Go("Pause all", if (paused) "Until ${clocked(app, java.time.Instant.ofEpochMilli(rules.until).atZone(java.time.ZoneId.systemDefault()).toLocalTime())}" else "Off") { app.show { PauseSheet(app, owner, paused) } }
    Go("Sleep mode", if (rules.quiet) "${clocked(app, rules.start)} to ${clocked(app, rules.end)}" else "Off") { app.show { SleepSheet(app, owner) } }
    Section("Tell me about")
    for (kind in Alert.entries) {
        if (kind in CLOSER) Go(kind.label, if (kind !in rules.enabled) "Off" else if (kind in rules.near) "People you follow" else "Everyone") { app.show { FromSheet(app, owner, kind) } }
        else Toggle(kind.label, "", kind in rules.enabled) { on -> settings.save(owner, rules.copy(enabled = if (on) rules.enabled + kind else rules.enabled - kind)) }
    }
    Note("These show at the bottom of the screen while this account is open, without the text of a message. Some news arrives only when you open Notifications or Messages.")
    Section("When the applet is closed")
    Go("Push and email from Instagram", note = OPENS) { app.reveal(Place("/accounts/notifications/"), "Notifications", "These come from Instagram’s own app and by email, also while this applet is closed.") }
}

private fun clocked(app: App, time: LocalTime): String = time.format(java.time.format.DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(app.context)) "HH:mm" else "h:mm a"))
private fun clocked(app: App, minutes: Int) = clocked(app, LocalTime.ofSecondOfDay(minutes * 60L))

@Composable
private fun PauseSheet(app: App, owner: String, paused: Boolean) {
    fun until(time: Long) { app.alerts.save(owner, app.alerts.rules.copy(until = time)); app.hide() }
    SheetTitle("Pause all")
    if (paused) SheetRow("Turn back on", Icons.Bell) { until(0L) }
    SheetRow("For one hour", Icons.Clock) { until(System.currentTimeMillis() + 3_600_000L) }
    SheetRow("Until ${clocked(app, 8 * 60)} tomorrow", Icons.Moon) { until(java.time.LocalDate.now().plusDays(1).atTime(8, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) }
}

/** Whose likes or comments show. */
@Composable
private fun FromSheet(app: App, owner: String, kind: Alert) {
    val rules = app.alerts.rules
    val now = if (kind !in rules.enabled) 0 else if (kind in rules.near) 1 else 2
    SheetTitle(kind.label)
    listOf("Off", "From people I follow", "From everyone").forEachIndexed { at, label ->
        ChoiceRow(label, at == now) {
            app.alerts.save(owner, rules.copy(enabled = if (at == 0) rules.enabled - kind else rules.enabled + kind, near = if (at == 1) rules.near + kind else rules.near - kind))
            app.hide()
        }
    }
    Note("Someone counts as followed once Instagram has said so in this session. Until then their news waits in Notifications.")
}

@Composable
private fun SleepSheet(app: App, owner: String) {
    val rules = app.alerts.rules
    SheetTitle("Sleep mode")
    Toggle("Use sleep mode", "", rules.quiet) { app.alerts.save(owner, rules.copy(quiet = it)) }
    QuietTimes(app, owner, rules)
    Note("Nothing shows between these times, every day.")
}

@Composable
private fun QuietTimes(app: App, owner: String, rules: AlertRules) {
    var changingStart by remember(owner) { mutableStateOf<Boolean?>(null) }
    var invalid by remember(owner) { mutableStateOf(false) }
    val use24 = DateFormat.is24HourFormat(app.context)
    SheetRow("From", value = clocked(app, rules.start), enabled = rules.quiet) { changingStart = true }
    SheetRow("To", value = clocked(app, rules.end), note = if (rules.end < rules.start) "The next day" else "", enabled = rules.quiet) { changingStart = false }
    if (invalid) Label("Choose two different times.", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), 13.5f, colors.danger)
    val start = changingStart ?: return
    val selected = if (start) rules.start else rules.end
    DisposableEffect(owner, start, rules) {
        val proof = app.live?.account?.proof?.value
        val picker = TimePickerDialog(app.context, { _, hour, minute ->
            val time = hour * 60 + minute
            val next = if (start) rules.copy(start = time) else rules.copy(end = time)
            invalid = !next.validWindow()
            if (!invalid && app.fronted && proof != 0L && app.live?.account?.run { verifiedScope == owner && this.proof.value == proof } == true) app.alerts.save(owner, next)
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
            // The first number is what was there already. One that is not known yet says only that something came, or nothing.
            var last: Int? = null
            snapshotFlow { live.account.self?.let { it.messages to it.counted } }.collect { now ->
                val (count, counted) = now ?: return@collect
                val before = last
                if (before != null && count > before) banner(Alert.MESSAGES)
                if (counted) last = count else if (before != null) last = maxOf(before, count)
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
                    else activityAlert(row.data.optString("name"))?.takeIf { it in rules.enabled && (it !in rules.near || known(live, row)) }
                }?.let(::banner)
                seen = rows.mapTo(hashSetOf()) { it.key }
            }
        }
    }
}
