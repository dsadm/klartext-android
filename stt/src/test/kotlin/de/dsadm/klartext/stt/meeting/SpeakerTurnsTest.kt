package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpeakerTurnsTest {
    private fun seg(start: Double, end: Double, speaker: Int) = SpeakerSegment(start, end, speaker)
    private fun text(start: Double, end: Double, text: String) = TimedText(start, end, text)

    @Test
    fun `nothing transcribed gives no turns`() {
        assertEquals(emptyList<SpeakerTurn>(), SpeakerTurns.assign(listOf(seg(0.0, 5.0, 0)), emptyList()))
    }

    @Test
    fun `each piece goes to the speaker talking at that time`() {
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 4.0, 0), seg(4.5, 9.0, 1)),
            pieces = listOf(text(0.0, 4.0, "Hallo zusammen."), text(4.5, 9.0, "Hallo Anna.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "Hallo zusammen."), SpeakerTurn(1, "Hallo Anna.")), turns)
    }

    @Test
    fun `consecutive pieces of one speaker become one turn`() {
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 10.0, 0), seg(10.5, 12.0, 1)),
            pieces = listOf(text(0.0, 5.0, "Erster Satz."), text(5.0, 10.0, "Zweiter Satz."), text(10.5, 12.0, "Ja.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "Erster Satz. Zweiter Satz."), SpeakerTurn(1, "Ja.")), turns)
    }

    @Test
    fun `a piece spanning a speaker change goes to the speaker with the larger share`() {
        // Speaker 1 has the larger share and, being the only one left, becomes the first speaker.
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 2.0, 0), seg(2.0, 10.0, 1)),
            pieces = listOf(text(0.0, 10.0, "Fast nur Sprecher zwei.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "Fast nur Sprecher zwei.")), turns)
    }

    @Test
    fun `speakers are numbered in the order they first speak`() {
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 3.0, 4), seg(3.0, 6.0, 2), seg(6.0, 9.0, 4)),
            pieces = listOf(text(0.0, 3.0, "A."), text(3.0, 6.0, "B."), text(6.0, 9.0, "C.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "A."), SpeakerTurn(1, "B."), SpeakerTurn(0, "C.")), turns)
    }

    @Test
    fun `overlapping segments count their overlap for both speakers`() {
        // Speaker 1 talks over the end of speaker 0; the piece lies mostly in speaker 1's time.
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 6.0, 0), seg(4.0, 12.0, 1)),
            pieces = listOf(text(0.0, 4.0, "Eins."), text(5.0, 12.0, "Zwei.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "Eins."), SpeakerTurn(1, "Zwei.")), turns)
    }

    @Test
    fun `a piece in a gap goes to the nearest speaker`() {
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 2.0, 0), seg(10.0, 12.0, 1)),
            pieces = listOf(text(0.0, 2.0, "A."), text(8.0, 9.5, "Nah an zwei."), text(10.0, 12.0, "B.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "A."), SpeakerTurn(1, "Nah an zwei. B.")), turns)
    }

    @Test
    fun `without any speaker segments everything is one speaker`() {
        val turns = SpeakerTurns.assign(emptyList(), listOf(text(0.0, 1.0, "Hallo."), text(2.0, 3.0, "Tschüss.")))
        assertEquals(listOf(SpeakerTurn(0, "Hallo. Tschüss.")), turns)
    }

    @Test
    fun `empty pieces are dropped and do not split a turn`() {
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 3.0, 0), seg(3.0, 4.0, 1), seg(4.0, 8.0, 0)),
            pieces = listOf(text(0.0, 3.0, "Eins."), text(3.0, 4.0, "  "), text(4.0, 8.0, "Zwei.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "Eins. Zwei.")), turns)
    }

    @Test
    fun `pieces are put in time order`() {
        val turns = SpeakerTurns.assign(
            segments = listOf(seg(0.0, 2.0, 0), seg(2.0, 4.0, 1)),
            pieces = listOf(text(2.0, 4.0, "Zweitens."), text(0.0, 2.0, "Erstens.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "Erstens."), SpeakerTurn(1, "Zweitens.")), turns)
    }

    @Test
    fun `merge joins neighbours of the same speaker and drops empty turns`() {
        val merged = SpeakerTurns.merge(
            listOf(SpeakerTurn(0, "Eins."), SpeakerTurn(1, ""), SpeakerTurn(0, "Zwei."), SpeakerTurn(1, "Drei.")),
        )
        assertEquals(listOf(SpeakerTurn(0, "Eins. Zwei."), SpeakerTurn(1, "Drei.")), merged)
    }

    @Test
    fun `merge numbers speakers again when one lost all its text`() {
        val merged = SpeakerTurns.merge(listOf(SpeakerTurn(0, ""), SpeakerTurn(1, "Eins.")))
        assertEquals(listOf(SpeakerTurn(0, "Eins.")), merged)
    }
}
