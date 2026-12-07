package de.dsadm.klartext.ime

import androidx.annotation.StringRes
import de.dsadm.klartext.ai.ProviderError

/** One sentence why the verbatim text was inserted, and whether tapping it should open the app to fix it. */
internal data class FallbackMessage(@StringRes val text: Int, val opensApp: Boolean)

internal fun Fallback.message(): FallbackMessage = when (this) {
    Fallback.NoProvider -> FallbackMessage(R.string.fallback_no_provider, opensApp = true)
    is Fallback.Provider -> when (error) {
        ProviderError.NoKey -> FallbackMessage(R.string.fallback_no_key, opensApp = true)
        ProviderError.Unauthorized -> FallbackMessage(R.string.fallback_unauthorized, opensApp = true)
        ProviderError.CleartextNotAllowed -> FallbackMessage(R.string.fallback_cleartext, opensApp = true)
        ProviderError.RateLimited -> FallbackMessage(R.string.fallback_rate_limited, opensApp = false)
        ProviderError.Network -> FallbackMessage(R.string.fallback_network, opensApp = false)
        is ProviderError.Server -> FallbackMessage(R.string.fallback_server, opensApp = false)
        ProviderError.BadResponse -> FallbackMessage(R.string.fallback_bad_response, opensApp = false)
    }
}
