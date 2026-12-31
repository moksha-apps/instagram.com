package applet

import org.junit.Assert.*
import org.junit.Test

class MediaTest {
    @Test fun qualityUsesOnlySuppliedSizes() {
        val variants = listOf(Pic("normal", 720, 1280), Pic("high", 1080, 1920), Pic("low", 360, 640))
        assertEquals("normal", Quality.AUTO.choose("normal", variants))
        assertEquals("low", Quality.LOWER.choose("normal", variants))
        assertEquals("high", Quality.HIGH.choose("normal", variants))
        for (rate in Quality.entries) assertEquals("one", rate.choose("one", emptyList()))
    }

    @Test fun wifiPolicyStopsAutoplayOnMobileData() {
        assertTrue(Autoplay.WIFI.allows(true))
        assertFalse(Autoplay.WIFI.allows(false))
        for (wifi in listOf(true, false)) {
            assertFalse(Autoplay.MANUAL.allows(wifi))
            assertTrue(Autoplay.ALWAYS.allows(wifi))
        }
    }
}
