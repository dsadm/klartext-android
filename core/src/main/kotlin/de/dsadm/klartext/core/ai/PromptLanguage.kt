package de.dsadm.klartext.core.ai

import de.dsadm.klartext.core.text.LanguageGuess

/**
 * The language the instructions are written in. It follows the transcript: the on-device
 * model drifts towards the language of its instructions, so German instructions turned
 * English dictations German, and English instructions turned half of the German
 * dictations English. German is the fallback when the recognizer cannot decide (short or
 * mixed dictations), because most dictations are German.
 */
enum class PromptLanguage {
    GERMAN,
    ENGLISH;

    companion object {
        // Swift used NLLanguageRecognizer.dominantLanguage; LanguageGuess stands in for it.
        fun of(text: String): PromptLanguage {
            val language = LanguageGuess.dominant(text) ?: return GERMAN
            return if (language == LanguageGuess.Language.ENGLISH) ENGLISH else GERMAN
        }
    }
}
