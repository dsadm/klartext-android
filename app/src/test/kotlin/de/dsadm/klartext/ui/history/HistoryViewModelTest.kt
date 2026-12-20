package de.dsadm.klartext.ui.history

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.testing.MainDispatcherExtension
import de.dsadm.klartext.testing.ReversingSealer
import de.dsadm.klartext.testing.awaitFirst
import de.dsadm.klartext.testing.testSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File

class HistoryViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }
    private val history by lazy { HistoryStore(dir, ReversingSealer) }

    private suspend fun withEntries(vararg texts: String) {
        settings.setHistoryEnabled(true)
        texts.forEach { history.add(it, HistoryEntry.Source.KEYBOARD, Mode.SAUBER) }
    }

    @Test
    fun `switching off deletes every entry and the file`() = runTest {
        withEntries("Eins", "Zwei")
        val vm = main.keep(HistoryViewModel(settings, history))
        backgroundScope.launch { vm.zustand.collect {} }
        vm.zustand.awaitFirst { !it.laedt && it.eintraege.size == 2 }

        vm.einschalten(false)

        val zustand = vm.zustand.awaitFirst { !it.eingeschaltet && it.eintraege.isEmpty() }
        assertFalse(zustand.laedt)
        assertFalse(settings.settings.first().historyEnabled)
        assertFalse(File(dir, "history.bin").exists())
    }

    @Test
    fun `a deleted entry comes back with undo`() = runTest {
        withEntries("Eins", "Zwei")
        val vm = main.keep(HistoryViewModel(settings, history))
        backgroundScope.launch { vm.zustand.collect {} }
        val entries = vm.zustand.awaitFirst { it.eintraege.size == 2 }.eintraege
        val eins = entries.single { it.text == "Eins" }

        vm.loeschen(eins)
        assertEquals(listOf("Zwei"), vm.zustand.awaitFirst { it.eintraege.size == 1 }.eintraege.map { it.text })

        vm.wiederherstellen(eins)
        val back = vm.zustand.awaitFirst { it.eintraege.size == 2 }.eintraege
        assertEquals(setOf("Eins", "Zwei"), back.map { it.text }.toSet())
    }

    @Test
    fun `delete all empties the list but leaves the switch on`() = runTest {
        withEntries("Eins")
        val vm = main.keep(HistoryViewModel(settings, history))
        backgroundScope.launch { vm.zustand.collect {} }
        vm.zustand.awaitFirst { it.eintraege.size == 1 }

        vm.allesLoeschen()

        val zustand = vm.zustand.awaitFirst { it.eintraege.isEmpty() }
        assertEquals(true, zustand.eingeschaltet)
    }
}
