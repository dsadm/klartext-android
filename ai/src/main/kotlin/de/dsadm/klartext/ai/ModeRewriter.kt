package de.dsadm.klartext.ai

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ai.DampfAblassenSettings
import de.dsadm.klartext.core.ai.EmojiTextSettings
import de.dsadm.klartext.core.ai.InventedDeadlineFilter
import de.dsadm.klartext.core.ai.ModePrompts
import de.dsadm.klartext.core.ai.PromptLanguage
import de.dsadm.klartext.core.ai.RewriteGuard
import de.dsadm.klartext.core.ai.TextImprovementSettings
import de.dsadm.klartext.core.support.SwissSpelling

sealed interface RewriteResult {
    data class Rewritten(val text: String) : RewriteResult
    /** The caller inserts the word-for-word text and says why in one sentence. */
    data class Failed(val error: ProviderError) : RewriteResult
}

/**
 * Rewrites a dictated transcript in a mode through the user's provider, built and checked
 * like Blitztext's `TextRewriter.rewrite(…, purpose: .editTranscript)`. Only the transcript
 * goes to the provider, never text around the cursor.
 *
 * @param swissSpelling The "Schreibweise" setting resolved to Swiss; applies to German dictations only.
 * @param lockerEmojis How many emojis Locker adds; null makes Locker a casual tone without emojis.
 */
class ModeRewriter(
    private val client: ChatClient,
    private val swissSpelling: Boolean = false,
    private val lockerEmojis: EmojiTextSettings.EmojiDensity? = EmojiTextSettings.EmojiDensity.MITTEL,
) {

    suspend fun rewrite(transcript: String, mode: Mode, customTerms: List<String>): RewriteResult {
        if (!mode.needsProvider) return RewriteResult.Rewritten(transcript)

        val language = PromptLanguage.of(transcript)
        val swiss = swissSpelling && language == PromptLanguage.GERMAN
        // Blitztext order: mode instruction, dictation rules, Swiss rules, frame last.
        var instruction = modeInstruction(mode, customTerms, language) +
            "\n\n" + ModePrompts.spokenTranscriptRules(language)
        instruction = SwissSpelling.addingRules(instruction, isSwiss = swiss)
        instruction += "\n\n" + RewriteGuard.framingRule(language)

        val output = try {
            client.complete(system = instruction, user = RewriteGuard.framed(transcript, language))
        } catch (e: ProviderException) {
            return RewriteResult.Failed(e.error)
        }

        val answer = RewriteGuard.unwrapped(output)
        if (RewriteGuard.problem(answer, transcript) != null || answer == ModePrompts.nothingRecognizedMarker) {
            return RewriteResult.Failed(ProviderError.BadResponse)
        }
        var text = if (swiss) SwissSpelling.apply(answer) else answer
        // Blitztext runs this on meeting summaries; the plan runs it after every rewrite. It only
        // touches bullets under a "To-dos" heading.
        text = InventedDeadlineFilter.filtered(text, transcript, transcriptIsGerman = language == PromptLanguage.GERMAN)
        return RewriteResult.Rewritten(text.trim())
    }

    private fun modeInstruction(mode: Mode, terms: List<String>, language: PromptLanguage): String = when (mode) {
        Mode.SAUBER -> ModePrompts.textImprovement(
            TextImprovementSettings(customTerms = terms, tone = TextImprovementSettings.TextTone.NEUTRAL),
            language,
        )
        // Blitztext sends no terms in these two modes; Klartext's dictionary applies to every mode.
        Mode.GELASSEN -> ModePrompts.dampfAblassen(DampfAblassenSettings(), language) +
            ModePrompts.customTermsInstruction(terms, language)
        Mode.LOCKER -> when (val density = lockerEmojis) {
            null -> ModePrompts.textImprovement(
                TextImprovementSettings(customTerms = terms, tone = TextImprovementSettings.TextTone.CASUAL),
                language,
            ) + "\n\n" + noEmojis(language)
            else -> ModePrompts.emoji(EmojiTextSettings(emojiDensity = density), language) +
                ModePrompts.customTermsInstruction(terms, language)
        }
        Mode.WOERTLICH -> error("Wörtlich needs no instruction")
    }

    private fun noEmojis(language: PromptLanguage): String = when (language) {
        PromptLanguage.GERMAN -> "Füge keine Emojis ein."
        PromptLanguage.ENGLISH -> "Do not add emojis."
    }
}
