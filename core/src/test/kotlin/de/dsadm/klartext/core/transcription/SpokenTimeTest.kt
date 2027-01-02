package de.dsadm.klartext.core.transcription

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpokenTimeTest {
    private fun format(text: String, language: String = "de"): String = SpokenTime.format(text, language = language)

    @Test
    fun `the feedback example`() {
        assertEquals("Der Slot ist von 16:45 bis 17:05 Uhr.", format("Der Slot ist von 16 Uhr 45 bis 17 Uhr 5."))
    }

    @Test
    fun `single times`() {
        assertEquals("Wir treffen uns um 9:30 Uhr im Büro.", format("Wir treffen uns um 9 Uhr 30 im Büro."))
        assertEquals("Abfahrt 23:00 Uhr", format("Abfahrt 23 Uhr 0"))
        assertEquals("um 10:30 Uhr treffen wir uns", format("um 10 Uhr 30 treffen wir uns"))
    }

    @Test
    fun `full hours and counts stay`() {
        assertEquals("Wir treffen uns um 10 Uhr.", format("Wir treffen uns um 10 Uhr."))
        assertEquals("um 10 Uhr 3 Personen", format("um 10 Uhr 3 Personen"))
        assertEquals("um 10 Uhr 5 Minuten später", format("um 10 Uhr 5 Minuten später"))
    }

    @Test
    fun `a range that counts something is no time`() {
        for (text in listOf(
            "ab 19 Uhr 20 bis 30 Leute", "Ab 18 Uhr 5 oder 6 Personen.",
            "ab neunzehn Uhr zwanzig bis dreißig Leute", "ab achtzehn Uhr fünf oder sechs Personen",
        )) assertEquals(text, format(text))
        assertEquals("von 9:30 Uhr bis 11", format("von 9 Uhr 30 bis 11"))
        assertEquals("um 9:30 Uhr oder spätestens Mittag", format("um 9 Uhr 30 oder spätestens Mittag"))
        assertEquals("um 9:30 oder 10:30 Uhr".replace("9:30", "9:30 Uhr"), format("um 9 Uhr 30 oder 10 Uhr 30"))
    }

    @Test
    fun `a small number before an adjective and its noun is a count`() {
        for (text in listOf("Um neun Uhr zwei neue Kollegen begrüßen.", "Um 9 Uhr 2 neue Kollegen begrüßen.")) assertEquals(text, format(text))
        assertEquals("um 9:05 Uhr eine Besprechung", format("um 9 Uhr 5 eine Besprechung"))
        assertEquals("um 9:05 Uhr neue Kollegen", format("um 9 Uhr 05 neue Kollegen"))
        assertEquals("um 9:30 Uhr neue Kollegen", format("um neun Uhr dreißig neue Kollegen"))
        assertEquals("um 9:10 Uhr beim Arzt", format("um 9 Uhr 10 beim Arzt"))
    }

    @Test
    fun `invalid values stay`() {
        assertEquals("um 25 Uhr 10", format("um 25 Uhr 10"))
        assertEquals("um 10 Uhr 75", format("um 10 Uhr 75"))
        assertEquals("Seite 1.10 Uhr 5", format("Seite 1.10 Uhr 5"))
    }

    @Test
    fun `range with full hour keeps both Uhr`() {
        assertEquals("von 16 Uhr bis 17:30 Uhr", format("von 16 Uhr bis 17 Uhr 30"))
    }

    @Test
    fun `only German`() {
        assertEquals("at 16 Uhr 45", format("at 16 Uhr 45", "en"))
    }

    // Parakeet writes the numbers as words, Whisper (Blitztext) as digits.
    @Test
    fun `times spoken as words`() {
        assertEquals("9:30 Uhr.", format("Neun Uhr dreißig."))
        assertEquals("Wir treffen uns um 14:45 Uhr im Büro.", format("Wir treffen uns um vierzehn Uhr fünfundvierzig im Büro."))
        assertEquals("von 16:45 bis 17:05 Uhr", format("von sechzehn Uhr fünfundvierzig bis siebzehn Uhr fünf"))
        assertEquals("um 0:15 Uhr", format("um null Uhr fünfzehn"))
        assertEquals("um 1:10 Uhr", format("um ein Uhr zehn"))
        assertEquals("um 12:30 Uhr", format("um zwölf Uhr dreissig"))
    }

    @Test
    fun `word times keep what is not a time`() {
        assertEquals("um zehn Uhr", format("um zehn Uhr"))
        assertEquals("um zehn Uhr drei Personen", format("um zehn Uhr drei Personen"))
        assertEquals("um zehn Uhr fünf Minuten später", format("um zehn Uhr fünf Minuten später"))
        assertEquals("um fünfundzwanzig Uhr zehn", format("um fünfundzwanzig Uhr zehn"))
        assertEquals("um zehn Uhr siebzig", format("um zehn Uhr siebzig"))
        assertEquals("Die Uhr tickt", format("Die Uhr tickt"))
    }
}
