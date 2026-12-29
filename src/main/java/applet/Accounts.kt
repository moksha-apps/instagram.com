package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.io.File
import java.security.SecureRandom
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

/** Why it is not known which account to open. Nothing is opened, written or deleted until the reader has chosen. */
enum class Unsure { CHOICE, LIST }

/** What was read of the list of accounts. [removed] can be deleted for good, and never opened. */
internal class Roll(val order: List<String>, val current: String?, val removed: List<String>, val unsure: Unsure?)

private val named = Regex("name=\"(?:who|number)\\.([0-9a-f]{32})\"")
private val taken = Regex("<string>([0-9a-f]{32})</string>|name=\"gone\\.([0-9a-f]{32})\"")

/** [raw] is the text of a stored list that the phone could not make sense of. */
internal fun roll(all: Map<String, *>, raw: String?): Roll {
    if (raw != null) {
        val removed = taken.findAll(raw).map { it.groupValues[1] + it.groupValues[2] }.distinct().toList()
        return Roll((listOf(ORIGINAL) + named.findAll(raw).map { it.groupValues[1] }).distinct() - removed.toSet(), null, removed, Unsure.LIST)
    }
    fun ids(key: String) = (all[key] as? Set<*>).orEmpty().filterIsInstance<String>().filter(handlePattern::matches)
    // An earlier build kept its removals under "removing" and carried them out at a start. They are only ever listed now.
    val removed = (ids("removing") + ids("removed")).distinct()
    val seen = all.keys.map { it.removePrefix("who.").removePrefix("number.") }.filter { handlePattern.matches(it) }.distinct() - removed.toSet()
    val stored = all["order"]
    // One account that was never added to has no list, and nothing to choose from.
    if (stored == null && seen.isEmpty() && removed.isEmpty() && "current" !in all && "next" !in all) return Roll(listOf(ORIGINAL), ORIGINAL, removed, null)
    val order = profileOrder(stored as? String ?: "", removed.toSet())
    if (stored !is String || stored.split(',').any { it != ORIGINAL && !handlePattern.matches(it) }) return Roll((order + seen).distinct(), null, removed, Unsure.LIST)
    val current = (all["current"] as? String)?.takeIf { it in order }
    return Roll(order, current, removed, Unsure.CHOICE.takeIf { current == null })
}

/** Every account has its own browser profile, so its sign-in, drafts and settings are its own. The first one keeps the default profile.
 * A place is named after a person only while somebody is proven, and has a number until then. */
class Accounts(private val context: Context) {
    private val store: SharedPreferences = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)
    private val file = File(context.dataDir, "shared_prefs/accounts.xml")
    // The phone reads a damaged file as an empty one, so an empty one is looked at again.
    private val read = store.all.let { all -> roll(all, if (all.isEmpty() && file.exists()) runCatching { file.readText() }.getOrDefault("").takeUnless { "<map />" in it } else null) }
    /** Set while the reader has to say which account to open. No session opens before that. */
    val unsure = read.unsure
    var order by mutableStateOf(read.order)
        private set
    /** Taken off the list, with their sign-in and drafts still on this phone. */
    var removed by mutableStateOf(read.removed)
        private set
    val current = read.current ?: "nobody"
    private val previous = text("previous")?.takeIf { it in order && it != current }
    val handle get() = current.takeUnless { it == ORIGINAL }
    var switching by mutableStateOf(false)
        private set
    /** Links from other apps wait for the reader to say which account opens them. */
    var asks by mutableStateOf(store.all["asks"] as? Boolean ?: true)
        private set
    /** Whether somebody is proven to be signed in here now. Only then is any place named after a person. */
    internal var proven: () -> Boolean = { false }
    /** What to say once about removals that ended while the applet was opening. */
    private var news: List<String> = emptyList()
    private val holders = mutableStateMapOf<String, Holder>().apply { for (id in order) holder(id)?.let { put(id, it) } }
    private var erasing = false

    private fun text(key: String) = store.all[key] as? String
    private fun flag(key: String) = store.all[key] == true
    private fun number(id: String) = store.all["number.$id"] as? Int ?: if (id == ORIGINAL) 1 else null

    private fun holder(id: String): Holder? = text("who.$id")?.let {
        try { JSONObject(it).run { Holder(getString("id"), getString("handle"), getString("name"), getString("pic"), optBoolean("out")) } } catch (_: org.json.JSONException) { null }
    }

    /** Who used this place last. Nobody while no one is proven, or once Instagram asked that place to sign in. */
    fun who(id: String): Holder? = holders[id]?.takeIf { !it.out && proven() }
    fun title(id: String) = who(id)?.handle ?: "Account ${number(id) ?: (order.indexOf(id) + 1)}"
    fun former(id: String) = text("gone.$id")?.takeIf { proven() } ?: number(id)?.let { "Account $it" } ?: "Removed account"
    fun state(id: String) = when {
        id == current -> if (proven()) "In use" else "Not signed in"
        who(id) != null -> "Last used here"
        !proven() -> "On this phone"
        holders[id] != null -> "Signed out"
        flag("unshown.$id") -> "Not signed in yet"
        else -> "Sign-in not finished. Tap to resume."
    }

    /** The account this place was added from, while nobody has signed in here yet. */
    val from: String? get() = text("from.$current")?.takeIf { it in order && it != current }

    /** Said while another account signs in beside the one the reader came from. */
    val staying get() = "Sign in with the other account. The one you came from stays as it is."

    /** Instagram proved who is signed in here. */
    fun known(self: Self) = keep(Holder(self.id, self.handle, self.name, self.avatar, false)) { remove("from.$current").remove("unshown.$current") }

    /** Instagram asks this place to sign in, so its name goes until somebody is proven here again. */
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

    /** Opens the account the reader chose when it was not known which. A list that could not be read is kept beside the new one. */
    fun choose(app: App, id: String) {
        if (unsure == null || id !in order || switching) return
        switching = true
        app.scope.launch {
            val written = (unsure != Unsure.LIST || aside()) && stored {
                var next = order.mapNotNull(::number).maxOrNull()?.plus(1) ?: 2
                for (one in order) if (number(one) == null) putInt("number.$one", next++)
                putInt("next", maxOf(next, store.all["next"] as? Int ?: 2))
                putString("order", order.joinToString(",")).putString("current", id).putStringSet("removed", removed.toSet())
            }
            if (written) app.context.recreate() else { switching = false; app.tell(UNSTORED) }
        }
    }

    private suspend fun aside() = withContext(Dispatchers.IO + NonCancellable) {
        try {
            if (!file.exists()) return@withContext true
            val copy = File(context.noBackupFilesDir, "accounts.${System.currentTimeMillis()}.xml")
            val bytes = file.readBytes()
            copy.outputStream().use { it.write(bytes); it.fd.sync() }
            copy.readBytes().contentEquals(bytes)
        } catch (_: java.io.IOException) { false }
    }

    fun add(app: App) {
        if (switching || unsure != null) return
        app.hide()
        if (app.outbox.current != null) return app.tell("Finish your upload before adding an account")
        switching = true
        app.playback.stop()
        app.scope.launch {
            // Only a place whose sign-in page was certainly never shown is used again.
            val spare = order.find { it != current && it != ORIGINAL && holders[it] == null && flag("unshown.$it") }
            val id = spare ?: newProfile()
            val number = store.all["next"] as? Int ?: 2
            val written = stored {
                putString("from.$id", current)
                if (spare == null) putInt("number.$id", number).putInt("next", number + 1).putBoolean("unshown.$id", true)
                    .putString("order", (order + id).joinToString(",")).putString("current", current)
            }
            if (!written) { switching = false; app.tell(UNSTORED); return@launch }
            if (spare == null) order = order + id
            leave(app, id)
        }
    }

    /** True for a place whose sign-in page was never opened, so that the page opens by itself only the first time. */
    fun opening() = from != null && flag("unshown.$current")

    /** Notes that the sign-in page is about to be seen here. False when that could not be stored, and then it may not open. */
    suspend fun shows(): Boolean = !flag("unshown.$current") || stored { remove("unshown.$current") }

    /**
     * Back to the account the reader came from. The new place goes only when its sign-in page was never opened. Once it was,
     * somebody may have signed in without the applet having heard of it, so it stays on the list, where it can be removed.
     */
    fun cancel(app: App) {
        val back = from ?: return
        go(app, back, drop = opening() && holders[current] == null, tell = false)
    }

    /** Asks before everything kept for [id] is deleted, also when an earlier removal did not end. */
    fun remove(app: App, id: String) {
        val again = id in removed
        if (id == ORIGINAL || !again && id !in order || switching || erasing) return
        val name = if (again) former(id) else title(id)
        app.scope.launch {
            val drafts = app.context.countDrafts(id)
            app.ask(if (again) "Finish removing $name?" else "Remove $name?", "Everything the applet keeps for it on this phone is deleted: the sign-in, its settings and " + when (drafts) {
                null -> "any drafts. They couldn’t be counted, so there may be some."
                0 -> "its history here. It has no drafts."
                1 -> "1 draft."
                else -> "$drafts drafts."
            } + " The Instagram account itself stays as it is.", "Remove") {
                if (id == current) go(app, order.singleOrNull { it != id }, drop = true) else app.scope.launch { end(app, id, name) }
            }
        }
    }

    private suspend fun end(app: App, id: String, name: String) {
        if (erasing || switching) return
        erasing = true
        try {
            if (id !in removed) {
                if (!stored { drop(id) }) return app.tell(UNSTORED)
                dropped(id)
            }
            app.images.forget()
            app.playback.forget()
            app.tell(if (erase(id)) "$name is removed from this phone" else "$name is off the list, but not everything could be deleted. You can finish that in Accounts.")
        } finally { erasing = false }
    }

    private val lock = Mutex()

    /**
     * Writes [change] and says whether it reached the phone's storage. Preferences keep a change in memory even when writing
     * it failed, and a later write would then carry it along, so the old values go back.
     */
    private suspend fun stored(change: SharedPreferences.Editor.() -> Unit): Boolean = lock.withLock {
        val before = store.all
        val edit = store.edit().apply(change)
        withContext(Dispatchers.IO + NonCancellable) {
            if (edit.commit()) return@withContext true
            val back = store.edit()
            for (key in store.all.keys - before.keys) back.remove(key)
            for ((key, value) in before) when (value) {
                is String -> back.putString(key, value)
                is Boolean -> back.putBoolean(key, value)
                is Int -> back.putInt(key, value)
                is Set<*> -> back.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
            back.apply()
            false
        }
    }

    /** Takes [id] off the list. That alone deletes nothing. See [erase]. */
    private fun SharedPreferences.Editor.drop(id: String) {
        holders[id]?.let { putString("gone.$id", it.handle) }
        putStringSet("removed", removed.toSet() + id).remove("who.$id").remove("from.$id").remove("unshown.$id").putString("order", (order - id).joinToString(","))
    }

    private fun dropped(id: String) {
        order = order - id
        removed = removed + id
        holders.remove(id)
    }

    /** Deletes what a removed account kept. Its place in the list of removed ones goes last, so a removal that stops halfway stays there. */
    private suspend fun erase(id: String): Boolean {
        if (!handlePattern.matches(id) || id == current || id in order || id !in removed) return false
        val gone = try { Session.removeProfile(context.applicationContext, Bindings.CONFIG, Bindings.MODULE, id) } catch (_: ClientFailure) { false }
        if (!gone || !context.removeDrafts(id) || !withContext(Dispatchers.IO) { context.deleteSharedPreferences(mediaFile(id)) }) return false
        val left = removed - id
        if (!stored { putStringSet("removed", left.toSet()).remove("removing"); for (key in listOf("gone", "number", "who", "from", "opened", "unshown")) remove("$key.$id") }) return false
        removed = left
        return true
    }

    /**
     * Ends the removals the reader confirmed in this very process, for an account that was open until now. A start never
     * deletes on the strength of a stored record, whichever build wrote it. Those wait in the list of removed accounts.
     */
    suspend fun finish() {
        for ((id, tell) in confirmed.toMap()) {
            confirmed -= id
            val name = former(id)
            val done = erase(id)
            if (tell || !done) news = news + if (done) "$name is removed from this phone" else "$name is off the list, but not everything could be deleted. You can finish that in Accounts."
        }
    }

    fun switch(app: App, id: String) { if (id != current && id in order) go(app, id, false) }

    /** Leaves this account for [id], or for the reader's choice when there is none. */
    private fun go(app: App, id: String?, drop: Boolean, tell: Boolean = true) {
        if (switching || erasing || unsure != null) return
        app.hide()
        if (app.outbox.current != null) return app.tell("Finish your upload or reopen the draft before switching")
        switching = true
        app.playback.stop()
        app.scope.launch { leave(app, id, drop, tell) }
    }

    private suspend fun leave(app: App, id: String?, drop: Boolean = false, tell: Boolean = true) {
        val live = app.live
        val idle = withTimeoutOrNull(4_000) {
            while (live?.actions?.busy == true) delay(100)
            true
        }
        if (idle != true) {
            switching = false
            return app.tell("A change is still on its way to Instagram. Try again in a moment.")
        }
        val flushed = drop || live == null || withTimeoutOrNull(2_000) {
            try { live.session.flushProfile() } catch (_: ClientFailure) { false }
        } == true
        val written = stored {
            if (id == null) remove("current") else putString("current", id)
            putBoolean("flushFailed", !flushed)
            if (drop) { remove("previous"); drop(current) } else putString("previous", current)
        }
        if (!written) { switching = false; return app.tell(UNSTORED) }
        if (drop) {
            dropped(current)
            confirmed[current] = tell
            app.images.forget()
            app.playback.forget()
        }
        live?.account?.cover()
        live?.actions?.stop()
        app.context.recreate()
    }

    /** Says what changed, once the account that is open now has been proven or has to sign in. */
    fun announce(app: App) {
        if (news.isNotEmpty()) app.tell(news.joinToString(". "))
        news = emptyList()
        // A place nobody signed in to yet has its own screen, with its own way back.
        if (from != null) return
        val before = previous ?: return
        if (!store.contains("previous")) return
        val warning = if (flag("flushFailed")) " ${title(before)} may have to sign in again." else ""
        store.edit().remove("previous").remove("flushFailed").apply()
        app.tell("${if (proven()) "Now using" else "Now at"} ${title(current)}.$warning".let { if (warning.isEmpty()) it.dropLast(1) else it }, "Undo") { switch(app, before) }
    }

    private companion object {
        /** What the reader confirmed, and whether to say how it ended. Lives as long as the process that got the tap, and no longer. */
        val confirmed = mutableMapOf<String, Boolean>()
    }
}
