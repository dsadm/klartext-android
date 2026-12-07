package de.dsadm.klartext.ai

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** POSTs JSON and returns the parsed JSON object, mapping every failure to a [ProviderException]. */
internal class JsonTransport(private val http: OkHttpClient) {

    /**
     * @param refineError lets a provider read its error body when the status alone says too
     *   little (Gemini answers an invalid key with 400). Null keeps the status mapping.
     */
    suspend fun post(
        url: String,
        headers: Headers,
        body: JsonObject,
        refineError: (status: Int, body: JsonObject) -> ProviderError? = { _, _ -> null },
    ): JsonObject {
        val request = try {
            Request.Builder()
                .url(url)
                .headers(headers)
                .post(body.toString().toRequestBody(JSON))
                .build()
        } catch (_: IllegalArgumentException) {
            // Not a valid http(s) URL; nothing can be reached there.
            throw ProviderException(ProviderError.Network)
        }
        val (status, text) = execute(http.newCall(request))
        val json = parse(text)
        if (status !in 200..299) {
            throw ProviderException(json?.let { refineError(status, it) } ?: errorFor(status))
        }
        return json ?: throw ProviderException(ProviderError.BadResponse)
    }

    private fun parse(text: String): JsonObject? = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        null
    }

    private suspend fun execute(call: Call): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                cont.resumeWithException(ProviderException(errorFor(e)))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use { it.code to it.body.string() }
                } catch (e: IOException) {
                    cont.resumeWithException(ProviderException(errorFor(e)))
                    return
                }
                cont.resume(result)
            }
        })
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()

        fun errorFor(status: Int): ProviderError = when (status) {
            401, 403 -> ProviderError.Unauthorized
            429 -> ProviderError.RateLimited
            else -> ProviderError.Server(status)
        }

        fun errorFor(e: IOException): ProviderError =
            // Android's network security policy: "CLEARTEXT communication to … not permitted".
            if (e is java.net.UnknownServiceException && e.message.orEmpty().contains("CLEARTEXT", ignoreCase = true)) {
                ProviderError.CleartextNotAllowed
            } else {
                ProviderError.Network
            }
    }
}
