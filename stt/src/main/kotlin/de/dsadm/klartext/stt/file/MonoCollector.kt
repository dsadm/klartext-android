package de.dsadm.klartext.stt.file

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Why an audio file could not be turned into samples. */
class AudioDecodeException(val reason: Reason, cause: Throwable? = null) : IOException(reason.name, cause) {
    enum class Reason {
        /** The file could not be opened (gone, no access, not a media file at all). */
        UNREADABLE,
        /** The file has no audio track. */
        NO_AUDIO,
        /** The codec or sample format is not supported on this device. */
        UNSUPPORTED,
        /** The decoder failed in the middle of the file. */
        CORRUPT,
        /** Longer than the documented maximum duration. */
        TOO_LONG,
    }
}

/**
 * Collects decoder output as mono audio at [targetRate]: downmixes, resamples on the fly and keeps
 * only the converted samples, so a 48 kHz stereo file never sits in memory at full size.
 * Fails with [AudioDecodeException.Reason.TOO_LONG] once more than [maxSamples] would be stored.
 */
internal class MonoCollector(private val targetRate: Int, private val maxSamples: Int) {
    private var resampler: Resampler? = null
    private var channels = 1
    private var out = FloatArray(0)
    private var size = 0
    private var reserved = false

    /**
     * The file says how long it is: reserve room for that once, instead of growing by doubling.
     * A 30-minute file then needs ~115 MB of floats instead of up to twice that while growing.
     */
    fun expect(samples: Long) {
        if (size > 0 || samples <= 0) return
        out = FloatArray(minOf(maxSamples.toLong(), samples + targetRate).toInt())
        reserved = true
    }

    /** Called for the first and every changed output format of the decoder. */
    fun setFormat(sampleRate: Int, channels: Int) {
        require(sampleRate > 0 && channels > 0) { "Invalid format $sampleRate Hz, $channels channels" }
        resampler?.let { append(it.flush()) }
        resampler = Resampler(sampleRate, targetRate)
        this.channels = channels
    }

    /** Adds [length] interleaved samples from [interleaved]. */
    fun accept(interleaved: FloatArray, length: Int) {
        val resampler = checkNotNull(resampler) { "setFormat first" }
        append(resampler.process(Resampler.downmix(interleaved, length, channels)))
    }

    /**
     * The collected samples. After [expect], up to one second of trailing silence may follow them,
     * because copying a long recording just to drop the unused end would need its memory twice.
     */
    fun finish(): FloatArray {
        resampler?.let { append(it.flush()) }
        resampler = null
        val result = if (reserved && size > 0 && out.size - size in 0..targetRate) out else out.copyOf(size)
        out = FloatArray(0)
        size = 0
        reserved = false
        return result
    }

    private fun append(samples: FloatArray) {
        if (size + samples.size > maxSamples) throw AudioDecodeException(AudioDecodeException.Reason.TOO_LONG)
        if (size + samples.size > out.size) {
            out = out.copyOf(minOf(maxSamples, maxOf(out.size * 2, size + samples.size, targetRate * 60)))
        }
        System.arraycopy(samples, 0, out, size, samples.size)
        size += samples.size
    }
}

/** Conversions of raw decoder output (little-endian, as MediaCodec delivers it on Android). */
internal object Pcm {
    fun int16ToFloat(buffer: ByteBuffer): FloatArray {
        val shorts = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(shorts.remaining()) { shorts.get(shorts.position() + it) / 32_768f }
    }

    fun float(buffer: ByteBuffer): FloatArray {
        val floats = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(floats.remaining()).also { floats.get(it) }
    }
}
