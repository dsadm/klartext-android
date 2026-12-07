package de.dsadm.klartext.core.setup

import de.dsadm.klartext.core.setup.SetupStep.ENABLE_KEYBOARD
import de.dsadm.klartext.core.setup.SetupStep.MICROPHONE
import de.dsadm.klartext.core.setup.SetupStep.MODEL
import de.dsadm.klartext.core.setup.SetupStep.PROVIDER
import de.dsadm.klartext.core.setup.SetupStep.SELECT_KEYBOARD
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SetupTest {
    private val fresh = SetupFacts(
        keyboardEnabled = false,
        keyboardSelected = false,
        microphoneAllowed = false,
        modelReady = false,
        providerConfigured = false,
    )

    @Test
    fun `a fresh install has every step open, in order`() {
        assertEquals(listOf(ENABLE_KEYBOARD, SELECT_KEYBOARD, MICROPHONE, MODEL, PROVIDER), Setup.openSteps(fresh))
        assertFalse(Setup.isReady(fresh))
    }

    @Test
    fun `finished steps disappear`() {
        val facts = fresh.copy(keyboardEnabled = true, microphoneAllowed = true)
        assertEquals(listOf(SELECT_KEYBOARD, MODEL, PROVIDER), Setup.openSteps(facts))
    }

    @Test
    fun `the provider is optional for being ready to dictate`() {
        val facts = fresh.copy(keyboardEnabled = true, keyboardSelected = true, microphoneAllowed = true, modelReady = true)
        assertTrue(Setup.isReady(facts))
        assertEquals(listOf(PROVIDER), Setup.openSteps(facts))
    }

    @Test
    fun `a selected keyboard that was disabled again needs enabling first`() {
        val facts = fresh.copy(keyboardEnabled = false, keyboardSelected = true)
        assertEquals(ENABLE_KEYBOARD, Setup.openSteps(facts).first())
        assertTrue(SELECT_KEYBOARD in Setup.openSteps(facts))
    }
}
