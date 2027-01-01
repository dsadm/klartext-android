package de.dsadm.klartext.ui.modes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class OwnModesZustand(
    val laedt: Boolean = true,
    val modi: List<Mode.Custom> = emptyList(),
    /** Own modes always need one; without it they only insert the verbatim text. */
    val anbieterEingerichtet: Boolean = true,
)

/** The user's own modes, for the list and the editor. */
@HiltViewModel
class OwnModesViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    val zustand: StateFlow<OwnModesZustand> = settings.settings
        .map { OwnModesZustand(laedt = false, modi = it.customModes, anbieterEingerichtet = it.provider != null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OwnModesZustand())

    /** Saves a new mode ([id] null) or changes one. Without a name or an instruction nothing happens. */
    fun speichern(id: String?, name: String, instruction: String) {
        if (name.isBlank() || instruction.isBlank()) return
        val neu = Mode.Custom.new(name, instruction)
        save(if (id == null) neu else neu.copy(id = id))
    }

    /** Takes a template over as an ordinary own mode; [danach] gets its id once it is saved. */
    fun uebernehmen(name: String, instruction: String, danach: (String) -> Unit) {
        val neu = Mode.Custom.new(name, instruction)
        save(neu) { danach(neu.id) }
    }

    fun loeschen(id: String) {
        viewModelScope.launch { withContext(NonCancellable) { settings.deleteCustomMode(id) } }
    }

    /** Runs to the end even though the editor closes right away. */
    private fun save(mode: Mode.Custom, then: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(NonCancellable) { settings.saveCustomMode(mode) }
            then()
        }
    }
}
