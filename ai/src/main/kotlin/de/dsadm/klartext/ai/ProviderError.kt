package de.dsadm.klartext.ai

/** Why a provider gave no usable text. The UI shows its own sentence per case, never raw exception text. */
sealed interface ProviderError {
    /** The provider needs a key and none is stored. */
    data object NoKey : ProviderError
    /** The key holds characters no key has, e.g. "…" from a shortened display or a line break; it can't even be sent. */
    data object InvalidKey : ProviderError
    /** 401/403: the key was rejected. */
    data object Unauthorized : ProviderError
    /** 429: too many requests or the credit is used up. */
    data object RateLimited : ProviderError
    /** No connection, timeout, address not reachable. */
    data object Network : ProviderError
    /** Plain http that Android's network security config forbids, or a key that would travel unencrypted. */
    data object CleartextNotAllowed : ProviderError
    /** Any other HTTP error status. */
    data class Server(val status: Int) : ProviderError
    /** Unreadable, empty or declined answer, or output the guards rejected. */
    data object BadResponse : ProviderError
    /** The model on the device could not start (memory, no CPU support) or stopped before the end. */
    data object ModelFailed : ProviderError
    /** The on-device model is not downloaded (or not verified). */
    data object ModelMissing : ProviderError
}

/** Thrown by [ChatClient.complete]; carries the [ProviderError] only. */
class ProviderException(val error: ProviderError) : Exception(error.toString())
