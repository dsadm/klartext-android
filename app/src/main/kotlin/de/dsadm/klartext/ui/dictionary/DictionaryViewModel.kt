package de.dsadm.klartext.ui.dictionary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.support.DictionaryTransfer
import de.dsadm.klartext.core.support.GermanVariant
import de.dsadm.klartext.core.text.TermReplacement
import de.dsadm.klartext.data.Dictionary
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DictionaryZustand(
    val laedt: Boolean = true,
    val terms: List<String> = emptyList(),
    val replacements: List<TermReplacement> = emptyList(),
    val germanVariant: GermanVariant = GermanVariant.AUTOMATIC,
    /** Result of the last import, shown once as a snackbar. */
    val importErgebnis: ImportErgebnis? = null,
)

sealed interface ImportErgebnis {
    data class Hinzugefuegt(val terms: Int, val replacements: Int) : ImportErgebnis
    data object NichtsNeues : ImportErgebnis
    data object KeinWoerterbuch : ImportErgebnis
}

@HiltViewModel
class DictionaryViewModel @Inject constructor(private val repository: SettingsRepository) : ViewModel() {
    private val importResult = MutableStateFlow<ImportErgebnis?>(null)

    val zustand: StateFlow<DictionaryZustand> = combine(repository.settings, importResult) { settings, imported ->
        DictionaryZustand(
            laedt = false,
            terms = settings.dictionary.terms,
            replacements = settings.dictionary.replacements,
            germanVariant = settings.germanVariant,
            importErgebnis = imported,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DictionaryZustand())

    fun begriffHinzufuegen(term: String) = edit { dict ->
        val clean = term.trim()
        if (clean.isEmpty() || dict.terms.any { it.equals(clean, ignoreCase = true) }) dict
        else dict.copy(terms = dict.terms + clean)
    }

    fun begriffEntfernen(term: String) = edit { it.copy(terms = it.terms - term) }

    /** Saves a new rule, or with [ersetzt] (the id before the edit) a changed one in its place. */
    fun ersetzungSpeichern(spoken: String, written: String, ersetzt: String?) = edit { dict ->
        val rule = TermReplacement.cleaned(spoken, written)
        if (rule.spoken.isEmpty() || rule.written.isEmpty()) dict
        else dict.copy(replacements = TermReplacement.saving(rule, replacing = ersetzt, rules = dict.replacements))
    }

    fun ersetzungEntfernen(rule: TermReplacement) = edit { it.copy(replacements = it.replacements - rule) }

    fun schreibweiseSetzen(variant: GermanVariant) {
        viewModelScope.launch { repository.setGermanVariant(variant) }
    }

    fun exportText(): String = zustand.value.let { DictionaryTransfer.format(it.terms, it.replacements) }

    fun importieren(text: String) {
        viewModelScope.launch {
            val entries = DictionaryTransfer.parse(text)
            val current = repository.current().dictionary
            val terms = current.terms.toMutableList()
            val replacements = current.replacements.toMutableList()
            val result = DictionaryTransfer.merge(entries, terms, replacements)
            repository.setDictionary(Dictionary(terms, replacements))
            importResult.value = when {
                result.rejectedAsProse || result.found == 0 -> ImportErgebnis.KeinWoerterbuch
                result.addedTerms + result.addedReplacements == 0 -> ImportErgebnis.NichtsNeues
                else -> ImportErgebnis.Hinzugefuegt(result.addedTerms, result.addedReplacements)
            }
        }
    }

    fun importErgebnisGezeigt() = importResult.update { null }

    private fun edit(change: (Dictionary) -> Dictionary) {
        viewModelScope.launch {
            val current = repository.current().dictionary
            val next = change(current)
            if (next != current) repository.setDictionary(next)
        }
    }
}
