package de.dsadm.klartext.stt

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Parakeet through sherpa-onnx. Loading the ~650 MB model takes a few seconds, so it happens
 * once, lazily, and [warmUp] lets the keyboard start it as soon as it opens.
 */
class SherpaRecognizer(private val modelDir: File) : SpeechRecognizer, AutoCloseable {
    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null

    suspend fun warmUp() {
        mutex.withLock { withContext(Dispatchers.Default) { loaded() } }
    }

    override suspend fun transcribe(samples: FloatArray): String = mutex.withLock {
        withContext(Dispatchers.Default) {
            val recognizer = loaded()
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, SpeechRecognizer.SAMPLE_RATE)
                recognizer.decode(stream)
                recognizer.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }
    }

    override fun close() {
        recognizer?.release()
        recognizer = null
    }

    private fun loaded(): OfflineRecognizer = recognizer ?: OfflineRecognizer(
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
    ).also { recognizer = it }

    private companion object {
        val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    }
}
