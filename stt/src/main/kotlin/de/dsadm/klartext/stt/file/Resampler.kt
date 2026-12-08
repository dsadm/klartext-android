package de.dsadm.klartext.stt.file

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * Streaming sample-rate converter: band-limited (windowed-sinc, Blackman) polyphase interpolation.
 * When downsampling, the low-pass sits just below the new Nyquist frequency so higher tones are
 * removed instead of folding back into the speech band.
 *
 * Feed audio in any chunk sizes with [process] and call [flush] once at the end; the
 * concatenated output equals a single [resample] call and has `ceil(n * toRate / fromRate)` samples.
 * Pure Kotlin, so it runs in JVM unit tests.
 */
class Resampler(private val fromRate: Int, private val toRate: Int) {
    init {
        require(fromRate > 0 && toRate > 0) { "Sample rates must be positive" }
    }

    private val passthrough = fromRate == toRate

    /** Half the filter length in input samples (taps on each side of the output instant). */
    private val half: Int
    private val phases: Int
    private val table: Array<FloatArray>

    /** Input samples not yet consumed; buffer[0] has the global input index [bufferStart]. */
    private var buffer = FloatArray(0)
    private var bufferLength = 0
    private var bufferStart = 0L
    private var received = 0L
    private var produced = 0L
    private var flushed = false

    init {
        // Cutoff in cycles per input sample, a little below the lower of both Nyquist frequencies.
        val cutoff = 0.5 * minOf(1.0, toRate.toDouble() / fromRate) * ROLLOFF
        val halfWidth = ZERO_CROSSINGS / (2 * cutoff)
        half = if (passthrough) 0 else ceil(halfWidth).toInt()
        val exactPhases = toRate / gcd(fromRate, toRate)
        phases = if (passthrough) 1 else minOf(exactPhases, MAX_PHASES)
        table = Array(if (passthrough) 0 else phases) { p ->
            val frac = p.toDouble() / phases
            val taps = FloatArray(2 * half) { j ->
                val t = frac + half - 1 - j
                kernel(t, cutoff, halfWidth).toFloat()
            }
            // Normalise each phase to unity gain at DC so the level stays the same.
            val sum = taps.sum()
            if (sum != 0f) for (j in taps.indices) taps[j] /= sum
            taps
        }
        if (!passthrough) {
            // Silence before the first sample, so the first outputs have full filter support.
            buffer = FloatArray(maxOf(4 * half, 1024))
            bufferLength = half
            bufferStart = -half.toLong()
        }
    }

    /** Converts the next piece of input; returns the output samples that are complete so far. */
    fun process(input: FloatArray): FloatArray = process(input, input.size)

    /** Like [process], using only the first [length] samples of [input]. */
    fun process(input: FloatArray, length: Int): FloatArray {
        check(!flushed) { "Resampler already flushed" }
        if (passthrough) return input.copyOf(length)
        append(input, length)
        received += length
        return drain(limit = Long.MAX_VALUE)
    }

    /** Emits the remaining output. Call once after the last [process]. */
    fun flush(): FloatArray {
        check(!flushed) { "Resampler already flushed" }
        flushed = true
        if (passthrough) return FloatArray(0)
        append(FloatArray(half), half) // silence after the last sample
        val total = ceilDiv(received * toRate, fromRate.toLong())
        return drain(limit = total)
    }

    private fun drain(limit: Long): FloatArray {
        val available = bufferStart + bufferLength // one past the last global index held
        // Output n needs input up to floor(n * from / to) + half. The outputs with
        // floor(n * from / to) <= maxBase are exactly n < ceil((maxBase + 1) * to / from).
        val maxBase = available - 1 - half
        val ready = if (maxBase < 0) 0 else ceilDiv((maxBase + 1) * toRate, fromRate.toLong())
        val end = maxOf(produced, minOf(limit, ready))
        val count = (end - produced).coerceAtLeast(0).toInt()
        val out = FloatArray(count)
        for (i in 0 until count) {
            val n = produced + i
            val num = n * fromRate
            val base = num / toRate
            val phase = ((num % toRate) * phases / toRate).toInt()
            val taps = table[phase]
            val first = (base - half + 1 - bufferStart).toInt()
            var acc = 0f
            for (j in taps.indices) acc += taps[j] * buffer[first + j]
            out[i] = acc
        }
        produced += count
        // Keep only what the next output still needs.
        val nextBase = produced * fromRate / toRate
        val drop = (nextBase - half + 1 - bufferStart).coerceIn(0, bufferLength.toLong()).toInt()
        if (drop > 0) {
            System.arraycopy(buffer, drop, buffer, 0, bufferLength - drop)
            bufferLength -= drop
            bufferStart += drop
        }
        return out
    }

    private fun append(input: FloatArray, length: Int) {
        if (bufferLength + length > buffer.size) {
            buffer = buffer.copyOf(maxOf(buffer.size * 2, bufferLength + length))
        }
        System.arraycopy(input, 0, buffer, bufferLength, length)
        bufferLength += length
    }

    companion object {
        private const val ZERO_CROSSINGS = 12
        private const val ROLLOFF = 0.9
        private const val MAX_PHASES = 1024

        /** One-shot conversion of a whole signal. */
        fun resample(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
            val resampler = Resampler(fromRate, toRate)
            val head = resampler.process(input)
            val tail = resampler.flush()
            return head + tail
        }

        /** Averages interleaved channels into mono. */
        fun downmix(interleaved: FloatArray, channels: Int): FloatArray =
            downmix(interleaved, interleaved.size, channels)

        /** Like [downmix], using only the first [length] interleaved samples. */
        fun downmix(interleaved: FloatArray, length: Int, channels: Int): FloatArray {
            require(channels > 0) { "channels must be positive" }
            if (channels == 1) return interleaved.copyOf(length)
            val frames = length / channels
            val scale = 1f / channels
            return FloatArray(frames) { f ->
                var sum = 0f
                val offset = f * channels
                for (c in 0 until channels) sum += interleaved[offset + c]
                sum * scale
            }
        }

        private fun kernel(t: Double, cutoff: Double, halfWidth: Double): Double {
            if (t <= -halfWidth || t >= halfWidth) return 0.0
            val x = 2 * cutoff * t
            val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
            // Blackman window over [-halfWidth, halfWidth].
            val w = (t + halfWidth) / (2 * halfWidth)
            val window = 0.42 - 0.5 * cos(2 * PI * w) + 0.08 * cos(4 * PI * w)
            return 2 * cutoff * sinc * window
        }

        private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

        private fun ceilDiv(a: Long, b: Long): Long = (a + b - 1) / b
    }
}
