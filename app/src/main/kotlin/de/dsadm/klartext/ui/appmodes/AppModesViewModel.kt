package de.dsadm.klartext.ui.appmodes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ai.EmojiTextSettings.EmojiDensity
import de.dsadm.klartext.core.ai.TextImprovementSettings.TextTone
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AppModeZeile(val packageName: String, val label: String, val mode: Mode, val installed: Boolean)

data class AppModesZustand(
    val laedt: Boolean = true,
    /** Every mode to choose from, the user's own last. */
    val modi: List<Mode> = Mode.builtIn,
    val defaultMode: Mode = Mode.WOERTLICH,
    val sauberTon: TextTone = TextTone.NEUTRAL,
    val lockerEmojis: EmojiDensity? = EmojiDensity.MITTEL,
    val zuordnungen: List<AppModeZeile> = emptyList(),
    /** Installed apps without an assignment, for the picker. */
    val verfuegbar: List<InstalledApp> = emptyList(),
)

@HiltViewModel
class AppModesViewModel @Inject constructor(
    private val repository: SettingsRepository,
    installedApps: InstalledApps,
) : ViewModel() {
    private val apps = MutableStateFlow<List<InstalledApp>?>(null)

    init {
        viewModelScope.launch { apps.value = installedApps.load() }
    }

    val zustand: StateFlow<AppModesZustand> = combine(repository.settings, apps) { settings, installed ->
        val byPackage = installed.orEmpty().associateBy { it.packageName }
        AppModesZustand(
            laedt = installed == null,
            modi = settings.modes,
            defaultMode = settings.defaultMode,
            sauberTon = settings.sauberTone,
            lockerEmojis = settings.lockerEmojis,
            zuordnungen = settings.appModes
                .map { (pkg, mode) -> AppModeZeile(pkg, byPackage[pkg]?.label ?: pkg, mode, pkg in byPackage) }
                // Assignments for apps that aren't installed stay stored but are listed last.
                .sortedWith(compareBy({ !it.installed }, { it.label.lowercase() })),
            verfuegbar = installed.orEmpty().filter { it.packageName !in settings.appModes },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppModesZustand())

    fun standardSetzen(mode: Mode) {
        viewModelScope.launch { repository.setDefaultMode(mode) }
    }

    fun tonSetzen(tone: TextTone) {
        viewModelScope.launch { repository.setSauberTone(tone) }
    }

    fun emojisSetzen(density: EmojiDensity?) {
        viewModelScope.launch { repository.setLockerEmojis(density) }
    }

    fun zuordnen(packageName: String, mode: Mode) = edit { it + (packageName to mode) }

    fun entfernen(packageName: String) = edit { it - packageName }

    private fun edit(change: (Map<String, Mode>) -> Map<String, Mode>) {
        viewModelScope.launch {
            val current = repository.current().appModes
            repository.setAppModes(change(current))
        }
    }
}
