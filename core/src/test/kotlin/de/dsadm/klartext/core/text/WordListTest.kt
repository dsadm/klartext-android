package de.dsadm.klartext.core.text

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WordListTest {
    private val bundled = WordList.bundled()

    @Test
    fun `the bundled list knows German and English words, inflected forms included`() {
        for (word in listOf("Board", "Cloud", "Häuser", "schönsten", "Straße", "black", "boards")) {
            assertTrue(word in bundled, word)
        }
    }

    @Test
    fun `the bundled list leaves out names and misheard words`() {
        for (word in listOf("Clawd", "Claude", "Reinhold", "Blackboat", "")) assertFalse(word in bundled, word)
    }

    @Test
    fun `case and the way an umlaut is encoded make no difference`() {
        val words = WordList.of(listOf("Häuser"))
        assertTrue("HÄUSER" in words)
        assertTrue("ha\u0308user" in words)
        assertFalse("Hauser" in words)
    }
}
