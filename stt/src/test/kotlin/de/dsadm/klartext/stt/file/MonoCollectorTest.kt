package de.dsadm.klartext.stt.file

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class MonoCollectorTest {
    @Test
    fun `stereo 48 kHz arrives as mono 16 kHz`() {
        val collector = MonoCollector(targetRate = 16_000, maxSamples = 1_000_000)
        collector.setFormat(sampleRate = 48_000, channels = 2)
        // One second in ten decoder buffers; left and right differ, the mix is 0.25 everywhere.
        repeat(10) {
            val buffer = FloatArray(4_800 * 2) { i -> if (i % 2 == 0) 0.5f else 0f }
            collector.accept(buffer, buffer.size)
        }
        val mono = collector.finish()
        assertEquals(16_000, mono.size)
        assertEquals(0.25f, mono[8_000], 1e-3f)
    }

    @Test
    fun `16 kHz mono is kept as it is`() {
        val collector = MonoCollector(targetRate = 16_000, maxSamples = 100)
        collector.setFormat(16_000, 1)
        collector.accept(floatArrayOf(0.1f, 0.2f, 0.3f, 9f), length = 3)
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.3f), collector.finish())
    }

    @Test
    fun `a format change in the middle keeps both parts`() {
        val collector = MonoCollector(targetRate = 16_000, maxSamples = 1_000_000)
        collector.setFormat(16_000, 1)
        collector.accept(FloatArray(1_600), 1_600)
        collector.setFormat(32_000, 2)
        collector.accept(FloatArray(3_200 * 2), 3_200 * 2)
        assertEquals(3_200, collector.finish().size)
    }

    @Test
    fun `audio beyond the limit fails as too long`() {
        val collector = MonoCollector(targetRate = 16_000, maxSamples = 1_000)
        collector.setFormat(16_000, 1)
        val error = assertThrows(AudioDecodeException::class.java) {
            collector.accept(FloatArray(1_001), 1_001)
        }
        assertEquals(AudioDecodeException.Reason.TOO_LONG, error.reason)
    }

    @Test
    fun `with the length known, the samples come back with at most a second of silence after them`() {
        val collector = MonoCollector(targetRate = 16_000, maxSamples = 1_000_000)
        collector.expect(32_000)
        collector.setFormat(16_000, 1)
        collector.accept(FloatArray(32_000) { 0.5f }, 32_000)
        val mono = collector.finish()
        assertEquals(true, mono.size in 32_000..48_000)
        assertEquals(0.5f, mono[31_999])
        assertEquals(0f, mono.last())
    }

    @Test
    fun `a length that was too short still keeps all samples`() {
        val collector = MonoCollector(targetRate = 16_000, maxSamples = 1_000_000)
        collector.expect(100)
        collector.setFormat(16_000, 1)
        collector.accept(FloatArray(40_000) { 0.5f }, 40_000)
        val mono = collector.finish()
        assertEquals(true, mono.size >= 40_000)
        assertEquals(0.5f, mono[39_999])
    }

    @Test
    fun `a length far too long is trimmed to the samples`() {
        val collector = MonoCollector(targetRate = 16_000, maxSamples = 1_000_000)
        collector.expect(500_000)
        collector.setFormat(16_000, 1)
        collector.accept(FloatArray(1_000) { 0.5f }, 1_000)
        assertEquals(1_000, collector.finish().size)
    }

    @Test
    fun `16-bit PCM is scaled to -1 to 1`() {
        val bytes = byteArrayOf(0x00, 0x80.toByte(), 0xFF.toByte(), 0x7F, 0x00, 0x00) // -32768, 32767, 0
        val floats = Pcm.int16ToFloat(java.nio.ByteBuffer.wrap(bytes))
        assertArrayEquals(floatArrayOf(-1f, 32_767f / 32_768f, 0f), floats)
    }
}
