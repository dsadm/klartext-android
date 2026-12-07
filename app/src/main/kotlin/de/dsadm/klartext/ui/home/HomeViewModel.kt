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
import de.dsadm.klartext.core.setup.Setup
import de.dsadm.klartext.ui.setup.ProviderConfiguredCheck
import de.dsadm.klartext.ui.setup.SetupFactsReader
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

data class HomeZustand(
    val modelStatus: ModelStatus = ModelStatus.Checking,
    val settings: DictationSettings? = null,
    /** Required setup steps still open; null while unknown. */
    val offeneSchritte: Int? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val modelStore: ModelStore,
    settingsRepository: SettingsRepository,
    private val setupFacts: SetupFactsReader,
    private val providerConfigured: ProviderConfiguredCheck,
) : ViewModel() {
    private val offen = MutableStateFlow<Int?>(null)

    val zustand: StateFlow<HomeZustand> = combine(modelStore.status, settingsRepository.settings, offen) { model, settings, open ->
        HomeZustand(model, settings, open)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeZustand())

    /** Refreshes what can change outside the app, e.g. when coming back to the overview. */
    fun aktualisieren() {
        offen.value = Setup.openSteps(setupFacts.read(providerConfigured())).count { it.required }
        viewModelScope.launch {
            modelStore.observe().collect { offen.value = Setup.openSteps(setupFacts.read(providerConfigured())).count { it.required } }
        }
    }
}
