package de.dsadm.klartext.core.text

import de.dsadm.klartext.core.text.LanguageGuess.Language
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LanguageGuessTest {
    @Test
    fun `shared words count for German and English`() {
        for (word in listOf("also", "will", "an")) {
            assertEquals(mapOf(Language.GERMAN to 0.5, Language.ENGLISH to 0.5), LanguageGuess.hypotheses(word), word)
        }
    }

    @Test
    fun `short German dictations with shared words stay German`() {
        for (text in listOf(
            "Ich will also an Weihnachten arbeiten.",
            "Also was will Peter?",
            "Also will Peter an den See fahren.",
            "Also will Anna an Ostern kommen?",
            "Schick Anna an Montag also zwanzig Euro.",
            "Peter will an Weihnachten zwanzig Euro.",
        )) {
            assertEquals(Language.GERMAN, LanguageGuess.dominant(text), text)
        }
    }

    @Test
    fun `short English dictations with shared words stay English`() {
        for (text in listOf(
            "I will also send an email.",
            "Will Peter also come?",
            "Will an update help?",
            "Will Peter also work?",
            "Will Anna also meet Peter?",
            "Will an agent call?",
            "Peter will also attend.",
            "Peter will call an Uber.",
            "Peter will order an extra pizza.",
            "Anna will also pay twenty euros.",
            "Maria also wants an update.",
            "Will Anna also join?",
        )) {
            assertEquals(Language.ENGLISH, LanguageGuess.dominant(text), text)
        }
    }

    @Test
    fun `an English verb only breaks ties involving the shared words`() {
        assertNull(LanguageGuess.dominant("Call"))
        assertEquals(Language.GERMAN, LanguageGuess.dominant("Peter will einen Call."))
        assertEquals(Language.GERMAN, LanguageGuess.dominant("Peter ist im Call."))
        assertEquals(Language.GERMAN, LanguageGuess.dominant("Call in Berlin."))
    }

    @Test
    fun `recognises German`() {
        assertEquals(Language.GERMAN, LanguageGuess.dominant("Ich habe morgen leider keine Zeit, aber wir können uns am Freitag treffen."))
    }

    @Test
    fun `recognises English`() {
        assertEquals(Language.ENGLISH, LanguageGuess.dominant("I can't make it tomorrow, but we could meet on Friday if that works for you."))
    }

    @Test
    fun `recognises French`() {
        assertEquals(Language.FRENCH, LanguageGuess.dominant("Je suis désolé, je ne peux pas venir demain mais merci pour l'invitation."))
    }

    @Test
    fun `returns null without function words`() {
        assertNull(LanguageGuess.dominant("Claude 42"))
        assertTrue(LanguageGuess.hypotheses("").isEmpty())
    }

    @Test
    fun `hypotheses sum to one`() {
        assertEquals(1.0, LanguageGuess.hypotheses("the dog and der Hund").values.sum(), 1e-9)
    }
}
