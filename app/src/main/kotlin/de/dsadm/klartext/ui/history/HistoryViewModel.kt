package de.dsadm.klartext.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HistoryZustand(
    val laedt: Boolean = true,
    val eingeschaltet: Boolean = false,
    val eintraege: List<HistoryEntry> = emptyList(),
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val history: HistoryStore,
) : ViewModel() {
    val zustand: StateFlow<HistoryZustand> = combine(settings.settings, history.entries) { s, entries ->
        HistoryZustand(laedt = entries == null, eingeschaltet = s.historyEnabled, eintraege = entries.orEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryZustand())

    init {
        // Also drops entries older than seven days.
        viewModelScope.launch { history.refresh() }
    }

    /** Switching off deletes everything at once; nothing stays behind "just in case". */
    fun einschalten(enabled: Boolean) {
        viewModelScope.launch {
            settings.setHistoryEnabled(enabled)
            if (!enabled) history.clear()
        }
    }

    fun loeschen(id: String) {
        viewModelScope.launch { history.delete(id) }
    }

    fun allesLoeschen() {
        viewModelScope.launch { history.clear() }
    }
}
