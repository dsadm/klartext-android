package de.dsadm.klartext.ui.dictations

import de.dsadm.klartext.data.KeptDictations
import de.dsadm.klartext.data.Sealer
import de.dsadm.klartext.testing.ReversingSealer
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.GeneralSecurityException

class KeptDictationsTest {
    @TempDir
    lateinit var dir: File

    private var now = 1_000_000_000_000
    private fun store(sealer: Sealer = ReversingSealer) = KeptDictations(dir, sealer) { now }
    private val files get() = File(dir, "dictations").listFiles().orEmpty().toList()
    private val samples = FloatArray(100) { it / 100f }

    @Test
    fun `a kept recording comes back with its mode, also after a restart, and is sealed on disk`() = runTest {
        store().keep(samples, "GELASSEN")
        assertFalse("GELASSEN" in files.single().readBytes().toString(Charsets.ISO_8859_1))

        val store = store()
        store.refresh()
        val kept = store.dictations.value!!.single()
        assertEquals(now, kept.createdAt)
        val recording = store.open(kept.id)!!
        assertEquals("GELASSEN", recording.modeId)
        assertArrayEquals(samples, recording.samples, 0.0001f)
    }

    @Test
    fun `after 24 hours it is gone, even without opening it`() = runTest {
        val store = store()
        store.keep(samples, "SAUBER")
        now += KeptDictations.KEEP_MILLIS - 1
        store.refresh()
        assertEquals(1, files.size)
        now += 1
        assertNull(store.open(store.dictations.value!!.single().id))
        assertEquals(0, files.size)
        assertEquals(0, store.dictations.value!!.size)
    }

    @Test
    fun `the text takes the place of the recording, sealed, and expires with it`() = runTest {
        store().keep(samples, "SAUBER")
        val store = store()
        store.refresh()
        val id = store.dictations.value!!.single().id
        now += 1_000
        store.replaceByText(id, "Geheimer Text")
        assertEquals(listOf(id to true), store.dictations.value!!.map { it.id to it.transcribed })
        assertFalse("Geheimer" in files.single().readBytes().toString(Charsets.ISO_8859_1))
        assertEquals("Geheimer Text", store().text(id))
        assertNull(store.open(id))

        now += KeptDictations.KEEP_MILLIS - 1_000
        store.refresh()
        assertEquals(0, files.size)
    }

    @Test
    fun `a clock set back a day does not keep it longer`() = runTest {
        val store = store()
        store.keep(samples, "SAUBER")
        now -= KeptDictations.KEEP_MILLIS
        store.refresh()
        assertEquals(0, files.size)
    }

    @Test
    fun `only the newest five stay`() = runTest {
        val store = store()
        repeat(7) {
            now += 1_000
            store.keep(samples, "SAUBER")
        }
        assertEquals(List(5) { now - it * 1_000 }, store.dictations.value!!.map { it.createdAt })
        assertEquals(5, files.size)
    }

    @Test
    fun `deleting removes the file, and a broken write is cleared away`() = runTest {
        val store = store()
        store.keep(samples, "SAUBER")
        File(dir, "dictations/${now}_x.rec.tmp").writeText("half")
        store.delete(store.dictations.value!!.single().id)
        assertEquals(0, files.size)
    }

    @Test
    fun `what can't be sealed is not kept, and nothing stays behind`() = runTest {
        val broken = object : Sealer {
            override fun seal(plain: ByteArray): ByteArray = throw GeneralSecurityException("no key")
            override fun open(sealed: ByteArray): ByteArray = throw GeneralSecurityException("no key")
        }
        assertThrows<GeneralSecurityException> { store(broken).keep(samples, "SAUBER") }
        assertEquals(0, files.size)

        // Kept earlier, but the key is gone by now.
        store().keep(samples, "SAUBER")
        val store = store(broken)
        store.refresh()
        assertNull(store.open(store.dictations.value!!.single().id))
        assertEquals(0, files.size)
    }

    @Test
    fun `a full disk throws instead of pretending`() = runTest {
        File(dir, "dictations").writeText("a file where the folder should be")
        assertThrows<java.io.IOException> { store().keep(samples, "SAUBER") }
    }
}
