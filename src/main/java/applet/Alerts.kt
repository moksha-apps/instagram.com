package applet

import android.content.Context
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
    val until: Long = 0
) {
    fun allows(kind: Alert, hour: Int, now: Long) = kind in enabled && now >= until &&
        (!quiet || hour in 8..21)
}

/** Only banners inside the running applet. No background browser or notification content. */
internal class Alerts(context: Context, profile: String) {
    private val store = context.getSharedPreferences(mediaFile(profile), Context.MODE_PRIVATE)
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
            store.getBoolean("$key.quiet", false), store.getLong("$key.paused", 0))
    }

    fun save(next: AlertRules = rules) {
        if (key.isEmpty()) return
        rules = next
        offered = true
        store.edit().putBoolean("$key.offered", true)
            .putStringSet("$key.alerts", next.enabled.map { it.name }.toSet())
            .putBoolean("$key.quiet", next.quiet).putLong("$key.paused", next.until).apply()
    }
}

@Composable
internal fun OfferAlerts(app: App) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label("Get alerts while using Instagram?", Modifier.weight(1f).padding(end = 8.dp), 15, colors.strong)
        Pill("Choose") { app.alerts.save(); app.show { AlertSheet(app) } }
        Tap(Icons.Close, "Skip in-app alerts") { app.alerts.save() }
    }
}

@Composable
internal fun AlertSheet(app: App) {
    val settings = app.alerts
    val rules = settings.rules
    SheetTitle("In-app alerts")
    Label("While this account is open, show a banner when Instagram sends an update. Some events only arrive when you visit Activity or Messages. Banners hide message text.", Modifier.padding(16.dp), 15, colors.quiet)
    for (kind in Alert.entries) Toggle(kind.label, "", kind in rules.enabled) { on ->
        settings.save(rules.copy(enabled = if (on) rules.enabled + kind else rules.enabled - kind))
    }
    Toggle("Quiet at night", "10 PM to 8 AM, local time", rules.quiet) { settings.save(rules.copy(quiet = it)) }
    var paused by remember(rules.until) { mutableStateOf(rules.until > System.currentTimeMillis()) }
    LaunchedEffect(rules.until) {
        if (paused) {
            kotlinx.coroutines.delay((rules.until - System.currentTimeMillis()).coerceAtLeast(0))
            paused = false
        }
    }
    SheetRow(if (paused) "Resume alerts now" else "Pause for one hour", Icons.Clock) {
        settings.save(rules.copy(until = if (paused) 0L else System.currentTimeMillis() + 3_600_000L))
    }
}

@Composable
internal fun WatchAlerts(app: App, live: Live) {
    val rules = app.alerts.rules
    if (!app.fronted || rules.enabled.isEmpty()) return
    val owner = live.account.verifiedScope ?: return
    fun banner(kind: Alert) {
        if (!rules.allows(kind, LocalTime.now().hour, System.currentTimeMillis()) ||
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
