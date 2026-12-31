package applet

import org.junit.Assert.*
import org.junit.Test

class ShareTest {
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
