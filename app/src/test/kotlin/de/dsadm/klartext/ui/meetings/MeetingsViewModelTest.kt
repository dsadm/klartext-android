package de.dsadm.klartext.ui.meetings

import de.dsadm.klartext.meeting.MeetingControl
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.SpeakerTurn
import de.dsadm.klartext.testing.MainDispatcherExtension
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

class MeetingsViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }
    private val archive = MemoryArchive()
    private val control = object : MeetingControl {
        val calls = mutableListOf<String>()
        override fun start() {
            calls += "start"
        }
        override fun stop() {
            calls += "stop"
        }
    }

    private fun viewModel() = main.keep(MeetingsViewModel(control, meetings(archive, settings), settings))

    @Test
    fun `start and stop go to the recording service`() = runTest {
        val vm = viewModel()
        vm.starten()
        vm.beenden()
        assertEquals(listOf("start", "stop"), control.calls)
    }

    @Test
    fun `a deleted meeting leaves the list`() = runTest {
        archive.add("a")
        archive.add("b")
        val vm = viewModel()
        backgroundScope.launch { vm.zustand.collect {} }
        vm.zustand.awaitFirst { it.meetings.size == 2 }

        vm.loeschen("a")

        assertEquals(listOf("b"), vm.zustand.awaitFirst { it.meetings.size == 1 }.meetings.map { it.id })
    }

    @Test
    fun `switching Audio behalten off lets transcribed Aufnahmen go`() = runTest {
        settings.setKeepMeetingAudio(true)
        archive.add("m", audio = true, transcript = MeetingTranscript(listOf(SpeakerTurn(0, "Hallo.")), createdAt = 1))
        val vm = viewModel()
        backgroundScope.launch { vm.zustand.collect {} }
        vm.zustand.awaitFirst { it.audioBehalten && it.meetings.isNotEmpty() }
        assertEquals(true, archive.hasAudio("m"))

        vm.audioBehalten(false)

        vm.zustand.awaitFirst { !it.audioBehalten && it.meetings.singleOrNull()?.hasAudio == false }
        assertFalse(settings.settings.first().keepMeetingAudio)
        assertFalse(archive.hasAudio("m"))
    }
}
