package de.dsadm.klartext.ui.labor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.llm.LocalLlm
import de.dsadm.klartext.llm.labor.LaborReport
import de.dsadm.klartext.llm.labor.LaborRunner
import de.dsadm.klartext.llm.labor.LaborSamples
import de.dsadm.klartext.llm.labor.LaborSession
import de.dsadm.klartext.llm.model.LlmModel
import de.dsadm.klartext.llm.model.LlmModelStatus
import de.dsadm.klartext.llm.model.LlmModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class LaborModell(val model: LlmModel, val status: LlmModelStatus)

/** A test that is running right now. */
data class LaborLauf(
    val model: LlmModel,
    /** False while the model is being loaded into memory. */
    val geladen: Boolean,
    val fertig: Int,
    val gesamt: Int,
)

enum class LaborFehler { LADEN, ABBRUCH }

data class LaborZustand(
    val modelle: List<LaborModell> = emptyList(),
    val lauf: LaborLauf? = null,
    /** Finished and running sessions, oldest first. */
    val sitzungen: List<LaborSession> = emptyList(),
    val fehler: LaborFehler? = null,
    /** All results as plain text for the clipboard; empty while there are none. */
    val bericht: String = "",
)

@HiltViewModel
class LaborViewModel @Inject constructor(private val umgebung: LaborUmgebung) : ViewModel() {
    private val stores = umgebung.stores
    private val llm: LocalLlm = umgebung.neuesModell()
    private val lauf = MutableStateFlow<LaborLauf?>(null)
    private val sitzungen = MutableStateFlow<List<LaborSession>>(emptyList())
    private val fehler = MutableStateFlow<LaborFehler?>(null)
    private var test: Job? = null
    private val observing = mutableMapOf<String, Job>()

    private val modelle = combine(stores.map { store -> store.status }) { status ->
        stores.mapIndexed { i, store -> LaborModell(store.model, status[i]) }
    }

    val zustand: StateFlow<LaborZustand> = combine(modelle, lauf, sitzungen, fehler) { m, l, s, f ->
        LaborZustand(m, l, s, f, if (s.isEmpty()) "" else LaborReport.format(umgebung.geraet, s))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LaborZustand())

    init {
        follow()
    }

    /** Re-checks downloads, e.g. when the screen comes back. */
    fun follow() {
        stores.forEach { store -> follow(store) }
    }

    fun laden(model: LlmModel) {
        val store = store(model)
        viewModelScope.launch {
            store.startDownload()
            follow(store)
        }
    }

    fun loeschen(model: LlmModel) {
        viewModelScope.launch { store(model).delete() }
    }

    /** Loads [model] into memory and rewrites all samples in all lab modes. */
    fun starten(model: LlmModel) {
        if (test?.isActive == true) return
        val path = store(model).file?.absolutePath ?: return
        fehler.value = null
        test = viewModelScope.launch {
            val gesamt = LaborSamples.all.size * LaborSamples.modes.size
            lauf.value = LaborLauf(model, geladen = false, fertig = 0, gesamt = gesamt)
            try {
                val start = System.nanoTime()
                try {
                    umgebung.anbieterFreigeben()
                    llm.load(path)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fehler.value = LaborFehler.LADEN
                    return@launch
                }
                val loadMillis = (System.nanoTime() - start) / 1_000_000
                val index = sitzungen.value.size
                sitzungen.update {
                    it + LaborSession(
                        modelName = model.name,
                        backend = llm.backend,
                        threads = llm.threads,
                        contextSize = LocalLlm.DEFAULT_CONTEXT,
                        loadMillis = loadMillis,
                        pssAfterLoadBytes = withContext(Dispatchers.Default) { umgebung.pssBytes() },
                        runs = emptyList(),
                    )
                }
                lauf.value = LaborLauf(model, geladen = true, fertig = 0, gesamt = gesamt)
                // Guards, filters and PSS (walks /proc) stay off the main thread.
                LaborRunner(llm, pssBytes = umgebung.pssBytes).run().flowOn(Dispatchers.Default).collect { run ->
                    sitzungen.update { list ->
                        list.mapIndexed { i, s -> if (i == index) s.copy(runs = s.runs + run) else s }
                    }
                    lauf.update { it?.copy(fertig = it.fertig + 1) }
                }
            } catch (e: CancellationException) {
                fehler.value = LaborFehler.ABBRUCH
                throw e
            } finally {
                lauf.value = null
                // Free the model so the next one is measured on its own.
                withContext(NonCancellable) { llm.unload() }
            }
        }
    }

    fun abbrechen() {
        test?.cancel()
    }

    override fun onCleared() {
        llm.close()
    }

    private fun store(model: LlmModel): LlmModelStore = stores.first { it.model == model }

    private fun follow(store: LlmModelStore) {
        if (observing[store.model.id]?.isActive == true) return
        observing[store.model.id] = viewModelScope.launch { store.observe().collect {} }
    }
}
