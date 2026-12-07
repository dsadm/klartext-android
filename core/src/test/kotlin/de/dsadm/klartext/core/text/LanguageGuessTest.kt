package de.dsadm.klartext.core.text

import de.dsadm.klartext.core.text.LanguageGuess.Language
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LanguageGuessTest {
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
