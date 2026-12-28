package applet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommentAccessTest {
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
