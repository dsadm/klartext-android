package de.dsadm.klartext.ai

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/** One instruction plus one text in, one text out. Talks directly to the user's provider. */
fun interface ChatClient {
    /** @throws ProviderException with the reason when no usable text came back. */
    suspend fun complete(system: String, user: String): String
}

object ChatClients {
    /**
     * The client for [config]. [http] is shared by the app; keyboard timeouts are applied on
     * top (connect 10 s, whole call 30 s).
     */
    fun create(config: ProviderConfig, apiKey: String?, http: OkHttpClient): ChatClient {
        val key = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        val transport = JsonTransport(
            http.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build(),
        )
        return when (config.kind.apiFamily) {
            ApiFamily.CHAT_COMPLETIONS -> ChatCompletionsClient(transport, config, key)
            ApiFamily.ANTHROPIC_MESSAGES -> TODO()
            ApiFamily.GEMINI -> TODO()
        }
    }
}
