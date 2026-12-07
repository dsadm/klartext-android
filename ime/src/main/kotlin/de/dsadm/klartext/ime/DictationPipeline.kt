package de.dsadm.klartext.ime

import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.CancellationException

/** From recorded audio and the text around the cursor to the text that gets inserted. */
class DictationPipeline(private val recognizer: SpeechRecognizer) {
    sealed interface Result {
        data class Insert(val text: String) : Result
        data object NothingHeard : Result
        data object RecognitionFailed : Result
    }

    suspend fun run(samples: FloatArray, before: String, after: String): Result {
        val heard = try {
            recognizer.transcribe(samples).trim()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Result.RecognitionFailed
        }
        if (heard.isEmpty()) return Result.NothingHeard
        return Result.Insert(heard)
    }
}
