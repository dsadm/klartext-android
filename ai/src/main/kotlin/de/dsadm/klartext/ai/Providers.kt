package de.dsadm.klartext.ai

import okhttp3.OkHttpClient

/**
 * Entry point for the app and the keyboard: one shared HTTP client, keys from [keys].
 * Callers never handle OkHttp or the key themselves.
 */
class Providers(val keys: ProviderKeyStore) {
    private val http = OkHttpClient()

    fun client(config: ProviderConfig): ChatClient = ChatClients.create(config, keys.get(config.kind), http)

    /** A client with a key the user just typed and has not saved yet. */
    fun client(config: ProviderConfig, apiKey: String?): ChatClient = ChatClients.create(config, apiKey, http)

    fun rewriter(config: ProviderConfig, swissSpelling: Boolean): ModeRewriter = ModeRewriter(client(config), swissSpelling)

    /** True when [config] can be used: a key is stored, or the provider needs none. */
    fun isUsable(config: ProviderConfig?): Boolean = config != null && (!config.kind.requiresKey || keys.has(config.kind))
}
