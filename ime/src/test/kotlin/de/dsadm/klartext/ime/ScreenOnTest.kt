package de.dsadm.klartext.ime

import de.dsadm.klartext.ime.ui.KeyboardState.Phase
import de.dsadm.klartext.ime.ui.keepsScreenOn
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreenOnTest {
    @Test
    fun `the screen stays on while the keyboard listens or writes`() {
        // A screen timeout closes the keyboard, and closing it drops the running dictation.
        assertTrue(Phase.LISTENING.keepsScreenOn)
        assertTrue(Phase.WORKING.keepsScreenOn)
    }

    @Test
    fun `an idle keyboard lets the screen turn off as usual`() {
        assertFalse(Phase.IDLE.keepsScreenOn)
    }
}
