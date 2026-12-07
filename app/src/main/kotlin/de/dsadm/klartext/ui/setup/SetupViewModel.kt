package de.dsadm.klartext.ui.setup

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.setup.Setup
import de.dsadm.klartext.core.setup.SetupFacts
import de.dsadm.klartext.core.setup.SetupStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private val providerConfigured: ProviderConfiguredCheck,
) : ViewModel() {
    private val _zustand = MutableStateFlow(SetupZustand())
    val zustand: StateFlow<SetupZustand> = _zustand.asStateFlow()

    fun aktualisieren() {
        val facts: SetupFacts = reader.read(providerConfigured())
        _zustand.value = _zustand.value.copy(offen = Setup.openSteps(facts), bereit = Setup.isReady(facts))
    }

    fun mikrofonAbgelehnt(dauerhaft: Boolean) {
        _zustand.value = _zustand.value.copy(mikrofonGesperrt = dauerhaft)
        aktualisieren()
    }
}
