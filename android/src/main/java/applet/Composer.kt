package applet

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Why a post could not be shared or changed, in words for the reader. */
class Stop(message: String) : Exception(message)

/** Fills in Instagram's own composer on the second page, for a new post and for one that is edited. Use it inside [Desk.use]. */
class Composer(private val live: Live) {
    /**
     * One step in the composer. Nothing is public before the last one, so a step that did not get through is tried again,
     * except where [once] says that a second time could do it twice.
     * On a slow phone the page may get to [place] only after the step's own time is over, and that counts too.
     */
    suspend fun step(command: String, args: JSONObject = JSONObject(), place: String = "", once: Boolean = false): Boolean {
        repeat(3) {
            if (!live.desk.prove(40_000)) return false
            when (live.actions.submit(command, "desk", JSONObject(args.toString()), DESK)) {
                Outcome.DONE -> return true
                Outcome.FAILED -> delay(400)
                else -> if (place.isNotEmpty() && withTimeoutOrNull(10_000) { live.desk.upload.first { it.optString("at") == place } } != null) return true else if (once) return false
            }
        }
        return false
    }

    /** Places near [words], from Instagram. Null when it did not answer. */
    suspend fun places(words: String): List<Venue>? {
        if (!step("deskPlaces", JSONObject().put("query", words))) return null
        val found = live.desk.upload.value.takeIf { it.optString("query") == words } ?: withTimeoutOrNull(3_000) { live.desk.upload.first { it.optString("query") == words } } ?: return null
        return found.optJSONArray("places").items { Venue(it.optString("id"), it.optString("name"), it.optString("note"), words) }.distinctBy { it.id }
    }

    suspend fun place(spot: Venue) {
        if (!step("deskPlaces", JSONObject().put("query", spot.words)) || !step("deskPlace", JSONObject().put("name", spot.name).put("note", spot.note))) throw Stop("Couldn’t add the location")
    }

    suspend fun unplace() { if (!step("deskUnplace")) throw Stop("Couldn’t remove the location") }

    /** Asks [people] to share the post as its authors, and takes that back for those in [gone]. */
    suspend fun invite(people: List<Author>, gone: List<Author> = emptyList()) {
        for (who in gone) if (!mate(who, false)) throw Stop("Couldn’t take back the invitation of ${who.handle}")
        for (who in people) if (!mate(who, true)) throw Stop("Couldn’t invite ${who.handle}")
        if ((people + gone).isNotEmpty() && !step("deskInvited")) throw Stop("Couldn’t change who is invited")
    }

    private suspend fun mate(who: Author, on: Boolean) =
        step("deskMate", name(who)) && step("deskInvite", name(who).put("on", on))

    /** The composer takes a person only while Instagram says that the handle is still theirs. */
    fun name(who: Author): JSONObject = JSONObject().put("handle", who.handle).put("id", who.id)

    /** Null leaves the description Instagram has. */
    suspend fun describe(texts: List<String?>) {
        if (texts.any { it != null } && !step("deskAlt", JSONObject().put("texts", JSONArray(texts.map { it ?: JSONObject.NULL })))) throw Stop("Couldn’t add the descriptions")
    }

    suspend fun switch(part: String, names: List<String>, on: Boolean = true) {
        if (names.isNotEmpty() && !step("deskSwitches", JSONObject().put("part", part).put("names", JSONArray(names)).put("on", on))) throw Stop("Couldn’t set every choice")
    }

    /** Sets when it is shared, in seconds. */
    suspend fun time(at: Long) {
        val args = JSONObject().put("at", at)
        if (!step("deskDay", args) || !step("deskClock", args)) throw Stop("Couldn’t set the time")
    }

    suspend fun write(caption: String) { if (!step("deskCaption", JSONObject().put("text", caption))) throw Stop("Couldn’t write the caption") }
}
