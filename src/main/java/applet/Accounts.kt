package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.security.SecureRandom
import kotlinx.coroutines.*
import org.json.JSONObject

internal const val ORIGINAL = "original"
private const val UNSTORED = "Couldn’t save that on this phone. Nothing was changed."
private val handlePattern = Regex("[0-9a-f]{32}")

internal fun newProfile(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }
    .joinToString("") { "%02x".format(it) }

internal fun profileOrder(stored: String, removing: Set<String>): List<String> =
    (stored.split(',') + ORIGINAL).filter { it == ORIGINAL || handlePattern.matches(it) && it !in removing }.distinct()

/** Whose sign-in a place on this phone holds, as Instagram last proved it. [out] means Instagram has asked that place to sign in since. */
data class Holder(val id: String, val handle: String, val name: String, val avatar: String, val out: Boolean)

/** Every account has its own browser profile, so its sign-in, drafts and settings are its own. The first one keeps the default profile.
 * A place is named after a person only once that person was proven in it, and has a number until then. */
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
    /** Links from other apps wait for the reader to say which account opens them. */
    var asks by mutableStateOf(store.getBoolean("asks", true))
        private set
    /** Names what was really deleted at this start, to say it once. */
    private var gone: List<String> = emptyList()
    private val holders = mutableStateMapOf<String, Holder>().apply { for (id in order) holder(id)?.let { put(id, it) } }

    private fun holder(id: String): Holder? = store.getString("who.$id", null)?.let {
        try { JSONObject(it).run { Holder(getString("id"), getString("handle"), getString("name"), getString("pic"), optBoolean("out")) } } catch (_: org.json.JSONException) { null }
    }

    fun who(id: String): Holder? = holders[id]
    fun title(id: String) = holders[id]?.handle ?: ("Account " + store.getInt("number.$id", 1))

    /** The account this place was added from, while nobody has signed in here yet. */
    val from: String? get() = store.getString("from.$current", null)?.takeIf { it in order && it != current }

    /** Said while another account signs in beside the one the reader came from. */
    val staying get() = "Sign in with the other account. " + (from?.let { holders[it] }?.takeIf { !it.out }?.let { "${it.handle} stays signed in." } ?: "The one you came from stays as it is.")

    /** Instagram proved who is signed in here. */
    fun known(self: Self) = keep(Holder(self.id, self.handle, self.name, self.avatar, false)) { remove("from.$current") }

    /** Instagram asks this place to sign in. Whose it was is still worth showing. */
    fun out() { holders[current]?.let { keep(it.copy(out = true)) } }

    private fun keep(who: Holder, also: SharedPreferences.Editor.() -> Unit = {}) {
        if (holders[current] == who && !store.contains("from.$current")) return
        holders[current] = who
        store.edit().putString("who.$current", JSONObject().put("id", who.id).put("handle", who.handle).put("name", who.name).put("pic", who.avatar).put("out", who.out).toString()).apply { also() }.apply()
    }

    fun ask(on: Boolean) { asks = on; store.edit().putBoolean("asks", on).apply() }

    fun move(id: String, step: Int): Boolean {
        val at = order.indexOf(id)
        if (switching || at < 0 || at + step !in order.indices) return false
        order = order.toMutableList().apply { removeAt(at); add(at + step, id) }
        store.edit().putString("order", order.joinToString(",")).apply()
        return true
    }

    fun add(app: App) {
        if (switching) return
        app.hide()
        if (app.outbox.current != null) return app.tell("Finish your upload before adding an account")
        // A place where nobody was seen to sign in is used again, so giving up twice leaves one of them and not two.
        order.find { it != current && it != ORIGINAL && holders[it] == null && store.contains("from.$it") }?.let {
            store.edit().putString("from.$it", current).apply()
            return switch(app, it)
        }
        val id = newProfile()
        val number = store.getInt("next", 2)
        order = order + id
        store.edit().putInt("number.$id", number).putInt("next", number + 1).putString("from.$id", current)
            .putString("order", order.joinToString(",")).apply()
        switch(app, id)
    }

    /** True for a place whose sign-in page was never opened, so that the page opens by itself only the first time. */
    fun opening() = from != null && !store.getBoolean("opened.$current", false)

    /** Notes that the sign-in page is about to be seen here. False when that could not be stored, and then it may not open. */
    fun shows(): Boolean = from == null || store.getBoolean("opened.$current", false) || stored { putBoolean("opened.$current", true) }

    /**
     * Back to the account the reader came from. The new place goes only when its sign-in page was never opened. Once it was,
     * somebody may have signed in without the applet having heard of it, so it stays on the list, where it can be removed.
     */
    fun cancel(app: App) {
        val back = from ?: return
        switch(app, back, drop = opening() && holders[current] == null)
    }

    fun remove(app: App, id: String) {
        if (id == ORIGINAL || id !in order || switching) return
        val name = title(id)
        app.scope.launch {
            val drafts = withContext(Dispatchers.IO) { app.context.draftFolder(id).listFiles().orEmpty().sumOf { it.listFiles().orEmpty().count { one -> one.isDirectory } } }
            app.ask("Remove $name?", "You’ll be signed out here only. Your Instagram account stays as it is." + when (drafts) {
                0 -> ""; 1 -> " 1 draft for this account is deleted from this phone."; else -> " $drafts drafts for this account are deleted from this phone."
            }, "Remove") {
                if (id == current) switch(app, order.first { it != id }, drop = true)
                else if (stored { drop(id) }) dropped(id) else app.tell(UNSTORED)
            }
        }
    }

    /**
     * Writes [change] and says whether it reached the phone's storage. Preferences keep a change in memory even when writing
     * it failed, and a later write would then carry it along, so the old values go back.
     */
    private fun stored(change: SharedPreferences.Editor.() -> Unit): Boolean {
        val before = store.all
        val edit = store.edit().apply(change)
        if (edit.commit()) return true
        val back = store.edit()
        for (key in store.all.keys - before.keys) back.remove(key)
        for ((key, value) in before) when (value) {
            is String -> back.putString(key, value)
            is Boolean -> back.putBoolean(key, value)
            is Int -> back.putInt(key, value)
            is Set<*> -> back.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        back.apply()
        return false
    }

    /** Takes [id] off the list. What it kept is deleted by [clean], at a start where nothing uses it. */
    private fun SharedPreferences.Editor.drop(id: String) = putStringSet("removing", removing + id).putString("gone.$id", title(id))
        .remove("number.$id").remove("who.$id").remove("from.$id").remove("opened.$id").putString("order", (order - id).joinToString(","))

    private fun dropped(id: String) {
        order = order - id
        holders.remove(id)
        cleanupPending = true
    }

    suspend fun clean(context: Context) {
        for (id in removing) {
            if (!handlePattern.matches(id) || id == current) continue
            val removed = try { Session.removeProfile(context, Bindings.CONFIG, Bindings.MODULE, id) }
                catch (_: ClientFailure) { false }
            if (removed && context.removeDrafts(id) && context.deleteSharedPreferences(mediaFile(id))) {
                val name = store.getString("gone.$id", null) ?: "The account"
                if (stored { putStringSet("removing", removing - id).remove("gone.$id") }) gone = gone + name
            }
        }
        cleanupPending = removing.isNotEmpty()
    }

    fun switch(app: App, id: String) = switch(app, id, false)

    private fun switch(app: App, id: String, drop: Boolean) {
        if (id == current || id !in order || switching) return
        app.hide()
        if (app.outbox.current != null) return app.tell("Finish your upload or reopen the draft before switching")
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
                app.tell("A change is still on its way to Instagram. Try again in a moment.")
                return@launch
            }
            val flushed = drop || live == null || withTimeoutOrNull(2_000) {
                try { live.session.flushProfile() } catch (_: ClientFailure) { false }
            } == true
            if (id !in order) { switching = false; return@launch }
            val written = stored {
                putString("current", id).putBoolean("flushFailed", !flushed)
                if (drop) { remove("previous"); drop(current) } else putString("previous", current)
            }
            if (!written) { switching = false; app.tell(UNSTORED); return@launch }
            if (drop) dropped(current)
            live?.account?.cover()
            live?.actions?.stop()
            app.context.recreate()
        }
    }

    /** Says what changed, once the account that is open now has been proven or has to sign in. */
    fun announce(app: App) {
        if (gone.isNotEmpty()) app.tell(gone.joinToString(" and ") + (if (gone.size == 1) " is" else " are") + " removed from this phone")
        gone = emptyList()
        // A place nobody signed in to yet has its own screen, with its own way back.
        if (from != null) return
        val before = previous ?: return
        if (!store.contains("previous")) return
        val warning = if (store.getBoolean("flushFailed", false)) " ${title(before)} may have to sign in again." else ""
        store.edit().remove("previous").remove("flushFailed").apply()
        app.tell("Now using ${title(current)}.$warning".let { if (warning.isEmpty()) it.dropLast(1) else it }, "Undo") { switch(app, before) }
    }
}
