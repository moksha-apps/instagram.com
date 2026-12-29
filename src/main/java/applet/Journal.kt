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

    /** Every entry that can be read, and whether some could not. Those stay as they are and never keep the others back. */
    suspend fun left(owner: String): Pair<List<Left>, Boolean> = lock.withLock {
        var broken = false
        val found = ArrayList<Left>()
        for (collection in listOf(OPERATIONS, VIEWS)) {
            val quiet = collection == VIEWS
            val stored = read(collection, owner) { if (!quiet) broken = true } ?: continue
            for (id in stored.keys()) {
                val one = entry(id, stored.opt(id), quiet)
                if (one != null) found += one else if (!quiet) broken = true
            }
        }
        found to broken
    }

    private fun entry(id: String, stored: Any?, quiet: Boolean): Left? {
        val entry = stored as? JSONObject ?: return null
        fun word(name: String) = (entry.opt(name) as? String)?.takeIf(String::isNotEmpty)
        val identity = runCatching { Submission(word("context") ?: PRIMARY, word("command") ?: return null, word("target") ?: return null, id, word("attempt") ?: return null, word("revision") ?: return null) }.getOrNull()
        return identity?.let { Left(it, entry.optBoolean("review"), quiet, entry.optBoolean("hidden"), true) }
    }

    /** What an earlier build was making public and never got an answer for, by identifier: the word for each, such as "post". */
    suspend fun pledges(owner: String): Pair<Map<String, String>, Boolean> = lock.withLock {
        var broken = false
        val stored = read(PLEDGES, owner) { broken = true }
        val found = HashMap<String, String>()
        if (stored != null) for (id in stored.keys()) {
            val word = (stored.opt(id) as? String)?.takeIf(String::isNotBlank)
            if (word == null) broken = true else if (!word.startsWith(HIDDEN)) found[id] = word
        }
        found to broken
    }

    private suspend fun read(collection: String, owner: String, broken: () -> Unit) = try { session.get(collection, key(owner), Json)?.value }
        catch (_: ClientFailure) { null }
        catch (_: JSONException) { broken(); null }

    private suspend fun change(collection: String, owner: String, edit: (JSONObject) -> Unit): Boolean = lock.withLock {
        try {
            val stored = session.get(collection, key(owner), Json)
            val value = stored?.value ?: JSONObject()
            edit(value)
            session.put(collection, key(owner), value, stored?.revision, Json)
            true
        } catch (_: ClientFailure) { false }
        // A record that can't be read is never written over. A look changes nothing on Instagram, so it may go on without its note.
        catch (_: JSONException) { collection == VIEWS }
    }

    private companion object {
        const val OPERATIONS = "operations"
        /** Apart from the writes, so that many of these can never leave a write without a place. */
        const val VIEWS = "views"
        const val PLEDGES = "publications"
        const val HIDDEN = "hidden:"
    }
}
