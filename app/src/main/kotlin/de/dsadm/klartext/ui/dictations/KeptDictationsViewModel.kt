package de.dsadm.klartext.ui.dictations

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.data.ErrorRecorder
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.KeptDictation
import de.dsadm.klartext.data.KeptDictations
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.text.Fallback
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The shared recognizer, or null while the speech model is missing. Moves off the caller's thread itself. */
fun interface RecognizerSource {
    suspend fun get(): SpeechRecognizer?
}

/** Why another try gave no text. The recording is still there, except after [WEG]. */
enum class Misserfolg { MODELL_FEHLT, NICHTS_GEHOERT, FEHLER, WEG }

data class KeptDictationsZustand(
    val laedt: Boolean = true,
    val diktate: List<KeptDictation> = emptyList(),
    /** The Diktat being transcribed right now. */
    val arbeitetAn: String? = null,
    val misserfolg: Misserfolg? = null,
    /** Texts of this visit, newest first; their recordings are deleted. */
    val texte: List<String> = emptyList(),
    /** Why the newest text is the verbatim one. */
    val rueckfall: Fallback? = null,
)

@HiltViewModel
class KeptDictationsViewModel @Inject constructor(
    private val kept: KeptDictations,
    private val recognizer: RecognizerSource,
    private val klartext: Klartext,
    private val settings: SettingsRepository,
    private val history: HistoryStore,
    private val errors: ErrorRecorder,
    /** Outlives the process: once the recording is deleted, this is the only copy of the text. */
    private val saved: SavedStateHandle,
) : ViewModel() {
    private data class Versuch(val id: String? = null, val misserfolg: Misserfolg? = null, val rueckfall: Fallback? = null)

    private val versuch = MutableStateFlow(Versuch())

    val zustand: StateFlow<KeptDictationsZustand> =
        combine(kept.dictations, versuch, saved.getStateFlow(TEXTE, emptyList<String>())) { list, v, texte ->
            KeptDictationsZustand(list == null, list.orEmpty(), v.id, v.misserfolg, texte, v.rueckfall)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KeptDictationsZustand())

    init {
        viewModelScope.launch { kept.refresh() }
    }

    fun nochmal(id: String) {
        if (versuch.value.id != null) return
        versuch.value = Versuch(id)
        viewModelScope.launch {
            val ergebnis = try {
                transcribe(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors.record(e)
                Versuch(misserfolg = Misserfolg.FEHLER)
            }
            versuch.value = ergebnis
        }
    }

    private suspend fun transcribe(id: String): Versuch {
        val recording = kept.open(id) ?: return Versuch(misserfolg = Misserfolg.WEG)
        val recognizer = recognizer.get() ?: return Versuch(misserfolg = Misserfolg.MODELL_FEHLT)
        val heard = HallucinationFilter.heard(recognizer.transcribe(recording.samples), recording.samples)
        val current = settings.current()
        // The mode may have been deleted since.
        val mode = Mode.find(recording.modeId, current.customModes) ?: current.defaultMode
        val polished = heard.ifEmpty { null }?.let { klartext.of(it, mode) }
            ?: return Versuch(misserfolg = Misserfolg.NICHTS_GEHOERT)
        withContext(NonCancellable) {
            // The text first: from here on it is safe, and only then the recording may go.
            saved[TEXTE] = ArrayList(listOf(polished.text) + saved.get<List<String>>(TEXTE).orEmpty())
            kept.delete(id)
            if (current.historyEnabled) {
                history.add(polished.text, HistoryEntry.Source.KEYBOARD, if (polished.fallback != null) Mode.WOERTLICH else mode)
            }
        }
        return Versuch(rueckfall = polished.fallback)
    }

    fun loeschen(id: String) {
        if (versuch.value.id == id) return
        versuch.update { it.copy(misserfolg = null) }
        viewModelScope.launch { kept.delete(id) }
    }

    private companion object {
        const val TEXTE = "texte"
    }
}
