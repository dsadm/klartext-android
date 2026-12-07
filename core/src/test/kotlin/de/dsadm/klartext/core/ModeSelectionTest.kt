package de.dsadm.klartext.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModeSelectionTest {
    private val appModes = mapOf("com.whatsapp" to Mode.LOCKER, "com.google.android.gm" to Mode.SAUBER)

    @Test
    fun `an assigned app opens in its mode`() {
        assertEquals(Mode.LOCKER, ModeSelection.forApp("com.whatsapp", appModes, default = Mode.WOERTLICH))
        assertEquals(Mode.SAUBER, ModeSelection.forApp("com.google.android.gm", appModes, default = Mode.WOERTLICH))
    }

    @Test
    fun `other apps use the default mode`() {
        assertEquals(Mode.GELASSEN, ModeSelection.forApp("org.example.notes", appModes, default = Mode.GELASSEN))
    }

    @Test
    fun `an unknown editor uses the default mode`() {
        assertEquals(Mode.WOERTLICH, ModeSelection.forApp(null, appModes, default = Mode.WOERTLICH))
    }
}
