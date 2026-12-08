package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecordingBudgetTest {
    private val budget = RecordingBudget(sampleRate = 16_000, maxSeconds = 10)

    @Test
    fun `below the limit everything is kept and counted`() {
        assertEquals(1_600, budget.take(1_600))
        assertEquals(8_000, budget.take(8_000))
        assertEquals(600L, budget.elapsedMillis)
        assertFalse(budget.exhausted)
    }

    @Test
    fun `the piece that crosses the limit is cut to exactly the maximum`() {
        assertEquals(150_000, budget.take(150_000))
        assertEquals(10_000, budget.take(16_000))
        assertTrue(budget.exhausted)
        assertEquals(10_000L, budget.elapsedMillis)
        assertEquals(0, budget.take(1_600))
    }

    @Test
    fun `reaching the limit exactly ends the recording`() {
        assertEquals(160_000, budget.take(160_000))
        assertTrue(budget.exhausted)
    }

    @Test
    fun `three hours is the meeting default`() {
        assertEquals(3 * 60 * 60, RecordingBudget.MEETING_MAX_SECONDS)
    }

    @Test
    fun `elapsed time reads like a clock`() {
        assertEquals("0:00", formatElapsed(999))
        assertEquals("0:05", formatElapsed(5_000))
        assertEquals("12:34", formatElapsed((12 * 60 + 34) * 1_000L))
        assertEquals("1:02:03", formatElapsed((3_600 + 2 * 60 + 3) * 1_000L))
        assertEquals("3:00:00", formatElapsed(3 * 3_600_000L))
    }
}
