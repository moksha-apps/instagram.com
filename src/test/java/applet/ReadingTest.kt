package applet

import org.junit.Assert.*
import org.junit.Test

class ReadingTest {
    @Test fun savedSearchSeparatesHandlesFromCaptions() {
        fun match(term: String) = matchesPost(term, "Cafe", "Post by @Other", "Milan", "Dance")
        for (term in listOf("cafe", "@CAFE", "post", "milan", "dAnce")) assertTrue(match(term))
        assertFalse(match("@other"))
        assertFalse(match("unrelated"))
    }

    @Test fun hiddenTagsAreWholeHashtagsOnly() {
        val tags = setOf("summer")
        assertEquals("summer", tagName(" #Summer "))
        assertNull(tagName("#two words"))
        assertTrue(hiddenCaption("Hello #SUMMER!", tags))
        for (caption in listOf("#summerday", "summer", "@summer", "https://example.com/#summer"))
            assertFalse(hiddenCaption(caption, tags))
    }

    @Test fun friendsFilterDoesNotExposeHiddenLikes() {
        assertNull(friendContext("one", false, emptyList(), false))
        assertNull(friendContext("one", false, listOf("two"), true))
        assertEquals("You follow @one", friendContext("one", true, listOf("two"), true))
        assertEquals("Liked by @two", friendContext("one", false, listOf("two"), false))
    }

    @Test fun activityUsesTheEventAndKeepsUnknownTypes() {
        assertEquals(EventType.LIKES, eventType("comment_like"))
        assertEquals(EventType.COMMENTS, eventType("comment_reply"))
        assertEquals(EventType.MENTIONS, eventType("comment_mention"))
        assertEquals(EventType.FOLLOWS, eventType("new_follower"))
        assertEquals(EventType.OTHER, eventType(""))
    }

    @Test fun editBoundariesRejectUnknownAndFutureDates() {
        val sent = 1234L
        assertTrue(withinEditWindow(sent, sent + 899999))
        assertFalse(withinEditWindow(sent, sent + 900000))
        assertFalse(withinEditWindow(sent, sent - 1))
        assertFalse(withinEditWindow(0, sent))
    }

    @Test fun marksThreeDaysOfUpdates() {
        assertFalse(catchesUp(0, 500000))
        assertFalse(catchesUp(1, 259200))
        assertTrue(catchesUp(1, 259201))
    }

    @Test fun checksTheLimitPerFileBeforeDecoding() {
        for (type in listOf("image/jpeg", "image/png", "video/mp4")) {
            assertNull(fileProblem(type, 100_000_000))
            assertNotNull(fileProblem(type, 100_000_001))
            assertNotNull(fileProblem(type, -1))
            assertNotNull(fileProblem(type, 0))
        }
        assertNotNull(fileProblem("video/webm", 10))
        assertNotNull(fileProblem(null, 10))
    }
}
