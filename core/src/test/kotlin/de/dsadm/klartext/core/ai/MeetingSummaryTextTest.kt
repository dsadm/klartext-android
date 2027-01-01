package de.dsadm.klartext.core.ai

import de.dsadm.klartext.core.ai.MeetingSummaryText.Passage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MeetingSummaryTextTest {
    private fun turns(vararg turns: Pair<String, String>) = turns.map { (name, text) -> Passage(text, "$name: ") }

    @Test
    fun `instructions call speakers what the transcript calls them`() {
        val german = MeetingSummaryText.finalInstruction(PromptLanguage.GERMAN, "Sprecher 1", "Sprecher 2")
        assertTrue("„Sprecher 1“, „Sprecher 2“" in german)
        assertTrue("Entscheidungen" in german)
        val english = MeetingSummaryText.finalInstruction(PromptLanguage.ENGLISH, "Speaker 1", "Speaker 2")
        assertTrue("\"Speaker 1\", \"Speaker 2\"" in english)
        assertTrue("Decisions" in english)
        assertFalse("Person 1" in german + english)
    }

    @Test
    fun `a transcript that fits stays one part`() {
        assertEquals(listOf("Anna: Hallo.\n\nBen: Ja."), MeetingSummaryText.parts(turns("Anna" to "Hallo.", "Ben" to "Ja."), limit = 100))
    }

    @Test
    fun `parts end between turns`() {
        val parts = MeetingSummaryText.parts(turns("A" to "1234567.", "B" to "1234567.", "C" to "1234567."), limit = 24)
        assertEquals(listOf("A: 1234567.\n\nB: 1234567.", "C: 1234567."), parts)
    }

    @Test
    fun `only an overlong turn is cut, at the end of a sentence, and keeps its speaker`() {
        val parts = MeetingSummaryText.parts(turns("A" to "Kurz.", "B" to "Erster Satz. Zweiter Satz. Dritter Satz."), limit = 30)
        assertEquals(listOf("A: Kurz.", "B: Erster Satz. Zweiter Satz.", "B: Dritter Satz."), parts)
    }

    @Test
    fun `a dot inside a number is no sentence end`() {
        val parts = MeetingSummaryText.parts(turns("A" to "Das kostet genau 12.500 Euro im Jahr"), limit = 22)
        assertEquals(listOf("A: Das kostet genau", "A: 12.500 Euro im Jahr"), parts)
    }

    @Test
    fun `no text gets lost and no part is too long`() {
        val long = (1..400).joinToString(" ") { "Wort$it" + if (it % 9 == 0) "." else "" }
        val source = turns("Anna" to long, "Ben" to "x".repeat(700), "Anna" to "😀".repeat(200), "Cem" to "Ende.")
        for (limit in listOf(50, 99, 250, 1_000)) {
            val parts = MeetingSummaryText.parts(source, limit)
            assertTrue(parts.all { it.length <= limit }, "limit $limit")
            fun bare(text: String) = text.filterNot { it.isWhitespace() }
            val kept = parts.joinToString("\n\n").split("\n\n").joinToString("") { bare(it.substringAfter(": ")) }
            assertEquals(source.joinToString("") { bare(it.text) }, kept, "limit $limit")
            assertFalse(parts.any { it.first().isLowSurrogate() || it.last().isHighSurrogate() })
        }
    }

    @Test
    fun `echoed instructions and empty bullets go`() {
        val answer = """
            Zusammenfassung
            Es ging um das Budget.

            To-dos
            - Offen:
            - Anna: Angebot einholen
            Erfinde nichts dazu, vor allem keine Termine.
        """.trimIndent()
        assertEquals("Zusammenfassung\nEs ging um das Budget.\n\nTo-dos\n- Anna: Angebot einholen", MeetingSummaryText.cleaned(answer))
    }
}
