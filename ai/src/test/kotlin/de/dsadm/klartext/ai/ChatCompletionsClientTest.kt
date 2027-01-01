package de.dsadm.klartext.ai

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** OpenAI, Mistral, OpenRouter and own servers: Chat Completions as documented by OpenAI. */
class ChatCompletionsClientTest {
    private val server = MockWebServer()

    @BeforeEach fun start() = server.start()
    @AfterEach fun stop() = server.close()

    private fun config(kind: ProviderKind = ProviderKind.OPENAI) =
        ProviderConfig(kind = kind, baseUrl = server.url("/v1").toString(), model = "gpt-test")

    // Response body as in OpenAI's API reference ("The chat completion object").
    private val documentedResponse = """
        {
          "id": "chatcmpl-B9MHDbslfkBeAs8l4bebGdFOJ6PeG",
          "object": "chat.completion",
          "created": 1741570283,
          "model": "gpt-4o-2024-08-06",
          "choices": [
            {
              "index": 0,
              "message": {
                "role": "assistant",
                "content": "Hallo Welt.",
                "refusal": null,
                "annotations": []
              },
              "logprobs": null,
              "finish_reason": "stop"
            }
          ],
          "usage": {"prompt_tokens": 1117, "completion_tokens": 46, "total_tokens": 1163}
        }
    """.trimIndent()

    @Test
    fun `an answer cut off at the token limit is not usable`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse.replace("\"stop\"", "\"length\"")).build())
        val client = ChatClients.create(config(), apiKey = "sk-test", http = OkHttpClient())
        assertEquals(ProviderError.BadResponse, assertThrows<ProviderException> { client.complete("s", "u") }.error)
    }

    @Test
    fun `a patient client waits for minutes, the usual one for seconds`() {
        val usual = ChatClients.http(OkHttpClient(), patient = false)
        assertEquals(30_000, usual.callTimeoutMillis)
        val patient = ChatClients.http(OkHttpClient(), patient = true)
        assertEquals(300_000, patient.callTimeoutMillis)
        // OkHttp gives up after ten silent seconds by default; a provider is silent until it has the answer.
        assertEquals(300_000, patient.readTimeoutMillis)
    }

    @Test
    fun `sends system and user message to chat completions and returns the answer`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse).build())
        val client = ChatClients.create(config(), apiKey = "sk-test", http = OkHttpClient())

        val answer = client.complete(system = "Sei knapp.", user = "hallo welt")

        assertEquals("Hallo Welt.", answer)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.url.encodedPath)
        assertEquals("Bearer sk-test", request.headers["Authorization"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("gpt-test", body["model"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("system", "user"), messages.map { it["role"]!!.jsonPrimitive.content })
        assertEquals(listOf("Sei knapp.", "hallo welt"), messages.map { it["content"]!!.jsonPrimitive.content })
    }

    // Error body as in OpenAI's error-codes guide.
    private fun errorResponse(code: Int) = MockResponse.Builder().code(code).body(
        """{"error": {"message": "Incorrect API key provided.", "type": "invalid_request_error", "param": null, "code": "invalid_api_key"}}""",
    ).build()

    private suspend fun errorOf(client: ChatClient): ProviderError =
        assertThrows<ProviderException> { client.complete("s", "u") }.error

    private fun client(kind: ProviderKind = ProviderKind.OPENAI, key: String? = "sk-test") =
        ChatClients.create(config(kind), apiKey = key, http = OkHttpClient())

    @Test
    fun `401 is unauthorized`() = runTest {
        server.enqueue(errorResponse(401))
        assertEquals(ProviderError.Unauthorized, errorOf(client()))
    }

    @Test
    fun `429 is rate limited`() = runTest {
        server.enqueue(errorResponse(429))
        assertEquals(ProviderError.RateLimited, errorOf(client()))
    }

    @Test
    fun `5xx is a server error with its status`() = runTest {
        server.enqueue(errorResponse(503))
        assertEquals(ProviderError.Server(503), errorOf(client()))
    }

    @Test
    fun `garbage instead of json is a bad response`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("<html>Bad Gateway</html>").build())
        assertEquals(ProviderError.BadResponse, errorOf(client()))
    }

    @Test
    fun `json without choices is a bad response`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("""{"object": "chat.completion", "choices": []}""").build())
        assertEquals(ProviderError.BadResponse, errorOf(client()))
    }

    @Test
    fun `a refusal is a bad response`() = runTest {
        // Shape from OpenAI's structured-outputs guide: content null, refusal set.
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"choices": [{"index": 0, "message": {"role": "assistant", "content": null, "refusal": "I'm sorry, I cannot assist with that request."}, "finish_reason": "stop"}]}""",
        ).build())
        assertEquals(ProviderError.BadResponse, errorOf(client()))
    }

    @Test
    fun `connection refused is a network error`() = runTest {
        val url = server.url("/v1").toString()
        server.close()
        val client = ChatClients.create(ProviderConfig(ProviderKind.OPENAI, url, "m"), "sk-test", OkHttpClient())
        assertEquals(ProviderError.Network, errorOf(client))
    }

    @Test
    fun `a provider that needs a key fails without one and sends nothing`() = runTest {
        assertEquals(ProviderError.NoKey, errorOf(client(ProviderKind.MISTRAL, key = "  ")))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an own server works without key and sends no authorization`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse).build())
        assertEquals("Hallo Welt.", client(ProviderKind.OPENAI_COMPATIBLE, key = null).complete("s", "u"))
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `the connection test sends a tiny request and reports success`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse).build())
        assertNull(client().connectionTest())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `the connection test reports the provider error`() = runTest {
        server.enqueue(errorResponse(401))
        assertEquals(ProviderError.Unauthorized, client().connectionTest())
    }

    @Test
    fun `a key is never sent over plain http to another machine`() = runTest {
        val client = ChatClients.create(
            ProviderConfig(ProviderKind.OPENAI_COMPATIBLE, "http://192.168.1.20:11434/v1", "llama3.2"),
            apiKey = "secret",
            http = OkHttpClient(),
        )
        assertEquals(ProviderError.CleartextNotAllowed, errorOf(client))
    }
}
