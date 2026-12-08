package de.dsadm.klartext.ime

import de.dsadm.klartext.ai.ModeRewriter
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.RewriteResult
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.text.TranscriptPostProcessor
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.data.DictationSettings

/** Why a mode that needs a provider kept the verbatim text instead. */
sealed interface Fallback {
    data object NoProvider : Fallback
    data class Provider(val error: ProviderError) : Fallback
}

/** The finished text; [fallback] says why a provider mode kept the cleaned verbatim text. */
data class Polished(val text: String, val fallback: Fallback? = null)

/**
 * From recognised text to finished text, shared by the keyboard and shared voice messages:
 * drop trailing credits, clean up locally, then rewrite in the chosen mode (only Sauber,
 * Gelassen, Locker). If the rewrite fails, the cleaned text is kept and the reason is reported.
 */
class TranscriptPolisher(
    private val settings: DictationSettings = DictationSettings(),
    private val rewriter: ModeRewriter? = null,
) {
    private val postProcessor: TranscriptPostProcessor = settings.postProcessor()

    /** Null when nothing is left after cleaning up. */
    suspend fun polish(heard: String, mode: Mode): Polished? {
        val cleaned = postProcessor.process(HallucinationFilter.removingTrailingCredits(heard)).trim()
        if (cleaned.isEmpty()) return null
        if (!mode.needsProvider) return Polished(cleaned)
        val rewriter = rewriter ?: return Polished(cleaned, Fallback.NoProvider)
        return when (val result = rewriter.rewrite(cleaned, mode, settings.dictionary.terms)) {
            is RewriteResult.Rewritten -> result.text.trim().ifEmpty { null }?.let { Polished(it) }
                ?: Polished(cleaned, Fallback.Provider(ProviderError.BadResponse))
            is RewriteResult.Failed -> Polished(cleaned, Fallback.Provider(result.error))
        }
    }
}
