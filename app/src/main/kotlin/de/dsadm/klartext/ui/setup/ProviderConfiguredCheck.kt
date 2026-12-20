package de.dsadm.klartext.ui.setup

import de.dsadm.klartext.ai.Providers
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Whether a provider for Sauber/Gelassen/Locker is set up, including its key if it needs one. */
class ProviderConfiguredCheck @Inject constructor(
    private val settings: SettingsRepository,
    private val providers: Providers,
) {
    // On a cold start this is the first disk read of the settings, and the key check loads prefs.
    suspend operator fun invoke(): Boolean = withContext(Dispatchers.IO) {
        providers.isUsable(settings.current().provider)
    }
}
