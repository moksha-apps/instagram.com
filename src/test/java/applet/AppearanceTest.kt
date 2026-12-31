package applet

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceTest {
    @Test fun startsWithMokshaRegardlessOfPhone() {
        for (night in listOf(false, true)) {
            assertEquals(Look.MOKSHA, restoredLook(null, night))
            assertEquals(Look.MOKSHA, restoredLook("unknown", night))
        }
    }

    @Test fun keepsEachExplicitChoiceOnRestart() {
        assertEquals(listOf("Moksha theme", "Classic Light", "Classic Dark"), Look.entries.map { it.label })
        for (look in Look.entries) {
            assertEquals(look, restoredLook(look.name, false))
            assertEquals(look, restoredLook(look.name, true))
        }
    }

    @Test fun preservesTheVisibleClassicPaletteOnUpgrade() {
        assertEquals(Look.DARK, restoredLook("SYSTEM", true))
        assertEquals(Look.LIGHT, restoredLook("SYSTEM", false))
    }
}
