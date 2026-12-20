package de.dsadm.klartext.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.setup.Setup
import de.dsadm.klartext.core.setup.SetupStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupZustand(
    val offen: List<SetupStep> = SetupStep.entries,
    val bereit: Boolean = false,
    /** The user denied the microphone and Android won't ask again. */
    val mikrofonGesperrt: Boolean = false,
)

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val reader: SetupFactsReader,
) : ViewModel() {
    private val _zustand = MutableStateFlow(SetupZustand())
    val zustand: StateFlow<SetupZustand> = _zustand.asStateFlow()

    /** Reads the facts off the main thread and updates the steps. */
    suspend fun aktualisieren() {
        val facts = reader.read()
        _zustand.update { it.copy(offen = Setup.openSteps(facts), bereit = Setup.isReady(facts)) }
    }

    fun mikrofonAbgelehnt(dauerhaft: Boolean) {
        _zustand.update { it.copy(mikrofonGesperrt = dauerhaft) }
        viewModelScope.launch { aktualisieren() }
    }
}
