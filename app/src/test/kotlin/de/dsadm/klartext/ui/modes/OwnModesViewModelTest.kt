package de.dsadm.klartext.ui.modes

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.testing.MainDispatcherExtension
import de.dsadm.klartext.testing.awaitFirst
import de.dsadm.klartext.testing.testSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OwnModesViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }

    private suspend fun modes(size: Int) = settings.settings.awaitFirst { it.customModes.size == size }.customModes

    @Test
    fun `a fresh start has no own modes, and says so only after loading`() = runTest {
        val viewModel = main.keep(OwnModesViewModel(settings))
        assertEquals(emptyList<Mode.Custom>(), viewModel.zustand.awaitFirst { !it.laedt }.modi)
    }

    @Test
    fun `a new mode is added, a changed one keeps its id`() = runTest {
        val viewModel = main.keep(OwnModesViewModel(settings))
        viewModel.speichern(null, " Als E-Mail ", "Schreib eine E-Mail.\n")
        val added = modes(1).single()
        assertEquals("Als E-Mail" to "Schreib eine E-Mail.", added.name to added.instruction)
        viewModel.speichern(added.id, "E-Mail kurz", "Schreib eine kurze E-Mail.")
        val changed = settings.settings.awaitFirst { it.customModes.single().name == "E-Mail kurz" }.customModes.single()
        assertEquals(added.id, changed.id)
    }

    @Test
    fun `name and instruction are required`() = runTest {
        val viewModel = main.keep(OwnModesViewModel(settings))
        viewModel.speichern(null, "  ", "Schreib eine E-Mail.")
        viewModel.speichern(null, "Als E-Mail", " \n")
        viewModel.speichern(null, "Liste", "Mach eine Liste.")
        assertEquals(listOf("Liste"), modes(1).map { it.name })
    }

    @Test
    fun `an adopted template is an ordinary own mode, each time a new one`() = runTest {
        val viewModel = main.keep(OwnModesViewModel(settings))
        suspend fun adopt() = CompletableDeferred<String>().also { id ->
            viewModel.uebernehmen("Kurzfassung", "Fasse zusammen.") { id.complete(it) }
        }.await()
        val opened = listOf(adopt(), adopt())
        assertEquals(opened, modes(2).map { it.id })
    }

    @Test
    fun `deleting removes the mode`() = runTest {
        val mode = Mode.Custom("custom-1", "Liste", "Mach eine Liste.")
        settings.saveCustomMode(mode)
        main.keep(OwnModesViewModel(settings)).loeschen(mode.id)
        modes(0)
    }
}
