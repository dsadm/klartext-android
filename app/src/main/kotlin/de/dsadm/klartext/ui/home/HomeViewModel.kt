package de.dsadm.klartext.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.setup.Setup
import de.dsadm.klartext.data.CrashLog
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.KeptDictations
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.llm.GemmaOnDevice
import de.dsadm.klartext.llm.model.LlmModelStatus
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelStore
import de.dsadm.klartext.ui.setup.SetupFactsReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeZustand(
    val modelStatus: ModelStatus = ModelStatus.Checking,
    val settings: DictationSettings? = null,
    /** Required setup steps still open; null while unknown. */
    val offeneSchritte: Int? = null,
    /** Text of the last crash, for copying into a bug report; null when there was none. */
    val absturz: String? = null,
    /** The on-device language model is loaded; only shown when it is the Anbieter. */
    val geraetModellBereit: Boolean = true,
    /** Recordings kept after a failed recognition. */
    val aufbewahrt: Int = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val modelStore: ModelStore,
    settingsRepository: SettingsRepository,
    private val setupFacts: SetupFactsReader,
    private val crashLog: CrashLog,
    private val gemma: GemmaOnDevice,
    private val keptDictations: KeptDictations,
) : ViewModel() {
    private val offen = MutableStateFlow<Int?>(null)
    private val absturz = MutableStateFlow<String?>(null)
    private var follow: Job? = null

    val zustand: StateFlow<HomeZustand> = combine(
        modelStore.status,
        settingsRepository.settings,
        offen,
        absturz,
        gemma.store.status,
    ) { model, settings, open, crash, gemmaStatus ->
        HomeZustand(
            model,
            settings,
            open,
            crash,
            // Still checking or verifying counts as there, so "fehlt" doesn't flash up on every start.
            geraetModellBereit = gemmaStatus !is LlmModelStatus.NotLoaded && gemmaStatus !is LlmModelStatus.Failed &&
                gemmaStatus !is LlmModelStatus.Downloading,
        )
    }.combine(keptDictations.dictations) { home, kept -> home.copy(aufbewahrt = kept?.size ?: 0) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeZustand())

    fun absturzLoeschen() {
        absturz.value = null
        viewModelScope.launch(Dispatchers.IO) { crashLog.clear() }
    }

    /** Refreshes what can change outside the app, e.g. when coming back to the overview. */
    fun aktualisieren() {
        viewModelScope.launch(Dispatchers.IO) { absturz.value = crashLog.read() }
        viewModelScope.launch { keptDictations.refresh() }
        // One follower at a time: each resume replaces the last one instead of adding another.
        follow?.cancel()
        follow = viewModelScope.launch {
            // A Gemma download that finished in the background is checked and copied in here, not
            // only when the provider screen is opened; the keyboard can use it right after.
            launch { gemma.store.observe().collect { offen.value = Setup.openSteps(setupFacts.read()).count { it.required } } }
            // observe() emits the current status first, so this also covers the first read.
            modelStore.observe().collect { offen.value = Setup.openSteps(setupFacts.read()).count { it.required } }
        }
    }
}
