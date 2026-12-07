package de.dsadm.klartext.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TranscriptPostProcessorTest {
    private val terms = listOf("Blackboat", "HubSpot", "Claude", "Copper", "iPhone", "n8n", "Jamf", "Magnussen")
    private val dictionary = setOf("cloud", "blackbox", "jam")
    private val threshold = TranscriptPostProcessor().correctionThreshold

    private fun processor(correct: Boolean = true, removeFillers: Boolean = true) = TranscriptPostProcessor(
        customTerms = terms,
        correctCustomTerms = correct,
        removeFillerWords = removeFillers,
        language = "de",
        isDictionaryWord = { dictionary.contains(it.lowercase()) },
    )

    // Building blocks

    @Test
    fun `cologne phonetics reference examples`() {
        assertEquals("65752682", TranscriptPostProcessor.colognePhonetics("Müller-Lüdenscheidt"))
        assertEquals("3412", TranscriptPostProcessor.colognePhonetics("Wikipedia"))
        assertEquals("17863", TranscriptPostProcessor.colognePhonetics("Breschnew"))
    }

    @Test
    fun `cologne phonetics groups similar sounds`() {
        val code = TranscriptPostProcessor::colognePhonetics
        assertEquals(code("Copper"), code("Kopper"))
        assertEquals(code("Mayr"), code("Meier"))
        assertEquals(code("Filip"), code("Philipp"))
        assertEquals(code("Mueller"), code("Müller"))
        // C is hard at the start before a, soft before e and after s; x is "ks".
        assertEquals("475", code("Carl"))
        assertEquals("85", code("Celle"))
        assertEquals("862", code("Schmidt"))
        assertEquals("4837", code("Xaver"))
    }

    @Test
    fun `edit distance counts neighbour swaps once`() {
        assertEquals(3, TranscriptPostProcessor.editDistance("kitten", "sitting"))
        assertEquals(1, TranscriptPostProcessor.editDistance("ab", "ba"))
        assertEquals(2, TranscriptPostProcessor.editDistance("Clawd", "Claude"))
        assertEquals(3, TranscriptPostProcessor.editDistance("", "abc"))
        assertEquals(0, TranscriptPostProcessor.editDistance("Müller", "Müller"))
        assertEquals(1, TranscriptPostProcessor.editDistance("Müller", "Muller"))
    }

    @Test
    fun `spelling and sound similarity`() {
        assertEquals(1.0, TranscriptPostProcessor.spellingSimilarity("Müller", "MUELLER"))
        assertEquals(5.0 / 6, TranscriptPostProcessor.spellingSimilarity("Kopper", "Copper"), 1e-9)
        assertEquals(1.0, TranscriptPostProcessor.soundSimilarity("Kopper", "Copper"))
        // "aw" before a consonant is a vowel, as in English.
        assertEquals(1.0, TranscriptPostProcessor.soundSimilarity("Clawd", "Claude"))
        assertEquals(2.0 / 3, TranscriptPostProcessor.soundSimilarity("glaube", "Claude"), 1e-9)
    }

    @Test
    fun `term similarity scale`() {
        val similarity = TranscriptPostProcessor::termSimilarity
        assertEquals(1.0, similarity("Hub Spot", "HubSpot"))
        assertEquals(1.0, similarity("MUELLER", "Müller"))
        assertEquals(1.0, similarity("n acht n", "n8n"))
        assertEquals(1.0, similarity("N eight N", "n8n"))
        assertEquals(0.0, similarity("Jams", "Jamf"), "too short to guess")
        assertEquals(0.0, similarity("Projekt7", "Projekt8"), "digits are never fuzzy")
        assertEquals(0.0, similarity("Magnus", "Magnussen"), "only the start of the term")
        assertEquals(0.0, similarity("Magnussens", "Magnussen"), "the term plus an ending")
        assertEquals(0.0, similarity("Hopper", "Copper"), "another first sound")
        assertEquals(0.0, similarity("in Hubspott", "HubSpot"), "another first letter")
        assertTrue(similarity("Claud", "Claude") > threshold, "one missing letter is fine")
    }

    @Test
    fun `threshold leaves margin on both sides`() {
        val misheard = listOf(
            "Clawd" to "Claude", "Kopper" to "Copper", "Magnusen" to "Magnussen", "Müler" to "Müller",
            "Hab Spot" to "HubSpot",
        )
        for ((heard, term) in misheard) {
            assertTrue(TranscriptPostProcessor.termSimilarity(heard, term) >= threshold + 0.05, "$heard -> $term")
        }
        val otherWords = listOf(
            "glaube" to "Claude", "Klause" to "Claude", "Klo da" to "Claude", "Kopie" to "Copper",
            "Koffer" to "Copper",
        )
        for ((heard, term) in otherWords) {
            assertTrue(TranscriptPostProcessor.termSimilarity(heard, term) <= threshold - 0.05, "$heard -> $term")
        }
    }
}
