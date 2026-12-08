package de.dsadm.klartext.core.transcription

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpokenEmailAddressTest {
    @Test
    fun `spoken at before written domain`() {
        assertEquals("Das ist ein test@outlook.com", SpokenEmailAddress.format("Das ist ein Test at outlook.com"))
    }

    @Test
    fun `spoken dots`() {
        assertEquals(
            "Schreib an max.meier@firma.de bitte",
            SpokenEmailAddress.format("Schreib an max punkt meier at firma punkt de bitte"),
        )
        assertEquals("info@blackboat.com", SpokenEmailAddress.format("info ät blackboat dot com"))
    }

    @Test
    fun `written at sign with spaces`() {
        assertEquals("an paul@blackboat.com", SpokenEmailAddress.format("an paul @ blackboat.com"))
    }

    @Test
    fun `keeps sentence end outside the address`() {
        assertEquals("Danke. test@outlook.com.", SpokenEmailAddress.format("Danke. test at outlook.com."))
    }

    @Test
    fun `recognizer space after the dot`() {
        assertEquals("test@outlook.com", SpokenEmailAddress.format("test at outlook. com"))
    }

    @Test
    fun `leaves ordinary at alone`() {
        val sentences = listOf(
            "Wir treffen uns at home und dann geht's los.",
            "Look at this, it is great.",
            "Die Domain heißt outlook punkt com.",
        )
        for (sentence in sentences) {
            assertEquals(sentence, SpokenEmailAddress.format(sentence))
        }
    }

    @Test
    fun `sentence end is no dot`() {
        val sentences = listOf(
            "Look at this. It is great.",
            "Look at me. No way, I said.",
            "Er war at home. De facto blieb er da.",
        )
        for (sentence in sentences) {
            assertEquals(sentence, SpokenEmailAddress.format(sentence))
        }
        // At the very end a capital top-level domain still counts.
        assertEquals("test@outlook.com.", SpokenEmailAddress.format("Test at outlook. Com."))
    }

    @Test
    fun `English at before a website`() {
        // Adapted: Swift used "Find us at blackboat.com" and "More info at blackboat.com".
        // Without the address the context is only "Find " or "More ", which Apple's recognizer
        // reads as English but LanguageGuess (function words only) cannot. One English function
        // word ("Please", "For") keeps the intent: an English sentence with "at" before a website.
        val sentences = listOf(
            "Please find us at blackboat.com",
            "It is available at apple.com.",
            "For more info at blackboat.com",
            "You can reach me at paul at blackboat dot com",
        )
        for (sentence in sentences) {
            assertEquals(sentence, SpokenEmailAddress.format(sentence))
        }
        // A written @ is an address in every language.
        assertEquals("Write to paul@blackboat.com", SpokenEmailAddress.format("Write to paul @ blackboat.com"))
    }

    @Test
    fun `Punkt as noun`() {
        assertEquals(
            "Wichtiger Punkt info@firma.de",
            SpokenEmailAddress.format("Wichtiger Punkt info at firma punkt de"),
        )
        assertEquals(
            "Der letzte Punkt info@firma.de",
            SpokenEmailAddress.format("Der letzte Punkt info at firma punkt de"),
        )
        assertEquals(
            "paul.stegmann@blackboat.com",
            SpokenEmailAddress.format("Paul Punkt Stegmann at Blackboat Punkt com"),
        )
    }

    @Test
    fun `only an address`() {
        assertEquals("test@outlook.com", SpokenEmailAddress.format("Test at outlook.com"))
        assertEquals("paul@blackboat.com", SpokenEmailAddress.format("Paul at blackboat.com"))
    }

    @Test
    fun `two addresses`() {
        assertEquals("a@b.de und c@d.com", SpokenEmailAddress.format("a at b punkt de und c at d punkt com"))
    }

    // Parakeet puts commas where you pause while spelling an address out.
    @Test
    fun `address spoken slowly with commas`() {
        assertEquals("max.muster@beispiel.de.", SpokenEmailAddress.format("Max, Punkt, Muster, at, Beispiel, Punkt, de."))
        assertEquals("Schreib an max.muster@beispiel.de", SpokenEmailAddress.format("Schreib an Max Punkt Muster, ät Beispiel Punkt de"))
        assertEquals("max.muster@beispiel.de", SpokenEmailAddress.format("Max Punkt Muster at Beispiel Punkt DE"))
    }
}
