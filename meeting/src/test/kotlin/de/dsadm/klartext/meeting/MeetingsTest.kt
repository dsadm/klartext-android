package de.dsadm.klartext.meeting

import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingProgress
import de.dsadm.klartext.stt.meeting.MeetingStage
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.MeetingTranscription
import de.dsadm.klartext.stt.meeting.SpeakerTurn
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.IOException

class MeetingsTest {
    /** Meetings on "disk": an Aufnahme, an Abschrift, or an Abschrift that can't be read any more. */
    private class MemoryArchive : MeetingArchive {
        val meetings = mutableMapOf<String, Meeting>()
        val transcripts = mutableMapOf<String, MeetingTranscript?>()
        val summaries = mutableMapOf<String, MeetingSummary>()
        /** What was written, in order: "save m", "delete audio m". */
        val writes = mutableListOf<String>()
        /** Set to hold the next save until the test completes it; later saves go through. */
        var saveGate: CompletableDeferred<Unit>? = null
        var saveFails = false

        fun add(id: String, audio: Boolean = true, transcript: MeetingTranscript? = null, unreadable: Boolean = false) {
            meetings[id] = Meeting(id, startedAt = 0, durationMillis = 60_000, sampleRate = 16_000, hasAudio = audio, hasTranscript = transcript != null || unreadable)
            if (transcript != null || unreadable) transcripts[id] = transcript
        }

        fun hasAudio(id: String) = meetings[id]?.hasAudio == true

        override suspend fun list(recordingActive: Boolean) = meetings.values.toList()
        override suspend fun find(id: String) = meetings[id]
        override suspend fun transcript(id: String) = transcripts[id]
        override suspend fun saveTranscript(id: String, transcript: MeetingTranscript) {
            saveGate?.also { saveGate = null }?.await()
            if (saveFails) throw IOException("disk full")
            transcripts[id] = transcript
            meetings[id] = meetings.getValue(id).copy(hasTranscript = true)
            writes += "save $id"
        }
        override suspend fun summary(id: String) = summaries[id]
        override suspend fun saveSummary(id: String, summary: MeetingSummary) {
            summaries[id] = summary
        }
        override suspend fun deleteAudio(id: String) {
            meetings[id] = meetings.getValue(id).copy(hasAudio = false)
            writes += "delete audio $id"
        }
        override suspend fun delete(id: String) {
            meetings -= id
            transcripts -= id
        }
    }

    private val archive = MemoryArchive()
    private val errors = mutableListOf<Throwable>()
    private var keepAudio = false

    private fun meetings(
        transcribe: (Meeting, Int?) -> Flow<MeetingTranscription> = { _, _ -> emptyFlow() },
    ) = Meetings(
        archive = archive,
        transcribe = transcribe,
        klartext = Klartext(settings = { DictationSettings() }, chatClient = { error("Wörtlich never asks the Anbieter") }, recordError = { errors += it }, cpu = Dispatchers.Unconfined),
        keepAudio = { keepAudio },
        recordError = { errors += it },
        now = { 1_000 },
    )

    private val abschrift = MeetingTranscript(listOf(SpeakerTurn(0, "Hallo.")), createdAt = 5)

    @Test
    fun `a saved Zusammenfassung opens with its Abschrift`() = runTest {
        archive.add("m", audio = false, transcript = abschrift)
        archive.summaries["m"] = MeetingSummary("Gut.", 6)
        assertEquals(MeetingSummary("Gut.", 6), (meetings().open("m") as Opened.Transcribed).summary)
    }

    @Test
    fun `a meeting that is gone opens as gone`() = runTest {
        assertEquals(Opened.Gone, meetings().open("weg"))
    }

    @Test
    fun `a meeting with only its Aufnahme is ready to transcribe`() = runTest {
        archive.add("m")
        assertEquals(Opened.Ready(archive.meetings.getValue("m")), meetings().open("m"))
    }

    @Test
    fun `an unreadable Abschrift without its Aufnahme opens as unreadable`() = runTest {
        archive.add("m", audio = false, unreadable = true)
        assertEquals(Opened.Unreadable(archive.meetings.getValue("m")), meetings().open("m"))
    }

    @Test
    fun `an unreadable Abschrift with its Aufnahme can be transcribed again`() = runTest {
        archive.add("m", unreadable = true)
        assertEquals(Opened.Ready(archive.meetings.getValue("m")), meetings().open("m"))
    }

    @Test
    fun `a meeting without Aufnahme and Abschrift opens as gone`() = runTest {
        archive.add("m", audio = false)
        assertEquals(Opened.Gone, meetings().open("m"))
    }

    @Test
    fun `a readable Abschrift opens transcribed`() = runTest {
        archive.add("m", audio = false, transcript = abschrift)
        assertEquals(Opened.Transcribed(archive.meetings.getValue("m"), abschrift), meetings().open("m"))
    }

    @Test
    fun `an Aufnahme left over next to a readable Abschrift goes when Audio behalten is off`() = runTest {
        archive.add("m", transcript = abschrift)
        val opened = meetings().open("m")
        assertEquals(false, archive.hasAudio("m"))
        assertEquals(Opened.Transcribed(archive.meetings.getValue("m"), abschrift), opened)
    }

    @Test
    fun `an Aufnahme next to a readable Abschrift stays when Audio behalten is on`() = runTest {
        keepAudio = true
        archive.add("m", transcript = abschrift)
        val opened = meetings().open("m")
        assertEquals(true, archive.hasAudio("m"))
        assertEquals(Opened.Transcribed(archive.meetings.getValue("m"), abschrift), opened)
    }

    @Test
    fun `with Audio behalten off the list drops Aufnahmen that have a readable Abschrift`() = runTest {
        archive.add("lesbar", transcript = abschrift)
        archive.add("unlesbar", unreadable = true)
        archive.add("neu")
        val list = meetings().list(recordingActive = false)
        assertEquals(mapOf("lesbar" to false, "unlesbar" to true, "neu" to true), list.associate { it.id to it.hasAudio })
        assertEquals(listOf(false, true, true), listOf("lesbar", "unlesbar", "neu").map(archive::hasAudio))
    }

    @Test
    fun `with Audio behalten on the list keeps every Aufnahme`() = runTest {
        keepAudio = true
        archive.add("lesbar", transcript = abschrift)
        val list = meetings().list(recordingActive = false)
        assertEquals(true, list.single().hasAudio)
        assertEquals(true, archive.hasAudio("lesbar"))
    }

    private val progress = MeetingProgress(MeetingStage.TRANSCRIBING, 0.5f)

    private fun done(vararg turns: SpeakerTurn): (Meeting, Int?) -> Flow<MeetingTranscription> =
        { _, _ -> flowOf(MeetingTranscription.Working(progress), MeetingTranscription.Done(turns.toList())) }

    @Test
    fun `a finished transcription is cleaned up per turn, merged per Sprecher and saved`() = runTest {
        archive.add("m")
        val meeting = archive.meetings.getValue("m")
        val steps = meetings(
            done(
                SpeakerTurn(0, "Wir treffen uns um 9 Uhr 30."),
                SpeakerTurn(0, "Im Büro."),
                SpeakerTurn(1, "Gut."),
            ),
        ).transcribe(meeting, speakers = 2).toList()

        val saved = MeetingTranscript(listOf(SpeakerTurn(0, "Wir treffen uns um 9:30 Uhr. Im Büro."), SpeakerTurn(1, "Gut.")), createdAt = 1_000)
        assertEquals(
            listOf(Step.Working(progress), Step.Saving, Step.Done(meeting.copy(hasAudio = false, hasTranscript = true), saved)),
            steps,
        )
        assertEquals(saved, archive.transcripts["m"])
    }

    @Test
    fun `with Audio behalten off the Aufnahme goes only after the Abschrift is saved`() = runTest {
        archive.add("m")
        meetings(done(SpeakerTurn(0, "Hallo."))).transcribe(archive.meetings.getValue("m"), null).toList()
        assertEquals(listOf("save m", "delete audio m"), archive.writes)
    }

    @Test
    fun `with Audio behalten on the Aufnahme stays after the Abschrift`() = runTest {
        keepAudio = true
        archive.add("m")
        val last = meetings(done(SpeakerTurn(0, "Hallo."))).transcribe(archive.meetings.getValue("m"), null).toList().last()
        assertEquals(listOf("save m"), archive.writes)
        assertEquals(true, (last as Step.Done).meeting.hasAudio)
    }

    @Test
    fun `nothing left after Klartext fails with no speech and keeps the Aufnahme`() = runTest {
        archive.add("m")
        val last = meetings(done(SpeakerTurn(0, "Untertitel im Auftrag des ZDF, 2021"))).transcribe(archive.meetings.getValue("m"), null).toList().last()
        assertEquals(Step.Failed(MeetingTranscription.Failure.NO_SPEECH), last)
        assertEquals(emptyList<String>(), archive.writes)
        assertEquals(true, archive.hasAudio("m"))
    }

    @Test
    fun `a known failure of the transcription passes through`() = runTest {
        archive.add("m")
        val steps = meetings { _, _ -> flowOf(MeetingTranscription.Failed(MeetingTranscription.Failure.SPEAKER_MODELS_MISSING)) }
            .transcribe(archive.meetings.getValue("m"), null).toList()
        assertEquals(listOf(Step.Failed(MeetingTranscription.Failure.SPEAKER_MODELS_MISSING)), steps)
    }

    @Test
    fun `an unexpected error is recorded, fails without reason and keeps the Aufnahme`() = runTest {
        archive.add("m")
        val boom = IllegalStateException("onnx")
        val steps = meetings { _, _ -> flow { emit(MeetingTranscription.Working(progress)); throw boom } }
            .transcribe(archive.meetings.getValue("m"), null).toList()
        assertEquals(listOf(Step.Working(progress), Step.Failed(null)), steps)
        assertEquals(listOf<Throwable>(boom), errors)
        assertEquals(true, archive.hasAudio("m"))
    }

    @Test
    fun `cancelling before saving leaves nothing saved and keeps the Aufnahme`() = runTest {
        archive.add("m")
        val steps = mutableListOf<Step>()
        val job = backgroundScope.launch {
            meetings { _, _ -> flow { emit(MeetingTranscription.Working(progress)); awaitCancellation() } }
                .transcribe(archive.meetings.getValue("m"), null).toList(steps)
        }
        runCurrent()
        job.cancel()
        runCurrent()
        assertEquals(listOf<Step>(Step.Working(progress)), steps)
        assertEquals(emptyList<String>(), archive.writes)
        assertEquals(true, archive.hasAudio("m"))
    }

    @Test
    fun `cancelling while saving still saves the Abschrift and lets the Aufnahme go`() = runTest {
        archive.add("m")
        val gate = CompletableDeferred<Unit>()
        archive.saveGate = gate
        val steps = mutableListOf<Step>()
        val job = backgroundScope.launch {
            meetings(done(SpeakerTurn(0, "Hallo."))).transcribe(archive.meetings.getValue("m"), null).toList(steps)
        }
        runCurrent()
        assertEquals(Step.Saving, steps.last())
        job.cancel()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("save m", "delete audio m"), archive.writes)
        assertEquals(false, archive.hasAudio("m"))
    }

    @Test
    fun `given names are saved with the Abschrift`() = runTest {
        archive.add("m", audio = false, transcript = abschrift)
        val named = abschrift.renamed(0, "Anna")
        assertEquals(true, meetings().saveNames(archive.meetings.getValue("m"), named))
        assertEquals(named, archive.transcripts["m"])
    }

    @Test
    fun `two renames in a row leave the last one on disk`() = runTest {
        archive.add("m", audio = false, transcript = abschrift)
        val meetings = meetings()
        val meeting = archive.meetings.getValue("m")
        val anna = abschrift.renamed(0, "Anna")
        val berta = anna.renamed(0, "Berta")
        val gate = CompletableDeferred<Unit>()
        archive.saveGate = gate
        backgroundScope.launch { meetings.saveNames(meeting, anna) }
        runCurrent()
        backgroundScope.launch { meetings.saveNames(meeting, berta) }
        runCurrent()
        // The first save is still held; release it and let both finish.
        gate.complete(Unit)
        runCurrent()
        assertEquals(berta, archive.transcripts["m"])
    }

    @Test
    fun `a name that can't be saved is recorded and doesn't throw`() = runTest {
        archive.add("m", audio = false, transcript = abschrift)
        archive.saveFails = true
        val saved = meetings().saveNames(archive.meetings.getValue("m"), abschrift.renamed(0, "Anna"))
        assertEquals(false, saved)
        assertEquals(listOf("disk full"), errors.map { it.message })
        assertEquals(abschrift, archive.transcripts["m"])
    }

    @Test
    fun `a deleted meeting is gone`() = runTest {
        archive.add("m", transcript = abschrift)
        val meetings = meetings()
        meetings.delete("m")
        assertEquals(Opened.Gone, meetings.open("m"))
    }

    @Test
    fun `leaving the screen doesn't drop a name waiting to be saved`() = runTest {
        archive.add("m", audio = false, transcript = abschrift)
        val meetings = meetings()
        val meeting = archive.meetings.getValue("m")
        val anna = abschrift.renamed(0, "Anna")
        val berta = anna.renamed(0, "Berta")
        val gate = CompletableDeferred<Unit>()
        archive.saveGate = gate
        backgroundScope.launch { meetings.saveNames(meeting, anna) }
        runCurrent()
        val waiting = backgroundScope.launch { meetings.saveNames(meeting, berta) }
        runCurrent()
        waiting.cancel()
        gate.complete(Unit)
        runCurrent()
        assertEquals(berta, archive.transcripts["m"])
    }
}
