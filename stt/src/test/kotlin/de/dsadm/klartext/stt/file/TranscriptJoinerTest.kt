package de.dsadm.klartext.stt.file

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TranscriptJoinerTest {
    @Test
    fun `nothing to join gives an empty text`() {
        assertEquals("", TranscriptJoiner.join(emptyList()))
    }

    @Test
    fun `pieces are joined with single spaces`() {
        assertEquals("Hallo zusammen. Wie geht's?", TranscriptJoiner.join(listOf(" Hallo zusammen. ", "Wie geht's?")))
    }

    @Test
    fun `empty pieces are skipped`() {
        assertEquals("Eins. Zwei.", TranscriptJoiner.join(listOf("Eins.", "", "   ", "Zwei.")))
    }

    @Test
    fun `a piece starting with punctuation attaches to the previous one`() {
        assertEquals("Ja, genau. Gut.", TranscriptJoiner.join(listOf("Ja", ", genau", ".", "Gut.")))
    }

    @Test
    fun `whitespace inside a piece is collapsed`() {
        assertEquals("Ein Satz mit Lücken.", TranscriptJoiner.join(listOf("Ein  Satz\nmit   Lücken.")))
    }
}
