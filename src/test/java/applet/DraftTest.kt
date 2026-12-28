package applet

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class DraftTest {
    @Test fun storageNeedsBothProfileAndOwner() {
        val home = File("drafts")
        val first = draftRoot(home, ORIGINAL, "first")
        assertEquals(first, draftRoot(home, ORIGINAL, "first"))
        assertNotEquals(first, draftRoot(home, ORIGINAL, "second"))
        assertNotEquals(first, draftRoot(home, "another", "first"))
        assertFalse(first.path.contains("first"))
        assertEquals(home, draftRoot(home, "../bad", "../name").parentFile.parentFile)
    }

    @Test(expected = IllegalArgumentException::class)
    fun missingOwnerIsLocked() { draftRoot(File("drafts"), ORIGINAL, "") }

    @Test fun boundAppliesToActualBytesRead() {
        val data = ByteArray(90_000) { it.toByte() }
        val output = ByteArrayOutputStream()
        data.inputStream().copyMedia(output, data.size.toLong())
        assertArrayEquals(data, output.toByteArray())
        for (invalid in listOf(data, byteArrayOf())) {
            val partial = ByteArrayOutputStream()
            try {
                invalid.inputStream().copyMedia(partial, 70_000)
                fail("Empty or oversized content accepted")
            } catch (_: IllegalArgumentException) { assertTrue(partial.size() <= 70_000) }
        }
    }

    @Test(expected = CancellationException::class)
    fun cancelledCopyStopsBeforeReadingMore() {
        ByteArray(90_000).inputStream().copyMedia(ByteArrayOutputStream()) { throw CancellationException() }
    }
}
