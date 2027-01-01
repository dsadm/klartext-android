package de.dsadm.klartext.ui.meetings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.meeting.Meetings
import de.dsadm.klartext.meeting.Opened
import de.dsadm.klartext.meeting.Step
import de.dsadm.klartext.meeting.Summaries
import de.dsadm.klartext.meeting.SummaryFailure
import de.dsadm.klartext.meeting.SummaryStep
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingProgress
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.MeetingTranscription
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

/** The summary under an Abschrift. An earlier [text] stays while a new one is written or fails. */
data class Zusammenfassung(
    val text: MeetingSummary? = null,
    /** A new one is being written; null: nothing runs. */
    val arbeitet: SummaryStep.Working? = null,
    val fehler: SummaryFailure? = null,
    /** The transcript may go to this Anbieter only if the user says so now. */
    val frage: ProviderConfig? = null,
) {
    val laeuft: Boolean get() = arbeitet != null
}

/** Parakeet for the words, the two speaker models for who speaks. */
class MeetingModels(val speech: ModelFiles, val speakers: ModelFiles)

data class MeetingSeite(
    val meeting: Meeting? = null,
    val zustand: MeetingZustand = MeetingZustand.Laedt,
    val zusammenfassung: Zusammenfassung = Zusammenfassung(),
    /** Fixed number of speakers, or null to find it automatically. */
    val sprecher: Int? = null,
    /** A name was shown but couldn't be saved; the screen says so once. */
    val nameNichtGespeichert: Boolean = false,
)

/**
 * Shows one Meeting and its Abschrift. Opening, transcribing, saving and the Aufnahme rule live in
 * [Meetings]; this checks the models first and translates its steps into [MeetingZustand]. The
 * work runs in this ViewModel's scope, so leaving the screen cancels it until saving begins.
 */
@HiltViewModel
class MeetingViewModel @Inject constructor(
    private val meetings: Meetings,
    private val models: MeetingModels,
    private val summaries: Summaries,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _seite = MutableStateFlow(MeetingSeite())
    val seite: StateFlow<MeetingSeite> = _seite.asStateFlow()

    private val speechModel get() = models.speech
    private val speakerStore get() = models.speakers
    private var id: String? = null
    private var job: Job? = null
    private var modelJob: Job? = null
    private var summaryJob: Job? = null

    private var zustand: MeetingZustand
        get() = _seite.value.zustand
        set(value) = _seite.update { it.copy(zustand = value) }

    /** Called by the screen with its meeting; later calls (after rotation) are ignored. */
    fun open(meetingId: String) {
        if (id != null) return
        id = meetingId
        viewModelScope.launch {
            val opened = meetings.open(meetingId)
            val (meeting, zustand) = when (opened) {
                Opened.Gone -> null to MeetingZustand.Weg
                is Opened.Ready -> opened.meeting to MeetingZustand.Bereit
                is Opened.Unreadable -> opened.meeting to MeetingZustand.Unlesbar
                is Opened.Transcribed -> opened.meeting to MeetingZustand.Abschrift(opened.transcript)
            }
            val summary = Zusammenfassung((opened as? Opened.Transcribed)?.summary)
            _seite.update { it.copy(meeting = meeting, zustand = zustand, zusammenfassung = summary) }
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
                    zustand = MeetingZustand.BrauchtSprechermodelle(speakerStore.status.value, speakerStore.totalBytes)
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
                    zustand = MeetingZustand.BrauchtSprechermodelle(status, speakerStore.totalBytes)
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
        meetings.transcribe(meeting, _seite.value.sprecher).collect { step ->
            when (step) {
                is Step.Working -> zustand = MeetingZustand.Arbeitet(step.progress)
                Step.Saving -> zustand = MeetingZustand.Arbeitet(null, speichert = true)
                is Step.Done -> _seite.update { it.copy(meeting = step.meeting, zustand = MeetingZustand.Abschrift(step.transcript)) }
                is Step.Failed -> when (step.reason) {
                    // A model went missing meanwhile: offer to load it again instead of a dead end.
                    MeetingTranscription.Failure.SPEECH_MODEL_MISSING -> zustand = MeetingZustand.BrauchtSprachmodell
                    MeetingTranscription.Failure.SPEAKER_MODELS_MISSING -> {
                        zustand = MeetingZustand.BrauchtSprechermodelle(speakerStore.status.value, speakerStore.totalBytes)
                        followModels()
                    }
                    else -> zustand = MeetingZustand.Fehler(step.reason)
                }
            }
        }
    }

    /**
     * Writes the summary, or asks first when the transcript would go to an Anbieter the user hasn't
     * agreed to. Only ever called for a tap. [sprecher]: what unnamed speakers are called.
     */
    fun zusammenfassen(sprecher: List<String>) {
        val meeting = _seite.value.meeting ?: return
        val transcript = (zustand as? MeetingZustand.Abschrift)?.transcript ?: return
        if (summaryJob?.isActive == true) return
        summaryJob = viewModelScope.launch {
            summaries.summarize(meeting.id, transcript, sprecher).collect { step ->
                summary { alt ->
                    when (step) {
                        is SummaryStep.Working -> Zusammenfassung(alt.text, arbeitet = step)
                        is SummaryStep.Done -> Zusammenfassung(step.summary)
                        is SummaryStep.Failed -> when (val reason = step.reason) {
                            is SummaryFailure.NeedsConsent -> Zusammenfassung(alt.text, frage = reason.config)
                            else -> Zusammenfassung(alt.text, fehler = reason)
                        }
                    }
                }
            }
        }
    }

    /** The user agreed to send meeting transcripts to the Anbieter asked about. */
    fun zustimmen(sprecher: List<String>) {
        val config = _seite.value.zusammenfassung.frage ?: return
        summary { it.copy(frage = null) }
        viewModelScope.launch {
            settings.allowMeetings(config)
            zusammenfassen(sprecher)
        }
    }

    fun ablehnen() = summary { it.copy(frage = null) }

    fun zusammenfassungAbbrechen() {
        summaryJob?.cancel()
        summaryJob = null
        summary { it.copy(arbeitet = null) }
    }

    private fun summary(change: (Zusammenfassung) -> Zusammenfassung) = _seite.update { it.copy(zusammenfassung = change(it.zusammenfassung)) }

    /** Gives [speaker] a name in every turn; a blank name brings back "Sprecher N". */
    fun umbenennen(speaker: Int, name: String) {
        val meeting = _seite.value.meeting ?: return
        val current = zustand as? MeetingZustand.Abschrift ?: return
        val renamed = current.transcript.renamed(speaker, name)
        // Shown right away, so a second rename builds on this one; saving follows in order.
        zustand = MeetingZustand.Abschrift(renamed)
        viewModelScope.launch {
            if (!meetings.saveNames(meeting, renamed)) _seite.update { it.copy(nameNichtGespeichert = true) }
        }
    }

    fun meldungGesehen() = _seite.update { it.copy(nameNichtGespeichert = false) }
}
