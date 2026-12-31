package applet

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedSelectionTest {
    private val selection = SavedSelection("owner", "7", listOf("11", "12", "13"))

    @Test fun aQueuedRemovalRequiresBothOwnersEvenOnTheMobilePage() {
        assertTrue(requiresOwnerPair("setSaved", PRIMARY, queued = true))
        assertFalse(requiresOwnerPair("setSaved", PRIMARY))
        assertTrue(requiresOwnerPair("shelfDone", DESK))
    }

    @Test fun collectionReviewOpensTheChosenWebsiteFolderWithoutAWritableCommand() {
        val target = Site.shelf("reader", "7")
        assertEquals("/reader/saved/x/7/", target.path)
        assertEquals("shelf:7", target.list)
        assertTrue(target.desk)
        assertFalse(Effect.COLLECTION.on)
        assertFalse(allowed("shelfDone"))
        assertFalse(readable("shelfDone"))
        assertFalse(allowed("setSaved"))
    }

    @Test fun onlyStableSavedRowsAreSelectable() {
        assertTrue(selectable("11", "Post_1", "a.jpg", true, false))
        assertFalse(selectable("", "Post_1", "a.jpg", true, false))
        assertFalse(selectable("11", "?", "a.jpg", true, false))
        assertFalse(selectable("11", "Post_1", "", true, false))
        assertFalse(selectable("11", "Post_1", "a.jpg", false, false))
        assertFalse(selectable("11", "Post_1", "a.jpg", true, true))
    }

    @Test fun aChangedListAccountOrDestinationInvalidatesConfirmation() {
        val all = selection.ids.toSet()
        assertTrue(selection.current("owner", all))
        assertFalse(selection.current("other", all))
        assertFalse(selection.current(null, all))
        assertFalse(selection.current("owner", all - "12"))
        assertFalse(selection.copy(ids = emptyList()).current("owner", all))
        assertFalse(selection.copy(ids = listOf("11", "11")).current("owner", all))
        assertFalse(selection.destination("7", emptySet()))
        assertFalse(selection.destination("", emptySet()))
        assertFalse(selection.destination("8", setOf("8")))
        assertTrue(selection.destination("8", emptySet()))
    }

    @Test fun aPartialResultStopsBeforeAnyMorePostsAndNeverReplays() = runBlocking {
        for (stop in listOf(Outcome.FAILED, Outcome.UNSURE, Outcome.CHANGED)) {
            val attempted = mutableListOf<String>()
            val done = mutableListOf<String>()
            val count = selection.unsave({ true }, { attempted += it; if (it == "12") stop else Outcome.DONE }, { done += it })
            assertEquals(listOf("11", "12"), attempted)
            assertEquals(listOf("11"), done)
            assertEquals(1, count)
        }
    }

    @Test fun leavingTheSelectionStopsTheQueue() = runBlocking {
        val done = mutableListOf<String>()
        assertEquals(1, selection.unsave({ done.isEmpty() }, { Outcome.DONE }, { done += it }))
        assertEquals(listOf("11"), done)
        assertEquals(3, selection.unsave({ true }, { Outcome.DONE }, {}))
    }
}
