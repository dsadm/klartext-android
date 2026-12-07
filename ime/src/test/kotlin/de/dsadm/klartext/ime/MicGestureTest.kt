package de.dsadm.klartext.ime

import de.dsadm.klartext.ime.MicGesture.Action
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MicGestureTest {
    @Test
    fun `holding the button records until release`() {
        val gesture = MicGesture()
        assertEquals(Action.START, gesture.press(atMillis = 0))
        assertEquals(Action.STOP, gesture.release(atMillis = 2_000))
    }

    @Test
    fun `a short tap keeps recording until the next tap`() {
        val gesture = MicGesture()
        assertEquals(Action.START, gesture.press(atMillis = 0))
        assertEquals(Action.NONE, gesture.release(atMillis = 120))
        assertEquals(Action.STOP, gesture.press(atMillis = 5_000))
        assertEquals(Action.NONE, gesture.release(atMillis = 5_100))
    }

    @Test
    fun `cancel stops a running recording and allows a fresh start`() {
        val gesture = MicGesture()
        gesture.press(atMillis = 0)
        gesture.release(atMillis = 100)
        assertEquals(Action.STOP, gesture.cancel())
        assertEquals(Action.START, gesture.press(atMillis = 1_000))
    }

    @Test
    fun `cancel without a recording does nothing`() {
        assertEquals(Action.NONE, MicGesture().cancel())
    }
}
