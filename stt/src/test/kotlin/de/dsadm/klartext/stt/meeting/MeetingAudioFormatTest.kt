package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class MeetingAudioFormatTest {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    /** "KMA2" plus a random 16-byte file id. */
    private val header = 4 + 16

    /** Each sample holds its own index, so order and gaps show up. */
    private fun pcm(samples: Int) = ShortArray(samples) { it.toShort() }

    private fun record(vararg parts: ShortArray, chunkSamples: Int = 100): ByteArray {
        val out = ByteArrayOutputStream()
        MeetingAudioWriter(out, key, chunkSamples).use { writer -> parts.forEach { writer.write(it, 0, it.size) } }
        return out.toByteArray()
    }

    private fun readAll(bytes: ByteArray, readKey: SecretKey = key): ShortArray {
        val result = mutableListOf<Short>()
        MeetingAudioReader(ByteArrayInputStream(bytes), readKey).forEachChunk { result += it.toList() }
        return result.toShortArray()
    }

    @Test
    fun `audio written in uneven pieces reads back unchanged`() {
        val audio = pcm(1_000)
        val bytes = record(audio.copyOfRange(0, 37), audio.copyOfRange(37, 512), audio.copyOfRange(512, 1_000))
        assertArrayEquals(audio, readAll(bytes))
    }

    @Test
    fun `after a crash everything up to the last complete chunk stays readable`() {
        val audio = pcm(350) // chunks of 100, 100, 100, 50
        val bytes = record(audio)
        val lastChunk = 4 + 12 + 50 * 2 + 16
        // Cut anywhere inside the last chunk, including inside its length field.
        for (cut in listOf(1, 3, 4, 10, lastChunk - 1)) {
            assertArrayEquals(audio.copyOfRange(0, 300), readAll(bytes.copyOf(bytes.size - lastChunk + cut)), "cut=$cut")
        }
        assertArrayEquals(ShortArray(0), readAll(bytes.copyOf(2)), "header cut")
        assertArrayEquals(ShortArray(0), readAll(bytes.copyOf(header - 1)), "file id cut")
    }

    @Test
    fun `the readable length is known without the key`() {
        val bytes = record(pcm(350))
        assertEquals(350L, MeetingAudioReader.readableSamples(ByteArrayInputStream(bytes)))
        assertEquals(300L, MeetingAudioReader.readableSamples(ByteArrayInputStream(bytes.copyOf(bytes.size - 7))))
        assertEquals(0L, MeetingAudioReader.readableSamples(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun `a changed byte in a chunk is rejected`() {
        val bytes = record(pcm(300))
        val tampered = bytes.copyOf().also { it[header + 4 + 12 + 5] = (it[header + 4 + 12 + 5] + 1).toByte() }
        assertThrows<MeetingAudioCorruptException> { readAll(tampered) }
    }

    @Test
    fun `swapped chunks are rejected`() {
        val bytes = record(pcm(200))
        val chunk = 4 + 12 + 200 + 16
        val swapped = bytes.copyOfRange(0, header) + bytes.copyOfRange(header + chunk, header + 2 * chunk) +
            bytes.copyOfRange(header, header + chunk)
        assertThrows<MeetingAudioCorruptException> { readAll(swapped) }
    }

    @Test
    fun `a chunk from another recording is rejected even with the same key`() {
        val a = record(pcm(100))
        val b = record(pcm(100))
        assertArrayEquals(pcm(100), readAll(b.copyOfRange(0, header) + b.copyOfRange(header, b.size)))
        val transplanted = b.copyOfRange(0, header) + a.copyOfRange(header, a.size)
        assertThrows<MeetingAudioCorruptException> { readAll(transplanted) }
    }

    @Test
    fun `another key can't read the audio`() {
        val bytes = record(pcm(300))
        val otherKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertThrows<MeetingAudioCorruptException> { readAll(bytes, otherKey) }
    }
}
