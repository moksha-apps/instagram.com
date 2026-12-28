package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.security.SecureRandom
import kotlinx.coroutines.*

internal const val ORIGINAL = "original"
private val handlePattern = Regex("[0-9a-f]{32}")

internal fun newProfile(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }
    .joinToString("") { "%02x".format(it) }

internal fun profileOrder(stored: String, removing: Set<String>): List<String> =
    (stored.split(',') + ORIGINAL).filter { it == ORIGINAL || handlePattern.matches(it) && it !in removing }.distinct()

/** Keep the existing default sign-in. Additional accounts have independent browser profiles.
 * Inactive profiles have local numbers, never unverified names, avatars or message counts. */
class Accounts(private val store: SharedPreferences) {
    private val removing get() = store.getStringSet("removing", emptySet()).orEmpty().toSet()
    var order by mutableStateOf(profileOrder(store.getString("order", "").orEmpty(), removing))
        private set
    val current = store.getString("current", null)?.takeIf { it in order } ?: ORIGINAL
    private val previous = store.getString("previous", null)?.takeIf { it in order && it != current }
    val handle get() = current.takeUnless { it == ORIGINAL }
    var switching by mutableStateOf(false)
        private set
    var cleanupPending by mutableStateOf(removing.isNotEmpty())
        private set

    fun title(id: String) = "Account " + store.getInt("number.$id", 1)

    fun move(id: String, step: Int) {
        val at = order.indexOf(id)
        if (switching || at < 0 || at + step !in order.indices) return
        order = order.toMutableList().apply { removeAt(at); add(at + step, id) }
        store.edit().putString("order", order.joinToString(",")).apply()
    }

    fun add(app: App) {
        if (switching) return
        if (app.outbox.current != null) return app.tell("Finish your upload before adding an account.")
        val id = newProfile()
        val number = store.getInt("next", 2)
        order = order + id
        store.edit().putInt("number.$id", number).putInt("next", number + 1)
            .putString("order", order.joinToString(",")).apply()
        switch(app, id)
    }

    fun remove(app: App, id: String) {
        if (id == ORIGINAL || id == current || id !in order || switching) return
        app.ask("Remove ${title(id)} from this phone?",
            "This deletes its local sign-in and saved site data on the next start. It does not delete your Instagram account.", "Remove") {
            order = order - id
            cleanupPending = true
            store.edit().putStringSet("removing", removing + id).remove("number.$id")
                .putString("order", order.joinToString(",")).apply()
        }
    }

    suspend fun clean(context: Context) {
        for (id in removing) {
            if (!handlePattern.matches(id) || id == current) continue
            val removed = try { Session.removeProfile(context, Bindings.CONFIG, Bindings.MODULE, id) }
                catch (_: ClientFailure) { false }
            if (removed && context.removeDrafts(id)) {
                context.deleteSharedPreferences(mediaFile(id))
                store.edit().putStringSet("removing", removing - id).apply()
            }
        }
        cleanupPending = removing.isNotEmpty()
    }

    fun switch(app: App, id: String) {
        if (id == current || id !in order || switching) return
        app.hide()
        if (app.outbox.current != null) return app.tell("Finish your upload or reopen the draft before switching.")
        switching = true
        app.playback.stop()
        app.recording?.end()
        app.scope.launch {
            val live = app.live
            val idle = withTimeoutOrNull(4_000) {
                while (live?.actions?.busy == true) delay(100)
                true
            }
            if (idle != true || id !in order) {
                switching = false
                app.tell("A change is still pending. Check Instagram before switching.")
                return@launch
            }
            val flushed = live == null || withTimeoutOrNull(2_000) {
                try { live.session.flushProfile() } catch (_: ClientFailure) { false }
            } == true
            if (id !in order) { switching = false; return@launch }
            live?.account?.cover()
            live?.actions?.stop()
            store.edit().putString("current", id).putString("previous", current)
                .putBoolean("flushFailed", !flushed).apply()
            app.context.recreate()
        }
    }

    fun announce(app: App, name: String?) {
        val before = previous ?: return
        if (!store.contains("previous")) return
        val warning = if (store.getBoolean("flushFailed", false)) " Previous sign-in may need refreshing." else ""
        store.edit().remove("previous").remove("flushFailed").apply()
        app.tell("Switched to ${name?.let { "@$it" } ?: title(current)}.$warning", "Undo") { switch(app, before) }
    }
}

fun App.accountsMenu() = show {
    val profiles = accounts
    SheetTitle("Accounts")
    for ((index, id) in profiles.order.withIndex()) {
        val active = id == profiles.current
        val who = live?.account?.takeIf { active && it.phase == Phase.READY && !it.covered }?.self?.handle
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ChoiceRow(who?.let { "@$it" } ?: profiles.title(id), active) {
                    if (active) hide() else profiles.switch(this@accountsMenu, id)
                }
            }
            if (index > 0) Tap(Icons.ArrowUp, "Move ${profiles.title(id)} up") { profiles.move(id, -1) }
            if (index < profiles.order.lastIndex) Tap(Icons.ArrowDown, "Move ${profiles.title(id)} down") { profiles.move(id, 1) }
            if (!active && id != ORIGINAL) Tap(Icons.Trash, "Remove ${profiles.title(id)}") { profiles.remove(this@accountsMenu, id) }
        }
    }
    if (profiles.cleanupPending) Label("Removal pending. Reopen the app to finish.", Modifier.padding(16.dp), 14, colors.quiet)
    SheetRow("Add an account", Icons.PersonAdd) { profiles.add(this@accountsMenu) }
    if (live?.account?.phase == Phase.READY) {
        SheetRow("Sign out on Instagram", Icons.Globe) { reveal(Site.settings, "Sign out on Instagram") }
    }
}
