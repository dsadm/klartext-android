package de.dsadm.klartext.ui.setup

import javax.inject.Inject

/** Whether a provider for Sauber/Gelassen/Locker is set up. Wired to the provider settings in Ticket 9. */
class ProviderConfiguredCheck @Inject constructor() {
    operator fun invoke(): Boolean = false
}
