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
import de.dsadm.klartext.core.text.LanguageGuess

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
 * @param sauberTone The tone Sauber writes in.
 * @param lockerEmojis How many emojis Locker adds; null makes Locker a casual tone without emojis.
 */
class ModeRewriter(
    private val client: ChatClient,
    private val swissSpelling: Boolean = false,
    private val lockerEmojis: EmojiTextSettings.EmojiDensity? = EmojiTextSettings.EmojiDensity.MITTEL,
    private val sauberTone: TextImprovementSettings.TextTone = TextImprovementSettings.TextTone.NEUTRAL,
) {

    suspend fun rewrite(transcript: String, mode: Mode, customTerms: List<String>): RewriteResult {
        if (!mode.needsProvider) return RewriteResult.Rewritten(transcript)

        val language = PromptLanguage.of(transcript)
        val instruction = instruction(mode, customTerms, language)
        val framed = RewriteGuard.framed(transcript, language)
        val own = mode is Mode.Custom

        val output = try {
            if (own) client.completeFreely(instruction, framed) else client.complete(instruction, framed)
        } catch (e: ProviderException) {
            return RewriteResult.Failed(e.error)
        }

        val answer = withoutWrappingQuotes(RewriteGuard.unwrapped(output), transcript)
        if (RewriteGuard.problem(answer, transcript, mayTranslate = own) != null || answer == ModePrompts.nothingRecognizedMarker) {
            return RewriteResult.Failed(ProviderError.BadResponse)
        }
        // An own mode may have translated; the German rules are not for that text.
        val german = language == PromptLanguage.GERMAN &&
            !(own && LanguageGuess.clearlyGermanOrEnglish(answer) == LanguageGuess.Language.ENGLISH)
        var text = if (swissSpelling && german) SwissSpelling.apply(answer) else answer
        // Blitztext runs this on meeting summaries; the plan runs it after every rewrite. It only
        // touches bullets under a "To-dos" heading.
        text = InventedDeadlineFilter.filtered(text, transcript, transcriptIsGerman = german)
        return RewriteResult.Rewritten(text.trim())
    }

    /**
     * Lets the provider prepare the instruction for [mode] before the transcript is there (the
     * on-device model reads it ahead; remote providers ignore it). Assumes German, the usual case.
     */
    suspend fun prepare(mode: Mode, customTerms: List<String>) {
        if (mode.needsProvider) client.prepare(instruction(mode, customTerms, PromptLanguage.GERMAN))
    }

    /** Blitztext order: mode instruction, dictation rules, Swiss rules, frame last. */
    private fun instruction(mode: Mode, terms: List<String>, language: PromptLanguage): String {
        var instruction = modeInstruction(mode, terms, language) + "\n\n" + ModePrompts.spokenTranscriptRules(language)
        instruction = SwissSpelling.addingRules(instruction, isSwiss = swissSpelling && language == PromptLanguage.GERMAN)
        return instruction + "\n\n" + RewriteGuard.framingRule(language)
    }

    private fun modeInstruction(mode: Mode, terms: List<String>, language: PromptLanguage): String = when (mode) {
        is Mode.Custom -> mode.instruction + ModePrompts.customTermsInstruction(terms, language) +
            "\n\n" + ModePrompts.dictationIsMaterial(language)
        Mode.BuiltIn.SAUBER -> ModePrompts.textImprovement(
            TextImprovementSettings(customTerms = terms, tone = sauberTone),
            language,
        )
        // Blitztext sends no terms in these two modes; Klartext's dictionary applies to every mode.
        Mode.BuiltIn.GELASSEN -> ModePrompts.dampfAblassen(DampfAblassenSettings(), language) +
            "\n\n" + calmRules(language) +
            ModePrompts.customTermsInstruction(terms, language)
        Mode.BuiltIn.LOCKER -> when (val density = lockerEmojis) {
            null -> ModePrompts.textImprovement(
                TextImprovementSettings(customTerms = terms, tone = TextImprovementSettings.TextTone.CASUAL),
                language,
            ) + "\n\n" + noEmojis(language)
            else -> ModePrompts.emoji(EmojiTextSettings(emojiDensity = density), language) +
                ModePrompts.customTermsInstruction(terms, language)
        }
        Mode.BuiltIn.WOERTLICH -> error("Wörtlich needs no instruction")
    }

    /**
     * Gemma 4B on the phone wrote an invented opening, switched "du" to "Sie" and once answered the
     * message instead of rewriting it (lab, 2026-12-08). Naming du/Sie made it start with a bare "Sie,".
     */
    private fun calmRules(language: PromptLanguage): String = when (language) {
        PromptLanguage.GERMAN -> "Schreibe als die Person, die spricht, an dieselben Empfänger wie im Transkript, und sprich sie genauso an wie dort. Antworte nicht auf die Nachricht. Beginne direkt mit dem Text, ohne Einleitung, ohne vorangestellte Anrede und ohne Anführungszeichen."
        PromptLanguage.ENGLISH -> "Write as the person speaking, to the same recipients as in the transcript, and address them the same way. Do not reply to the message. Start right with the text, without a preamble, without a salutation line and without quotation marks."
    }

    /**
     * Removes one pair of quotation marks around the whole answer, unless the speaker dictated
     * quotes (a quote mark in the transcript, or the word for it).
     */
    private fun withoutWrappingQuotes(answer: String, transcript: String): String {
        val pair = QUOTE_PAIRS.firstOrNull { (open, close) -> answer.length > 2 && answer.startsWith(open) && answer.endsWith(close) }
            ?: return answer
        if (transcript.any { c -> QUOTE_PAIRS.any { it.first == c || it.second == c } } || SPOKEN_QUOTE.containsMatchIn(transcript)) return answer
        val inner = answer.substring(1, answer.length - 1)
        // "a" und "b": the quotes belong to two parts, not around the whole.
        if (inner.contains(pair.first) || inner.contains(pair.second)) return answer
        return inner.trim()
    }

    private companion object {
        val QUOTE_PAIRS = listOf('„' to '“', '"' to '"', '“' to '”', '»' to '«', '«' to '»')
        val SPOKEN_QUOTE = Regex("anführungszeichen|gänsefüßchen|zitat|quote", RegexOption.IGNORE_CASE)
    }

    private fun noEmojis(language: PromptLanguage): String = when (language) {
        PromptLanguage.GERMAN -> "Füge keine Emojis ein."
        PromptLanguage.ENGLISH -> "Do not add emojis."
    }
}
