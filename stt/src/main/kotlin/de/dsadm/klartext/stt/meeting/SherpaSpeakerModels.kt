package de.dsadm.klartext.stt.meeting

import com.k2fsa.sherpa.onnx.FastClusteringConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationPyannoteModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.stt.model.SpeakerModels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Speaker diarization (pyannote segmentation + CAM++ embeddings, clustered) and voice embeddings
 * through sherpa-onnx. Native objects are created on first use and freed by [close]; call [close]
 * only after the last [diarize] or [embed] has returned.
 */
class SherpaSpeakerModels(private val modelDir: File) : SpeakerDiarizer, VoiceEmbedder, AutoCloseable {
    private val diarizers = mutableMapOf<Int, OfflineSpeakerDiarization>()
    private var extractor: SpeakerEmbeddingExtractor? = null

    override suspend fun diarize(samples: FloatArray, speakers: Int?, onProgress: (Float) -> Unit): List<SpeakerSegment> =
        withContext(Dispatchers.Default) {
            val diarizer = synchronized(this@SherpaSpeakerModels) {
                diarizers.getOrPut(speakers ?: AUTOMATIC) { OfflineSpeakerDiarization(config = config(speakers ?: AUTOMATIC)) }
            }
            // sherpa-onnx ignores the callback's return value (checked in v2.0.3 and master:
            // offline-speaker-diarization-pyannote-impl.h calls `callback(k, n, arg)` and drops the
            // result), so a cancelled run can't stop here. Throwing from a JNI callback is unsafe.
            // Cancellation therefore takes effect when this block's diarization returns; the
            // pipeline checks right after it, before any transcription.
            val segments = diarizer.processWithCallback(samples, callback = DiarizationProgress { done, total ->
                if (total > 0 && isActive) onProgress(done.toFloat() / total)
            })
            segments.map { SpeakerSegment(it.start.toDouble(), it.end.toDouble(), it.speaker) }
        }

    override suspend fun embed(samples: FloatArray): FloatArray = withContext(Dispatchers.Default) {
        val extractor = synchronized(this@SherpaSpeakerModels) {
            extractor ?: SpeakerEmbeddingExtractor(config = embeddingConfig()).also { extractor = it }
        }
        val stream = extractor.createStream()
        try {
            stream.acceptWaveform(samples, SpeechRecognizer.SAMPLE_RATE)
            stream.inputFinished()
            if (extractor.isReady(stream)) extractor.compute(stream) else FloatArray(extractor.dim())
        } finally {
            stream.release()
        }
    }

    @Synchronized
    override fun close() {
        diarizers.values.forEach { it.release() }
        diarizers.clear()
        extractor?.release()
        extractor = null
    }

    private fun embeddingConfig() = SpeakerEmbeddingExtractorConfig(
        model = File(modelDir, SpeakerModels.EMBEDDING_FILE).absolutePath,
        numThreads = THREADS,
    )

    private fun config(clusters: Int) = OfflineSpeakerDiarizationConfig(
        segmentation = OfflineSpeakerSegmentationModelConfig(
            pyannote = OfflineSpeakerSegmentationPyannoteModelConfig(
                model = File(modelDir, SpeakerModels.SEGMENTATION_FILE).absolutePath,
            ),
            numThreads = THREADS,
        ),
        embedding = embeddingConfig(),
        clustering = FastClusteringConfig(numClusters = clusters, threshold = CLUSTER_THRESHOLD),
        minDurationOn = 0.3f,
        minDurationOff = 0.5f,
    )

    private companion object {
        const val AUTOMATIC = -1
        /** sherpa-onnx's default; larger gives fewer speakers. Only used without a fixed number. */
        const val CLUSTER_THRESHOLD = 0.5f
        val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(1, 2)
    }
}

/**
 * Progress callback for [OfflineSpeakerDiarization.processWithCallback].
 *
 * sherpa-onnx looks the callback up from native code with
 * `GetMethodID(cls, "invoke", "(IIJ)Ljava/lang/Integer;")`. A plain lambda doesn't reliably have
 * that typed method (D8 desugaring only keeps the erased `invoke(Object, Object, Object)`, and R8
 * drops a typed method nobody calls from Java). The lookup then fails with a pending
 * NoSuchMethodError and ART aborts the whole process. This named class has the typed method, and
 * stt/consumer-rules.pro keeps it.
 */
internal class DiarizationProgress(private val report: (done: Int, total: Int) -> Unit) : (Int, Int, Long) -> Int {
    override fun invoke(done: Int, total: Int, arg: Long): Int {
        report(done, total)
        return 0
    }
}
