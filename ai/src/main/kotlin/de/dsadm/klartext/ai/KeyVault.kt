package de.dsadm.klartext.ai

/** Where the Anbieter keys are kept. A seam: [ProviderKeyStore] on the phone, a map in tests. */
interface KeyVault {
    /** The stored key, or null when none is stored or it can no longer be decrypted. */
    fun get(kind: ProviderKind): String?
    fun set(kind: ProviderKind, key: String)
    fun clear(kind: ProviderKind)
    fun has(kind: ProviderKind): Boolean
}
