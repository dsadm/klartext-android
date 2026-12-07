package de.dsadm.klartext.core.setup

/** Steps of the setup assistant, in the order they have to be done. */
enum class SetupStep(val required: Boolean) {
    ENABLE_KEYBOARD(required = true),
    SELECT_KEYBOARD(required = true),
    MICROPHONE(required = true),
    MODEL(required = true),
    PROVIDER(required = false),
}

/** What the system and the app currently report. Read fresh every time, never cached. */
data class SetupFacts(
    val keyboardEnabled: Boolean,
    val keyboardSelected: Boolean,
    val microphoneAllowed: Boolean,
    val modelReady: Boolean,
    val providerConfigured: Boolean,
)

object Setup {
    fun openSteps(facts: SetupFacts): List<SetupStep> = SetupStep.entries.filterNot { done(it, facts) }

    /** Dictation works (Wörtlich); the provider only adds the other modes. */
    fun isReady(facts: SetupFacts): Boolean = openSteps(facts).none { it.required }

    private fun done(step: SetupStep, facts: SetupFacts): Boolean = when (step) {
        SetupStep.ENABLE_KEYBOARD -> facts.keyboardEnabled
        // Selecting only counts while the keyboard is enabled.
        SetupStep.SELECT_KEYBOARD -> facts.keyboardEnabled && facts.keyboardSelected
        SetupStep.MICROPHONE -> facts.microphoneAllowed
        SetupStep.MODEL -> facts.modelReady
        SetupStep.PROVIDER -> facts.providerConfigured
    }
}
