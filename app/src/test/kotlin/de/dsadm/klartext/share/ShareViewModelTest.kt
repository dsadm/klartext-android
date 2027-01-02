package de.dsadm.klartext.share

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.stt.file.FileTranscription
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.testing.MainDispatcherExtension
import de.dsadm.klartext.testing.ReversingSealer
import de.dsadm.klartext.testing.awaitFirst
import de.dsadm.klartext.testing.testSettings
import de.dsadm.klartext.text.Klartext
import de.dsadm.klartext.ui.meetings.FakeModelFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ShareViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }
    private val history by lazy { HistoryStore(dir, ReversingSealer) }
    private val speech = FakeModelFiles(ready = true)
    private val vad = FakeModelFiles(ready = true, totalBytes = 7)
    private val errors = mutableListOf<Throwable>()

    /** The Anbieter; fails until a test lets it answer. */
    private var client = ChatClient { _, _ -> throw ProviderException(ProviderError.Unauthorized) }

    private val audio = object : SharedAudio {
        override val vad get() = this@ShareViewModelTest.vad
        override fun open(uri: android.net.Uri) = error("tests use startWith")
    }

    @Test
    fun `own modes can be chosen and name the text in the history`() = runTest {
        val email = Mode.Custom("custom-1", "Als E-Mail", "Mach daraus eine E-Mail.")
        settings.saveCustomMode(email)
        settings.setProvider(ProviderConfig(ProviderKind.OPENAI))
        settings.setHistoryEnabled(true)
        client = ChatClient { system, _ -> if ("Mach daraus eine E-Mail." in system) "Hallo Anna, bis morgen." else error(system) }
        val vm = viewModel()
        vm.startWith(heard)
        val ready = vm.zustand.awaitFirst { it is ShareZustand.Ready && it.text != null } as ShareZustand.Ready
        assertEquals(Mode.builtIn + email, ready.modes)
        vm.show(email)
        vm.zustand.awaitFirst { it is ShareZustand.Ready && it.mode == email && it.text == "Hallo Anna, bis morgen." }
        vm.used()
        assertEquals("Als E-Mail", history.entries.awaitFirst { !it.isNullOrEmpty() }!!.single().modeName)
    }

    private fun viewModel() = main.keep(ShareViewModel(
        audio = audio,
        speechModel = speech,
        settings = settings,
        klartext = Klartext(settings = { settings.settings.first() }, chatClient = { client }, recordError = { errors += it }, cpu = Dispatchers.Unconfined),
        history = history,
        crashLog = { errors += it },
    ))

    private val heard = AudioSource { flowOf(FileTranscription.Done("Hallo Welt")) }

    @Test
    fun `nothing shared says so`() = runTest {
        val vm = viewModel()
        vm.start(null)
        assertEquals(ShareZustand.NoAudio, vm.zustand.value)
    }

    @Test
    fun `without the pause model it asks, then transcribes once it is there`() = runTest {
        vad.status.value = ModelStatus.NotLoaded
        val vm = viewModel()
        vm.startWith(heard)
        assertEquals(ShareZustand.NeedsVad(ModelStatus.NotLoaded, 7), vm.zustand.awaitFirst { it is ShareZustand.NeedsVad })

        vm.loadVad()
        vad.status.value = ModelStatus.Ready

        val ready = vm.zustand.awaitFirst { it is ShareZustand.Ready && it.text != null } as ShareZustand.Ready
        assertEquals(1, vad.downloads)
        assertEquals(Mode.WOERTLICH, ready.mode)
        assertEquals("Hallo Welt", ready.text)
    }

    @Test
    fun `a rewrite that fell back is retried only after coming back from the provider settings`() = runTest {
        settings.setProvider(ProviderConfig(ProviderKind.entries.first { it.requiresKey }))
        val vm = viewModel()
        vm.startWith(heard)
        vm.zustand.awaitFirst { it is ShareZustand.Ready && it.text != null }
        vm.show(Mode.SAUBER)
        val fellBack = vm.zustand.awaitFirst { it is ShareZustand.Ready && it.mode == Mode.SAUBER && it.text != null } as ShareZustand.Ready
        assertNotNull(fellBack.fallback)

        client = ChatClient { _, _ -> "Hallo, Welt." }
        vm.retry() // not away: nothing happens
        assertEquals(fellBack, vm.zustand.value)

        vm.leavingToFix()
        vm.retry()
        val fixed = vm.zustand.awaitFirst { it is ShareZustand.Ready && it.text != null && it.fallback == null } as ShareZustand.Ready
        assertEquals(Mode.SAUBER, fixed.mode)
        assertEquals("Hallo, Welt.", fixed.text)
    }

    @Test
    fun `used text goes into the history only when it is on, and only once`() = runTest {
        val off = viewModel()
        off.startWith(heard)
        off.zustand.awaitFirst { it is ShareZustand.Ready && it.text != null }
        off.used()
        history.refresh()
        assertEquals(emptyList<HistoryEntry>(), history.entries.value)

        settings.setHistoryEnabled(true)
        val on = viewModel()
        on.startWith(heard)
        on.zustand.awaitFirst { it is ShareZustand.Ready && it.text != null }
        on.used()
        on.used()
        val entries = history.entries.awaitFirst { !it.isNullOrEmpty() }!!
        assertEquals(listOf("Hallo Welt" to HistoryEntry.Source.SHARE), entries.map { it.text to it.source })
    }

    @Test
    fun `audio too big for the memory counts as too long`() = runTest {
        val vm = viewModel()
        vm.startWith { flow { throw OutOfMemoryError("decoded audio") } }
        assertEquals(
            ShareZustand.Failed(FileTranscription.Failure.TOO_LONG),
            vm.zustand.awaitFirst { it is ShareZustand.Failed },
        )
        assertNull(errors.firstOrNull())
    }
}
