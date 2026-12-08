package de.dsadm.klartext.ai

import de.dsadm.klartext.core.ai.EmojiTextSettings
import okhttp3.OkHttpClient

/**
 * Entry point for the app and the keyboard: one shared HTTP client, keys from [keys].
 * Callers never handle OkHttp or the key themselves.
 */
class Providers(private val keys: ProviderKeyStore, private val onDevice: OnDeviceModel? = null) {
    private val http = OkHttpClient()

    fun client(config: ProviderConfig): ChatClient = ChatClients.create(config, keys.get(config.kind), http, onDevice)

    /** A client with a key the user just typed and has not saved yet. */
    fun client(config: ProviderConfig, apiKey: String?): ChatClient = ChatClients.create(config, apiKey, http, onDevice)

    fun rewriter(config: ProviderConfig, swissSpelling: Boolean, lockerEmojis: EmojiTextSettings.EmojiDensity?): ModeRewriter =
        ModeRewriter(client(config), swissSpelling, lockerEmojis)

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
