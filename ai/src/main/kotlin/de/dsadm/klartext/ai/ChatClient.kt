package de.dsadm.klartext.ai

import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** One instruction plus one text in, one text out. Talks directly to the user's provider. */
fun interface ChatClient {
    /** @throws ProviderException with the reason when no usable text came back. */
    suspend fun complete(system: String, user: String): String

    /**
     * Like [complete] for work whose answer may be much longer than [user], e.g. an own mode that
     * writes an e-mail. Only the on-device model limits answers by the length of the input.
     */
    suspend fun completeFreely(system: String, user: String): String = complete(system, user)

    /** Gets ready for requests with [system], e.g. while the user still speaks. Only the on-device model needs it. */
    suspend fun prepare(system: String) {}
}

/** The language model on the phone, provided by :llm. */
interface OnDeviceModel {
    /** Downloaded and verified. */
    val isReady: Boolean
    val client: ChatClient
}

object ChatClients {
    /**
     * The client for [config]. [http] is shared by the app; keyboard timeouts are applied on
     * top (connect 10 s, whole call 30 s), or with [patient] those for long texts the user waits
     * for in the app (whole call 5 min). A blank [apiKey] counts as none.
     */
    fun create(
        config: ProviderConfig,
        apiKey: String?,
        http: OkHttpClient,
        onDevice: OnDeviceModel? = null,
        patient: Boolean = false,
    ): ChatClient {
        if (config.kind.apiFamily == ApiFamily.ON_DEVICE) {
            return onDevice?.takeIf { it.isReady }?.client ?: failing(ProviderError.ModelMissing)
        }
        val key = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (config.kind.requiresKey && key == null) return failing(ProviderError.NoKey)
        // Keys travel in a header, which takes only printable ASCII; OkHttp throws on anything else.
        if (key != null && key.any { it !in ' '..'~' }) return failing(ProviderError.InvalidKey)
        // Like Blitztext: a key never crosses the network unencrypted.
        if (key != null && isInsecureAddress(config.baseUrl)) return failing(ProviderError.CleartextNotAllowed)

        val transport = JsonTransport(http(http, patient))
        return when (config.kind.apiFamily) {
            ApiFamily.CHAT_COMPLETIONS -> ChatCompletionsClient(transport, config, key)
            ApiFamily.ANTHROPIC_MESSAGES -> AnthropicClient(transport, config, key.orEmpty())
            ApiFamily.GEMINI -> GeminiClient(transport, config, key.orEmpty())
            ApiFamily.ON_DEVICE -> error("handled above")
        }
    }

    internal fun http(http: OkHttpClient, patient: Boolean): OkHttpClient = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(if (patient) 300 else 30, TimeUnit.SECONDS)
        // The answer comes in one piece at the end, so a patient call must bear the silence.
        .apply { if (patient) readTimeout(300, TimeUnit.SECONDS) }
        .build()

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
