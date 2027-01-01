package applet

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class ShareTest {
    private fun person(id: String, handle: String = "person$id") =
        Author(id, handle, "", "", false, null, 0L, "", null)

    @Test fun sendsOneCopyPerPersonInTheOrderReviewed() = runBlocking {
        val selection = mutableListOf(person("3"), person("1"), person("2"))
        val attempts = mutableListOf<String>()
        val confirmed = mutableListOf<String>()
        val result = sendSeparately(selection, { 0L }, { true }, { person, _ ->
            attempts += person.id
            selection.reverse()
            selection += person("4")
            Outcome.DONE
        }) { confirmed += it.id }
        assertEquals(Outcome.DONE, result)
        assertEquals(listOf("3", "1", "2"), attempts)
        assertEquals(attempts, confirmed)
    }

    @Test fun anAmbiguousSelectionDoesNotSendEvenTheFirstCopy() = runBlocking {
        for (selection in listOf(emptyList(), listOf(person("1"), person("1", "other")),
            listOf(person("1"), person("2", "PERSON1")), listOf(person("1"), person("")),
            listOf(person("1"), person("2", "not a handle")))) {
            assertEquals(Outcome.FAILED, sendSeparately(selection, { 0L }, { true }, { _, _ -> error("sent") }) { error("confirmed") })
        }
    }

    @Test fun aLostOrRefusedReceiptLeavesTheRestUnsent() = runBlocking {
        for (stop in listOf(Outcome.UNSURE, Outcome.FAILED, Outcome.CHANGED)) {
            val remaining = mutableListOf(person("1"), person("2"), person("3"))
            val attempted = mutableListOf<String>()
            val result = sendSeparately(remaining, { 0L }, { true }, { person, _ ->
                attempted += person.id
                if (person.id == "2") stop else Outcome.DONE
            }) { remaining.remove(it) }
            assertEquals(stop, result)
            assertEquals(listOf("1", "2"), attempted)
            assertEquals(listOf("2", "3"), remaining.map { it.id })
        }
    }

    @Test fun cancellingOrLosingProofStopsBeforeTheNextPerson() = runBlocking {
        val confirmed = mutableListOf<String>()
        val result = sendSeparately(listOf(person("1"), person("2")), { 0L }, { confirmed.isEmpty() }, { person, _ ->
            assertEquals("1", person.id)
            Outcome.DONE
        }) { confirmed += it.id }
        assertEquals(Outcome.CHANGED, result)
        assertEquals(listOf("1"), confirmed)
    }

    @Test fun eachRecipientHasAnIndependentPreparationLimitAndCanReceiveALateReceipt() = runBlocking {
        var now = 0L
        val remaining = mutableListOf(person("1"), person("2"), person("3"))
        val result = sendSeparately(remaining, { now }, { true }, { _, fresh ->
            now += 29_999
            assertTrue(fresh())
            now += 5_000 // The send was already dispatched. Its receipt still counts.
            assertFalse(fresh())
            Outcome.DONE
        }) { remaining.remove(it) }
        assertEquals(Outcome.DONE, result)
        assertTrue(remaining.isEmpty())
    }

    @Test fun aStalledRecipientAndEveryoneAfterThemStaySelected() = runBlocking {
        var now = 0L
        val remaining = mutableListOf(person("1"), person("2"), person("3"))
        val result = sendSeparately(remaining, { now }, { true }, { person, fresh ->
            now += if (person.id == "2") 30_000 else 20_000
            if (fresh()) Outcome.DONE else Outcome.FAILED
        }) { remaining.remove(it) }
        assertEquals(Outcome.FAILED, result)
        assertEquals(listOf("2", "3"), remaining.map { it.id })
    }

    @Test fun abandoningAnAccountSwitchCannotRestartTheSelection() = runBlocking {
        val ledger = computer.nirvana.moksha.client.WorkLedger()
        val admitted = ledger.admission()
        val remaining = mutableListOf(person("1"), person("2"))
        val result = sendSeparately(remaining, { 0L }, { admitted() }, { _, _ ->
            ledger.retire()
            ledger.resume()
            Outcome.DONE
        }) { remaining.remove(it) }
        assertEquals(Outcome.CHANGED, result)
        assertEquals(listOf("2"), remaining.map { it.id })
    }

    @Test fun leavingDuringPreparationPreventsThePressAndRetainsTheSelection() = runBlocking {
        var active = true
        val remaining = mutableListOf(person("1"), person("2"))
        val result = sendSeparately(remaining, { 0L }, { active }, { _, valid ->
            assertTrue(valid())
            active = false
            if (valid()) error("sent after leaving")
            Outcome.CHANGED
        }) { remaining.remove(it) }
        assertEquals(Outcome.CHANGED, result)
        assertEquals(listOf("1", "2"), remaining.map { it.id })
    }

    @Test fun leavingThePickerReleasesAnInFlightLookup() = runBlocking {
        val visible = mutableStateOf(true)
        val started = CompletableDeferred<Unit>()
        var released = false
        val lookup = async {
            shareLookup({ visible.value }) {
                started.complete(Unit)
                try { awaitCancellation() } finally { released = true }
            }
        }
        withTimeout(2_000) {
            started.await()
            visible.value = false
            Snapshot.sendApplyNotifications()
            assertFalse(lookup.await())
        }
        assertTrue(released)
        assertFalse(shareLookup({ false }) { error("started without a visible picker") })
    }

    @Test fun stoppingAfterThisPersonFinishesOnlyTheCurrentRecipient() = runBlocking {
        var stop = false
        val remaining = mutableListOf(person("1"), person("2"))
        val result = sendSeparately(remaining, { 0L }, { true }, { _, valid ->
            stop = true
            assertTrue(valid())
            Outcome.DONE
        }, stopping = { stop }) { remaining.remove(it) }
        assertEquals(Outcome.CHANGED, result)
        assertEquals(listOf("2"), remaining.map { it.id })
    }

    @Test fun cancellationAfterAReceiptCannotStartAnotherLookup() = runBlocking {
        val remaining = mutableListOf(person("1"), person("2"))
        val batch = launch {
            sendSeparately(remaining, { 0L }, { true }, { _, _ -> Outcome.DONE }) {
                remaining.remove(it)
                cancel()
            }
        }
        batch.join()
        assertTrue(batch.isCancelled)
        assertEquals(listOf("2"), remaining.map { it.id })
    }

    @Test fun aStoryReplyKeepsItsDestinationAndSharingRequiresTheInstagramApp() {
        val story = Site.story("reader", "34", 123456L)
        assertEquals("/stories/reader/", story.path)
        assertEquals("story:34", story.list)
        assertEquals(123456L, story.until)
        assertFalse(Effect.STORY_REPLY.on)
        assertFalse(Effect.STORY_SHARE.on)
        assertFalse(readable("storyAttach"))
        assertFalse(readable("storyShare"))
        assertEquals("com.instagram.android", INSTAGRAM)
    }

    @Test fun everyDirectWriteRequiresBothPages() {
        for (command in listOf(
            "share", "replyStory", "sendMessage", "attachMedia", "sendMedia", "editMessage", "unsendMessage",
            "pinMessage", "unpinMessage", "setReaction", "muteChat", "setNickname", "setNicknameEditors",
            "saveNote", "deleteNote", "storyAttach", "storyShare"
        )) assertTrue(command, requiresOwnerPair(command, PRIMARY))
        for (command in listOf("deskChat", "deskFile", "deskFileSend", "deskTile", "deskShare"))
            assertTrue(command, requiresOwnerPair(command, DESK))
        assertFalse(requiresOwnerPair("setStoryLiked", PRIMARY))
        assertFalse(requiresOwnerPair("setPinned", PRIMARY))
    }

    @Test fun interruptedShareCannotOfferAnotherSend() {
        for (text in listOf(false, true)) {
            assertEquals(Delivery.CHECK_CHAT, delivery(Outcome.UNSURE, text, null, null))
            assertEquals(Delivery.COMPLETE, delivery(Outcome.DONE, text, null, null))
        }
        assertEquals(Delivery.CHECK_CHAT, delivery(Outcome.UNSURE, true, false, true))
        assertEquals(Delivery.CHECK_CHAT, delivery(Outcome.FAILED, true, null, false))
        assertEquals(Delivery.CHECK_CHAT, delivery(Outcome.FAILED, true, true, null))
    }

    @Test fun onlyExplicitlyRefusedPartsCanBeOfferedAgain() {
        assertEquals(Delivery.POST_ONLY, delivery(Outcome.FAILED, true, true, false))
        assertEquals(Delivery.TEXT_ONLY, delivery(Outcome.FAILED, true, false, true))
        assertEquals(Delivery.COMPLETE, delivery(Outcome.UNSURE, true, true, true))
        assertEquals(Delivery.FAILED, delivery(Outcome.FAILED, true, false, false))
        assertEquals(Delivery.FAILED, delivery(Outcome.FAILED, false, null, null))
    }
}
