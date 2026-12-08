package de.dsadm.klartext.stt.file

import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Finds the parts of a recording that contain speech. */
fun interface SpeechDetector {
    /**
     * Returns the speech in [samples] (16 kHz mono) as sample ranges, reporting progress from 0 to 1.
     * Must stop with a CancellationException when its coroutine is cancelled.
     */
    suspend fun detect(samples: FloatArray, onProgress: (Float) -> Unit): List<SampleRange>
}

/** The steps of turning an audio file into text, in order. */
enum class TranscriptionStage { DECODING, DETECTING_SPEECH, TRANSCRIBING }

/**
 * Progress of a whole file transcription.
 * [fraction] runs from 0 to 1 over all stages, weighted roughly by how long each one takes.
 */
data class TranscriptionProgress(val stage: TranscriptionStage, val fraction: Float) {
    companion object {
        /** Maps progress within [stage] (0..1) to overall progress. */
        fun of(stage: TranscriptionStage, stageFraction: Float): TranscriptionProgress {
            val (from, to) = when (stage) {
                TranscriptionStage.DECODING -> 0f to 0.1f
                TranscriptionStage.DETECTING_SPEECH -> 0.1f to 0.2f
                TranscriptionStage.TRANSCRIBING -> 0.2f to 1f
            }
            return TranscriptionProgress(stage, from + (to - from) * stageFraction.coerceIn(0f, 1f))
        }
    }
}

/**
 * Transcribes recordings of any length (minutes) with a recognizer made for short utterances:
 * finds the speech, cuts it at pauses into chunks of at most [MAX_CHUNK_SECONDS], transcribes the
 * chunks one after another and joins the texts. Returns the raw transcript (no post-processing).
 *
 * Cancellation is checked between chunks, so cancelling the calling coroutine stops the work.
 */
class LongAudioTranscriber(
    private val recognizer: SpeechRecognizer,
    private val detector: SpeechDetector,
    private val planner: SegmentPlanner = defaultPlanner(),
) {
    /** [samples] must be 16 kHz mono. */
    suspend fun transcribe(samples: FloatArray, onProgress: (TranscriptionProgress) -> Unit = {}): String {
        onProgress(TranscriptionProgress.of(TranscriptionStage.DETECTING_SPEECH, 0f))
        val speech = detector.detect(samples) {
            onProgress(TranscriptionProgress.of(TranscriptionStage.DETECTING_SPEECH, it))
        }
        val chunks = planner.plan(speech, samples.size)
        val total = chunks.sumOf { it.length.toLong() }.coerceAtLeast(1)
        var done = 0L
        onProgress(TranscriptionProgress.of(TranscriptionStage.TRANSCRIBING, 0f))
        val texts = chunks.map { chunk ->
            currentCoroutineContext().ensureActive()
            val text = recognizer.transcribe(samples.copyOfRange(chunk.start, chunk.end))
            done += chunk.length
            onProgress(TranscriptionProgress.of(TranscriptionStage.TRANSCRIBING, done.toFloat() / total))
            text
        }
        currentCoroutineContext().ensureActive()
        onProgress(TranscriptionProgress.of(TranscriptionStage.TRANSCRIBING, 1f))
        return TranscriptJoiner.join(texts)
    }

    companion object {
        const val MAX_CHUNK_SECONDS = 25
        private const val PADDING_MILLIS = 250
        private const val MERGE_GAP_MILLIS = 1_000

        fun defaultPlanner(): SegmentPlanner {
            val rate = SpeechRecognizer.SAMPLE_RATE
            return SegmentPlanner(
                maxSamples = MAX_CHUNK_SECONDS * rate,
                paddingSamples = PADDING_MILLIS * rate / 1_000,
                mergeGapSamples = MERGE_GAP_MILLIS * rate / 1_000,
            )
        }
    }
}
