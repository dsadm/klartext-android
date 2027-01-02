package de.dsadm.klartext.ui.dictations

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.KeptDictations
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.testing.MainDispatcherExtension
import de.dsadm.klartext.testing.ReversingSealer
import de.dsadm.klartext.testing.awaitFirst
import de.dsadm.klartext.testing.testSettings
import de.dsadm.klartext.text.Fallback
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class KeptDictationsViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val speech = FloatArray(16_000) { (0.3 * sin(2 * PI * 220 * it / 16_000)).toFloat() }
    private val settings by lazy { testSettings(dir) }
    private val kept by lazy { KeptDictations(dir, ReversingSealer) }
    private val history by lazy { HistoryStore(dir, ReversingSealer) }
    private val errors = mutableListOf<Throwable>()
    private var recognizer: SpeechRecognizer? = SpeechRecognizer { "Hallo Welt" }
    private var client = ChatClient { _, _ -> "Guten Tag, Welt." }

    private suspend fun viewModel(modeId: String = "WOERTLICH"): Pair<KeptDictationsViewModel, String> {
        kept.keep(speech, modeId)
        val vm = main.keep(
            KeptDictationsViewModel(
                kept,
                { recognizer },
                Klartext(settings::current, { client }, { errors += it }, cpu = Dispatchers.Unconfined),
                settings,
                history,
                { errors += it },
            ),
        )
        return vm to vm.zustand.awaitFirst { it.diktate.isNotEmpty() }.diktate.single().id
    }

    @Test
    fun `another try shows the text and deletes the recording, without a history if that is off`() = runTest {
        val (vm, id) = viewModel()
        vm.nochmal(id)
        val done = vm.zustand.awaitFirst { it.texte.isNotEmpty() && it.arbeitetAn == null }
        assertEquals(listOf("Hallo Welt"), done.texte.values.toList())
        assertEquals(listOf("$id.txt"), File(dir, "dictations").list()!!.toList())
        history.refresh()
        assertEquals(0, history.entries.value!!.size)
    }

    @Test
    fun `a text that looked invented is written when the user asks again`() = runTest {
        recognizer = SpeechRecognizer { "Bitte abonnieren!" }
        val (vm, id) = viewModel()
        vm.nochmal(id)
        assertEquals(listOf("Bitte abonnieren!"), vm.zustand.awaitFirst { it.texte.isNotEmpty() && it.arbeitetAn == null }.texte.values.toList())
    }

    @Test
    fun `it writes in the mode of the Diktat and remembers the text if the history is on`() = runTest {
        settings.setProvider(ProviderConfig(ProviderKind.OPENAI))
        settings.setHistoryEnabled(true)
        val (vm, id) = viewModel("SAUBER")
        vm.nochmal(id)
        assertEquals(listOf("Guten Tag, Welt."), vm.zustand.awaitFirst { it.texte.isNotEmpty() && it.arbeitetAn == null }.texte.values.toList())
        history.refresh()
        assertEquals(listOf("Guten Tag, Welt." to "SAUBER"), history.entries.value!!.map { it.text to it.modeId })
    }

    @Test
    fun `a deleted mode falls back to the default one, a failing provider to the verbatim text`() = runTest {
        settings.setProvider(ProviderConfig(ProviderKind.OPENAI))
        settings.setDefaultMode(Mode.SAUBER)
        client = ChatClient { _, _ -> throw ProviderException(ProviderError.Network) }
        val (vm, id) = viewModel("custom-weg")
        vm.nochmal(id)
        val done = vm.zustand.awaitFirst { it.texte.isNotEmpty() && it.arbeitetAn == null }
        assertEquals(listOf("Hallo Welt"), done.texte.values.toList())
        assertEquals(Fallback.Provider(ProviderError.Network), done.rueckfaelle[id])
    }

    @Test
    fun `without the speech model the recording stays`() = runTest {
        recognizer = null
        val (vm, id) = viewModel()
        vm.nochmal(id)
        assertEquals(1, vm.zustand.awaitFirst { it.misserfolg == Misserfolg.MODELL_FEHLT }.diktate.size)
    }

    @Test
    fun `a recognizer that fails again is noted and the recording stays`() = runTest {
        recognizer = SpeechRecognizer { error("onnx") }
        val (vm, id) = viewModel()
        vm.nochmal(id)
        val after = vm.zustand.awaitFirst { it.misserfolg == Misserfolg.FEHLER }
        assertEquals(1, after.diktate.size)
        assertEquals(1, errors.size)
    }

    @Test
    fun `nothing heard keeps the recording`() = runTest {
        recognizer = SpeechRecognizer { " " }
        val (vm, id) = viewModel()
        vm.nochmal(id)
        assertEquals(1, vm.zustand.awaitFirst { it.misserfolg == Misserfolg.NICHTS_GEHOERT }.diktate.size)
    }

    @Test
    fun `deleting removes it`() = runTest {
        val (vm, id) = viewModel()
        vm.loeschen(id)
        vm.zustand.awaitFirst { it.diktate.isEmpty() && !it.laedt }
        assertEquals(0, File(dir, "dictations").listFiles().orEmpty().size)
    }

    @Test
    fun `a history that can't be written does not turn success into failure`() = runTest {
        settings.setHistoryEnabled(true)
        // A folder where the history file should be.
        File(dir, "history.bin/x").mkdirs()
        File(dir, "history.bin.tmp").mkdirs()
        val (vm, id) = viewModel()
        vm.nochmal(id)
        val done = vm.zustand.awaitFirst { it.texte.isNotEmpty() && it.arbeitetAn == null }
        assertEquals(null, done.misserfolg)
        assertEquals(1, errors.size)
    }
}
