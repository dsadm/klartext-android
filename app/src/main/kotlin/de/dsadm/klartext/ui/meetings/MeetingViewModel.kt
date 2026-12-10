package de.dsadm.klartext.ui.meetings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.data.CrashLog
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.ime.TranscriptPolisher
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingProgress
import de.dsadm.klartext.stt.meeting.MeetingStore
import de.dsadm.klartext.stt.meeting.MeetingTranscriber
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.MeetingTranscription
import de.dsadm.klartext.stt.meeting.SpeakerTurn
import de.dsadm.klartext.stt.meeting.SpeakerTurns
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What the transcript screen of one meeting shows. */
sealed interface MeetingZustand {
    data object Laedt : MeetingZustand
    /** The meeting is gone (deleted meanwhile). */
    data object Weg : MeetingZustand
    /** A transcript was saved but can't be decrypted any more, and there is no audio to start over. */
    data object Unlesbar : MeetingZustand
    /** Audio is there, no transcript yet: the screen offers to transcribe. */
    data object Bereit : MeetingZustand
    /** Parakeet is missing; that is set up on the model screen. */
    data object BrauchtSprachmodell : MeetingZustand
    /** The speaker models are missing; the screen asks before it downloads them. */
    data class BrauchtSprechermodelle(val status: ModelStatus, val totalBytes: Long) : MeetingZustand
    /** [speichert]: the text is done and being saved; that can't be cancelled any more. */
    data class Arbeitet(val progress: MeetingProgress?, val speichert: Boolean = false) : MeetingZustand
    /** [grund] null: something unexpected. The audio is still there unless [grund] says it is gone. */
    data class Fehler(val grund: MeetingTranscription.Failure?) : MeetingZustand
    data class Abschrift(val transcript: MeetingTranscript) : MeetingZustand
}

data class MeetingSeite(
    val meeting: Meeting? = null,
    val zustand: MeetingZustand = MeetingZustand.Laedt,
    /** Fixed number of speakers, or null to find it automatically. */
    val sprecher: Int? = null,
)

/**
 * Transcribes one meeting with speakers and shows the result. The work runs in this ViewModel's
 * scope, so leaving the screen cancels it; the audio stays until a transcript is saved, then it is
 * deleted unless the user keeps meeting audio.
 */
@HiltViewModel
class MeetingViewModel @Inject constructor(
    private val store: MeetingStore,
    private val transcriber: MeetingTranscriber,
    private val speechModel: ModelStore,
    private val settings: SettingsRepository,
    private val crashLog: CrashLog,
) : ViewModel() {
    private val _seite = MutableStateFlow(MeetingSeite())
    val seite: StateFlow<MeetingSeite> = _seite.asStateFlow()

    private val speakerStore get() = transcriber.speakerStore
    private var id: String? = null
    private var job: Job? = null
    private var modelJob: Job? = null
    /** Renames save one after another, so the last name always wins on disk. */
    private val saving = Mutex()

    private var zustand: MeetingZustand
        get() = _seite.value.zustand
        set(value) = _seite.update { it.copy(zustand = value) }

    /** Called by the screen with its meeting; later calls (after rotation) are ignored. */
    fun open(meetingId: String) {
        if (id != null) return
        id = meetingId
        viewModelScope.launch {
            val keep = settings.current().keepMeetingAudio
            val (meeting, transcript) = withContext(Dispatchers.IO) {
                val found = store.find(meetingId)
                val transcript = found?.takeIf { it.hasTranscript }?.let { store.transcript(it.id) }
                // Left over from a crash between saving the transcript and deleting the audio.
                val meeting = if (found != null && transcript != null && found.hasAudio && !keep) {
                    store.deleteAudio(found.id)
                    found.copy(hasAudio = false)
                } else {
                    found
                }
                meeting to transcript
            }
            _seite.update { it.copy(meeting = meeting) }
            zustand = when {
                meeting == null -> MeetingZustand.Weg
                transcript != null -> MeetingZustand.Abschrift(transcript)
                meeting.hasAudio -> MeetingZustand.Bereit
                meeting.hasTranscript -> MeetingZustand.Unlesbar
                else -> MeetingZustand.Weg
            }
        }
    }

    fun sprecherWaehlen(anzahl: Int?) = _seite.update { it.copy(sprecher = anzahl) }

    /** Checks the models and starts transcribing, or asks for what is missing. */
    fun abschreiben() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val (speech, speakers) = withContext(Dispatchers.IO) { speechModel.isReady to speakerStore.isReady }
            when {
                !speech -> zustand = MeetingZustand.BrauchtSprachmodell
                !speakers -> {
                    zustand = MeetingZustand.BrauchtSprechermodelle(speakerStore.status.value, speakerStore.spec.totalBytes)
                    followModels()
                }
                else -> transcribe()
            }
        }
    }

    /** The screen came back (e.g. from the model screen): try again if Parakeet was missing. */
    fun zurueck() {
        if (zustand == MeetingZustand.BrauchtSprachmodell) abschreiben()
    }

    /** The user agreed to the download of the speaker models. */
    fun modelleLaden() {
        viewModelScope.launch {
            speakerStore.startDownload()
            followModels()
        }
    }

    private fun followModels() {
        if (modelJob?.isActive == true) return
        modelJob = viewModelScope.launch {
            speakerStore.observe().collect { status ->
                if (zustand !is MeetingZustand.BrauchtSprechermodelle) return@collect
                if (status == ModelStatus.Ready) {
                    abschreiben()
                } else {
                    zustand = MeetingZustand.BrauchtSprechermodelle(status, speakerStore.spec.totalBytes)
                }
            }
        }
    }

    fun abbrechen() {
        if ((zustand as? MeetingZustand.Arbeitet)?.speichert == true) return
        job?.cancel()
        job = null
        if (zustand is MeetingZustand.Arbeitet) zustand = MeetingZustand.Bereit
    }

    private suspend fun transcribe() {
        val meeting = _seite.value.meeting ?: return
        zustand = MeetingZustand.Arbeitet(null)
        try {
            transcriber.transcribe(meeting, _seite.value.sprecher).collect { step ->
                when (step) {
                    is MeetingTranscription.Working -> zustand = MeetingZustand.Arbeitet(step.progress)
                    is MeetingTranscription.Failed -> when (step.reason) {
                        // A model went missing meanwhile: offer to load it again instead of a dead end.
                        MeetingTranscription.Failure.SPEECH_MODEL_MISSING -> zustand = MeetingZustand.BrauchtSprachmodell
                        MeetingTranscription.Failure.SPEAKER_MODELS_MISSING -> {
                            zustand = MeetingZustand.BrauchtSprechermodelle(speakerStore.status.value, speakerStore.spec.totalBytes)
                            followModels()
                        }
                        else -> zustand = MeetingZustand.Fehler(step.reason)
                    }
                    is MeetingTranscription.Done -> {
                        zustand = MeetingZustand.Arbeitet(null, speichert = true)
                        // Not cancellable: leaving now must neither lose the transcript nor
                        // leave it saved with the audio still there.
                        withContext(NonCancellable) { finish(meeting, step.turns) }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            crashLog.record(e)
            zustand = MeetingZustand.Fehler(null)
        }
    }

    /** Same clean-up as a dictation in Wörtlich, per turn; then save and drop the audio. */
    private suspend fun finish(meeting: Meeting, turns: List<SpeakerTurn>) {
        val current = settings.current()
        val polisher = TranscriptPolisher(current)
        val cleaned = SpeakerTurns.merge(
            turns.map { SpeakerTurn(it.speaker, polisher.polish(it.text, Mode.WOERTLICH)?.text.orEmpty()) },
        )
        if (cleaned.isEmpty()) {
            zustand = MeetingZustand.Fehler(MeetingTranscription.Failure.NO_SPEECH)
            return
        }
        val transcript = MeetingTranscript(cleaned, createdAt = System.currentTimeMillis())
        withContext(Dispatchers.IO) {
            store.saveTranscript(meeting.id, transcript)
            if (!current.keepMeetingAudio) store.deleteAudio(meeting.id)
        }
        _seite.update {
            it.copy(
                meeting = meeting.copy(hasAudio = current.keepMeetingAudio, hasTranscript = true),
                zustand = MeetingZustand.Abschrift(transcript),
            )
        }
    }

    /** Gives [speaker] a name in every turn; a blank name brings back "Sprecher N". */
    fun umbenennen(speaker: Int, name: String) {
        val meeting = _seite.value.meeting ?: return
        val current = zustand as? MeetingZustand.Abschrift ?: return
        val renamed = current.transcript.renamed(speaker, name)
        zustand = MeetingZustand.Abschrift(renamed)
        viewModelScope.launch {
            try {
                saving.withLock { withContext(Dispatchers.IO) { store.saveTranscript(meeting.id, renamed) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The name still shows; it just isn't saved. Not worth losing the screen over.
                crashLog.record(e)
            }
        }
    }
}
