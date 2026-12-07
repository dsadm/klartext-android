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

    // Replacements

    @Test
    fun `applies replacements`() {
        val processor = processor().copy(
            replacements = listOf(
                TermReplacement(spoken = "en acht en", written = "n8n"),
                TermReplacement(spoken = "Nodemation", written = "n8n"),
            ),
        )
        assertEquals("Das läuft in n8n.", processor.process("Das läuft in en acht en."))
        assertEquals("Das läuft in n8n, oder?", processor.process("Das läuft in En-Acht-En, oder?"))
        assertEquals("n8n ist offen", processor.process("nodemation ist offen"))
    }

    @Test
    fun `replacements match whole words only`() {
        val processor = processor().copy(replacements = listOf(TermReplacement(spoken = "kai", written = "KI")))
        assertEquals("KI fragt die KI.", processor.process("Kai fragt die kai."))
        assertEquals("Kaiser bleibt Kaiser.", processor.process("Kaiser bleibt Kaiser."))
    }

    @Test
    fun `replacements work with correction disabled`() {
        val processor = processor(correct = false)
            .copy(replacements = listOf(TermReplacement(spoken = "en acht en", written = "n8n")))
        assertEquals("in n8n", processor.process("in en acht en"))
    }

    // Filler words

    @Test
    fun `removes German fillers`() {
        assertEquals(
            "Ich schreibe dir wegen, dem Export.",
            processor().process("Äh, ich schreibe dir wegen, ähm, dem Export."),
        )
        assertEquals("Also, um 10 Uhr passt.", processor().process("Also, äh, um 10 Uhr passt."))
        assertEquals("Das stimmt.", processor().process("Das stimmt hmm."))
        assertEquals("Okay.", processor().process("Ähm. Okay."))
    }

    @Test
    fun `keeps real words that look like fillers`() {
        // "um" is a German preposition and must survive.
        assertEquals("Wir treffen uns um 10 Uhr.", processor().process("Wir treffen uns um 10 Uhr."))
        assertEquals("Ähnlich wie ähnlich.", processor().process("Ähnlich wie ähnlich."))
    }

    @Test
    fun `filler removal can be disabled`() {
        assertEquals("Äh, ja.", processor(removeFillers = false).process("Äh, ja."))
    }

    @Test
    fun `collapses stutters`() {
        assertEquals("ich glaube das", processor().process("ich ich ich ich glaube das"))
        assertEquals("das das ist gut", processor().process("das das ist gut"))
    }

    @Test
    fun `only fillers results in empty text`() {
        assertEquals("", processor().process("Ähm, äh."))
    }

    @Test
    fun `removes stretched fillers but keeps words`() {
        assertEquals("Das ist eh egal.", processor().process("Ähhhm, HMMM, das ist eh egal."))
        assertEquals("Mhm, passt.", processor().process("Mhm, passt."))
    }

    @Test
    fun `filler lists depend on language`() {
        var processor = processor()
        processor = processor.copy(language = "en-US")
        assertEquals("We meet at ten, maybe.", processor.process("Um, we meet at ten, uh, maybe."))
        processor = processor.copy(language = "de_DE")
        assertEquals("Um zehn, passt.", processor.process("Ähm, um zehn, äh, passt."))
        // Other languages only lose sounds that are no word anywhere.
        processor = processor.copy(language = "pt")
        assertEquals("Uh, um café.", processor.process("Hmm, uh, um café."))
    }

    @Test
    fun `stutters keep first word and last punctuation`() {
        assertEquals("Gut. Ich glaube schon.", processor().process("Gut. Ich, ich, ich glaube schon."))
        assertEquals("Das war es.", processor().process("Das war es es es."))
    }

    @Test
    fun `stutters keep deliberate repetition`() {
        assertEquals("Nein. Nein. Nein.", processor().process("Nein. Nein. Nein."))
        assertEquals("Es kostet 10 10 10 Euro.", processor().process("Es kostet 10 10 10 Euro."))
        assertEquals("das das ist gut", TranscriptPostProcessor.collapseStutters("das das ist gut"))
    }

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
