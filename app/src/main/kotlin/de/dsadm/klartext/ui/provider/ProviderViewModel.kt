package de.dsadm.klartext.ui.provider

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.ai.Providers
import de.dsadm.klartext.ai.connectionTest
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import de.dsadm.klartext.llm.DeviceModelFiles
import de.dsadm.klartext.llm.model.LlmModelStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface TestErgebnis {
    data object Laeuft : TestErgebnis
    data object Ok : TestErgebnis
    data class Fehler(val error: ProviderError) : TestErgebnis
}

/** The form. The key field is never filled from storage; [schluesselGespeichert] says whether one exists. */
data class ProviderZustand(
    val laedt: Boolean = true,
    val kind: ProviderKind? = null,
    val baseUrl: String = "",
    val model: String = "",
    val schluessel: String = "",
    val schluesselGespeichert: Boolean = false,
    val eingerichtet: Boolean = false,
    val test: TestErgebnis? = null,
    val gespeichert: Boolean = false,
    /** Download state of the on-device model, shown for [ProviderKind.ON_DEVICE]. */
    val geraetModell: LlmModelStatus = LlmModelStatus.Checking,
)

@HiltViewModel
class ProviderViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val providers: Providers,
    private val gemma: DeviceModelFiles,
) : ViewModel() {
    private val state = MutableStateFlow(ProviderZustand())
    val zustand: StateFlow<ProviderZustand> = combine(state, gemma.status) { s, model -> s.copy(geraetModell = model) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProviderZustand())
    private var observing: Job? = null

    init {
        viewModelScope.launch {
            val config = repository.current().provider
            state.value = ProviderZustand(
                laedt = false,
                kind = config?.kind,
                baseUrl = config?.baseUrl.orEmpty(),
                model = config?.model.orEmpty(),
                schluesselGespeichert = config != null && providers.hasKey(config.kind),
                eingerichtet = config != null,
            )
        }
    }

    /** Re-checks the on-device model, e.g. when the screen comes back after a download in the background. */
    fun modellVerfolgen() {
        if (observing?.isActive == true) return
        observing = viewModelScope.launch { gemma.observe().collect {} }
    }

    /** The user agreed to download Gemma. */
    fun modellLaden() {
        viewModelScope.launch {
            gemma.startDownload()
            modellVerfolgen()
        }
    }

    fun modellLoeschen() {
        viewModelScope.launch { gemma.delete() }
    }

    fun artWaehlen(kind: ProviderKind) = state.update {
        if (it.kind == kind) it
        else it.copy(
            kind = kind,
            baseUrl = kind.defaultBaseUrl,
            model = kind.defaultModel,
            schluessel = "",
            schluesselGespeichert = providers.hasKey(kind),
            test = null,
            gespeichert = false,
        )
    }

    fun adresseSetzen(value: String) = state.update { it.copy(baseUrl = value, test = null, gespeichert = false) }
    fun modellSetzen(value: String) = state.update { it.copy(model = value, test = null, gespeichert = false) }
    fun schluesselSetzen(value: String) = state.update { it.copy(schluessel = value, test = null, gespeichert = false) }

    /** Tries the provider with what is in the form, without saving it. */
    fun testen() {
        val config = config() ?: return
        val typed = state.value.schluessel.takeIf { it.isNotBlank() }
        state.update { it.copy(test = TestErgebnis.Laeuft) }
        viewModelScope.launch {
            val client = withContext(Dispatchers.IO) {
                if (typed != null) providers.client(config, typed) else providers.client(config)
            }
            val error = client.connectionTest()
            state.update { it.copy(test = if (error == null) TestErgebnis.Ok else TestErgebnis.Fehler(error)) }
        }
    }

    fun speichern() {
        val config = config() ?: return
        val typed = state.value.schluessel
        viewModelScope.launch {
            val keySaved = typed.isBlank() ||
                repository.failures.attempt { withContext(Dispatchers.IO) { providers.saveKey(config.kind, typed) } }
            if (!keySaved || !repository.setProvider(config)) return@launch
            state.update {
                it.copy(
                    schluessel = "",
                    schluesselGespeichert = providers.hasKey(config.kind),
                    eingerichtet = true,
                    gespeichert = true,
                )
            }
        }
    }

    /** Removes the provider and every stored key; with [modellLoeschen] also the on-device model. */
    fun entfernen(modellLoeschen: Boolean) {
        viewModelScope.launch {
            if (modellLoeschen) gemma.delete()
            withContext(Dispatchers.IO) { providers.forgetAllKeys() }
            if (repository.setProvider(null)) state.value = ProviderZustand(laedt = false)
        }
    }

    fun gespeichertGesehen() = state.update { it.copy(gespeichert = false) }

    private fun config(): ProviderConfig? {
        val s = state.value
        val kind = s.kind ?: return null
        return ProviderConfig(
            kind = kind,
            baseUrl = s.baseUrl.trim().ifEmpty { kind.defaultBaseUrl }.trimEnd('/'),
            model = s.model.trim().ifEmpty { kind.defaultModel },
        )
    }
}
