package de.dsadm.klartext.text

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ModeRewriter
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.ai.RewriteResult
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.text.TranscriptPostProcessor
import de.dsadm.klartext.core.text.WordList
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.data.DictationSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * @param chatClient The client for the user's Anbieter. Moves off the caller's thread itself (it decrypts the key).
 * @param recordError Notes an unexpected error in the Schreibschritt or while loading the word list, e.g. in the CrashLog.
 * @param loadWords Reads the real words the Wörterbuch must not change. Called at most once, on [io].
 * @param io Where [loadWords] runs; tests with virtual time replace it.
 * @param cpu Where the Nachbearbeitung runs, as callers are on the main thread; tests with virtual time replace it.
 */
class Klartext(
    private val settings: suspend () -> DictationSettings,
    private val chatClient: suspend (ProviderConfig) -> ChatClient,
    private val recordError: (Throwable) -> Unit,
    private val loadWords: () -> WordList = WordList::bundled,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val cpu: CoroutineDispatcher = Dispatchers.Default,
) {
    private val wordsMutex = Mutex()
    private var words: WordList? = null

    /**
     * Null when nothing is left after the Nachbearbeitung. A Schreibschritt that fails, for
     * whatever reason, never throws: the cleaned text comes back with the reason (Rückfall).
     * An error in the Nachbearbeitung is a bug and is thrown. With [keepCredits] a text like
     * "Bitte abonnieren!" stays: the user has confirmed there is something to write.
     */
    suspend fun of(heard: String, mode: Mode, keepCredits: Boolean = false): Polished? {
        val current = settings()
        val words = realWords(current)
        val cleaned = withContext(cpu) {
            val spoken = if (keepCredits) heard else HallucinationFilter.removingTrailingCredits(heard)
            postProcessor(current, words).process(spoken).trim()
        }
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
     * Gets everything for [mode] ready while the user still speaks: the word list when the
     * Wörterbuch has terms, and the on-device model for the Schreibschritt (loading and reading
     * the instruction takes seconds). Never throws except on cancellation.
     */
    suspend fun prepare(mode: Mode) {
        val current = settings()
        realWords(current)
        if (!mode.needsProvider) return
        val config = current.provider?.takeIf { it.kind == ProviderKind.ON_DEVICE } ?: return
        try {
            rewriter(current, config).prepare(mode, current.dictionary.terms)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e)
        }
    }

    /** Builds the rewriter for the user's Anbieter; [chatClient] reads and decrypts the key off the caller's thread. */
    private suspend fun rewriter(settings: DictationSettings, config: ProviderConfig) = ModeRewriter(
        client = chatClient(config),
        swissSpelling = settings.germanVariant.isSwiss(),
        lockerEmojis = settings.lockerEmojis,
        sauberTone = settings.sauberTone,
    )

    /**
     * The real words the Wörterbuch leaves alone. Loaded once, and only when there are terms to
     * correct. A list that cannot be read is noted once; from then on no word counts as real.
     */
    private suspend fun realWords(settings: DictationSettings): WordList {
        if (settings.dictionary.terms.isEmpty()) return noWords
        return wordsMutex.withLock {
            words ?: withContext(io) {
                try {
                    loadWords()
                } catch (e: Exception) {
                    recordError(e)
                    noWords
                }.also { words = it }
            }
        }
    }

    private fun postProcessor(settings: DictationSettings, realWords: WordList) = TranscriptPostProcessor(
        customTerms = settings.dictionary.terms,
        replacements = settings.dictionary.replacements,
        removeFillerWords = settings.removeFillerWords,
        language = TranscriptPostProcessor.automaticLanguage,
        isDictionaryWord = { it in realWords },
        swissSpelling = settings.germanVariant.isSwiss(),
    )

    private companion object {
        val noWords = WordList.of(emptyList())
    }
}
