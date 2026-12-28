package applet

import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class StartupTest {
    @Test fun firstHomeYieldsForActionsDisconnectsAndEachAccountResult() {
        for (phase in listOf(null, Phase.STARTING)) {
            assertFalse(needsShell(phase, ended = false, overlay = false))
            assertTrue(needsShell(phase, ended = false, overlay = true))
            assertTrue(needsShell(phase, ended = true, overlay = false))
        }
        for (phase in listOf(Phase.SIGN_IN, Phase.READY, Phase.STUCK)) {
            assertTrue(needsShell(phase, ended = false, overlay = false))
        }
    }

    @Test fun existingOwnerAndCacheKeysRemainReadable() {
        for (example in listOf("", "owner", "profile:scope", "café", "/synthetic/🐆")) {
            val digest = MessageDigest.getInstance("SHA-256").digest(example.toByteArray())
            assertEquals(digest.joinToString("") { "%02x".format(it) }, ownerKey(example))
        }
    }
}
