package de.dsadm.klartext.core.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InventedDeadlineFilterTest {
    private val summary = """
        Zusammenfassung
        Das Team plant den Workshop.

        Entscheidungen
        - Der Workshop findet online statt (statt im Büro)

        To-dos
        - Person 1: Agenda schreiben (bis Freitag)
        - Person 2: Raum buchen (bis Montag)
        - Offen: Teilnehmerliste klären
    """.trimIndent()

    private val transcript = "Person 1: Ich schreibe die Agenda bis Freitag.\n\nPerson 2: Ich buche den Raum."

    private fun filtered(summary: String, transcript: String, german: Boolean = true): String =
        InventedDeadlineFilter.filtered(summary, transcript = transcript, sameLanguage = german)

    @Test
    fun `keeps deadline named in transcript`() {
        assertTrue(filtered(summary, transcript).contains("- Person 1: Agenda schreiben (bis Freitag)"))
    }

    @Test
    fun `removes deadline nobody named`() {
        val result = filtered(summary, transcript)
        assertTrue(result.contains("- Person 2: Raum buchen\n"))
        assertFalse(result.contains("Montag"))
    }

    @Test
    fun `leaves other sections alone`() {
        val result = filtered(summary, "Wir machen den Workshop online.")
        assertTrue(result.contains("- Der Workshop findet online statt (statt im Büro)"))
        assertTrue(result.contains("- Offen: Teilnehmerliste klären"))
    }

    @Test
    fun `leaves summary of other languages alone`() {
        // The German summary says "Freitag" for a spoken "Friday".
        val english = "Person 1: I'll send the agenda by Friday."
        assertEquals(summary, filtered(summary, english, german = false))
    }

    @Test
    fun `keeps phrased deadline when its words were said`() {
        val todo = "To-dos\n- Anna: Angebot senden (bis Ende der Woche)"
        assertEquals(todo, filtered(todo, "Anna schickt das Angebot bis Ende der Woche."))
        assertEquals("To-dos\n- Anna: Angebot senden", filtered(todo, "Anna schickt das Angebot."))
    }

    @Test
    fun `compares whole words not parts`() {
        val todo = "To-dos\n- Anna: Angebot senden (bis Ende Oktober)"
        // "ende" hides in "Kalender" and "senden", but nobody said "Ende" or "Oktober".
        assertEquals("To-dos\n- Anna: Angebot senden", filtered(todo, "Bitte den Kalender senden."))
        // A longer spoken form still counts.
        val day = "To-dos\n- Anna: Bericht (bis Freitag)"
        assertEquals(day, filtered(day, "Das mache ich Freitagabend."))
    }

    @Test
    fun `keeps deadlines that are only numbers`() {
        // "bis zum dreiundzwanzigsten" can come back as "23.", so numbers are not checked.
        val todo = "**To-dos:**\n- Person 1: Bericht (bis 23.)"
        assertEquals(todo, filtered(todo, "Den Bericht schreibe ich bis zum dreiundzwanzigsten."))
        val month = "To-dos\n- Person 1: Bericht (bis 15. November)"
        assertEquals("To-dos\n- Person 1: Bericht", filtered(month, "Den Bericht schreibe ich."))
    }

    @Test
    fun `handles other bullets and trailing punctuation`() {
        val todos = "To-dos\n• Person 1: Raum buchen (bis Montag).\n* Person 2: Agenda (bis Montag)\n1. Anna: Einladung (bis Montag);"
        assertEquals(
            "To-dos\n• Person 1: Raum buchen\n* Person 2: Agenda\n1. Anna: Einladung",
            filtered(todos, "Wir buchen den Raum und schicken die Einladung."),
        )
    }

    @Test
    fun `an English summary of an English meeting loses invented deadlines, too`() {
        val summary = "To-dos\n- Anna: Send the offer (by Friday)\n- Ben: Check the budget (by Monday)"
        val said = "Anna: I'll send the offer on Friday. Ben: I'll check the budget by then."
        assertEquals("To-dos\n- Anna: Send the offer (by Friday)\n- Ben: Check the budget", InventedDeadlineFilter.filtered(summary, said, sameLanguage = true))
    }
}
