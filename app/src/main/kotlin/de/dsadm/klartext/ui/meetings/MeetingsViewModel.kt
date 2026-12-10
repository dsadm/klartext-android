package de.dsadm.klartext.ui.meetings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.meeting.MeetingService
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingRecording
import de.dsadm.klartext.stt.meeting.MeetingState
import de.dsadm.klartext.stt.meeting.MeetingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class MeetingsZustand(
    val aufnahme: MeetingState = MeetingState.Idle(),
    val laedt: Boolean = true,
    val meetings: List<Meeting> = emptyList(),
    /** Keep the audio after a transcript (setting "Audio behalten"). */
    val audioBehalten: Boolean = false,
)

/** The service owns the recording; this only reads its state and sends start/stop. */
@HiltViewModel
class MeetingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: MeetingStore,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val meetings = MutableStateFlow<List<Meeting>?>(null)

    val zustand: StateFlow<MeetingsZustand> = combine(
        MeetingRecording.state,
        meetings,
        settings.settings.map { it.keepMeetingAudio }.distinctUntilChanged(),
    ) { aufnahme, list, behalten ->
        MeetingsZustand(aufnahme, laedt = list == null, meetings = list.orEmpty(), audioBehalten = behalten)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MeetingsZustand(MeetingRecording.state.value))

    init {
        // Reload whenever a recording starts or ends, so a finished one shows up in the list.
        viewModelScope.launch {
            MeetingRecording.state.distinctUntilChangedBy { it::class to (it as? MeetingState.Recording)?.id }
                .collect { refresh() }
        }
    }

    fun starten() = MeetingService.start(context)

    fun beenden() = MeetingService.stop(context)

    fun meldungGesehen() = MeetingRecording.acknowledge()

    /** Switching off also deletes the audio of meetings that already have a transcript. */
    fun audioBehalten(behalten: Boolean) {
        viewModelScope.launch {
            settings.setKeepMeetingAudio(behalten)
            if (!behalten) refresh()
        }
    }

    /** The screen is visible again, e.g. back from a transcript that changed a meeting. */
    fun aktualisieren() {
        viewModelScope.launch { refresh() }
    }

    fun loeschen(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.delete(id) }
            refresh()
        }
    }

    private suspend fun refresh() {
        val keep = settings.current().keepMeetingAudio
        meetings.value = withContext(Dispatchers.IO) {
            val list = store.list(recordingActive = MeetingRecording.isActive)
            if (keep) return@withContext list
            // Audio left over from a crash between saving a transcript and deleting the audio,
            // or kept while "Audio behalten" was on: only with a readable transcript.
            list.map { meeting ->
                if (meeting.hasAudio && meeting.hasTranscript && store.deleteAudioIfTranscribed(meeting.id)) {
                    meeting.copy(hasAudio = false)
                } else {
                    meeting
                }
            }
        }
    }
}
