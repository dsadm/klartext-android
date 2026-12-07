package de.dsadm.klartext.ai

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
        }
        val json = transport.post(trimmedBase(config.baseUrl) + "/chat/completions", headers, body)
        val message = json["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject
        return message["content"]!!.jsonPrimitive.contentOrNull!!.trim()
    }
}

internal fun trimmedBase(base: String): String = base.trim().trimEnd('/')
