package de.dsadm.klartext.ui.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.llm.GemmaOnDevice
import de.dsadm.klartext.llm.model.LlmModelStatus
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ModelZustand(
    val status: ModelStatus = ModelStatus.Checking,
    /** Size of all model files together, for the consent text. */
    val totalBytes: Long = 0,
    /** The on-device language model is on the phone, so it can be deleted here too. */
    val sprachmodellDa: Boolean = false,
)

@HiltViewModel
class ModelViewModel @Inject constructor(
    private val store: ModelStore,
    private val gemma: GemmaOnDevice,
) : ViewModel() {
    val zustand: StateFlow<ModelZustand> = combine(store.status, gemma.store.status) { speech, language ->
        ModelZustand(speech, store.spec.totalBytes, sprachmodellDa = language == LlmModelStatus.Ready)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelZustand(store.status.value, store.spec.totalBytes))

    private var observing: Job? = null

    init {
        follow()
    }

    fun laden() {
        viewModelScope.launch {
            store.startDownload()
            follow()
        }
    }

    fun loeschen() {
        viewModelScope.launch { store.delete() }
    }

    /** Deletes the on-device language model, e.g. after switching to a cloud Anbieter. */
    fun sprachmodellLoeschen() {
        viewModelScope.launch { gemma.store.delete() }
    }

    /** Re-checks when the screen comes back, e.g. after the download finished in the background. */
    fun follow() {
        if (observing?.isActive == true) return
        observing = viewModelScope.launch {
            launch { gemma.store.observe().collect {} }
            store.observe().collect {}
        }
    }
}
