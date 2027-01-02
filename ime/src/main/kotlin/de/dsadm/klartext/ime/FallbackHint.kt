package de.dsadm.klartext.ime

import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.ime.ui.Hint
import de.dsadm.klartext.text.Fallback

/** One sentence why the verbatim text was inserted; problems the user can fix lead to the provider settings. */
fun Fallback.hint(): Hint = when (this) {
    Fallback.NoProvider -> Hint(R.string.fallback_no_provider, AppTarget.PROVIDER)
    is Fallback.Provider -> when (error) {
        ProviderError.NoKey -> Hint(R.string.fallback_no_key, AppTarget.PROVIDER)
        ProviderError.InvalidKey -> Hint(R.string.fallback_invalid_key, AppTarget.PROVIDER)
        ProviderError.Unauthorized -> Hint(R.string.fallback_unauthorized, AppTarget.PROVIDER)
        ProviderError.CleartextNotAllowed -> Hint(R.string.fallback_cleartext, AppTarget.PROVIDER)
        ProviderError.RateLimited -> Hint(R.string.fallback_rate_limited)
        ProviderError.Network -> Hint(R.string.fallback_network)
        is ProviderError.Server -> Hint(R.string.fallback_server)
        ProviderError.BadResponse -> Hint(R.string.fallback_bad_response)
        ProviderError.ModelFailed -> Hint(R.string.fallback_model_failed, AppTarget.PROVIDER)
        ProviderError.ModelMissing -> Hint(R.string.fallback_model_missing, AppTarget.PROVIDER)
    }
}
