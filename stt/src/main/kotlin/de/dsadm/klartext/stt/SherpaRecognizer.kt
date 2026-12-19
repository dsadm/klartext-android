package de.dsadm.klartext.stt

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File

/**
 * Parakeet through sherpa-onnx. Loading the ~650 MB model takes a few seconds, so it happens
 * once, lazily, and [warmUp] lets the keyboard start it as soon as it opens.
 */
class SherpaRecognizer(private val modelDir: File) : SpeechRecognizer, AutoCloseable {
    private val recognizer = ExclusiveResource(create = ::load, free = OfflineRecognizer::release)

    /** Loads the model ahead of the first dictation. Does nothing once closed. */
    override suspend fun warmUp() {
        try {
            recognizer.use { }
        } catch (_: ExclusiveResource.ClosedException) {
            // The model was removed meanwhile; nothing to warm up.
        }
    }

    override suspend fun transcribe(samples: FloatArray): String = recognizer.use { recognizer ->
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, SpeechRecognizer.SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    /** Safe while a transcription runs: the native recognizer is freed once it has finished. */
    override fun close() = recognizer.close()

    private fun load(): OfflineRecognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SpeechRecognizer.SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = File(modelDir, "encoder.int8.onnx").absolutePath,
                    decoder = File(modelDir, "decoder.int8.onnx").absolutePath,
                    joiner = File(modelDir, "joiner.int8.onnx").absolutePath,
                ),
                tokens = File(modelDir, "tokens.txt").absolutePath,
                modelType = "nemo_transducer",
                numThreads = THREADS,
            ),
            decodingMethod = "greedy_search",
        ),
    )

    private companion object {
        val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    }
}
