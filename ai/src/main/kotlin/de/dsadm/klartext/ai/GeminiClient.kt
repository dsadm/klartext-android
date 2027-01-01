package de.dsadm.klartext.ai

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Headers

/** Gemini API `POST {base}/models/{model}:generateContent`. */
internal class GeminiClient(
    private val transport: JsonTransport,
    private val config: ProviderConfig,
    private val key: String,
) : ChatClient {

    override suspend fun complete(system: String, user: String): String {
        // The key goes in a header, never in the URL (`?key=` would end up in logs).
        val headers = Headers.Builder().add("x-goog-api-key", key).build()
        val body = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { addJsonObject { put("text", system) } }
            }
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { addJsonObject { put("text", user) } }
                }
            }
        }
        val url = trimmedBase(config.baseUrl) + "/models/" + config.model.trim() + ":generateContent"
        val json = transport.post(url, headers, body, ::refineError)

        // A blocked prompt has no candidates; a blocked answer has no text parts.
        val candidate = json.array("candidates")?.firstOrNull() as? JsonObject
        // Cut off at the token limit: the end of the text would be missing without a word.
        if (candidate?.string("finishReason") == "MAX_TOKENS") throw ProviderException(ProviderError.BadResponse)
        val text = candidate?.obj("content")?.array("parts").orEmpty()
            .mapNotNull { it as? JsonObject }
            .filterNot { (it["thought"] as? JsonPrimitive)?.content == "true" }
            .mapNotNull { it.string("text") }
            .joinToString("")
        return nonBlank(text)
    }

    /** Gemini answers an invalid key with 400 INVALID_ARGUMENT and reason API_KEY_INVALID. */
    private fun refineError(status: Int, body: JsonObject): ProviderError? {
        val details = body.obj("error")?.array("details").orEmpty().mapNotNull { it as? JsonObject }
        return if (status == 400 && details.any { it.string("reason") == "API_KEY_INVALID" }) ProviderError.Unauthorized else null
    }
}
