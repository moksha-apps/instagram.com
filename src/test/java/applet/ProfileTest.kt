package applet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTest {
    @Test fun requireBothTheWebsiteViewerAndTheScopedOwner() {
        assertTrue(matchingViewer("viewer", "owner", "viewer", "owner"))
        assertEquals(false, matchingViewer("viewer", "owner", "viewer", "different"))
        assertEquals(false, matchingViewer("viewer", "owner", "different", "owner"))
        assertEquals(false, matchingViewer("viewer", null, "viewer", null))
        assertEquals(false, matchingViewer("", "owner", "", "owner"))
    }

    @Test fun replacingEitherPageInvalidatesThePair() {
        val proof = OwnerProof(4, 8)
        assertTrue(proof.current(4, 8))
        assertEquals(false, proof.current(4, 9))
        assertEquals(false, proof.current(5, 8))
        assertEquals(false, OwnerProof(0, 8).current(0, 8))
        assertEquals(false, OwnerProof(4, 0).current(4, 0))
    }

    @Test fun separateOpaqueHandles() {
        val handles = List(24) { newProfile() }
        assertTrue(handles.all { it.matches(Regex("[0-9a-f]{32}")) })
        assertEquals(handles.size, handles.distinct().size)
    }

    @Test fun onlyRoutesSupportedInstagramLinks() {
        assertEquals("info whole:AbCdE", Site.inside("https://www.instagram.com/p/AbCdE/")?.list)
        assertEquals("chat:123", Site.inside("https://instagram.com/direct/t/123/")?.list)
        assertEquals(null, Site.inside("https://example.com/p/AbCdE/"))
        assertEquals(null, Site.inside("https://instagram.com@example.com/p/AbCdE/"))
        assertEquals(null, Site.inside("http://instagram.com/p/AbCdE/"))
    }

    @Test fun excludesPendingRemovalAndInvalidNames() {
        val a = "a".repeat(32)
        val b = "b".repeat(32)
        assertEquals(listOf(b, ORIGINAL), profileOrder("$b,$a,invalid,$b,$ORIGINAL", setOf(a)))
        assertEquals(listOf(ORIGINAL), profileOrder("", emptySet()))
    }
}
