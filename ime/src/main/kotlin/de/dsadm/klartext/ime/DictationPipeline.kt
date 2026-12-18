package de.dsadm.klartext.ime

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.text.InsertionFitter
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.text.Fallback
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.CancellationException

/**
 * From recorded audio and the text around the cursor to the text that gets inserted.
 *
 * Order as in Blitztext: drop accidental recordings before recognition, drop invented
 * text after it, make [Klartext] of it, then fit the text to the cursor.
 */
class DictationPipeline(
    private val recognizer: SpeechRecognizer,
    private val klartext: Klartext,
) {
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
        val polished = klartext.of(heard, mode) ?: return Result.NothingHeard
        return Result.Insert(InsertionFitter.fit(polished.text, before = before, after = after), polished.fallback)
    }
}
