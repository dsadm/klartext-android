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
