package de.dsadm.klartext.stt.file

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.stt.file.AudioDecodeException.Reason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Decodes an audio file (opus/ogg, m4a/aac, mp3, wav, … whatever the device's codecs support) into
 * 16 kHz mono float samples, entirely in memory: nothing is written to disk.
 *
 * Files longer than [maxSeconds] are rejected with [Reason.TOO_LONG] (30 minutes by default,
 * about 115 MB of samples). Every failure is an [AudioDecodeException] with a [Reason].
 */
class AudioFileDecoder(
    private val context: Context,
    private val maxSeconds: Int = MAX_DURATION_SECONDS,
) {
    /**
     * Decodes [uri] (usually a content:// URI from a share intent), reporting progress from 0 to 1.
     * Cancelling the coroutine stops decoding and frees the codec.
     */
    suspend fun decode(uri: Uri, onProgress: (Float) -> Unit = {}): FloatArray = withContext(Dispatchers.Default) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            try {
                extractor.setDataSource(context, uri, null)
            } catch (e: IOException) {
                throw AudioDecodeException(Reason.UNREADABLE, e)
            } catch (e: SecurityException) {
                throw AudioDecodeException(Reason.UNREADABLE, e)
            } catch (e: IllegalArgumentException) {
                throw AudioDecodeException(Reason.UNREADABLE, e)
            }
            val track = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw AudioDecodeException(Reason.NO_AUDIO)
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else -1L
            if (durationUs > maxSeconds * 1_000_000L) throw AudioDecodeException(Reason.TOO_LONG)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            // Float output saves a conversion where the decoder supports it; others ignore the key.
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
            codec = try {
                MediaCodec.createDecoderByType(mime).also { it.configure(format, null, null, 0) }
            } catch (e: IOException) {
                throw AudioDecodeException(Reason.UNSUPPORTED, e)
            } catch (e: IllegalArgumentException) {
                throw AudioDecodeException(Reason.UNSUPPORTED, e)
            } catch (e: MediaCodec.CodecException) {
                throw AudioDecodeException(Reason.UNSUPPORTED, e)
            }
            codec.start()
            val collector = MonoCollector(SpeechRecognizer.SAMPLE_RATE, maxSeconds * SpeechRecognizer.SAMPLE_RATE)
            if (durationUs > 0) collector.expect(durationUs * SpeechRecognizer.SAMPLE_RATE / 1_000_000)
            try {
                pump(extractor, codec, collector, durationUs, onProgress) { ensureActive() }
            } catch (e: MediaCodec.CodecException) {
                throw AudioDecodeException(Reason.CORRUPT, e)
            } catch (e: IllegalStateException) {
                throw AudioDecodeException(Reason.CORRUPT, e)
            }
            onProgress(1f)
            collector.finish()
        } finally {
            codec?.let {
                try {
                    it.stop()
                } catch (_: IllegalStateException) {
                    // Not started or already in an error state; release() still frees it.
                }
                it.release()
            }
            extractor.release()
        }
    }

    private fun pump(
        extractor: MediaExtractor,
        codec: MediaCodec,
        collector: MonoCollector,
        durationUs: Long,
        onProgress: (Float) -> Unit,
        checkCancelled: () -> Unit,
    ) {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var formatKnown = false
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var lastProgress = -1f
        while (true) {
            checkCancelled()
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val input = codec.getInputBuffer(index)!!
                    val read = extractor.readSampleData(input, 0)
                    if (read < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, read, extractor.sampleTime.coerceAtLeast(0), 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    encoding = setFormat(codec.outputFormat, collector)
                    formatKnown = true
                }
                index >= 0 -> {
                    if (!formatKnown) {
                        encoding = setFormat(codec.outputFormat, collector)
                        formatKnown = true
                    }
                    if (info.size > 0) {
                        val buffer = codec.getOutputBuffer(index)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val samples = when (encoding) {
                            AudioFormat.ENCODING_PCM_FLOAT -> Pcm.float(buffer.slice())
                            else -> Pcm.int16ToFloat(buffer.slice())
                        }
                        collector.accept(samples, samples.size)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (durationUs > 0) {
                        val progress = (info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f)
                        if (progress - lastProgress >= 0.01f) {
                            lastProgress = progress
                            onProgress(progress)
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    /** Applies the decoder's output format; returns the PCM encoding. */
    private fun setFormat(format: MediaFormat, collector: MonoCollector): Int {
        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        if (encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT) {
            throw AudioDecodeException(Reason.UNSUPPORTED)
        }
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        if (rate <= 0 || channels <= 0) throw AudioDecodeException(Reason.UNSUPPORTED)
        collector.setFormat(rate, channels)
        return encoding
    }

    companion object {
        /** Longest file accepted: 30 minutes. */
        const val MAX_DURATION_SECONDS = 30 * 60
        private const val TIMEOUT_US = 10_000L
    }
}
