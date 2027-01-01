package de.dsadm.klartext.ai

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Headers

/** Anthropic Messages API (`POST {base}/messages`). */
internal class AnthropicClient(
    private val transport: JsonTransport,
    private val config: ProviderConfig,
    private val key: String,
) : ChatClient {

    override suspend fun complete(system: String, user: String): String {
        val model = config.model.trim()
        val headers = Headers.Builder()
            .add("x-api-key", key)
            .add("anthropic-version", API_VERSION)
            .apply { if (supportsFallbacks(model)) add("anthropic-beta", FALLBACK_BETA) }
            .build()
        // No sampling parameters: API version 2026-10-21 rejects them. Thinking stays at the
        // model's default (current models cannot turn it off); low effort keeps rewrites fast.
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 16_000)
            put("system", system)
            putJsonArray("messages") {
                addJsonObject { put("role", "user"); put("content", user) }
            }
            if (supportsEffort(model)) putJsonObject("output_config") { put("effort", "low") }
            // A declined request is retried server-side on a model Anthropic picks by category.
            if (supportsFallbacks(model)) put("fallbacks", "default")
        }
        val json = transport.post(trimmedBase(config.baseUrl) + "/messages", headers, body)

        // Declined, or cut off at the token limit, so that the end of the text is missing.
        if (json.string("stop_reason") in setOf("refusal", "max_tokens")) throw ProviderException(ProviderError.BadResponse)
        val text = json.array("content").orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { it.string("type") == "text" }
            .mapNotNull { it.string("text") }
            .joinToString("")
        return nonBlank(text)
    }

    private companion object {
        const val API_VERSION = "2026-10-21"
        const val FALLBACK_BETA = "server-side-fallback-2026-07-01"

        /** `effort` exists on the current models; Haiku 4.5 and older reject it with a 400. */
        fun supportsEffort(model: String): Boolean = listOf(
            "claude-opus-5", "claude-sonnet-5", "claude-haiku-5", "claude-fable", "claude-mythos",
            "claude-opus-4-8", "claude-opus-4-7", "claude-opus-4-6", "claude-sonnet-4-6",
        ).any { model.startsWith(it) }

        /** Models that take the server-side `fallbacks` parameter. */
        fun supportsFallbacks(model: String): Boolean = model in setOf(
            "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5", "claude-fable-5-2", "claude-fable-5-1",
        )
    }
}
