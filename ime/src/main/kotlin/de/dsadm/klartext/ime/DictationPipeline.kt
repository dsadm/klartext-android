package de.dsadm.klartext.ime

import de.dsadm.klartext.ai.ModeRewriter
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.RewriteResult
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.text.InsertionFitter
import de.dsadm.klartext.core.text.TranscriptPostProcessor
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.CancellationException

/** Why a mode that needs a provider inserted the verbatim text instead. */
sealed interface Fallback {
    data object NoProvider : Fallback
    data class Provider(val error: ProviderError) : Fallback
}

/**
 * From recorded audio and the text around the cursor to the text that gets inserted.
 *
 * Order as in Blitztext: drop accidental recordings before recognition, drop invented
 * text (credits) after it, clean up locally, rewrite in the chosen mode (only Sauber,
 * Gelassen, Locker), then fit the text to the cursor. If the rewrite fails, the cleaned
 * verbatim text is inserted and the reason is reported.
 */
class DictationPipeline(
    private val recognizer: SpeechRecognizer,
    private val settings: DictationSettings = DictationSettings(),
    private val rewriter: ModeRewriter? = null,
) {
    private val postProcessor: TranscriptPostProcessor = settings.postProcessor()

    sealed interface Result {
        data class Insert(val text: String, val fallback: Fallback? = null) : Result
        data object NothingHeard : Result
        data object RecognitionFailed : Result
    }

    suspend fun run(samples: FloatArray, before: String, after: String, mode: Mode = Mode.WOERTLICH): Result {
        if (HallucinationFilter.isAccidentalRecording(samples, SpeechRecognizer.SAMPLE_RATE)) return Result.NothingHeard
        val raw = try {
            recognizer.transcribe(samples)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Result.RecognitionFailed
        }
        val voiced = HallucinationFilter.longestVoicedRun(samples, SpeechRecognizer.SAMPLE_RATE)
        val heard = HallucinationFilter.whisperText(raw, voiced)?.trim().orEmpty()
        if (heard.isEmpty()) return Result.NothingHeard
        val cleaned = postProcessor.process(heard).trim()
        if (cleaned.isEmpty()) return Result.NothingHeard

        val (text, fallback) = rewrite(cleaned, mode)
        return Result.Insert(InsertionFitter.fit(text, before = before, after = after), fallback)
    }

    private suspend fun rewrite(text: String, mode: Mode): Pair<String, Fallback?> {
        if (!mode.needsProvider) return text to null
        val rewriter = rewriter ?: return text to Fallback.NoProvider
        return when (val result = rewriter.rewrite(text, mode, settings.dictionary.terms)) {
            is RewriteResult.Rewritten -> result.text.trim().ifEmpty { return text to Fallback.Provider(ProviderError.BadResponse) } to null
            is RewriteResult.Failed -> text to Fallback.Provider(result.error)
        }
    }
}
