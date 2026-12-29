package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

/** A name for what is stored for one account, which does not say whose it is. */
fun ownerKey(owner: String) = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).toHexString()

/** What the website was asked to do and has not been cleared yet, by account. It holds identifiers only: no text and no names. */
class Journal(private val session: Session, private val profile: String?) {
    private fun key(owner: String) = ownerKey(if (profile == null) owner else "$profile:$owner")

    private val lock = Mutex()

    /** A [quiet] one changes nothing on Instagram, so the reader never hears of it. */
    suspend fun open(owner: String, identity: Submission, quiet: Boolean = false): Boolean = change(if (quiet) VIEWS else OPERATIONS, owner) {
        it.put(identity.submissionId, JSONObject().put("context", identity.context).put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision))
    }

    suspend fun close(owner: String, identity: Submission, quiet: Boolean = false) { change(if (quiet) VIEWS else OPERATIONS, owner) { it.remove(identity.submissionId) } }

    /** Persist the decision first. If the host reply is lost, repeat only review. */
    suspend fun review(owner: String, identity: Submission, quiet: Boolean): Boolean {
        var present = false
        return change(if (quiet) VIEWS else OPERATIONS, owner) { stored ->
            stored.optJSONObject(identity.submissionId)?.let {
                it.put("review", true)
                present = true
            }
        } && present
    }

    /** The reader wants no more reminders of [id]. It stays here as not confirmed, because their word is no answer from Instagram. */
    suspend fun hide(owner: String, id: String, publication: Boolean): Boolean {
        var present = false
        return change(if (publication) PLEDGES else OPERATIONS, owner) { stored ->
            if (publication) stored.optString(id).takeIf { it.isNotEmpty() }?.let { if (!it.startsWith(HIDDEN)) stored.put(id, HIDDEN + it); present = true }
            else stored.optJSONObject(id)?.let { it.put("hidden", true); present = true }
        } && present
    }

    /** [old] says that it was read back and not made just now. */
    class Left(val identity: Submission, val reviewing: Boolean, val quiet: Boolean, val hidden: Boolean = false, val old: Boolean = false)

    /**
     * The entries that can be read. The [broken] ones stay as they are and never keep the others back. [unavailable] says that
     * the phone could not open the notes this time, which is not the same as having none.
     */
    class Notes<T>(val found: T, val broken: Boolean, val unavailable: Boolean)

    suspend fun left(owner: String): Notes<List<Left>> = lock.withLock {
        val found = ArrayList<Left>()
        val writes = read(OPERATIONS, owner)
        var broken = writes.broken
        for (id in writes.found?.keys() ?: emptySet<String>().iterator()) entry(id, writes.found?.opt(id), false)?.let { found += it } ?: run { broken = true }
        // These changed nothing on Instagram, so the reader hears of no trouble with them.
        read(VIEWS, owner).found?.let { views -> for (id in views.keys()) entry(id, views.opt(id), true)?.let { found += it } }
        Notes(found, broken, writes.unavailable)
    }

    /** Null unless everything that is there makes sense. Older builds wrote no context and no marks, and only those may be absent. */
    private fun entry(id: String, stored: Any?, quiet: Boolean): Left? {
        val entry = stored as? JSONObject ?: return null
        fun word(name: String) = (entry.opt(name) as? String)?.takeIf(String::isNotEmpty)
        fun mark(name: String) = if (entry.has(name)) entry.opt(name) as? Boolean else false
        val context = if (entry.has("context")) word("context")?.takeIf { it == PRIMARY || it == DESK } ?: return null else PRIMARY
        val reviewing = mark("review") ?: return null
        val hidden = mark("hidden") ?: return null
        val identity = runCatching { Submission(context, word("command") ?: return null, word("target") ?: return null, id, word("attempt") ?: return null, word("revision") ?: return null) }.getOrNull()
        return identity?.let { Left(it, reviewing, quiet, hidden, true) }
    }

    /** What an earlier build was making public and never got an answer for, by identifier: the word for each, such as "post". */
    suspend fun pledges(owner: String): Notes<Map<String, String>> = lock.withLock {
        val stored = read(PLEDGES, owner)
        var broken = stored.broken
        val found = HashMap<String, String>()
        stored.found?.let { all ->
            for (id in all.keys()) {
                val word = (all.opt(id) as? String)?.takeIf { it.removePrefix(HIDDEN).isNotBlank() }
                if (word == null) broken = true else if (!word.startsWith(HIDDEN)) found[id] = word
            }
        }
        Notes(found, broken, stored.unavailable)
    }

    private suspend fun read(collection: String, owner: String): Notes<JSONObject?> = try { page(collection, owner).let { Notes(it.value, it.broken, it.key.isEmpty()) } }
        catch (_: ClientFailure) { Notes(null, false, true) }

    private suspend fun change(collection: String, owner: String, edit: (JSONObject) -> Unit): Boolean = lock.withLock {
        try {
            val page = page(collection, owner)
            // A look changes nothing on Instagram, so it may go on without its note.
            if (page.key.isEmpty()) return@withLock collection == VIEWS
            edit(page.value)
            session.put(collection, page.key, page.value, page.revision, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    /** What can be changed now, and where it goes. [broken] when an earlier document holds something that can't be read. */
    private class Page(val key: String, val value: JSONObject, val revision: String?, val broken: Boolean)

    /**
     * A document with anything unreadable in it is never written again, so it keeps its exact bytes. Everything that can be read
     * moves on to the next document, which then holds what counts. An empty key says that too many were damaged to go on.
     */
    private suspend fun page(collection: String, owner: String): Page {
        val base = key(owner)
        var sound = JSONObject()
        for (number in 0 until PAGES) {
            val at = if (number == 0) base else "$base-$number"
            val stored = try { session.get(collection, at, Json) } catch (_: JSONException) { sound = JSONObject(); continue }
            if (stored == null) return Page(at, sound, null, number > 0)
            val kept = JSONObject()
            for (id in stored.value.keys()) stored.value.opt(id).let { if (readable(collection, id, it)) kept.put(id, it) }
            if (kept.length() == stored.value.length()) return Page(at, stored.value, stored.revision, number > 0)
            sound = kept
        }
        return Page("", sound, null, true)
    }

    private fun readable(collection: String, id: String, value: Any?) =
        if (collection == PLEDGES) (value as? String)?.removePrefix(HIDDEN)?.isNotBlank() == true else entry(id, value, false) != null

    private companion object {
        const val OPERATIONS = "operations"
        /** Apart from the writes, so that many of these can never leave a write without a place. */
        const val VIEWS = "views"
        const val PLEDGES = "publications"
        const val HIDDEN = "hidden:"
        /** How many damaged documents are kept before the phone counts as unable to take notes. */
        const val PAGES = 8
    }
}
