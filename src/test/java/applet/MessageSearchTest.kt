package applet

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MessageSearchTest {
    @Test fun aResolvedChatMustStillBelongToTheChosenPerson() {
        val person = Author("12", "reader", "", "", false, null, 0, "", null)
        assertTrue(person.matchesPeer(false, "12", "reader"))
        assertFalse(person.matchesPeer(true, "12", "reader"))
        assertFalse(person.matchesPeer(false, "12", "other"))
        assertFalse(person.matchesPeer(false, "34", "reader"))
        assertFalse(person.matchesPeer(false, null, null))
    }

    @Test fun onlyACanonicalInstagramCardCanOpenTheOriginalSharePicker() {
        assertEquals("ABC_1", Site.sharedPost("https://www.instagram.com/p/ABC_1/?example=1"))
        assertEquals("ABC-2", Site.sharedPost("https://instagram.com/reel/ABC-2"))
        assertNull(Site.sharedPost("https://www.instagram.com/p/ABC_1/c/9/"))
        assertNull(Site.sharedPost("https://www.instagram.com/reels/audio/42/"))
        assertNull(Site.sharedPost("https://www.instagram.com/p/ABC%2F1/"))
        assertNull(Site.sharedPost("https://external.example/p/ABC_1/"))
        assertNull(Site.sharedPost("https://external.example@instagram.com/p/ABC_1/"))
    }

    @Test fun insertingACopyPreservesTheEntireDestinationDraft() {
        assertEquals("words", withOffer("", "words"))
        assertEquals("existing  \nwords", withOffer("existing  ", "words"))
        assertEquals("existing\nwords", withOffer("existing\n", "words"))
        assertNull(withOffer("draft", " "))
        assertNull(withOffer("draft", "x".repeat(MESSAGE_MOST)))
    }

    @Test fun sameWordsInDifferentChatsKeepTheirOwnMessageIds() = runBlocking {
        val a = MessageMatch("chat1", "5", "Flowers on the hill", 100L, true)
        val b = MessageMatch("chat2", "5", "Flowers on the hill", 200L, false)
        val c = MessageMatch("chat3", null, "Wildflowers", 300L, false)
        val all = sequenceOf(a, b, c)
        assertEquals(listOf(c, b, a), messageMatches("FLOWERS", all))
        assertEquals(listOf(b, a), messageMatches("on the", all))
        assertTrue(messageMatches("  ", all).isEmpty())
        assertTrue(messageMatches("river", all).isEmpty())
    }

    @Test fun aCommonSearchKeepsTheNewestMatchesEvenWhenTheOldestComeFirst() = runBlocking {
        val rows = (1..MATCH_LIMIT * 2).asSequence().map { MessageMatch("chat", "$it", "Match", it.toLong(), false) }
        val matches = messageMatches("match", rows)
        assertEquals(MATCH_LIMIT, matches.size)
        assertEquals((MATCH_LIMIT * 2).toLong(), matches.first().at)
        assertEquals((MATCH_LIMIT + 1).toLong(), matches.last().at)
    }
}
