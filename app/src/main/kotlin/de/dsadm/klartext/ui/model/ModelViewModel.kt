package de.dsadm.klartext.ui.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ModelZustand(
    val status: ModelStatus = ModelStatus.Checking,
    /** Size of all model files together, for the consent text. */
    val totalBytes: Long = 0,
)

@HiltViewModel
class ModelViewModel @Inject constructor(private val store: ModelStore) : ViewModel() {
    val zustand: StateFlow<ModelZustand> = store.status
        .map { ModelZustand(it, store.spec.totalBytes) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelZustand(store.status.value, store.spec.totalBytes))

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

    /** Re-checks when the screen comes back, e.g. after the download finished in the background. */
    fun follow() {
        if (observing?.isActive == true) return
        observing = viewModelScope.launch { store.observe().collect {} }
    }
}
