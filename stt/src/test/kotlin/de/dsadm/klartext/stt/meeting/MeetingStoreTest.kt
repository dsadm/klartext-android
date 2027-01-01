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

    private fun MeetingStore.finished(): String {
        val (id, writer) = create(startedAt = 1_000, sampleRate = 16_000)
        writer.twoSeconds()
        writer.close()
        finish(id)
        return id
    }

    @Test
    fun `a summary is sealed on disk, read back and replaced`() {
        val store = store()
        val id = store.finished()
        assertEquals(null, store.summary(id))
        store.saveSummary(id, MeetingSummary("Anna holt das Angebot ein.", createdAt = 7, names = mapOf(0 to "Anna")))

        assertEquals(MeetingSummary("Anna holt das Angebot ein.", 7, mapOf(0 to "Anna")), store.summary(id))
        assertFalse("Angebot" in File(dir, "$id.kms").readBytes().toString(Charsets.ISO_8859_1))

        store.saveSummary(id, MeetingSummary("Neu.", createdAt = 8))
        assertEquals(MeetingSummary("Neu.", 8), store.summary(id))
        assertFalse(File(dir, "$id.kms.tmp").exists())
    }

    @Test
    fun `a summary belongs to its meeting and can't pass for another one's`() {
        val store = store()
        val (a, b) = store.finished() to store.finished()
        store.saveSummary(a, MeetingSummary("A", 1))
        File(dir, "$a.kms").copyTo(File(dir, "$b.kms"))
        assertEquals(null, store.summary(b))
    }

    @Test
    fun `a summary goes with its meeting, and one without a meeting is cleared away`() {
        val store = store()
        val id = store.finished()
        store.saveSummary(id, MeetingSummary("A", 1))
        store.delete(id)
        assertFalse(File(dir, "$id.kms").exists())

        File(dir, "verwaist.kms").writeText("x")
        store.list(recordingActive = false)
        assertFalse(File(dir, "verwaist.kms").exists())
    }
}
