package applet

import org.junit.Assert.*
import org.junit.Test

class FiltersTest {
    @Test fun siteRestrictionsAlwaysWinAndReaderOptionsExemptOwnPosts() {
        for (local in listOf(true, false)) for (site in listOf(true, false)) {
            val rules = CountRules(local, site)
            assertTrue(rules.hide("a", "b", restricted = true))
            assertTrue(rules.hide("a", "a", restricted = true))
            assertFalse(rules.hide("a", "a"))
            assertFalse(rules.hideComment("a", "a"))
            assertEquals(local, rules.hideComment("b", "a"))
            assertEquals(local || site, rules.hide("a", "b"))
            assertEquals(local || site, rules.hide("", null))
        }
    }

    @Test fun labelsHideTotalsButKeepActionsAndImageDetails() {
        assertEquals("Unlike comment", countLabel("Unlike comment", visibleCount(45, true)))
        assertEquals("Share, 45", countLabel("Share", visibleCount(45, false)))
        assertEquals("Repost", countLabel("Repost", visibleCount(-1, false)))
        val description = "1,024 likes, 2.1K views · Two dogs on a beach"
        assertEquals(description, mediaDescription(description, false))
        assertEquals("Two dogs on a beach", mediaDescription(description, true))
        assertEquals("3 of 5, a child likes blue", mediaDescription("3 of 5, a child likes blue", true))
        assertNull(friendContext("someone", false, listOf("friend"), CountRules(local = true).hide("a", "b")))
    }
}
