package applet

import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SourcePostTest {
    @Test fun panelNamesOnlyTheOutsideHost() {
        assertEquals("example.org", outsideHost("https://example.org/page?q=reading#part"))
        for (invalid in listOf("http://example.org", "https://", "https://example.org@other.test/",
                "https://www.instagram.com/reel/AbCdE/", "https://instagram.com/person/", "file:///example"))
            assertNull(outsideHost(invalid))
    }

    @Test fun returningFromCommentsNeverRepeatsAnAttemptOrRetry() = runBlocking {
        val link = LinkVisit()
        var opens = 0
        repeat(2) { link.open(0, { true }) { opens++; false } }
        assertEquals(1, opens)
        assertTrue(link.failed)
        repeat(2) { link.open(1, { true }) { opens++; true } }
        assertEquals(2, opens)
        assertFalse(link.failed)
        assertFalse(link.opening)
    }

    @Test fun losingTheOwnerDiscardsLateFailureAndDoesNotResume() = runBlocking {
        val link = LinkVisit()
        val result = CompletableDeferred<Boolean>()
        var active = true
        val job = launch(start = CoroutineStart.UNDISPATCHED) { link.open(0, { active }) { result.await() } }
        assertTrue(link.opening)
        link.open(0, { active }) { error("duplicate") }
        active = false
        result.complete(false)
        job.join()
        assertFalse(link.opening)
        assertFalse(link.failed)
        link.open(1, { active }) { error("unverified") }
        link.open(1, { true }) { error("replayed") }
    }

    @Test fun cancellationReleasesTheOpeningState() = runBlocking {
        val link = LinkVisit()
        try {
            link.open(0, { true }) { throw CancellationException() }
            fail("Cancellation was swallowed")
        } catch (_: CancellationException) {
            assertFalse(link.opening)
            assertFalse(link.failed)
        }
    }
}
