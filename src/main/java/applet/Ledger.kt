package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.Submission
import kotlinx.coroutines.launch

/**
 * One change that Instagram never confirmed. It is stored for its account until Instagram answers. The reader
 * can hide the reminder, which settles nothing. [identity] is null for a publication, of which only its [id] was kept.
 */
class Attempt(val id: String, val command: String, val target: String, val identity: Submission?) {
    val postToggle get() = identity?.context == PRIMARY && when (command) {
        "setReposted" -> target.matches(Regex("repost [A-Za-z0-9_-]{1,40}"))
        "setLiked" -> target.matches(Regex("like [A-Za-z0-9_-]{1,40}"))
        "setPostSaved" -> target.matches(Regex("save [A-Za-z0-9_-]{1,40}"))
        else -> false
    }

    // Only known mobile writes can be released after inspecting the
    // destination. Old publication records have no comparable receipt.
    val reviewable get() = identity?.context == PRIMARY && when (command) {
        "addComment" -> target.matches(Regex("comment [A-Za-z0-9_-]{1,40}"))
        "setCommentLiked" -> target.matches(Regex("heart [A-Za-z0-9_-]{1,40} [0-9]{1,40}"))
        "sendMessage" -> target.matches(Regex("message [0-9]{1,40}"))
        "setReaction" -> target.matches(Regex("reaction [0-9]{1,40} [^ ]{1,150}"))
        "share" -> target.matches(Regex("share [A-Za-z0-9_-]{1,40} [0-9]{1,30}"))
        "followProfile" -> target.matches(Regex("follow [0-9]{1,30}"))
        else -> false
    }

    /** What the reader was doing, as "your …". */
    val word get() = when (command) {
        "share", "replyStory", "sendMessage", "sendMedia", "deskFileSend", "deskTile", "attachMedia", "deskFile" -> "message"
        "storyShare", "storyAttach" -> "story"
        "deskShare" -> "post"
        "setLiked", "setCommentLiked", "deskHeart", "setStoryLiked" -> "like"
        "setPostSaved", "setSaved", "shelfDone", "editCollection" -> "change to your saved posts"
        "setReposted" -> "repost"
        "followProfile", "setFollowed", "setTie" -> "change to who you follow"
        "addComment", "deskSay" -> "comment"
        "saveNote", "deleteNote" -> "note"
        "setReaction" -> "reaction"
        PUBLICATION -> target
        else -> "last change"
    }

    /** Where the item itself is. Null when what was stored doesn't name a page. */
    fun place(self: Self): Place? = target.substringAfter(' ', "").substringBefore(' ').let { named ->
        runCatching {
            when (command) {
                "editCollection" -> Site.shelves(self.handle)
                "share" -> Site.inbox
                "addComment" -> Place(Site.post(named).path + "comments/")
                "setCommentLiked" -> Site.comment(named, target.substringAfterLast(' '))
                "setLiked", "setPostSaved", "setSaved", "setReposted" -> Site.post(named)
                "setReaction", "sendMessage", "sendMedia", "attachMedia", "deskChat" -> Site.chat(named)
                "deskFile", "deskFileSend", "deskTile" -> Place(Site.chat(named).path, desk = true)
                "storyShare", "storyAttach", "deskShare" -> Site.profile(self.handle)
                "saveNote", "deleteNote" -> Site.inbox
                PUBLICATION -> Site.profile(self.handle)
                else -> null
            }
        }.getOrNull()
    }

    companion object { const val PUBLICATION = "publication" }
}

/** Opens Instagram where [one] can be seen. The reader can hide the reminder afterwards, which says nothing about how it ended. */
internal fun App.review(one: Attempt) {
    val live = live ?: return
    val self = live.account.self ?: return
    live.actions.notified(listOf(one))
    val place = if (one.command == "share" && one.reviewable)
        live.shareDestination(one.target.substringAfterLast(' ')) else one.place(self)
    fun settle() = ask("Hide this reminder?", if (place == null) "This phone didn’t keep which page your ${one.word} was on, so look for it on Instagram. It stays noted as not confirmed, and nothing is sent again."
        else "Your ${one.word} stays noted as not confirmed, and nothing is sent again from here. You can still change it on Instagram’s own page.", "Hide it", "Keep it", danger = false) { live.actions.dismiss(one) }
    if (place == null) return settle()
    val owner = live.account.verifiedScope ?: return warn("Couldn’t open Instagram")
    fun current() = this.live === live && live.account.verifiedScope == owner
    if (away) return
    if (one.postToggle) {
        if (live.actions.checking) return
        live.actions.checking = true
        live.actions.scope.launch {
            val on = try { live.actions.inspect(one, place) } finally { live.actions.checking = false }
            if (!current() || !fronted) return@launch
            if (on == null) {
                if (one.command == "setReposted") {
                    ask("Check your repost", "Instagram didn’t confirm the result. Open the post to check it. Reviewed closes this reminder without changing the post.",
                        "Reviewed", "Not now", danger = false, other = "Open post", also = { if (current()) reveal(place, "Post") }) {
                        if (current()) live.actions.acknowledge(one)
                    }
                } else warn("Couldn’t read the post", "Open Instagram") { if (current()) reveal(place, "Post") }
                return@launch
            }
            val state = if (one.command == "setReposted") {
                if (on) "Reposted" else "Not reposted"
            } else if (one.command == "setLiked") {
                if (on) "Liked" else "Not liked"
            } else if (on) "Saved" else "Not saved"
            ask(state, "Post ${one.target.substringAfter(' ')} shows this now. The earlier change wasn’t confirmed. Reviewing it won’t send anything.",
                "Reviewed", "Not now", danger = false, other = "Open post", also = { if (current()) reveal(place, "Post") }) {
                if (current()) live.actions.acknowledge(one)
            }
        }
        return
    }
    if (one.reviewable) {
        // A page change drops transient dialogs while identity is checked.
        // Keep review available on the original screen, including on return.
        val where = when {
            one.command != "share" -> "Look for it in the discussion or chat first."
            place == Site.inbox -> "Find the conversation in the inbox and check for the post and any note."
            else -> "Open the conversation and check for the post and any note."
        }
        ask("Check the earlier ${one.word}", "$where Reviewed clears this reminder and lets you send again. Nothing will be sent now.",
            "Reviewed", "Not now", danger = false, other = "Open Instagram", also = {
                if (current()) reveal(place, "Check your ${one.word}", "Review later in Settings → Unconfirmed changes.")
            }) {
            if (current()) live.actions.acknowledge(one)
        }
        return
    }
    requestVisit("Check on Instagram?", "Instagram didn’t confirm this change. Check the original page before trying again.") {
        playback.leave()
        scope.launch {
            val shown = live.web.visit(place.copy(desk = false)) { website("Check your ${one.word}", "See whether it’s there, then close to come back.") }
            if (!current()) return@launch
            if (shown) { if (live.actions.same() && current()) settle() } else warn("Couldn’t open Instagram")
        }
    }
}

internal fun App.unconfirmed() {
    val reader = live ?: return
    val owner = reader.account.verifiedScope ?: return
    fun current() = live === reader && reader.account.verifiedScope == owner && !reader.account.covered
    show(still = ::current) {
        SheetTitle("Unconfirmed changes")
        val items = reader.actions.outstanding
        if (items.isEmpty()) Note("No changes need review.")
        else Note("Check the result before trying again. Nothing will be sent automatically.")
        for (one in items.asReversed()) {
            SheetRow(one.word.replaceFirstChar { it.titlecase() }, value = "Check", enabled = !reader.actions.checking) {
                if (current() && one in reader.actions.outstanding) {
                    hide()
                    review(one)
                }
            }
        }
    }
}

/** Shown once when part of what was noted about earlier changes can't be read. Nothing of it is removed. */
@Composable
internal fun Damaged(live: Live, modifier: Modifier) = Row(modifier.fillMaxWidth().background(colors.cream).line(top = true).padding(start = 16.dp, end = 6.dp)
    .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
    Label("Some notes about earlier changes can’t be read. They are kept. Look on Instagram before you repeat a change.", Modifier.weight(1f).padding(vertical = 11.dp), 13.5f, colors.soft)
    Word("OK") { live.actions.warned() }
}

/** Until the notes can be opened, the reader is not told that nothing is left over. */
@Composable
internal fun Unopened(live: Live, modifier: Modifier) = Row(modifier.fillMaxWidth().background(colors.cream).line(top = true).padding(start = 16.dp, end = 6.dp)
    .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
    Label("The notes about your earlier changes couldn’t be opened just now. Look on Instagram before you repeat a change.", Modifier.weight(1f).padding(vertical = 11.dp), 13.5f, colors.soft)
    Word(AGAIN) { live.actions.retidy() }
}
