package de.dsadm.klartext.stt.file

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class ResamplerTest {
    private fun sine(hz: Double, rate: Int, seconds: Double, amplitude: Float = 0.5f) =
        FloatArray((rate * seconds).toInt()) { amplitude * sin(2 * PI * hz * it / rate).toFloat() }

    /** Frequency estimate from the number of rising zero crossings. */
    private fun frequency(samples: FloatArray, rate: Int): Double {
        var crossings = 0
        for (i in 1 until samples.size) if (samples[i - 1] < 0 && samples[i] >= 0) crossings++
        return crossings * rate.toDouble() / samples.size
    }

    private fun rms(samples: FloatArray) = sqrt(samples.sumOf { it.toDouble() * it } / samples.size)

    private fun middle(samples: FloatArray) = samples.copyOfRange(samples.size / 10, samples.size * 9 / 10)

    @Test
    fun `same rate passes samples through unchanged`() {
        val input = sine(440.0, 16_000, 0.5)
        assertArrayEquals(input, Resampler.resample(input, 16_000, 16_000))
    }

    @Test
    fun `48 kHz to 16 kHz keeps frequency, level and duration`() {
        val out = Resampler.resample(sine(1_000.0, 48_000, 2.0), 48_000, 16_000)
        assertEquals(32_000, out.size)
        assertEquals(1_000.0, frequency(middle(out), 16_000), 5.0)
        assertEquals(0.5 / sqrt(2.0), rms(middle(out)), 0.01)
    }

    @Test
    fun `44,1 kHz to 16 kHz keeps frequency and duration`() {
        val out = Resampler.resample(sine(440.0, 44_100, 3.0), 44_100, 16_000)
        assertEquals(48_000, out.size)
        assertEquals(440.0, frequency(middle(out), 16_000), 3.0)
        assertEquals(0.5 / sqrt(2.0), rms(middle(out)), 0.01)
    }

    @Test
    fun `8 kHz is upsampled to 16 kHz`() {
        val out = Resampler.resample(sine(300.0, 8_000, 1.0), 8_000, 16_000)
        assertEquals(16_000, out.size)
        assertEquals(300.0, frequency(middle(out), 16_000), 3.0)
        assertEquals(0.5 / sqrt(2.0), rms(middle(out)), 0.01)
    }

    @Test
    fun `tones above the new Nyquist frequency are filtered instead of folded back`() {
        // 10 kHz would alias to 6 kHz at 16 kHz without a low-pass filter.
        val out = Resampler.resample(sine(10_000.0, 48_000, 1.0), 48_000, 16_000)
        assertTrue(rms(middle(out)) < 0.01, "rms ${rms(middle(out))}")
    }

    @Test
    fun `streaming in odd chunks gives the same result as one call`() {
        val input = sine(700.0, 44_100, 1.0)
        val whole = Resampler.resample(input, 44_100, 16_000)

        val streaming = Resampler(44_100, 16_000)
        val parts = mutableListOf<FloatArray>()
        var pos = 0
        var step = 1
        while (pos < input.size) {
            val end = minOf(input.size, pos + step)
            parts += streaming.process(input.copyOfRange(pos, end))
            pos = end
            step = step * 3 + 7
        }
        parts += streaming.flush()
        val joined = parts.fold(FloatArray(0)) { acc, part -> acc + part }

        assertEquals(whole.size, joined.size)
        for (i in whole.indices) assertTrue(abs(whole[i] - joined[i]) < 1e-6f, "sample $i")
    }

    @Test
    fun `stereo is mixed down to mono by averaging`() {
        val stereo = floatArrayOf(1f, 0f, 0.5f, 0.5f, -1f, 1f)
        assertArrayEquals(floatArrayOf(0.5f, 0.5f, 0f), Resampler.downmix(stereo, channels = 2))
    }

    @Test
    fun `mono downmix is a copy`() {
        val mono = floatArrayOf(0.1f, 0.2f)
        assertArrayEquals(mono, Resampler.downmix(mono, channels = 1))
    }
}
