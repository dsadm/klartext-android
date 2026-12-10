package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MeetingTranscriptTest {
    private val transcript = MeetingTranscript(
        turns = listOf(SpeakerTurn(0, "Hallo zusammen."), SpeakerTurn(1, "Hallo Anna."), SpeakerTurn(0, "Fangen wir an.")),
        createdAt = 0,
    )
    private val default = { speaker: Int -> "Sprecher ${speaker + 1}" }

    @Test
    fun `plain text puts the speaker before each turn`() {
        assertEquals(
            "Sprecher 1: Hallo zusammen.\n\nSprecher 2: Hallo Anna.\n\nSprecher 1: Fangen wir an.",
            transcript.plainText(default),
        )
    }

    @Test
    fun `a renamed speaker is renamed in every turn`() {
        val renamed = transcript.renamed(0, "  Anna ")
        assertEquals("Anna", renamed.nameOf(0, default))
        assertEquals("Sprecher 2", renamed.nameOf(1, default))
        assertEquals("Anna: Hallo zusammen.\n\nSprecher 2: Hallo Anna.\n\nAnna: Fangen wir an.", renamed.plainText(default))
    }

    @Test
    fun `an empty name brings the default back`() {
        assertEquals("Sprecher 1", transcript.renamed(0, "Anna").renamed(0, " ").nameOf(0, default))
    }

    @Test
    fun `speakers are counted from the turns`() {
        assertEquals(2, transcript.speakerCount)
    }
}
