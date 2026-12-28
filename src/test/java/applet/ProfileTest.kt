package applet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTest {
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
