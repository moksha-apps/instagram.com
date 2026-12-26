package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** A name for what is stored for one account, which does not say whose it is. */
fun ownerKey(owner: String) = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }

/** What the website was asked to do and has not been cleared yet, by account. It holds identifiers only: no text and no names. */
class Journal(private val session: Session) {
    private val lock = Mutex()

    /** A [quiet] one changes nothing on Instagram, so the reader never hears of it. */
    suspend fun open(owner: String, identity: Submission, quiet: Boolean = false): Boolean = change(if (quiet) VIEWS else OPERATIONS, owner) {
        it.put(identity.submissionId, JSONObject().put("context", identity.context).put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision).put("told", quiet))
    }

    suspend fun close(owner: String, identity: Submission, quiet: Boolean = false) { change(if (quiet) VIEWS else OPERATIONS, owner) { it.remove(identity.submissionId) } }

    /** Notes that the reader has been told about [identity]. False when that was so already. */
    suspend fun mention(owner: String, identity: Submission): Boolean {
        var first = false
        change(OPERATIONS, owner) { stored -> stored.optJSONObject(identity.submissionId)?.let { first = !it.optBoolean("told"); it.put("told", true) } }
        return first
    }

    /** Something the website was asked and that was not cleared. [told] says that the reader knows of it, or never needs to. */
    class Left(val identity: Submission, val told: Boolean, val quiet: Boolean)

    suspend fun left(owner: String): List<Left> = lock.withLock {
        listOf(OPERATIONS, VIEWS).flatMap { collection ->
            val stored = read(collection, owner) ?: return@flatMap emptyList()
            stored.keys().asSequence().map { id ->
                val entry = stored.getJSONObject(id)
                Left(Submission(entry.optString("context", PRIMARY), entry.getString("command"), entry.getString("target"), id, entry.getString("attempt"), entry.getString("revision")),
                    entry.optBoolean("told"), collection == VIEWS)
            }.toList()
        }
    }

    /** Something is about to be made public. Instagram answers long after the press, so this stays until it has, or the reader was told. */
    suspend fun pledge(owner: String, id: String, name: String): Boolean = change(PLEDGES, owner) { it.put(id, name) }

    suspend fun redeem(owner: String, ids: Collection<String>) { change(PLEDGES, owner) { ids.forEach(it::remove) } }

    /** What was on its way out, by identifier: the word for each, such as "post". */
    suspend fun pledges(owner: String): Map<String, String> = lock.withLock { read(PLEDGES, owner)?.let { stored -> stored.keys().asSequence().associateWith(stored::getString) }.orEmpty() }

    private suspend fun read(collection: String, owner: String) = try { session.get(collection, ownerKey(owner), Json)?.value } catch (_: ClientFailure) { null }

    private suspend fun change(collection: String, owner: String, edit: (JSONObject) -> Unit): Boolean = lock.withLock {
        try {
            val stored = session.get(collection, ownerKey(owner), Json)
            val value = stored?.value ?: JSONObject()
            edit(value)
            session.put(collection, ownerKey(owner), value, stored?.revision, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    private companion object {
        const val OPERATIONS = "operations"
        /** Apart from the writes, so that many of these can never leave a write without a place. */
        const val VIEWS = "views"
        const val PLEDGES = "publications"
    }
}
