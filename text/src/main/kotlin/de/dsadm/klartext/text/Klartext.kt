package de.dsadm.klartext.text

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ModeRewriter
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.ai.RewriteResult
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.text.TranscriptPostProcessor
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.data.DictationSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Why a mode that needs a provider kept the verbatim text instead (the Rückfall). */
sealed interface Fallback {
    data object NoProvider : Fallback
    data class Provider(val error: ProviderError) : Fallback
}

/** The finished text; [fallback] says why a provider mode kept the cleaned verbatim text. */
data class Polished(val text: String, val fallback: Fallback? = null)

/**
 * From heard text to finished text, the same for the keyboard, shared voice messages and
 * meetings: drop trailing credits, Nachbearbeitung, then in Sauber, Gelassen and Locker the
 * Schreibschritt through the user's Anbieter.
 *
 * Settings and key are read on every call, so a change takes effect on the next text.
 *
 * @param settings The current settings.
 * @param chatClient The client for the user's Anbieter. May block (it decrypts the key).
 * @param recordError Notes an unexpected error in the Schreibschritt, e.g. in the CrashLog.
 */
class Klartext(
    private val settings: suspend () -> DictationSettings,
    private val chatClient: (ProviderConfig) -> ChatClient,
    private val recordError: (Throwable) -> Unit,
) {
    /**
     * Null when nothing is left after the Nachbearbeitung. A Schreibschritt that fails, for
     * whatever reason, never throws: the cleaned text comes back with the reason (Rückfall).
     * An error in the Nachbearbeitung is a bug and is thrown.
     */
    suspend fun of(heard: String, mode: Mode): Polished? {
        val current = settings()
        val cleaned = postProcessor(current).process(HallucinationFilter.removingTrailingCredits(heard)).trim()
        if (cleaned.isEmpty()) return null
        if (!mode.needsProvider) return Polished(cleaned)
        val config = current.provider ?: return Polished(cleaned, Fallback.NoProvider)
        val result = try {
            rewriter(current, config).rewrite(cleaned, mode, current.dictionary.terms)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e)
            RewriteResult.Failed(ProviderError.BadResponse)
        }
        return when (result) {
            is RewriteResult.Rewritten -> result.text.trim().ifEmpty { null }?.let { Polished(it) }
                ?: Polished(cleaned, Fallback.Provider(ProviderError.BadResponse))
            is RewriteResult.Failed -> Polished(cleaned, Fallback.Provider(result.error))
        }
    }

    /**
     * Gets the Schreibschritt for [mode] ready while the user still speaks. Only the on-device
     * model needs it (loading and reading the instruction takes seconds); otherwise nothing happens.
     * Never throws except on cancellation.
     */
    suspend fun prepare(mode: Mode) {
        if (!mode.needsProvider) return
        val current = settings()
        val config = current.provider?.takeIf { it.kind == ProviderKind.ON_DEVICE } ?: return
        try {
            rewriter(current, config).prepare(mode, current.dictionary.terms)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e)
        }
    }

    /** Builds the client on IO: reading the key decrypts it with the Android Keystore. */
    private suspend fun rewriter(settings: DictationSettings, config: ProviderConfig) = ModeRewriter(
        client = withContext(Dispatchers.IO) { chatClient(config) },
        swissSpelling = settings.germanVariant.isSwiss(),
        lockerEmojis = settings.lockerEmojis,
    )

    private fun postProcessor(settings: DictationSettings) = TranscriptPostProcessor(
        customTerms = settings.dictionary.terms,
        replacements = settings.dictionary.replacements,
        removeFillerWords = settings.removeFillerWords,
        language = TranscriptPostProcessor.automaticLanguage,
        swissSpelling = settings.germanVariant.isSwiss(),
    )
}
