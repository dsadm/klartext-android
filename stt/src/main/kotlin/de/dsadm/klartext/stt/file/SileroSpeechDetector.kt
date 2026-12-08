package de.dsadm.klartext.stt.file

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Silero VAD through sherpa-onnx. Speech longer than [MAX_SPEECH_SECONDS] is split by the VAD
 * itself at the quietest moment it can find; [SegmentPlanner] still enforces the hard limit.
 */
class SileroSpeechDetector(private val modelFile: File) : SpeechDetector {
    override suspend fun detect(samples: FloatArray, onProgress: (Float) -> Unit): List<SampleRange> =
        withContext(Dispatchers.Default) {
            val vad = Vad(config = config())
            val speech = mutableListOf<SampleRange>()
            fun drain() {
                while (!vad.empty()) {
                    val segment = vad.front()
                    val start = segment.start.toInt()
                    speech += SampleRange(start, start + segment.samples.size)
                    vad.pop()
                }
            }
            try {
                var pos = 0
                var windows = 0
                while (pos < samples.size) {
                    val end = minOf(samples.size, pos + WINDOW)
                    vad.acceptWaveform(samples.copyOfRange(pos, end))
                    drain()
                    pos = end
                    if (++windows % PROGRESS_EVERY == 0) {
                        ensureActive()
                        onProgress(pos.toFloat() / samples.size)
                    }
                }
                vad.flush()
                drain()
                onProgress(1f)
                speech
            } finally {
                vad.release()
            }
        }

    private fun config() = VadModelConfig(
        sileroVadModelConfig = SileroVadModelConfig(
            model = modelFile.absolutePath,
            threshold = 0.5f,
            minSilenceDuration = 0.5f,
            minSpeechDuration = 0.25f,
            windowSize = WINDOW,
            maxSpeechDuration = MAX_SPEECH_SECONDS,
        ),
        sampleRate = SpeechRecognizer.SAMPLE_RATE,
        numThreads = 1,
    )

    private companion object {
        /** Silero's frame size at 16 kHz. */
        const val WINDOW = 512
        const val PROGRESS_EVERY = 200
        const val MAX_SPEECH_SECONDS = 20f
    }
}
