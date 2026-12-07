package de.dsadm.klartext.ui.setup

import de.dsadm.klartext.ai.Providers
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/** Whether a provider for Sauber/Gelassen/Locker is set up, including its key if it needs one. */
class ProviderConfiguredCheck @Inject constructor(
    private val settings: SettingsRepository,
    private val providers: Providers,
) {
    // DataStore keeps the settings in memory after the first read, so this is quick.
    operator fun invoke(): Boolean = providers.isUsable(runBlocking { settings.current() }.provider)
}
