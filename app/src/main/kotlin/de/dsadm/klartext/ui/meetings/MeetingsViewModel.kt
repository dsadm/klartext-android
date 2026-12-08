package de.dsadm.klartext.ui.meetings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class MeetingsZustand(
    val aufnahme: MeetingState = MeetingState.Idle(),
    val laedt: Boolean = true,
    val meetings: List<Meeting> = emptyList(),
)

/** The service owns the recording; this only reads its state and sends start/stop. */
@HiltViewModel
class MeetingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: MeetingStore,
) : ViewModel() {
    private val meetings = MutableStateFlow<List<Meeting>?>(null)

    val zustand: StateFlow<MeetingsZustand> = combine(MeetingRecording.state, meetings) { aufnahme, list ->
        MeetingsZustand(aufnahme, laedt = list == null, meetings = list.orEmpty())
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

    fun loeschen(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.delete(id) }
            refresh()
        }
    }

    private suspend fun refresh() {
        meetings.value = withContext(Dispatchers.IO) { store.list(recordingActive = MeetingRecording.isActive) }
    }
}
