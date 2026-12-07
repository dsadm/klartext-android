package de.dsadm.klartext.ime

import de.dsadm.klartext.core.text.InsertionFitter
import de.dsadm.klartext.core.text.TranscriptPostProcessor
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.CancellationException

/**
 * From recorded audio and the text around the cursor to the text that gets inserted.
 *
 * Order as in Blitztext: drop accidental recordings before recognition, drop invented
 * text (credits) after it, then clean up, then fit the text to the cursor.
 */
class DictationPipeline(
    private val recognizer: SpeechRecognizer,
    settings: DictationSettings = DictationSettings(),
) {
    private val postProcessor: TranscriptPostProcessor = settings.postProcessor()

    sealed interface Result {
        data class Insert(val text: String) : Result
        data object NothingHeard : Result
        data object RecognitionFailed : Result
    }

    suspend fun run(samples: FloatArray, before: String, after: String): Result {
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
        return Result.Insert(InsertionFitter.fit(cleaned, before = before, after = after))
    }
}
