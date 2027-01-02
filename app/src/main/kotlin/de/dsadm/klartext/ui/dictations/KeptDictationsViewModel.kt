package de.dsadm.klartext.ui.dictations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.core.transcription.HallucinationFilter.Heard
import de.dsadm.klartext.data.ErrorRecorder
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.KeptDictation
import de.dsadm.klartext.data.KeptDictations
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.text.Fallback
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
    /** What another try made of a Diktat, by its id; its recording is deleted. */
    val texte: Map<String, String> = emptyMap(),
    /** Why a text is the verbatim one, by id; known only during this visit. */
    val rueckfaelle: Map<String, Fallback> = emptyMap(),
)

@HiltViewModel
class KeptDictationsViewModel @Inject constructor(
    private val kept: KeptDictations,
    private val recognizer: RecognizerSource,
    private val klartext: Klartext,
    private val settings: SettingsRepository,
    private val history: HistoryStore,
    private val errors: ErrorRecorder,
) : ViewModel() {
    private data class Versuch(val id: String? = null, val misserfolg: Misserfolg? = null)

    private val versuch = MutableStateFlow(Versuch())
    private val rueckfaelle = MutableStateFlow<Map<String, Fallback>>(emptyMap())

    val zustand: StateFlow<KeptDictationsZustand> =
        combine(
            kept.dictations.map { list -> list to texts(list.orEmpty()) },
            versuch,
            rueckfaelle,
        ) { (list, texte), v, rueckfaelle ->
            KeptDictationsZustand(list == null, list.orEmpty(), v.id, v.misserfolg, texte, rueckfaelle)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KeptDictationsZustand())

    init {
        viewModelScope.launch { kept.refresh() }
    }

    private suspend fun texts(list: List<KeptDictation>): Map<String, String> =
        list.filter { it.transcribed }.mapNotNull { d -> kept.text(d.id)?.let { d.id to it } }.toMap()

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
        val raw = recognizer.transcribe(recording.samples)
        val heard = withContext(Dispatchers.Default) { HallucinationFilter.heard(raw, recording.samples) }
        val current = settings.current()
        // The mode may have been deleted since.
        val mode = Mode.find(recording.modeId, current.customModes) ?: current.defaultMode
        val polished = when (heard) {
            is Heard.Text -> klartext.of(heard.text, mode)
            // The user asks for it a second time, so this is what they said.
            is Heard.OnlyCredits -> klartext.of(heard.raw, mode, keepCredits = true)
            Heard.Nothing -> null
        } ?: return Versuch(misserfolg = Misserfolg.NICHTS_GEHOERT)
        withContext(NonCancellable) {
            polished.fallback?.let { rueckfall -> rueckfaelle.update { it + (id to rueckfall) } }
            kept.replaceByText(id, polished.text)
            if (current.historyEnabled) {
                try {
                    history.add(polished.text, HistoryEntry.Source.KEYBOARD, if (polished.fallback != null) Mode.WOERTLICH else mode)
                } catch (e: Exception) {
                    // The text is safe here; only its copy in the Verlauf is missing.
                    errors.record(e)
                }
            }
        }
        return Versuch()
    }

    fun loeschen(id: String) {
        if (versuch.value.id == id) return
        versuch.update { it.copy(misserfolg = null) }
        viewModelScope.launch { kept.delete(id) }
    }
}
