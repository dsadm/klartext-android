package de.dsadm.klartext.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeZustand(
    val modelStatus: ModelStatus = ModelStatus.Checking,
    val settings: DictationSettings? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val modelStore: ModelStore,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    val zustand: StateFlow<HomeZustand> = combine(modelStore.status, settingsRepository.settings) { model, settings ->
        HomeZustand(model, settings)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeZustand())

    /** Refreshes the model status, e.g. when coming back to the overview. */
    fun aktualisieren() {
        viewModelScope.launch { modelStore.observe().collect {} }
    }
}
