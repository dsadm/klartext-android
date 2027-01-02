package de.dsadm.klartext.ui.meetings

import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.meeting.MeetingArchive
import de.dsadm.klartext.meeting.Meetings
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.MeetingTranscription
import de.dsadm.klartext.stt.model.ModelFiles
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import java.io.IOException

/** Meetings on "disk", in memory. */
class MemoryArchive : MeetingArchive {
    val meetings = mutableMapOf<String, Meeting>()
    val transcripts = mutableMapOf<String, MeetingTranscript?>()
    val summaries = mutableMapOf<String, MeetingSummary>()
    var saveFails = false

    fun add(id: String, audio: Boolean = true, transcript: MeetingTranscript? = null) {
        meetings[id] = Meeting(id, startedAt = 0, durationMillis = 60_000, sampleRate = 16_000, hasAudio = audio, hasTranscript = transcript != null)
        if (transcript != null) transcripts[id] = transcript
    }

    fun hasAudio(id: String) = meetings[id]?.hasAudio == true

    override suspend fun list(recordingActive: Boolean) = meetings.values.toList()
    override suspend fun find(id: String) = meetings[id]
    override suspend fun transcript(id: String) = transcripts[id]
    override suspend fun saveTranscript(id: String, transcript: MeetingTranscript) {
        if (saveFails) throw IOException("disk full")
        transcripts[id] = transcript
        meetings[id] = meetings.getValue(id).copy(hasTranscript = true)
    }
    override suspend fun summary(id: String) = summaries[id]
    override suspend fun saveSummary(id: String, summary: MeetingSummary) {
        if (saveFails) throw IOException("disk full")
        summaries[id] = summary
    }
    override suspend fun deleteAudio(id: String) {
        meetings[id] = meetings.getValue(id).copy(hasAudio = false)
    }
    override suspend fun delete(id: String) {
        meetings -= id
        transcripts -= id
    }
}

/** A model download that the test drives through [status]. */
class FakeModelFiles(ready: Boolean, override val totalBytes: Long = 42) : ModelFiles {
    override val status = MutableStateFlow(if (ready) ModelStatus.Ready else ModelStatus.NotLoaded)
    override val isReady get() = status.value == ModelStatus.Ready
    var downloads = 0
    override suspend fun startDownload() {
        downloads++
    }
    override fun observe(): Flow<ModelStatus> = status
}

fun meetings(
    archive: MeetingArchive,
    settings: SettingsRepository,
    errors: MutableList<Throwable> = mutableListOf(),
    transcribe: (Meeting, Int?) -> Flow<MeetingTranscription> = { _, _ -> emptyFlow() },
) = Meetings(
    archive = archive,
    transcribe = transcribe,
    klartext = Klartext(settings = { settings.settings.first() }, chatClient = { error("Wörtlich never asks the Anbieter") }, recordError = { errors += it }, cpu = Dispatchers.Unconfined),
    keepAudio = { settings.settings.first().keepMeetingAudio },
    recordError = { errors += it },
)
