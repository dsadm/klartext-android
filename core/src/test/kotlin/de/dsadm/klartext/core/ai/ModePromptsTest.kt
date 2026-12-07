package de.dsadm.klartext.core.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// Blitztext has no Swift tests for ModePrompts/PromptLanguage (CustomModeTests.swift only covers
// macOS storage, rules and shortcuts of own modes). These cases are written from the Swift source.
class ModePromptsTest {
    // PromptLanguage

    @Test
    fun `English transcript gets English instructions`() {
        assertEquals(PromptLanguage.ENGLISH, PromptLanguage.of("Can you send me the numbers by tomorrow, please?"))
    }

    @Test
    fun `German transcript gets German instructions`() {
        assertEquals(PromptLanguage.GERMAN, PromptLanguage.of("Kannst du mir bis morgen die Zahlen schicken?"))
    }

    @Test
    fun `undecidable or other languages fall back to German`() {
        assertEquals(PromptLanguage.GERMAN, PromptLanguage.of(""))
        assertEquals(PromptLanguage.GERMAN, PromptLanguage.of("Claude 42"))
        assertEquals(PromptLanguage.GERMAN, PromptLanguage.of("Je suis désolé, je ne peux pas venir demain mais merci."))
    }
}
