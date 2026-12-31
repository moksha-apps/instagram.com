package applet

import org.junit.Assert.*
import org.junit.Test

class ReadingTest {
    @Test fun quietWindowsIncludeTheStartAndExcludeTheEnd() {
        fun active(start: Int, end: Int, hour: Int, minute: Int) =
            AlertRules(setOf(Alert.MESSAGES), quiet = true, start = start, end = end)
                .allows(Alert.MESSAGES, hour, 0L, minute)
        assertTrue(active(510, 780, 8, 29))
        assertFalse(active(510, 780, 8, 30))
        assertFalse(active(510, 780, 12, 59))
        assertTrue(active(510, 780, 13, 0))
        assertFalse(active(1380, 75, 23, 0))
        assertFalse(active(1380, 75, 1, 14))
        assertTrue(active(1380, 75, 1, 15))
        assertFalse(AlertRules(start = -1).validWindow())
        assertFalse(AlertRules(end = 1440).validWindow())
    }

    @Test fun collectionNamesMatchLiterallyIgnoringCaseAndOuterWhitespace() {
        assertTrue(matchesCollection("Cafés & walks", "  CAFÉ "))
        assertTrue(matchesCollection("Cafés & walks", "  "))
        assertFalse(matchesCollection("Cafés & walks", ".*"))
        assertFalse(matchesCollection("Cafés & walks", "recipes"))
    }

    @Test fun savedAudioKeepsOnlyAValidShortcut() {
        assertNull(SavedSound.decode("bad"))
        assertNull(SavedSound.from("../123", "One", "Two"))
        val sound = SavedSound.from("456", "A\nB", "x".repeat(101))!!
        assertEquals("AB", sound.title)
        assertEquals(100, sound.artist.length)
        assertEquals(sound, SavedSound.decode(sound.encode()))
    }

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

    @Test fun alertsRequireAnOptInAndAKnownEvent() {
        for (kind in Alert.entries) assertFalse(AlertRules().allows(kind, 12, 100L))
        assertEquals(Alert.FOLLOWERS, activityAlert("new_follower"))
        assertEquals(Alert.LIKES, activityAlert("comment_like"))
        assertEquals(Alert.MENTIONS, activityAlert("story_mention"))
        assertNull(activityAlert("unknown"))
    }

    @Test fun quietHoursSpanMidnightAndRespectASeparatePause() {
        val rules = AlertRules(setOf(Alert.COMMENTS), quiet = true, until = 100L)
        for (hour in 0..23) {
            assertFalse(rules.allows(Alert.COMMENTS, hour, 99L))
            assertFalse(rules.allows(Alert.LIKES, hour, 100L))
            assertEquals(hour in 8..21, rules.allows(Alert.COMMENTS, hour, 100L))
        }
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

    @Test fun suggestionsResumeOnDayThirty() {
        val start = 1_750_000_000_000L
        val until = start + 30L * 86_400_000L
        assertFalse(suggestionsPaused(0, start))
        assertTrue(suggestionsPaused(until, start))
        assertTrue(suggestionsPaused(until, until - 1))
        assertFalse(suggestionsPaused(until, until))
        assertFalse(suggestionsPaused(until, start - 1))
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
