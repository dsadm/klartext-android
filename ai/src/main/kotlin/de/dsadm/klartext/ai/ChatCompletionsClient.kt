package de.dsadm.klartext.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Headers

/** OpenAI Chat Completions: OpenAI, Mistral, OpenRouter and OpenAI-compatible servers. */
internal class ChatCompletionsClient(
    private val transport: JsonTransport,
    private val config: ProviderConfig,
    private val key: String?,
) : ChatClient {

    override suspend fun complete(system: String, user: String): String {
        val headers = Headers.Builder().apply { key?.let { add("Authorization", "Bearer $it") } }.build()
        // No temperature: several current models only accept their default.
        val body = buildJsonObject {
            put("model", config.model)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject { put("role", "user"); put("content", user) }
            }
            // Local servers stop after a small default token count; a thinking model spends it
            // all on reasoning. Cloud providers have generous defaults and some reject the field.
            if (config.kind == ProviderKind.OPENAI_COMPATIBLE) put("max_tokens", 4096)
        }
        val json = transport.post(trimmedBase(config.baseUrl) + "/chat/completions", headers, body)

        val choice = json.array("choices")?.firstOrNull() as? JsonObject
        val message = choice?.obj("message")
        // A declined request comes in its own field or as a filter stop, not as the answer.
        if (!message?.string("refusal").isNullOrEmpty()) throw ProviderException(ProviderError.BadResponse)
        if (choice?.string("finish_reason") == "content_filter") throw ProviderException(ProviderError.BadResponse)
        // Cut off at the token limit: the end of the text would be missing without a word.
        if (choice?.string("finish_reason") == "length") throw ProviderException(ProviderError.BadResponse)
        return nonBlank(message?.string("content"))
    }
}

internal fun trimmedBase(base: String): String = base.trim().trimEnd('/')

/** The trimmed text, or [ProviderError.BadResponse] when there is none. */
internal fun nonBlank(text: String?): String =
    text?.trim()?.takeIf { it.isNotEmpty() } ?: throw ProviderException(ProviderError.BadResponse)

internal fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject
internal fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray
internal fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonElement.asObject(): JsonObject? = this as? JsonObject
