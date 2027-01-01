package de.dsadm.klartext.ai

import okhttp3.OkHttpClient

/**
 * Entry point for the app and the keyboard: one shared HTTP client, keys from [keys].
 * Callers never handle OkHttp or the key themselves.
 */
class Providers(private val keys: KeyVault, private val onDevice: OnDeviceModel? = null) {
    // Built on first use: Hilt creates Providers in the keyboard's onCreate on the main thread,
    // and OkHttp sets up TLS when it is constructed.
    private val http by lazy { OkHttpClient() }

    fun client(config: ProviderConfig): ChatClient = ChatClients.create(config, keys.get(config.kind), http, onDevice)

    /** For long texts the user waits for in the app, e.g. meeting summaries. */
    fun patientClient(config: ProviderConfig): ChatClient =
        ChatClients.create(config, keys.get(config.kind), http, onDevice, patient = true)

    /** A client with a key the user just typed and has not saved yet. */
    fun client(config: ProviderConfig, apiKey: String?): ChatClient = ChatClients.create(config, apiKey, http, onDevice)

    fun hasKey(kind: ProviderKind): Boolean = keys.has(kind)

    /** Encrypts and stores [key]; blank removes it. Call off the main thread. */
    fun saveKey(kind: ProviderKind, key: String) = keys.set(kind, key)

    fun forgetAllKeys() = ProviderKind.entries.forEach(keys::clear)

    /** True when [config] can be used: a key is stored, the provider needs none, or the model is on the phone. */
    fun isUsable(config: ProviderConfig?): Boolean = when {
        config == null -> false
        config.kind == ProviderKind.ON_DEVICE -> onDevice?.isReady == true
        else -> !config.kind.requiresKey || keys.has(config.kind)
    }
}
