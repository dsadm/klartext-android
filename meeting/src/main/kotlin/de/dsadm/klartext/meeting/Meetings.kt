package de.dsadm.klartext.meeting

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingProgress
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.MeetingTranscription
import de.dsadm.klartext.stt.meeting.SpeakerTurn
import de.dsadm.klartext.stt.meeting.SpeakerTurns
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What a saved Meeting opens as. */
sealed interface Opened {
    data object Gone : Opened
    data class Ready(val meeting: Meeting) : Opened
    data class Unreadable(val meeting: Meeting) : Opened
    data class Transcribed(val meeting: Meeting, val transcript: MeetingTranscript, val summary: MeetingSummary? = null) : Opened
}

/** One step of turning an Aufnahme into a saved Abschrift. */
sealed interface Step {
    data class Working(val progress: MeetingProgress) : Step
    data object Saving : Step
    data class Done(val meeting: Meeting, val transcript: MeetingTranscript) : Step
    data class Failed(val reason: MeetingTranscription.Failure?) : Step
}

/**
 * Everything from "Meeting chosen" to "Abschrift saved": opening, transcribing, Klartext per
 * turn, saving, renaming Sprecher and tidying the list. Holds the one rule for the Aufnahme
 * (see [dropAudioIfTranscribed]). Switches threads nowhere itself: [archive] and [transcribe]
 * move off the caller's thread.
 *
 * @param transcribe The raw transcription of a Meeting's Aufnahme, with a fixed number of
 *   Sprecher or null to find it.
 * @param keepAudio The setting Audio behalten, read whenever the rule applies.
 */
class Meetings(
    private val archive: MeetingArchive,
    transcribe: (Meeting, speakers: Int?) -> Flow<MeetingTranscription>,
    private val klartext: Klartext,
    private val keepAudio: suspend () -> Boolean,
    private val recordError: (Throwable) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val transcriber = transcribe
    private val saving = Mutex()

    /** All saved Meetings; with Audio behalten off, Aufnahmen whose Abschrift is readable go on the way. */
    suspend fun list(recordingActive: Boolean): List<Meeting> {
        val meetings = archive.list(recordingActive)
        if (keepAudio()) return meetings
        return meetings.map { meeting ->
            if (meeting.hasAudio && meeting.hasTranscript) dropAudioIfTranscribed(meeting, archive.transcript(meeting.id), keep = false) else meeting
        }
    }

    /** An unreadable Abschrift next to its Aufnahme opens [Opened.Ready]: it can be transcribed again. */
    suspend fun open(id: String): Opened {
        val meeting = archive.find(id) ?: return Opened.Gone
        val transcript = if (meeting.hasTranscript) archive.transcript(id) else null
        if (transcript != null) {
            return Opened.Transcribed(dropAudioIfTranscribed(meeting, transcript, keepAudio()), transcript, archive.summary(id))
        }
        return when {
            meeting.hasAudio -> Opened.Ready(meeting)
            meeting.hasTranscript -> Opened.Unreadable(meeting)
            else -> Opened.Gone
        }
    }

    /**
     * Transcribes [meeting] and saves the Abschrift. Cancelling before [Step.Saving] keeps the
     * Aufnahme and saves nothing; from [Step.Saving] on, saving and the Aufnahme rule finish
     * anyway. Unexpected errors are recorded and end in [Step.Failed] without a reason.
     */
    fun transcribe(meeting: Meeting, speakers: Int?): Flow<Step> = transcriber(meeting, speakers)
        .transform { step ->
            when (step) {
                is MeetingTranscription.Working -> emit(Step.Working(step.progress))
                is MeetingTranscription.Failed -> emit(Step.Failed(step.reason))
                is MeetingTranscription.Done -> {
                    emit(Step.Saving)
                    // Not cancellable: leaving now must neither lose the Abschrift nor leave it
                    // saved with the Aufnahme still there.
                    emit(withContext(NonCancellable) { finish(meeting, step.turns) })
                }
            }
        }
        .catch { e ->
            if (e is CancellationException || e !is Exception) throw e
            recordError(e)
            emit(Step.Failed(null))
        }

    /** Same clean-up as a Diktat in Wörtlich, per turn; then save and let the Aufnahme go. */
    private suspend fun finish(meeting: Meeting, turns: List<SpeakerTurn>): Step {
        val cleaned = SpeakerTurns.merge(
            turns.map { SpeakerTurn(it.speaker, klartext.of(it.text, Mode.WOERTLICH)?.text.orEmpty()) },
        )
        if (cleaned.isEmpty()) return Step.Failed(MeetingTranscription.Failure.NO_SPEECH)
        // Read before saving: once the Abschrift is on disk, nothing may fail before the Aufnahme rule.
        val keep = keepAudio()
        val transcript = MeetingTranscript(cleaned, createdAt = now())
        archive.saveTranscript(meeting.id, transcript)
        return Step.Done(dropAudioIfTranscribed(meeting.copy(hasTranscript = true), transcript, keep), transcript)
    }

    /**
     * Saves an Abschrift whose Sprecher were renamed. Saves run one after another, so the last
     * name always wins on disk, and leaving the screen doesn't drop a name that already shows.
     * A failed save is recorded and returns false: the name still shows, it just isn't saved.
     */
    suspend fun saveNames(meeting: Meeting, transcript: MeetingTranscript): Boolean =
        try {
            withContext(NonCancellable) { saving.withLock { archive.saveTranscript(meeting.id, transcript) } }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e)
            false
        }

    suspend fun delete(id: String) = archive.delete(id)

    /**
     * The one rule for the Aufnahme: it goes only once a readable Abschrift is saved, unless
     * Audio behalten ([keep]) is on. Covers an Aufnahme left over from a crash between saving and
     * deleting, and one kept while Audio behalten was on.
     */
    private suspend fun dropAudioIfTranscribed(meeting: Meeting, transcript: MeetingTranscript?, keep: Boolean): Meeting {
        if (!meeting.hasAudio || transcript == null || keep) return meeting
        archive.deleteAudio(meeting.id)
        return meeting.copy(hasAudio = false)
    }
}
