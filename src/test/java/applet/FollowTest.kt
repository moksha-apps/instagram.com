package applet

import computer.nirvana.moksha.runtime.Submission
import org.junit.Assert.*
import org.junit.Test

class FollowTest {
    private fun person(id: String = "7", handle: String = "reader", locked: Boolean? = null) =
        Author(id, handle, "", "", false, locked, 0, "", null)

    @Test fun undoBelongsToTheCurrentConfirmedFollowOnly() {
        assertNull(confirmedFollow(null, true, false, false))
        assertNull(confirmedFollow(0, true, false, false))
        assertNull(confirmedFollow(1, false, true, false))
        assertNull(confirmedFollow(1, true, true, false))
        assertEquals(2L, confirmedFollow(2, true, false, false))
        assertNull(confirmedFollow(3, false, false, false))
        assertEquals(4L, confirmedFollow(4, true, false, false))
        assertNull(confirmedFollow(4, true, false, true))
    }

    @Test fun directFollowNeedsAResolvedIdentityAndNoOutstandingRequest() {
        val bond = Bond()
        assertFalse(person(id = "7/1").identifiable())
        assertFalse(person(handle = "other/reader").identifiable())
        assertTrue(person().identifiable())
        assertFalse(bond.canFollow(person()))
        bond.learn("following")
        assertFalse(bond.canFollow(person(locked = true)))
        assertTrue(bond.canFollow(person(locked = false)))
        bond.learn("requested")
        assertTrue(bond.canFollow(person(locked = true)))
        bond.requested = true
        assertFalse(bond.canFollow(person()))
        bond.requested = false
        bond.blocking = true
        assertFalse(bond.canFollow(person()))
        bond.blocking = false
        bond.following = true
        assertFalse(bond.canFollow(person()))
    }

    @Test fun onlyNumberedMobileFollowsCanBeReviewed() {
        fun receipt(context: String, target: String) = Attempt("one", "followProfile", target,
            Submission(context, "followProfile", target, "one", "two", "0"))
        assertTrue(receipt(PRIMARY, "follow 7").reviewable)
        assertFalse(receipt(DESK, "follow 7").reviewable)
        assertFalse(receipt(PRIMARY, "follow reader").reviewable)
        assertFalse(receipt(PRIMARY, "follow 7 8").reviewable)
        assertFalse(Attempt("one", "followProfile", "follow 7", null).reviewable)
    }
}
