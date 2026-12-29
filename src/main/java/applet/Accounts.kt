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

/** Why it is not known which account to open. Nothing is opened, written or deleted until that is known. */
enum class Unsure { CHOICE, LIST }

/** What was read of the list of accounts. [closed] were taken off it and are never opened, named or offered again. */
internal class Roll(val order: List<String>, val current: String?, val closed: Set<String>, val unsure: Unsure?)

private val UNREAD = Roll(emptyList(), null, emptySet(), Unsure.LIST)
private val nothing = Regex("""\s*(<\?xml[^>]*\?>)?\s*<map\s*(/>|>\s*</map>)\s*""")
/** All that builds of this applet ever wrote, and as what. */
private val kinds = mapOf("order" to String::class, "current" to String::class, "previous" to String::class, "next" to Int::class, "asks" to Boolean::class,
    "flushFailed" to Boolean::class, "removing" to Set::class, "removed" to Set::class)
private val parts = mapOf("number" to Int::class, "who" to String::class, "gone" to String::class, "from" to String::class, "unshown" to Boolean::class, "opened" to Boolean::class)

/**
 * Reads the whole list before anything of it is used. One entry that has the wrong type, that belongs to no listed account or that
 * contradicts another makes all of it unreadable, and then no account is offered on the strength of what is left.
 * [raw] is the text of a stored list in which the phone found nothing.
 */
internal fun roll(all: Map<String, *>, raw: String?): Roll {
    fun account(id: Any?) = id == ORIGINAL || id is String && handlePattern.matches(id)
    if (all.isEmpty()) return if (raw == null || nothing.matches(raw)) Roll(listOf(ORIGINAL), ORIGINAL, emptySet(), null) else UNREAD
    val traces = mutableSetOf<String>()
    val closed = mutableSetOf<String>()
    for ((key, value) in all) {
        val name = key.substringBefore('.')
        val id = key.substringAfter('.', "")
        val kind = (if (id.isEmpty()) kinds[key] else parts[name]) ?: return UNREAD
        if (!kind.isInstance(value)) return UNREAD
        when {
            value is Set<*> -> for (one in value) { if (one !is String || !handlePattern.matches(one)) return UNREAD; closed += one }
            id.isEmpty() -> Unit
            !account(id) -> return UNREAD
            name == "gone" -> { if (id == ORIGINAL) return UNREAD; closed += id }
            // It may name an account that has been removed since, so only its form can be wrong.
            name == "from" && !account(value) -> return UNREAD
            else -> traces += id
        }
    }
    val stored = all["order"] as? String
    // The one account of a phone that never had another needs no list.
    if (stored == null) return if (all.keys.all { it == "asks" || it == "who.$ORIGINAL" || it == "number.$ORIGINAL" }) Roll(listOf(ORIGINAL), ORIGINAL, emptySet(), null) else UNREAD
    val order = stored.split(',')
    if (!order.all(::account) || order.distinct().size != order.size || ORIGINAL !in order || order.any { it in closed }) return UNREAD
    if (traces.any { it !in order && it !in closed } || "previous" in all && !account(all["previous"])) return UNREAD
    val current = all["current"] as? String ?: order.singleOrNull()
    if (current != null && current !in order) return UNREAD
    return Roll(order, current, closed, Unsure.CHOICE.takeIf { current == null })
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
    var current = "nobody"
        private set
    private var previous: String? = null
    val handle get() = current.takeUnless { it == ORIGINAL }
    var switching by mutableStateOf(false)
        private set
    /** Links from other apps wait for the reader to say which account opens them. */
    var asks by mutableStateOf(true)
        private set
    /** Who is proven to be signed in here now. */
    internal var self: () -> Self? = { null }
    /** What to say once about a removal that ended while the applet was opening. */
    private var news = ""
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
        current = read.current ?: "nobody"
        unsure = read.unsure
        if (unsure != Unsure.LIST) {
            previous = text("previous")?.takeIf { it in order && it != current }
            asks = all["asks"] as? Boolean ?: true
            for (id in order) text("who.$id")?.let { signed[id] = try { JSONObject(it).optBoolean("out") } catch (_: org.json.JSONException) { true } }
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
    val from: String? get() = if (!loaded || unsure == Unsure.LIST) null else text("from.$current")?.takeIf { it in order && it != current }

    /** Said while another account signs in beside the one the reader came from. */
    val staying get() = "Sign in with the other account. The one you came from stays as it is."

    /** Instagram proved that somebody is signed in here. */
    fun known() = keep(false) { remove("from.$current").remove("unshown.$current") }

    /** Instagram asks this place to sign in. */
    fun out() { if (current in signed) keep(true) }

    /** Only that somebody signed in here is kept, and not who. */
    private fun keep(out: Boolean, also: SharedPreferences.Editor.() -> Unit = {}) {
        signed[current] = out
        val record = JSONObject().put("out", out).toString()
        if (text("who.$current") == record && !store.contains("from.$current")) return
        store.edit().putString("who.$current", record).apply { also() }.apply()
    }

    fun ask(on: Boolean) { asks = on; store.edit().putBoolean("asks", on).apply() }

    fun move(id: String, step: Int): Boolean {
        val at = order.indexOf(id)
        if (switching || at < 0 || at + step !in order.indices) return false
        order = order.toMutableList().apply { removeAt(at); add(at + step, id) }
        store.edit().putString("order", order.joinToString(",")).apply()
        return true
    }

    /** Opens the account the reader chose when the list does not say which. The list itself stays as it was. */
    fun choose(app: App, id: String) {
        if (unsure != Unsure.CHOICE || id !in order || switching) return
        switching = true
        app.scope.launch { if (stored { putString("current", id) }) app.context.recreate() else { switching = false; app.tell(UNSTORED) } }
    }

    fun add(app: App) {
        if (switching || !loaded || unsure != null) return
        app.hide()
        if (app.outbox.current != null) return app.tell("Finish your upload before adding an account")
        switching = true
        app.playback.stop()
        app.scope.launch {
            // Only a place whose sign-in page was certainly never shown is used again.
            val spare = order.find { it != current && it != ORIGINAL && it !in signed && flag("unshown.$it") }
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
    fun removable(app: App) = current != ORIGINAL && current in order && !switching && app.present && leaving(app) != null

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
                if (removable(app) && leaving(app) == asked) go(app, order.singleOrNull { it != current }, asked) else app.tell(CHANGED)
            }
        }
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

    /** Takes [id] off the list and notes that for good. That alone deletes nothing. See [erase]. */
    private fun SharedPreferences.Editor.drop(id: String) {
        for (part in listOf("who", "from", "unshown", "opened", "number")) remove("$part.$id")
        putStringSet("removed", closed + id).putString("order", (order - id).joinToString(","))
    }

    /** Deletes the sign-in of a removed account and what its [owner] kept there. Nobody else's drafts or settings are touched. */
    private suspend fun erase(id: String, owner: String): Boolean {
        if (!loaded || unsure == Unsure.LIST || !handlePattern.matches(id) || id == current || id in order || id !in closed) return false
        val browser = try { Session.removeProfile(context.applicationContext, Bindings.CONFIG, Bindings.MODULE, id) } catch (_: ClientFailure) { false }
        val drafts = context.removeDrafts(id, owner)
        val settings = withContext(Dispatchers.IO) {
            val kept = context.getSharedPreferences(mediaFile(id), Context.MODE_PRIVATE)
            val edit = kept.edit()
            for (key in kept.all.keys) if (key.startsWith(ownerKey(owner) + ".")) edit.remove(key)
            edit.commit()
        }
        return browser && drafts && settings
    }

    /**
     * Ends the removal the reader confirmed in this very process, for the account that was open until now. A start never
     * deletes on the strength of a stored record, whichever build wrote it.
     */
    suspend fun finish() {
        for ((id, owner) in confirmed.toMap()) {
            confirmed -= id
            news = if (erase(id, owner)) "The account is removed from this phone" else "The account is off the list. Some of its data is still on this phone."
        }
    }

    fun switch(app: App, id: String) { if (id != current && id in order) go(app, id) }

    /** Leaves this account for [id], or for the reader's choice when there is none. */
    private fun go(app: App, id: String?, whose: Leaving? = null, detach: Boolean = false) {
        if (switching || !loaded || unsure != null) return
        app.hide()
        if (app.outbox.current != null) return app.tell("Finish your upload or reopen the draft before switching")
        switching = true
        app.playback.stop()
        app.scope.launch { leave(app, id, whose, detach) }
    }

    /** With [whose] the open account is removed, and with [detach] a place nobody used goes off the list with nothing deleted. */
    private suspend fun leave(app: App, id: String?, whose: Leaving? = null, detach: Boolean = false) {
        val drop = whose != null || detach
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
        if (whose != null && leaving(app) != whose) { switching = false; return app.tell(CHANGED) }
        val written = stored {
            if (id == null) remove("current") else putString("current", id)
            putBoolean("flushFailed", !flushed)
            if (drop) { remove("previous"); drop(current) } else putString("previous", current)
        }
        if (!written) { switching = false; return app.tell(UNSTORED) }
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
        if (news.isNotEmpty()) app.tell(news)
        news = ""
        // A place nobody signed in to yet has its own screen, with its own way back.
        if (from != null) return
        val before = previous ?: return
        if (!store.contains("previous")) return
        val warning = if (flag("flushFailed")) " ${title(before)} may have to sign in again." else ""
        store.edit().remove("previous").remove("flushFailed").apply()
        app.tell("${if (self() != null) "Now using" else "Now at"} ${title(current)}.$warning".let { if (warning.isEmpty()) it.dropLast(1) else it }, "Undo") { switch(app, before) }
    }

    internal companion object {
        const val RESUME = "Resume sign-in"
        private const val CHANGED = "Instagram couldn’t confirm the account. Nothing was removed."
        /** What the reader confirmed removing, with the owner of what is deleted. Lives as long as the process that got the tap, and no longer. */
        private val confirmed = mutableMapOf<String, String>()
    }
}
