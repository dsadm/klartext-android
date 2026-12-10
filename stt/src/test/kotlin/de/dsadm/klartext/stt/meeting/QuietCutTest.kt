package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class QuietCutTest {
    @Test
    fun `cuts in the middle of the quietest stretch`() {
        val samples = FloatArray(100) { 0.5f }
        for (i in 60 until 70) samples[i] = 0.01f
        assertEquals(65, QuietCut.find(samples, from = 40, to = 100, window = 10))
    }

    @Test
    fun `looks only between from and to`() {
        val samples = FloatArray(100) { if (it < 20) 0f else 0.5f }
        for (i in 80 until 90) samples[i] = 0.1f
        assertEquals(85, QuietCut.find(samples, from = 40, to = 100, window = 10))
    }

    @Test
    fun `negative samples count as loud too`() {
        val samples = FloatArray(100) { if (it % 2 == 0) 0.5f else -0.5f }
        for (i in 40 until 50) samples[i] = 0.2f
        assertEquals(45, QuietCut.find(samples, from = 0, to = 100, window = 10))
    }

    @Test
    fun `a range shorter than the window cuts at its end`() {
        assertEquals(100, QuietCut.find(FloatArray(100), from = 95, to = 100, window = 10))
    }
}
