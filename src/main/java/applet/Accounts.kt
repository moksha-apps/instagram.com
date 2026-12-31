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

/**
 * Why it is not known which account to open. Nothing is opened, written or deleted until that is known. With [NEW] nothing is
 * stored at all. Somebody may still be signed in to the browser then, so it opens only when the reader asks for it.
 */
enum class Unsure { NEW, CHOICE, LIST }

/**
 * What was read of the list of accounts. [closed] were taken off it and are never opened, named or offered again. With [damaged]
 * some entries were left out because they can't be trusted, and nothing may be written to the list.
 */
internal class Roll(val order: List<String>, val current: String?, val closed: Set<String>, val unsure: Unsure?, val damaged: Boolean = false)

private val UNREAD = Roll(emptyList(), null, emptySet(), Unsure.LIST, true)
private val parts = setOf("number", "who", "gone", "from", "unshown", "opened")

/** Whether [value] has the shape that every build stores under [key]. What says that an account was removed is read before this. */
private fun whole(key: String, value: Any?): Boolean = when (key.substringBefore('.')) {
    "who" -> out(value) != null
    "from" -> place(value)
    "number", "next" -> value is Int
    "unshown", "opened", "asks", "flushFailed" -> value is Boolean
    "previous" -> value is String
    else -> true
}

/**
 * What a stored status says: true when the person was signed out. Every build that kept a status wrote this as a Boolean, so
 * there is no older shape to allow. Null for any other record, which then stays as it is.
 */
private fun out(value: Any?): Boolean? = try {
    (value as? String)?.let(::JSONObject)?.opt("out") as? Boolean
} catch (_: org.json.JSONException) { null }

private fun added(id: Any?) = id is String && handlePattern.matches(id)
private fun place(id: Any?) = id == ORIGINAL || added(id)

/**
 * Reads what says that an account was removed before anything else, and then offers only the accounts that nothing contradicts.
 * The whole list is unreadable when it is not clear which accounts were removed, or which ones there are. Only a stored choice
 * says which account to open, also when there is just one. [raw] is the text of a stored list in which the phone found nothing.
 * An account is never looked for in that text.
 */
internal fun roll(all: Map<String, *>, raw: String?): Roll {
    if (all.isEmpty()) return if (raw == null || nothing.matches(raw)) Roll(listOf(ORIGINAL), null, emptySet(), Unsure.NEW) else UNREAD
    val closed = mutableSetOf<String>()
    for (name in listOf("removing", "removed")) if (name in all) for (id in all[name] as? Set<*> ?: return UNREAD) closed += id.takeIf { it != ORIGINAL && place(it) } as? String ?: return UNREAD
    // That the note is there is what counts, whatever it says.
    for (key in all.keys) if (key.substringBefore('.') == "gone") closed += key.substringAfter('.', "").takeIf(::place) ?: return UNREAD

    val doubted = mutableSetOf<String>()
    var damaged = false
    // The one account of a phone that never had another needs no list.
    val order = if ("order" !in all && all.keys.all { it == "asks" || it == "who.$ORIGINAL" || it == "number.$ORIGINAL" || it == "current" && !added(all[it]) }) listOf(ORIGINAL)
        else (all["order"] as? String ?: return UNREAD).split(',')
    for ((id, times) in order.groupingBy { it }.eachCount()) if (times > 1 || !place(id) || id in closed) { doubted += id; damaged = true }
    if (ORIGINAL !in order) damaged = true
    for (key in all.keys) if ('.' in key) {
        val id = key.substringAfter('.')
        if (key.substringBefore('.') !in parts) { doubted += id; damaged = true }
        else if (id !in order && id !in closed) damaged = true
    }
    // Every build gave an added account a number of its own. The first one is number 1 without a note of it.
    fun number(id: String) = if (id == ORIGINAL) all["number.$id"] ?: 1 else all["number.$id"]
    val numbers = order.distinct().groupingBy(::number).eachCount()
    for (id in order) if (id != ORIGINAL && ((number(id) as? Int ?: 0) < 1 || numbers[number(id)] != 1)) { doubted += id; damaged = true }
    if (all.any { (key, value) -> !whole(key, value) }) damaged = true

    val sound = order.distinct().filter { it !in doubted }
    if (sound.isEmpty()) return UNREAD
    val chosen = all["current"]
    if (chosen != null && chosen !in sound) damaged = true
    val current = (chosen as? String)?.takeIf { it in sound }
    return Roll(sound, current, closed, Unsure.CHOICE.takeIf { current == null }, damaged)
}

/** Whose account is being removed: the place, the owner of its drafts and settings, and the person Instagram proved. */
internal data class Leaving(val place: String, val owner: String, val person: String)

/** Every account has its own browser profile, so its sign-in, drafts and settings are its own. The first one keeps the default profile.
 * A place is named only while its person is proven to be here. Every other one has a number. */
class Accounts(private val context: Context) {
    /** Reads again from the phone's storage when an earlier read found nothing in the file. Opened by [load], away from the screen's thread. */
    @Suppress("DEPRECATION")
    private val store: SharedPreferences by lazy { context.getSharedPreferences("accounts", Context.MODE_MULTI_PROCESS) }
    /** The list was read, or is known to be unreadable. */
    var loaded by mutableStateOf(false)
        private set
    /** Set while it is not known which account to open. No session opens before that. */
    var unsure by mutableStateOf<Unsure?>(null)
        private set
    var order by mutableStateOf(emptyList<String>())
        private set
    private var closed = emptySet<String>()
    /** Part of the list can't be read. The rest is used as it is until the applet closes, and nothing of the list is written. */
    var damaged by mutableStateOf(false)
        private set
    var current = "nobody"
        private set
    val handle get() = current.takeUnless { it == ORIGINAL }
    var switching by mutableStateOf(false)
        private set
    /** Links from other apps wait for the reader to say which account opens them. */
    var asks by mutableStateOf(true)
        private set
    /** Who is proven to be signed in here now. */
    internal var self: () -> Self? = { null }
    /** Somebody was proven to be signed in here since the applet opened. */
    private var proven = false
    /** The places somebody signed in to, and whether Instagram has asked them to sign in since. */
    private val signed = mutableStateMapOf<String, Boolean>()

    /** Looks at the stored list without changing any of it. */
    suspend fun load() {
        val (read, all) = withContext(Dispatchers.IO) {
            try {
                val all = store.all
                val file = File(context.dataDir, "shared_prefs/accounts.xml")
                // The phone reads a damaged file as an empty one, so an empty one is looked at again.
                roll(all, if (all.isEmpty() && file.exists()) file.readText() else null) to all
            } catch (gone: CancellationException) { throw gone } catch (_: Exception) { UNREAD to emptyMap() }
        }
        order = read.order
        closed = read.closed
        damaged = read.damaged
        if (!damaged) passing = null
        val open = passing?.takeIf { it in order } ?: read.current
        current = open ?: "nobody"
        unsure = read.unsure.takeIf { open == null }
        if (unsure != Unsure.LIST) {
            asks = all["asks"] as? Boolean ?: true
            for (id in order) out(all["who.$id"])?.let { signed[id] = it }
        }
        loaded = true
    }

    private fun text(key: String) = store.all[key] as? String
    private fun flag(key: String) = store.all[key] == true
    private fun number(id: String) = store.all["number.$id"] as? Int ?: if (id == ORIGINAL) 1 else null

    /** The person in this place, as Instagram proves them now. What it knew of any other place is not theirs to see. */
    fun who(id: String): Self? = if (id == current) self() else null
    fun title(id: String) = who(id)?.handle ?: "Account ${number(id) ?: (order.indexOf(id) + 1)}"
    fun state(id: String) = when {
        id == current -> if (self() != null) "In use" else "Not signed in"
        self() == null || signed[id] == false -> "On this phone"
        signed[id] == true -> "Signed out"
        flag("unshown.$id") -> "Not signed in yet"
        else -> RESUME
    }

    /** The account this place was added from, while nobody has signed in here yet. */
    val from: String? get() = if (!loaded || damaged) null else text("from.$current")?.takeIf { it in order && it != current }

    /** Said while another account signs in beside the one the reader came from. */
    val staying get() = "Sign in with the other account. The one you came from stays as it is."

    /** Instagram proved that somebody is signed in here. */
    fun known() { eager = false; proven = true; keep(false) { remove("from.$current").remove("unshown.$current") } }

    /** Instagram asks this place to sign in. That is stored only when somebody was proven here since the applet opened. */
    fun out() {
        if (current !in signed) return
        signed[current] = true
        if (proven) keep(true)
    }

    /** Stores a proven change, and only that somebody signed in or out here, not who. A record that already says so is left alone, and so is what waits beside it. */
    private fun keep(out: Boolean, also: SharedPreferences.Editor.() -> Unit = {}) {
        signed[current] = out
        if (damaged || out(store.all["who.$current"]) == out) return
        store.edit().putString("who.$current", JSONObject().put("out", out).toString()).apply { also() }.apply()
    }

    fun ask(on: Boolean) { if (damaged) return; asks = on; store.edit().putBoolean("asks", on).apply() }

    /** Puts [id] one place up or down. */
    fun move(id: String, step: Int): Boolean {
        val at = order.indexOf(id)
        return at >= 0 && at + step in order.indices && arrange(order.toMutableList().apply { removeAt(at); add(at + step, id) })
    }

    /** Stores the accounts in the order of [next], which has to name each of them once. */
    fun arrange(next: List<String>): Boolean {
        if (switching || damaged || next.size != order.size || next.toSet() != order.toSet()) return false
        if (next == order) return true
        order = next
        store.edit().putString("order", order.joinToString(",")).apply()
        return true
    }

    /** Opens the account the reader chose when the list does not say which. A damaged list stays as it was, and then the choice is for now only. */
    fun choose(app: App, id: String) {
        if (unsure == null || unsure == Unsure.LIST || id !in order || switching) return
        switching = true
        eager = unsure == Unsure.NEW
        if (damaged) { passing = id; return app.context.recreate() }
        app.scope.launch { if (stored { putString("current", id).putString("order", order.joinToString(",")) }) app.context.recreate() else { switching = false; app.warn(UNSTORED) } }
    }

    fun add(app: App) {
        if (switching || !loaded || unsure != null) return
        app.hide()
        if (damaged) return app.warn(PARTLY)
        if (app.outbox.current != null) return app.warn("Finish your upload before adding an account")
        switching = true
        app.playback.leave()
        app.scope.launch {
            // Only a place whose sign-in page was certainly never shown is used again.
            val spare = order.find { it != current && it != ORIGINAL && it !in signed && flag("unshown.$it") }
            val id = spare ?: newProfile()
            val number = maxOf(store.all["next"] as? Int ?: 2, order.maxOf { number(it) ?: 1 } + 1)
            val written = stored {
                putString("from.$id", current)
                if (spare == null) putInt("number.$id", number).putInt("next", number + 1).putBoolean("unshown.$id", true)
                    .putString("order", (order + id).joinToString(",")).putString("current", current)
            }
            if (!written) { switching = false; app.warn(UNSTORED); return@launch }
            if (spare == null) order = order + id
            leave(app, id)
        }
    }

    /** True once after the reader asked to sign in on a phone where nothing was stored, when nobody turned out to be signed in. */
    fun begun() = eager.also { eager = false }

    /** True for a place whose sign-in page was never opened, so that the page opens by itself only the first time. */
    fun opening() = from != null && flag("unshown.$current")

    /** Notes that the sign-in page is about to be seen here. False when that could not be stored, and then it may not open. */
    suspend fun shows(): Boolean = !flag("unshown.$current") || !damaged && stored { remove("unshown.$current") }

    /**
     * Back to the account the reader came from. The new place goes off the list only when its sign-in page was never opened. Once it was,
     * somebody may have signed in without the applet having heard of it, so it stays on the list, where it can be removed.
     */
    fun cancel(app: App) {
        val back = from ?: return
        go(app, back, detach = opening() && current !in signed)
    }

    /** Whose place this is, while Instagram proves it. Only they may remove it. */
    internal fun leaving(app: App): Leaving? = app.live?.account?.run {
        val person = self ?: return null
        val owner = verifiedScope ?: return null
        if (phase != Phase.READY || covered || proof.value == 0L) null else Leaving(current, owner, person.id)
    }

    /** Whether the open account can be taken off this phone by the person looking at it. */
    fun removable(app: App) = current != ORIGINAL && current in order && !damaged && !switching && app.present && leaving(app) != null

    /** Asks before what the proven person keeps in the open account is deleted. */
    fun remove(app: App) {
        val asked = leaving(app).takeIf { removable(app) } ?: return
        val name = title(current)
        app.scope.launch {
            val drafts = app.context.countDrafts(asked.place, asked.owner)
            val shots = app.context.hasShots(asked.place, asked.owner)
            if (leaving(app) != asked) return@launch
            app.ask("Remove $name?", "What the applet keeps for $name on this phone is deleted: the sign-in, the settings and " + when (drafts) {
                null -> "any drafts. They couldn’t be counted, so there may be some."
                0 -> "the history here. There are no drafts."
                1 -> "1 draft."
                else -> "$drafts drafts."
            } + (if (shots) " Camera pictures you haven’t sent are deleted too." else "") + " If anyone else used this account’s place here, their drafts stay on this phone. The Instagram account itself stays as it is.", "Remove") {
                if (removable(app) && leaving(app) == asked) go(app, null, asked) else app.warn(CHANGED)
            }
        }
    }

    private val lock = Mutex()

    /**
     * Writes [change] and says whether it reached the phone's storage. Preferences keep a change in memory even when writing
     * it failed, and a later write would then carry it along, so the old values go back.
     */
    private suspend fun stored(change: SharedPreferences.Editor.() -> Unit): Boolean = lock.withLock {
        if (damaged) return@withLock false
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

    /** Takes [id] off the list and notes that for good. That alone deletes nothing. See [erase]. */
    private fun SharedPreferences.Editor.drop(id: String) {
        for (part in listOf("who", "from", "unshown", "opened", "number")) remove("$part.$id")
        putStringSet("removed", closed + id).putString("order", (order - id).joinToString(","))
    }

    /** Deletes the sign-in of a removed account and what its [owner] kept there. Nobody else's drafts or settings are touched. */
    private suspend fun erase(id: String, owner: String): Boolean {
        if (!loaded || damaged || !handlePattern.matches(id) || id == current || id in order || id !in closed) return false
        val browser = try { Session.removeProfile(context.applicationContext, Bindings.CONFIG, Bindings.MODULE, id) } catch (_: ClientFailure) { false }
        val drafts = context.removeDrafts(id, owner)
        val settings = withContext(Dispatchers.IO) { Store(context, mediaFile(id)).erase(ownerKey(owner) + ".") }
        return browser && drafts && settings
    }

    /**
     * Ends the removal the reader confirmed in this very process, for the account that was open until now. A start never
     * deletes on the strength of a stored record, whichever build wrote it.
     */
    suspend fun finish() {
        if (damaged) return
        for ((id, owner) in confirmed.toMap()) {
            confirmed -= id
            news = if (erase(id, owner)) REMOVED else "The account is off the list. Some of its data is still on this phone."
        }
    }

    fun switch(app: App, id: String) { if (id != current && id in order) go(app, id) }

    internal var waiting by mutableStateOf("")
        private set
    private var stay = false
    internal fun stayHere() { if (waiting.isNotEmpty()) stay = true }

    /** Leaves this account for [id], or for the reader's choice when there is none. */
    private fun go(app: App, id: String?, whose: Leaving? = null, detach: Boolean = false) {
        if (switching || !loaded || unsure != null) return
        app.hide()
        if (app.outbox.current != null) return app.warn("Finish your upload or reopen the draft before switching")
        switching = true
        stay = false
        Blood.mark("switchRequested")
        if (Blood.enabled) {
            app.live?.actions?.retire()
            app.images.settle()
        }
        app.playback.leave()
        app.scope.launch { leave(app, id, whose, detach) }
    }

    /** With [whose] the open account is removed, and with [detach] a place nobody used goes off the list with nothing deleted. */
    private suspend fun leave(app: App, id: String?, whose: Leaving? = null, detach: Boolean = false) {
        val drop = whose != null || detach
        val live = app.live
        val began = android.os.SystemClock.elapsedRealtime()
        fun resume() {
            if (Blood.enabled && live != null) {
                live.actions.resumeAdmission()
                app.visits.top.place?.takeUnless { it.desk || it.story }?.let(live.web::want)
            }
            waiting = ""
            switching = false
        }
        val idle = withTimeoutOrNull(4_000) {
            if (Blood.enabled && live != null) {
                while (true) {
                    when (live.actions.blocker(stay)) {
                        Blood.Gate.CLEAR -> break
                        Blood.Gate.STAY -> return@withTimeoutOrNull false
                        else -> waiting = live.actions.describeWait()
                    }
                    delay(50)
                }
            } else while (live?.actions?.busy == true) delay(100)
            true
        }
        if (idle != true) {
            val why = waiting
            Blood.mark(if (stay) "stay" else "drainTimeout", began)
            resume()
            if (!stay) app.warn(if (why.isEmpty()) "A change is still on its way to Instagram. Try again in a moment." else "$why. Try switching again shortly.")
            return
        }
        waiting = ""
        Blood.mark("drained", began)
        val flushed = drop || live == null || withTimeoutOrNull(2_000) {
            try { live.session.flushProfile() } catch (_: ClientFailure) { false }
        } == true
        if (whose != null && leaving(app) != whose) { resume(); return app.warn(CHANGED) }
        val written = if (damaged) !drop && id != null else stored {
            if (id == null) remove("current") else putString("current", id)
            // Older builds stored what is only said once after a switch.
            remove("previous").remove("flushFailed")
            if (drop) drop(current)
        }
        if (!written) { resume(); return app.warn(UNSTORED) }
        Blood.mark(if (flushed) "switchStored" else "flushFailed", began)
        if (damaged) passing = id
        came = if (drop || damaged) null else Came(current, flushed)
        if (drop) {
            closed = closed + current
            order = order - current
            signed.remove(current)
        }
        if (whose != null) {
            confirmed[whose.place] = whose.owner
            app.images.forget()
            app.playback.forget()
        }
        live?.account?.cover()
        live?.actions?.stop()
        app.context.recreate()
    }

    /** Says what changed, once the account that is open now has been proven or has to sign in. */
    fun announce(app: App) {
        if (news == REMOVED) app.tell(news) else if (news.isNotEmpty()) app.warn(news)
        news = ""
        // A place nobody signed in to yet has its own screen, with its own way back.
        if (from != null) return
        val (before, whole) = came ?: return
        came = null
        if (damaged || before !in order || before == current) return
        val said = "${if (self() != null) "Now using" else "Now at"} ${title(current)}"
        if (whole) app.undo(said) { switch(app, before) }
        else app.warn("$said. ${title(before)} may have to sign in again.", "Undo") { switch(app, before) }
    }

    internal companion object {
        const val RESUME = "Resume sign-in"
        const val PARTLY = "Part of the list of accounts can’t be read, so it can’t be changed."
        /** The account that is open while the list is [damaged]. It outlives a new start of the screen and nothing else. */
        private var passing: String? = null
        /** The applet was closed. */
        fun closed() { passing = null; eager = false; news = ""; came = null }
        /** The account that was open before the last switch, and whether its sign-in was [whole] when it was left. */
        private data class Came(val place: String, val whole: Boolean)
        private var came: Came? = null
        /** What to say once about a removal that ended while the applet was opening. It waits while the reader chooses an account. */
        private var news = ""
        private const val REMOVED = "The account is removed from this phone"
        /** The reader asked to sign in before the browser was open. */
        private var eager = false
        private const val CHANGED = "Instagram couldn’t confirm the account. Nothing was removed."
        /** What the reader confirmed removing, with the owner of what is deleted. Lives as long as the process that got the tap, and no longer. */
        private val confirmed = mutableMapOf<String, String>()
    }
}
