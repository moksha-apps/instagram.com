package applet

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShareTest {
    @Test fun reopeningShareCanReuseOnlyTheSameTwoLiveProofs() {
        val visit = ShareProof()
        val pair = OwnerProof(3L, 5L)
        assertNull(visit.display(3L, 5L))
        visit.matched(pair)
        assertSame(pair, visit.display(3L, 5L))
        assertNull(visit.display(4L, 5L))
        assertNull(visit.display(3L, 6L))
        assertNull(visit.display(0L, 5L))
        assertNull(visit.display(3L, 0L))
        assertNull(ShareProof().display(3L, 5L))
        visit.matched(null)
        assertNull(visit.display(3L, 5L))
    }

    private fun person(id: String, handle: String = "person$id") =
        Author(id, handle, "", "", false, null, 0L, "", null)

    @Test fun sendsOneCopyPerPersonInTheOrderReviewed() = runBlocking {
        val selection = mutableListOf(person("3"), person("1"), person("2"))
        val attempts = mutableListOf<String>()
        val confirmed = mutableListOf<String>()
        val result = sendSeparately(selection, { true }, {
            attempts += it.id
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
            assertEquals(Outcome.FAILED, sendSeparately(selection, { true }, { error("sent") }) { error("confirmed") })
        }
    }

    @Test fun aLostOrRefusedReceiptLeavesTheRestUnsent() = runBlocking {
        for (stop in listOf(Outcome.UNSURE, Outcome.FAILED, Outcome.CHANGED)) {
            val remaining = mutableListOf(person("1"), person("2"), person("3"))
            val attempted = mutableListOf<String>()
            val result = sendSeparately(remaining, { true }, {
                attempted += it.id
                if (it.id == "2") stop else Outcome.DONE
            }) { remaining.remove(it) }
            assertEquals(stop, result)
            assertEquals(listOf("1", "2"), attempted)
            assertEquals(listOf("2", "3"), remaining.map { it.id })
        }
    }

    @Test fun cancellingOrLosingProofStopsBeforeTheNextPerson() = runBlocking {
        val confirmed = mutableListOf<String>()
        val result = sendSeparately(listOf(person("1"), person("2")), { confirmed.isEmpty() }, {
            assertEquals("1", it.id)
            Outcome.DONE
        }) { confirmed += it.id }
        assertEquals(Outcome.CHANGED, result)
        assertEquals(listOf("1"), confirmed)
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
