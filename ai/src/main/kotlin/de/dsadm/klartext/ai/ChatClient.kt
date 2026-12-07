package de.dsadm.klartext.ai

import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** One instruction plus one text in, one text out. Talks directly to the user's provider. */
fun interface ChatClient {
    /** @throws ProviderException with the reason when no usable text came back. */
    suspend fun complete(system: String, user: String): String
}

object ChatClients {
    /**
     * The client for [config]. [http] is shared by the app; keyboard timeouts are applied on
     * top (connect 10 s, whole call 30 s). A blank [apiKey] counts as none.
     */
    fun create(config: ProviderConfig, apiKey: String?, http: OkHttpClient): ChatClient {
        val key = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (config.kind.requiresKey && key == null) return failing(ProviderError.NoKey)
        // Like Blitztext: a key never crosses the network unencrypted.
        if (key != null && isInsecureAddress(config.baseUrl)) return failing(ProviderError.CleartextNotAllowed)

        val transport = JsonTransport(
            http.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build(),
        )
        return when (config.kind.apiFamily) {
            ApiFamily.CHAT_COMPLETIONS -> ChatCompletionsClient(transport, config, key)
            ApiFamily.ANTHROPIC_MESSAGES -> AnthropicClient(transport, config, key.orEmpty())
            ApiFamily.GEMINI -> GeminiClient(transport, config, key.orEmpty())
        }
    }

    private fun failing(error: ProviderError) = ChatClient { _, _ -> throw ProviderException(error) }

    /** Plain http to a host other than this device. */
    internal fun isInsecureAddress(baseUrl: String): Boolean {
        val url = baseUrl.trim().toHttpUrlOrNull() ?: return false
        return !url.isHttps && !isLoopbackHost(url.host)
    }

    private fun isLoopbackHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("[").removeSuffix("]")
        if (h == "localhost" || h == "::1" || h == "0.0.0.0" || h.endsWith(".localhost")) return true
        val octets = h.split(".")
        return octets.size == 4 && octets[0] == "127" && octets.all { it.toIntOrNull() in 0..255 }
    }
}

/** Sends a tiny request to check address, key and model. Null on success. */
suspend fun ChatClient.connectionTest(): ProviderError? = try {
    complete(system = "Antworte nur mit OK.", user = "Test")
    null
} catch (e: ProviderException) {
    e.error
}
