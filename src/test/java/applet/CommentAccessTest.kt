package applet

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommentAccessTest {
    @Test fun aLateRowCannotOpenRepliesAfterLeaving() = runBlocking {
        var here = true
        var presses = 0
        assertEquals(false, expandOnce({ here }, { here = false; true }) { presses++; true })
        assertEquals(0, presses)
        assertEquals(false, expandOnce({ true }, { true }) { presses++; false })
        assertEquals(1, presses)
    }

    @Test fun aReplyKeepsBothNumbersWhenSharedOpenedOrInspected() {
        val parent = "90071992547409931"
        val reply = "90071992547409932"
        val top = Site.comment("ABC_1", parent)
        val row = Site.comment("ABC_1", reply, thread = parent)
        assertEquals("/p/ABC_1/c/$parent/", top.path)
        assertEquals("${top.path}r/$reply/", row.path)
        assertEquals(Place("${row.path}liked_by/", "hearts:$reply"), Site.hearts("ABC_1", reply, parent))
        assertEquals("https://www.instagram.com${row.path}", Site.address(row))
        assertEquals(CommentLink("ABC_1", parent), Site.commentLink(Site.address(top)))
        assertEquals(CommentLink("ABC_1", parent, reply), Site.commentLink(Site.address(row) + "?example=1"))
        assertEquals(row, Site.commentLink(Site.address(row))?.place)
        assertNull(Site.commentLink("https://external.example${row.path}"))
        assertNull(Site.commentLink("https://www.instagram.com/p/ABC_1/c/5/r/5/"))
        assertNull(Site.commentLink("https://www.instagram.com/p/ABC_1/c/5/r/8/other/"))
        assertNull(Site.commentLink("https://www.instagram.com/p/ABC_1/c/5%2Fr%2F8/"))
    }

    @Test fun theSitesAudienceTakesPrecedenceOverTheGenericViewerLimit() {
        val audience = "Only followers can comment."
        assertEquals(audience, commentNotice(false, true, true, audience))
        assertEquals("Comments are turned off for this post.", commentNotice(true, true, true, audience))
    }

    @Test fun aMissingExplanationNeverInventsAnAudience() {
        assertEquals("Instagram limits who can comment on this post. You can still read the conversation.", commentNotice(false, true, false, ""))
        assertEquals("Commenting is unavailable right now.", commentNotice(false, false, true, ""))
        assertNull(commentNotice(false, false, false, ""))
    }
}
