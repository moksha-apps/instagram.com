package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    class Left(val identity: Submission, val reviewing: Boolean, val quiet: Boolean, val hidden: Boolean = false)

    suspend fun left(owner: String): List<Left> = lock.withLock {
        listOf(OPERATIONS, VIEWS).flatMap { collection ->
            val stored = read(collection, owner) ?: return@flatMap emptyList()
            stored.keys().asSequence().map { id ->
                val entry = stored.getJSONObject(id)
                Left(Submission(entry.optString("context", PRIMARY), entry.getString("command"), entry.getString("target"), id, entry.getString("attempt"), entry.getString("revision")),
                    entry.optBoolean("review"), collection == VIEWS, entry.optBoolean("hidden"))
            }.toList()
        }
    }

    /** What an earlier build was making public and never got an answer for, by identifier: the word for each, such as "post". */
    suspend fun pledges(owner: String): Map<String, String> = lock.withLock { read(PLEDGES, owner)?.let { stored -> stored.keys().asSequence().associateWith(stored::getString).filterValues { !it.startsWith(HIDDEN) } }.orEmpty() }

    private suspend fun read(collection: String, owner: String) = try { session.get(collection, key(owner), Json)?.value } catch (_: ClientFailure) { null }

    private suspend fun change(collection: String, owner: String, edit: (JSONObject) -> Unit): Boolean = lock.withLock {
        try {
            val stored = session.get(collection, key(owner), Json)
            val value = stored?.value ?: JSONObject()
            edit(value)
            session.put(collection, key(owner), value, stored?.revision, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    private companion object {
        const val OPERATIONS = "operations"
        /** Apart from the writes, so that many of these can never leave a write without a place. */
        const val VIEWS = "views"
        const val PLEDGES = "publications"
        const val HIDDEN = "hidden:"
    }
}
