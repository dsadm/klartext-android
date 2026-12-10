package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpeakerPiecePlannerTest {
    // Pieces of at most 100 samples, 5 samples padding, same-speaker pauses up to 10 samples are bridged.
    private val planner = SpeakerPiecePlanner(maxSamples = 100, paddingSamples = 5, mergeGapSamples = 10)

    private fun r(start: Int, end: Int, speaker: Int) = SpeakerRange(start, end, speaker)

    @Test
    fun `no speech gives no pieces`() {
        assertEquals(emptyList<SpeakerRange>(), planner.plan(emptyList(), 200))
    }

    @Test
    fun `a single segment gets padding, but not past the ends of the audio`() {
        assertEquals(listOf(r(5, 55, 0)), planner.plan(listOf(r(10, 50, 0)), 200))
        assertEquals(listOf(r(0, 85, 0)), planner.plan(listOf(r(2, 83, 0)), 85))
    }

    @Test
    fun `overlapping speech stays with whoever started first`() {
        assertEquals(listOf(r(0, 50, 0), r(50, 85, 1)), planner.plan(listOf(r(0, 50, 0), r(40, 80, 1)), 200))
    }

    @Test
    fun `a short interjection inside someone else's speech is dropped`() {
        assertEquals(listOf(r(0, 85, 0)), planner.plan(listOf(r(0, 80, 0), r(20, 30, 1)), 200))
    }

    @Test
    fun `overlapping segments of one speaker are combined`() {
        assertEquals(listOf(r(0, 75, 0)), planner.plan(listOf(r(30, 70, 0), r(0, 50, 0)), 200))
    }

    @Test
    fun `short pauses of one speaker are bridged`() {
        assertEquals(listOf(r(5, 55, 0)), planner.plan(listOf(r(10, 30, 0), r(35, 50, 0)), 200))
    }

    @Test
    fun `a speaker change is never bridged and the pause is split between them`() {
        assertEquals(listOf(r(5, 32, 0), r(32, 55, 1)), planner.plan(listOf(r(10, 30, 0), r(35, 50, 1)), 200))
    }

    @Test
    fun `long pauses of one speaker stay separate pieces`() {
        assertEquals(listOf(r(5, 35, 0), r(55, 85, 0)), planner.plan(listOf(r(10, 30, 0), r(60, 80, 0)), 200))
    }

    @Test
    fun `speech longer than a piece is cut into even parts`() {
        assertEquals(listOf(r(0, 90, 0), r(90, 185, 0)), planner.plan(listOf(r(0, 180, 0)), 200))
    }

    @Test
    fun `bridging never makes a piece too long`() {
        assertEquals(listOf(r(0, 62, 0), r(62, 125, 0)), planner.plan(listOf(r(0, 60, 0), r(65, 120, 0)), 200))
    }
}
