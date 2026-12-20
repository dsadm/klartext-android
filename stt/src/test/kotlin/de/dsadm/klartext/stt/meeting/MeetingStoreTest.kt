package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.KeyGenerator

class MeetingStoreTest {
    @TempDir
    lateinit var dir: File

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val thisProcess: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun store(process: MutableSet<String> = thisProcess) = MeetingStore(dir, { key }, process)

    /** Writers left open by a test; Windows can't delete the temp folder while a file is open. */
    private val open = mutableListOf<MeetingAudioWriter>()

    @AfterEach
    fun closeWriters() = open.forEach { it.close() }

    /** Two seconds of audio at 16 kHz, sealed to disk; the writer stays open like a running recording. */
    private fun MeetingAudioWriter.twoSeconds() {
        open += this
        write(ShortArray(32_000) { (it % 100).toShort() }, 0, 32_000)
        flush()
    }

    @Test
    fun `a finished recording is listed with its readable duration`() {
        val store = store()
        val (id, writer) = store.create(startedAt = 1_000, sampleRate = 16_000)
        writer.twoSeconds()
        assertEquals(2_000L, store.finish(id))

        val meeting = store.list(recordingActive = false).single()
        assertEquals(id, meeting.id)
        assertEquals(2_000L, meeting.durationMillis)
        assertTrue(meeting.hasAudio)
    }

    @Test
    fun `a recording being written is neither listed nor deleted`() {
        val store = store()
        val (id, writer) = store.create(startedAt = 1_000, sampleRate = 16_000)
        writer.twoSeconds()

        assertEquals(emptyList<Meeting>(), store.list(recordingActive = false))
        assertTrue(store.audioFile(id).isFile)
    }

    @Test
    fun `a recording cut short by the process dying is taken over with its readable duration`() {
        val (id, writer) = store().create(startedAt = 1_000, sampleRate = 16_000)
        writer.twoSeconds()

        val afterRestart = store(process = ConcurrentHashMap.newKeySet())
        val meeting = afterRestart.list(recordingActive = false).single()
        assertEquals(id, meeting.id)
        assertEquals(2_000L, meeting.durationMillis)
    }

    @Test
    fun `audio without metadata is cleared away, but never while recording`() {
        val stray = store().audioFile("stray").apply { writeBytes(ByteArray(10)) }

        store().list(recordingActive = true)
        assertTrue(stray.isFile)

        store().list(recordingActive = false)
        assertFalse(stray.isFile)
    }

    @Test
    fun `a recording without a single readable chunk is deleted instead of showing 0 00`() {
        val store = store()
        val (id, writer) = store.create(startedAt = 1_000, sampleRate = 16_000)
        writer.close()
        assertEquals(null, store.finish(id))
        assertEquals(emptyList<Meeting>(), store.list(recordingActive = false))
    }
}
