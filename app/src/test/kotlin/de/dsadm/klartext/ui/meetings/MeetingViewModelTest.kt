package de.dsadm.klartext.ui.meetings

import androidx.lifecycle.viewModelScope
import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.meeting.Summaries
import de.dsadm.klartext.meeting.SummaryFailure
import de.dsadm.klartext.stt.meeting.MeetingProgress
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingStage
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.MeetingTranscription
import de.dsadm.klartext.stt.meeting.SpeakerTurn
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.testing.MainDispatcherExtension
import de.dsadm.klartext.testing.awaitFirst
import de.dsadm.klartext.testing.testSettings
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File

class MeetingViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }
    private val archive = MemoryArchive().apply { add("m") }
    private val speech = FakeModelFiles(ready = true)
    private val speakers = FakeModelFiles(ready = true, totalBytes = 99)
    private val errors = mutableListOf<Throwable>()

    private val heard = flowOf<MeetingTranscription>(MeetingTranscription.Done(listOf(SpeakerTurn(0, "Hallo zusammen"))))

    private val asked = mutableListOf<String>()
    private var answer: suspend () -> String = { "Zusammenfassung\nAlles gut." }

    private fun viewModel(transcription: kotlinx.coroutines.flow.Flow<MeetingTranscription> = heard) = MeetingViewModel(
        meetings(archive, settings, errors) { _, _ -> transcription },
        MeetingModels(speech, speakers),
        Summaries(
            archive,
            settings::current,
            chatClient = { ChatClient { _, user -> asked += user; answer() } },
            recordError = { errors += it },
            now = { 9 },
        ),
        settings,
    )

    private val namen = listOf("Sprecher 1", "Sprecher 2")
    private val alt = MeetingSummary("Alt.", 1)

    /** A Meeting that is transcribed, maybe summarized before, with OpenAI set up. */
    private suspend fun transcribed(summary: MeetingSummary? = null): MeetingViewModel {
        settings.setProvider(ProviderConfig(ProviderKind.OPENAI))
        archive.add("m", audio = false, transcript = MeetingTranscript(listOf(SpeakerTurn(0, "Hallo zusammen")), 5))
        summary?.let { archive.summaries["m"] = it }
        val vm = main.keep(viewModel())
        vm.open("m")
        vm.seite.awaitFirst { it.zustand is MeetingZustand.Abschrift }
        return vm
    }

    /**
     * Waits until everything started in [vm] has ended. The page shows a result a moment before its
     * job ends, and a tap in between counts as a double tap. In the app both happen in one go on the
     * main thread; here the work runs on the threads of the DataStore.
     */
    private suspend fun settled(vm: MeetingViewModel) = vm.viewModelScope.coroutineContext.job.children.forEach { it.join() }

    @Test
    fun `nothing is summarized or sent by itself, and a saved summary shows`() = runTest {
        val vm = transcribed(alt)
        assertEquals(Zusammenfassung(alt), vm.seite.value.zusammenfassung)
        assertEquals(0, asked.size)
    }

    @Test
    fun `the first time it asks, and only consent sends the transcript`() = runTest {
        val vm = transcribed()
        vm.zusammenfassen(namen)
        vm.seite.awaitFirst { it.zusammenfassung.frage == ProviderConfig(ProviderKind.OPENAI) }
        settled(vm)
        vm.ablehnen()
        assertEquals(Zusammenfassung(), vm.seite.value.zusammenfassung)
        assertEquals(0, asked.size)

        vm.zusammenfassen(namen)
        vm.seite.awaitFirst { it.zusammenfassung.frage != null }
        settled(vm)
        vm.zustimmen(namen)
        val done = vm.seite.awaitFirst { it.zusammenfassung.text != null }.zusammenfassung
        assertEquals(Zusammenfassung(MeetingSummary("Zusammenfassung\nAlles gut.", 9)), done)
        assertEquals(listOf("Sprecher 1: Hallo zusammen"), asked)

        // Agreed once: no further question.
        settled(vm)
        answer = { "Neu." }
        vm.zusammenfassen(namen)
        vm.seite.awaitFirst { it.zusammenfassung.text?.text == "Neu." }
    }

    @Test
    fun `a failed new summary keeps the earlier one and says why`() = runTest {
        val vm = transcribed(alt)
        settings.allowMeetings(ProviderConfig(ProviderKind.OPENAI))
        answer = { throw ProviderException(ProviderError.Network) }
        vm.zusammenfassen(namen)
        val now = vm.seite.awaitFirst { it.zusammenfassung.fehler != null }.zusammenfassung
        assertEquals(Zusammenfassung(alt, fehler = SummaryFailure.Provider(ProviderError.Network)), now)
    }

    @Test
    fun `cancelling a summary keeps the earlier one`() = runTest {
        val vm = transcribed(alt)
        settings.allowMeetings(ProviderConfig(ProviderKind.OPENAI))
        answer = { awaitCancellation() }
        vm.zusammenfassen(namen)
        vm.seite.awaitFirst { it.zusammenfassung.laeuft }
        vm.zusammenfassungAbbrechen()
        assertEquals(Zusammenfassung(alt), vm.seite.value.zusammenfassung)
        assertEquals(alt, archive.summaries["m"])
    }

    private suspend fun opened(transcription: kotlinx.coroutines.flow.Flow<MeetingTranscription> = heard): MeetingViewModel {
        val vm = main.keep(viewModel(transcription))
        vm.open("m")
        vm.seite.awaitFirst { it.zustand == MeetingZustand.Bereit }
        return vm
    }

    @Test
    fun `without Parakeet it asks for the speech model`() = runTest {
        speech.status.value = ModelStatus.NotLoaded
        val vm = opened()
        vm.abschreiben()
        vm.seite.awaitFirst { it.zustand == MeetingZustand.BrauchtSprachmodell }
    }

    @Test
    fun `without the speaker models it asks for them, then transcribes once they are there`() = runTest {
        speakers.status.value = ModelStatus.NotLoaded
        val vm = opened()
        vm.abschreiben()
        val asking = vm.seite.awaitFirst { it.zustand is MeetingZustand.BrauchtSprechermodelle }.zustand
        assertEquals(MeetingZustand.BrauchtSprechermodelle(ModelStatus.NotLoaded, 99), asking)

        vm.modelleLaden()
        speakers.status.value = ModelStatus.Downloading(10, 99)
        vm.seite.awaitFirst { (it.zustand as? MeetingZustand.BrauchtSprechermodelle)?.status is ModelStatus.Downloading }
        speakers.status.value = ModelStatus.Ready

        val done = vm.seite.awaitFirst { it.zustand is MeetingZustand.Abschrift }.zustand as MeetingZustand.Abschrift
        assertEquals(1, speakers.downloads)
        assertEquals("Hallo zusammen", done.transcript.turns.single().text)
    }

    @Test
    fun `cancelling a transcription goes back to ready`() = runTest {
        val vm = opened(
            flow {
                emit(MeetingTranscription.Working(MeetingProgress(MeetingStage.TRANSCRIBING, 0.3f)))
                awaitCancellation()
            },
        )
        vm.abschreiben()
        vm.seite.awaitFirst { (it.zustand as? MeetingZustand.Arbeitet)?.progress != null }

        vm.abbrechen()

        assertEquals(MeetingZustand.Bereit, vm.seite.value.zustand)
        assertTrue(archive.hasAudio("m"))
    }

    @Test
    fun `a name that can't be saved is said once`() = runTest {
        val vm = opened()
        vm.abschreiben()
        vm.seite.awaitFirst { it.zustand is MeetingZustand.Abschrift }
        archive.saveFails = true

        vm.umbenennen(0, "Anna")

        val seite = vm.seite.awaitFirst { it.nameNichtGespeichert }
        assertEquals("Anna", (seite.zustand as MeetingZustand.Abschrift).transcript.names[0])
        vm.meldungGesehen()
        assertFalse(vm.seite.value.nameNichtGespeichert)
    }

    @Test
    fun `a saved name stays on disk`() = runTest {
        val vm = opened()
        vm.abschreiben()
        vm.seite.awaitFirst { it.zustand is MeetingZustand.Abschrift }

        vm.umbenennen(0, "Anna")

        vm.seite.awaitFirst { archive.transcripts["m"]?.names?.get(0) == "Anna" }
        assertFalse(vm.seite.value.nameNichtGespeichert)
        assertEquals(emptyList<Throwable>(), errors)
    }
}
