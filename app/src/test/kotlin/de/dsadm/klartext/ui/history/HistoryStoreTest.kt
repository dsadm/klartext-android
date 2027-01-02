package de.dsadm.klartext.ui.history

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.SaveFailures
import de.dsadm.klartext.data.Sealer
import de.dsadm.klartext.testing.ReversingSealer
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.GeneralSecurityException
import java.security.ProviderException

class HistoryStoreTest {
    @TempDir
    lateinit var dir: File

    private var now = 10L * DAY

    private fun store(sealer: Sealer = ReversingSealer) = HistoryStore(dir, sealer) { now }

    @Test
    fun `entries survive a new store and are not written in plain text`() = runTest {
        store().add("Geheimer Text", HistoryEntry.Source.KEYBOARD, Mode.SAUBER)
        val again = store()
        again.refresh()
        assertEquals(listOf("Geheimer Text"), again.entries.value!!.map { it.text })
        assertFalse(File(dir, "history.bin").readText().contains("Geheimer Text"))
    }

    @Test
    fun `entries older than seven days are dropped`() = runTest {
        store().add("Alt", HistoryEntry.Source.KEYBOARD, Mode.WOERTLICH)
        now += 8 * DAY
        val later = store()
        later.refresh()
        assertEquals(emptyList<HistoryEntry>(), later.entries.value)
    }

    @Test
    fun `a file that can't be opened any more is dropped, not shown`() = runTest {
        store().add("Text", HistoryEntry.Source.SHARE, Mode.LOCKER)
        val keyGone = object : Sealer {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray): ByteArray = throw GeneralSecurityException("key gone")
        }
        val other = store(keyGone)
        other.refresh()
        assertEquals(emptyList<HistoryEntry>(), other.entries.value)
        assertFalse(File(dir, "history.bin").exists())
    }

    @Test
    fun `entries written by version 0_1 are still read`() = runTest {
        val old = """[{"id":"a","text":"Hallo.","createdAt":$now,"source":"KEYBOARD","mode":"SAUBER"}]"""
        File(dir, "history.bin").writeBytes(ReversingSealer.seal(old.toByteArray()))
        val store = store()
        store.refresh()
        assertEquals(listOf(HistoryEntry("a", "Hallo.", now, HistoryEntry.Source.KEYBOARD, "SAUBER")), store.entries.value)
    }

    @Test
    fun `an own mode keeps its name in the history, its instruction stays out`() = runTest {
        store().add("Hallo Anna", HistoryEntry.Source.KEYBOARD, Mode.Custom("custom-1", "Als E-Mail", "Schreib eine E-Mail."))
        val again = store()
        again.refresh()
        val entry = again.entries.value!!.single()
        assertEquals("custom-1" to "Als E-Mail", entry.modeId to entry.modeName)
        assertFalse(String(ReversingSealer.open(File(dir, "history.bin").readBytes())).contains("Schreib eine"))
    }

    /** Opens like [ReversingSealer], but the Keystore refuses to seal. */
    private val broken = object : Sealer {
        override fun seal(plain: ByteArray): ByteArray = throw ProviderException("Keystore key generation failed")
        override fun open(sealed: ByteArray) = ReversingSealer.open(sealed)
    }

    @Test
    fun `an unchanged history is not written again`() = runTest {
        store().add("Text", HistoryEntry.Source.KEYBOARD, Mode.WOERTLICH)
        val errors = mutableListOf<Throwable>()
        val again = HistoryStore(dir, broken, SaveFailures { errors += it }) { now }
        again.refresh()
        assertEquals(listOf("Text"), again.entries.value!!.map { it.text })
        assertEquals(0, errors.size)
    }

    @Test
    fun `starting and deleting survive a history that can't be written`() = runTest {
        store().add("Alt", HistoryEntry.Source.KEYBOARD, Mode.WOERTLICH)
        now += 4 * DAY
        store().add("Neu", HistoryEntry.Source.KEYBOARD, Mode.WOERTLICH)
        now += 4 * DAY // "Alt" has to go, so the file has to be written.
        val errors = mutableListOf<Throwable>()
        val stuck = HistoryStore(dir, broken, SaveFailures { errors += it }) { now }
        stuck.refresh()
        assertEquals(emptyList<HistoryEntry>(), stuck.entries.value)
        assertEquals(1, errors.size)
        assertFalse(stuck.delete("x"))
        assertEquals(2, errors.size)
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}
